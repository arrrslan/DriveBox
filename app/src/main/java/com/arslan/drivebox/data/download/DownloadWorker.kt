package com.arslan.drivebox.data.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.arslan.drivebox.DriveBoxApp
import com.arslan.drivebox.data.drive.DriveApiService
import com.arslan.drivebox.domain.model.DownloadStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.RandomAccessFile

/**
 * Resumable HTTP byte-range offline download worker for Google Drive & direct streams.
 * Uses the authenticated OkHttp client so OAuth tokens auto-refresh on 401 during long downloads.
 */
class DownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val KEY_DRIVE_FILE_ID = "drive_file_id"
        const val KEY_STREAM_URL = "stream_url"
        const val KEY_TITLE = "title"
        private const val CHANNEL_ID = "drivebox_downloads"
        private const val BUFFER_SIZE = 64 * 1024
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val fileId = inputData.getString(KEY_DRIVE_FILE_ID) ?: return@withContext Result.failure()
        val explicitUrl = inputData.getString(KEY_STREAM_URL)
        val title = inputData.getString(KEY_TITLE) ?: "Video"

        val container = (applicationContext as DriveBoxApp).container
        val downloadDao = container.database.downloadDao()
        val entry = downloadDao.getByFileId(fileId) ?: return@withContext Result.failure()

        ensureChannel()
        val notifId = fileId.hashCode() and 0x7FFFFFFF

        val outFile = File(entry.localPath)
        outFile.parentFile?.mkdirs()

        var existingBytes = if (outFile.exists()) outFile.length() else 0L
        if (entry.totalBytes > 0L && existingBytes >= entry.totalBytes) {
            downloadDao.updateProgress(fileId, existingBytes, entry.totalBytes, DownloadStatus.COMPLETED)
            return@withContext Result.success()
        }

        downloadDao.updateStatus(fileId, DownloadStatus.DOWNLOADING)
        setForeground(buildForegroundInfo(notifId, title, existingBytes, entry.totalBytes))

        val url = explicitUrl?.takeIf { it.isNotBlank() } ?: DriveApiService.mediaStreamUrl(fileId)
        val requestBuilder = Request.Builder().url(url)
        if (existingBytes > 0L) {
            requestBuilder.header("Range", "bytes=$existingBytes-")
        }

        return@withContext try {
            container.streamingOkHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful && response.code != 206) {
                    val errMsg = "HTTP ${response.code}: ${response.message}"
                    downloadDao.updateStatus(fileId, DownloadStatus.FAILED, errMsg)
                    return@withContext if (response.code in listOf(429, 500, 502, 503, 504)) {
                        Result.retry()
                    } else {
                        Result.failure()
                    }
                }

                // If server ignored Range and returned 200 OK, start fresh from byte 0
                val append = response.code == 206 && existingBytes > 0L
                if (!append) existingBytes = 0L

                val body = response.body ?: run {
                    downloadDao.updateStatus(fileId, DownloadStatus.FAILED, "Empty response body")
                    return@withContext Result.failure()
                }

                val contentLength = body.contentLength()
                val totalBytes = when {
                    contentLength > 0L -> existingBytes + contentLength
                    entry.totalBytes > 0L -> entry.totalBytes
                    else -> 0L
                }

                val raf = RandomAccessFile(outFile, "rw")
                raf.use { file ->
                    file.seek(existingBytes)
                    val buffer = ByteArray(BUFFER_SIZE)
                    var downloaded = existingBytes
                    var lastNotifyMs = 0L

                    body.byteStream().use { input ->
                        while (true) {
                            if (isStopped) {
                                downloadDao.updateProgress(fileId, downloaded, totalBytes, DownloadStatus.PAUSED)
                                return@withContext Result.success()
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            file.write(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            if (now - lastNotifyMs >= 650L) {
                                lastNotifyMs = now
                                downloadDao.updateProgress(
                                    fileId = fileId,
                                    downloaded = downloaded,
                                    total = totalBytes,
                                    status = DownloadStatus.DOWNLOADING
                                )
                                setForeground(buildForegroundInfo(notifId, title, downloaded, totalBytes))
                            }
                        }
                    }

                    downloadDao.updateProgress(
                        fileId = fileId,
                        downloaded = downloaded,
                        total = totalBytes.coerceAtLeast(downloaded),
                        status = DownloadStatus.COMPLETED
                    )
                }
                Result.success()
            }
        } catch (e: Exception) {
            if (isStopped) {
                downloadDao.updateStatus(fileId, DownloadStatus.PAUSED)
                Result.success()
            } else {
                downloadDao.updateStatus(fileId, DownloadStatus.FAILED, e.localizedMessage)
                Result.retry()
            }
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Offline Downloads",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildForegroundInfo(
        notificationId: Int,
        title: String,
        downloadedBytes: Long,
        totalBytes: Long
    ): ForegroundInfo {
        val progress = if (totalBytes > 0L) {
            ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
        } else 0
        val downloadedMb = downloadedBytes / (1024 * 1024)
        val totalMb = totalBytes / (1024 * 1024)
        val contentText = if (totalMb > 0L) "$downloadedMb MB / $totalMb MB ($progress%)" else "$downloadedMb MB downloaded"

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Downloading $title")
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, totalBytes <= 0L)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }
}

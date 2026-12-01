package com.arslan.drivebox.data.download

import android.content.Context
import android.os.Environment
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.arslan.drivebox.data.local.DownloadDao
import com.arslan.drivebox.data.local.DownloadEntity
import com.arslan.drivebox.data.local.MediaItemEntity
import com.arslan.drivebox.data.local.MediaVersionEntity
import com.arslan.drivebox.domain.model.DownloadStatus
import kotlinx.coroutines.flow.Flow
import java.io.File

class DownloadRepository(
    private val context: Context,
    private val downloadDao: DownloadDao
) {
    private val workManager = WorkManager.getInstance(context)

    fun observeDownloads(): Flow<List<DownloadEntity>> = downloadDao.observeAllDownloads()

    suspend fun getCompletedFile(mediaItemId: String): File? {
        val dl = downloadDao.getCompletedForMedia(mediaItemId) ?: return null
        val f = File(dl.localPath)
        return f.takeIf { it.exists() && it.length() > 0L }
    }

    suspend fun getCompletedFileByDriveId(driveFileId: String): File? {
        val dl = downloadDao.getByFileId(driveFileId) ?: return null
        if (dl.status != DownloadStatus.COMPLETED) return null
        val f = File(dl.localPath)
        return f.takeIf { it.exists() && it.length() > 0L }
    }

    suspend fun enqueueDownload(item: MediaItemEntity, version: MediaVersionEntity) {
        val downloadsDir = File(
            context.getExternalFilesDir(Environment.DIRECTORY_MOVIES),
            "DriveBox"
        ).apply { mkdirs() }

        val safeName = version.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val localFile = File(downloadsDir, "${version.driveFileId}_$safeName")

        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInputData(
                workDataOf(
                    DownloadWorker.KEY_DRIVE_FILE_ID to version.driveFileId,
                    DownloadWorker.KEY_STREAM_URL to (version.streamUrl ?: ""),
                    DownloadWorker.KEY_TITLE to item.title
                )
            )
            .build()

        val existing = downloadDao.getByFileId(version.driveFileId)
        downloadDao.upsert(
            DownloadEntity(
                driveFileId = version.driveFileId,
                mediaItemId = item.id,
                title = if (item.episodeNumber != null) {
                    "${item.title} S${item.seasonNumber ?: 1}E${item.episodeNumber}"
                } else item.title,
                qualityLabel = version.qualityLabel,
                fileName = version.fileName,
                localPath = localFile.absolutePath,
                totalBytes = version.sizeBytes,
                downloadedBytes = existing?.downloadedBytes ?: if (localFile.exists()) localFile.length() else 0L,
                status = DownloadStatus.QUEUED,
                workId = request.id.toString()
            )
        )

        workManager.enqueueUniqueWork(
            uniqueWorkName(version.driveFileId),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    suspend fun pauseDownload(driveFileId: String) {
        workManager.cancelUniqueWork(uniqueWorkName(driveFileId))
        downloadDao.updateStatus(driveFileId, DownloadStatus.PAUSED)
    }

    suspend fun resumeDownload(driveFileId: String, streamUrl: String? = null) {
        val entry = downloadDao.getByFileId(driveFileId) ?: return
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setInputData(
                workDataOf(
                    DownloadWorker.KEY_DRIVE_FILE_ID to driveFileId,
                    DownloadWorker.KEY_STREAM_URL to (streamUrl ?: ""),
                    DownloadWorker.KEY_TITLE to entry.title
                )
            )
            .build()

        downloadDao.upsert(entry.copy(status = DownloadStatus.QUEUED, workId = request.id.toString()))
        workManager.enqueueUniqueWork(
            uniqueWorkName(driveFileId),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    suspend fun deleteDownload(driveFileId: String) {
        workManager.cancelUniqueWork(uniqueWorkName(driveFileId))
        downloadDao.getByFileId(driveFileId)?.let { entry ->
            runCatching { File(entry.localPath).delete() }
        }
        downloadDao.delete(driveFileId)
    }

    private fun uniqueWorkName(fileId: String) = "drivebox_dl_$fileId"
}

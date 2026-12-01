package com.arslan.drivebox.data.drive

import com.arslan.drivebox.data.local.DriveFolderDao
import com.arslan.drivebox.data.local.DriveFolderEntity
import com.arslan.drivebox.data.local.MediaDao
import com.arslan.drivebox.data.local.PreferencesStore
import com.arslan.drivebox.data.local.WatchProgressEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

@Serializable
data class CloudSyncPayload(
    val version: Int = 1,
    val updatedAt: Long = System.currentTimeMillis(),
    val progress: List<CloudProgressEntry> = emptyList(),
    val favorites: List<CloudFavoriteEntry> = emptyList(),
    val manualMatches: List<CloudManualMatchEntry> = emptyList(),
    val folders: List<CloudFolderEntry> = emptyList()
)

@Serializable
data class CloudProgressEntry(
    val mediaItemId: String,
    val driveFileId: String,
    val positionMs: Long,
    val durationMs: Long,
    val isWatched: Boolean,
    val updatedAt: Long
)

@Serializable
data class CloudFavoriteEntry(
    val mediaItemId: String,
    val isFavorite: Boolean,
    val updatedAt: Long
)

@Serializable
data class CloudManualMatchEntry(
    val mediaItemId: String,
    val tmdbId: Int,
    val mediaType: String,
    val updatedAt: Long
)

@Serializable
data class CloudFolderEntry(
    val folderId: String,
    val name: String,
    val driveId: String? = null,
    val driveName: String = "My Drive",
    val isSelected: Boolean = true
)

/**
 * Pure conflict-resolution merger (last-write-wins per item using updatedAt)
 * so cross-device watch progress never loses newer resume positions.
 */
object AppDataMerger {
    fun mergeProgress(
        local: List<WatchProgressEntity>,
        remote: List<CloudProgressEntry>
    ): List<WatchProgressEntity> {
        val byId = LinkedHashMap<String, WatchProgressEntity>()
        local.forEach { byId[it.mediaItemId] = it }
        remote.forEach { r ->
            val existing = byId[r.mediaItemId]
            if (existing == null || r.updatedAt > existing.updatedAt) {
                byId[r.mediaItemId] = WatchProgressEntity(
                    mediaItemId = r.mediaItemId,
                    driveFileId = r.driveFileId,
                    positionMs = r.positionMs,
                    durationMs = r.durationMs,
                    isWatched = r.isWatched,
                    updatedAt = r.updatedAt
                )
            }
        }
        return byId.values.toList()
    }
}

/**
 * Free cross-device sync backed by the user's private Google Drive appDataFolder.
 * Zero external servers or subscriptions required.
 */
class AppDataSyncManager(
    private val driveApi: DriveApiService,
    private val mediaDao: MediaDao,
    private val folderDao: DriveFolderDao,
    private val preferencesStore: PreferencesStore,
    private val json: Json
) {
    companion object {
        private const val SYNC_FILE_NAME = "drivebox_sync_v1.json"
    }

    suspend fun syncNow(): Result<Unit> = runCatching {
        val existingFile = findSyncFile()
        val remotePayload = existingFile?.let { file ->
            runCatching {
                val raw = driveApi.downloadFileContent(file.id).string()
                json.decodeFromString<CloudSyncPayload>(raw)
            }.getOrNull()
        }

        // 1. Merge watch progress (last-write-wins)
        val localProgress = mediaDao.getAllProgress()
        val mergedProgress = AppDataMerger.mergeProgress(
            local = localProgress,
            remote = remotePayload?.progress.orEmpty()
        )
        mergedProgress.forEach { mediaDao.upsertProgress(it) }

        // 2. Apply remote favorites if newer
        val localItems = mediaDao.getAllItemsSnapshot().associateBy { it.id }
        remotePayload?.favorites.orEmpty().forEach { fav ->
            val localItem = localItems[fav.mediaItemId]
            if (localItem != null && fav.updatedAt > localItem.updatedAt) {
                mediaDao.setFavorite(fav.mediaItemId, fav.isFavorite, fav.updatedAt)
            }
        }

        // 3. Merge library folders
        val localFolders = folderDao.getAllFolders().associateBy { it.folderId }
        remotePayload?.folders.orEmpty().forEach { rf ->
            if (!localFolders.containsKey(rf.folderId)) {
                folderDao.upsert(
                    DriveFolderEntity(
                        folderId = rf.folderId,
                        name = rf.name,
                        driveId = rf.driveId,
                        driveName = rf.driveName,
                        isSelected = rf.isSelected
                    )
                )
            }
        }

        // 4. Push merged snapshot back to Google Drive appDataFolder
        val updatedItems = mediaDao.getAllItemsSnapshot()
        val updatedFolders = folderDao.getAllFolders()
        val now = System.currentTimeMillis()
        val payload = CloudSyncPayload(
            version = 1,
            updatedAt = now,
            progress = mergedProgress.map {
                CloudProgressEntry(
                    mediaItemId = it.mediaItemId,
                    driveFileId = it.driveFileId,
                    positionMs = it.positionMs,
                    durationMs = it.durationMs,
                    isWatched = it.isWatched,
                    updatedAt = it.updatedAt
                )
            },
            favorites = updatedItems.filter { it.isFavorite }.map {
                CloudFavoriteEntry(it.id, true, it.updatedAt)
            },
            manualMatches = updatedItems.filter { it.isManualMatch && it.tmdbId != null }.map {
                CloudManualMatchEntry(it.id, it.tmdbId!!, it.mediaType.name, it.updatedAt)
            },
            folders = updatedFolders.map {
                CloudFolderEntry(it.folderId, it.name, it.driveId, it.driveName, it.isSelected)
            }
        )

        val bodyBytes = json.encodeToString(payload)
            .toRequestBody("application/json; charset=utf-8".toMediaType())

        if (existingFile == null) {
            val metadataJson = """{"name":"$SYNC_FILE_NAME","parents":["appDataFolder"]}"""
            val metadataPart = MultipartBody.Part.createFormData(
                "metadata",
                null,
                metadataJson.toRequestBody("application/json; charset=utf-8".toMediaType())
            )
            val mediaPart = MultipartBody.Part.createFormData("file", SYNC_FILE_NAME, bodyBytes)
            driveApi.createAppDataFile(metadataPart, mediaPart)
        } else {
            driveApi.updateAppDataFile(existingFile.id, bodyBytes)
        }

        preferencesStore.setLastCloudSyncMs(now)
    }

    private suspend fun findSyncFile(): DriveFileDto? {
        val resp = driveApi.listFiles(
            query = "name = '$SYNC_FILE_NAME' and trashed = false",
            pageSize = 10,
            orderBy = null,
            supportsAllDrives = false,
            includeItemsFromAllDrives = false,
            spaces = "appDataFolder",
            fields = "files(id,name,modifiedTime)"
        )
        return resp.files.firstOrNull()
    }
}

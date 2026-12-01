package com.arslan.drivebox.data.drive

import com.arslan.drivebox.data.local.DriveFolderDao
import com.arslan.drivebox.data.local.DriveFolderEntity
import com.arslan.drivebox.data.local.MediaDao
import com.arslan.drivebox.data.local.MediaVersionEntity
import com.arslan.drivebox.data.local.PreferencesStore
import com.arslan.drivebox.data.local.SubtitleFileEntity
import com.arslan.drivebox.data.tmdb.MediaFilenameParser
import com.arslan.drivebox.data.tmdb.MetadataMatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant

data class ScanStatus(
    val isScanning: Boolean = false,
    val message: String = "",
    val scannedFiles: Int = 0,
    val error: String? = null
)

/**
 * Quota-safe Google Drive & Shared Drives scanner.
 * - Supports folder-scoped scanning (My Drive + Shared Drives)
 * - Uses batched pageSize=1000 queries with minimal fields projection
 * - Uses Google Drive Changes API (changes.list) for lightning-fast incremental syncs
 */
class DriveScanner(
    private val driveApi: DriveApiService,
    private val mediaDao: MediaDao,
    private val folderDao: DriveFolderDao,
    private val metadataMatcher: MetadataMatcher,
    private val preferencesStore: PreferencesStore
) {
    private val _status = MutableStateFlow(ScanStatus())
    val status: StateFlow<ScanStatus> = _status.asStateFlow()

    suspend fun listSharedDrives(): Result<List<SharedDriveDto>> = runCatching {
        val drives = mutableListOf<SharedDriveDto>()
        var pageToken: String? = null
        do {
            val resp = driveApi.listSharedDrives(pageToken = pageToken)
            drives += resp.drives
            pageToken = resp.nextPageToken
        } while (!pageToken.isNullOrBlank())
        drives
    }

    suspend fun listFolderChildren(
        folderId: String,
        driveId: String? = null
    ): Result<List<DriveFileDto>> = runCatching {
        val items = mutableListOf<DriveFileDto>()
        var pageToken: String? = null
        val query = "'$folderId' in parents and trashed = false"
        do {
            val resp = driveApi.listFiles(
                query = query,
                pageSize = 200,
                pageToken = pageToken,
                corpora = if (driveId != null) "drive" else "user",
                driveId = driveId
            )
            items += resp.files
            pageToken = resp.nextPageToken
        } while (!pageToken.isNullOrBlank())
        items
    }

    /**
     * Performs an incremental sync via Google Drive Changes API if a startPageToken exists,
     * otherwise performs a full folder-scoped scan.
     */
    suspend fun syncLibrary(forceFullScan: Boolean = false): Result<Int> {
        if (_status.value.isScanning) return Result.success(0)
        _status.value = ScanStatus(isScanning = true, message = "Starting Drive sync...")

        return runCatching {
            val savedToken = preferencesStore.getSnapshot().driveChangesStartPageToken
            val count = if (!forceFullScan && !savedToken.isNullOrBlank()) {
                runIncrementalChangesSync(savedToken)
            } else {
                runFullFolderScan()
            }
            _status.value = ScanStatus(
                isScanning = false,
                message = "Synced $count media items",
                scannedFiles = count
            )
            count
        }.onFailure { err ->
            _status.value = ScanStatus(
                isScanning = false,
                error = err.message ?: "Drive sync failed"
            )
        }
    }

    private suspend fun runFullFolderScan(): Int {
        val selectedFolders = folderDao.getSelectedFolders()
        var totalIndexed = 0

        if (selectedFolders.isEmpty()) {
            // If user hasn't picked specific folders yet, scan all videos across My Drive + Shared Drives
            _status.value = ScanStatus(isScanning = true, message = "Scanning Drive...")
            var pageToken: String? = null
            do {
                val resp = driveApi.listFiles(
                    query = "(mimeType contains 'video/' or name contains '.mkv' or name contains '.mp4' or name contains '.avi' or name contains '.mov' or name contains '.webm' or name contains '.m4v' or name contains '.ts' or name contains '.srt' or name contains '.ass' or name contains '.vtt') and trashed = false",
                    pageSize = 1000,
                    pageToken = pageToken,
                    orderBy = "modifiedTime desc"
                )
                totalIndexed += indexFiles(resp.files, parentName = null, grandParentName = null)
                _status.value = ScanStatus(
                    isScanning = true,
                    message = "Indexed $totalIndexed videos...",
                    scannedFiles = totalIndexed
                )
                pageToken = resp.nextPageToken
            } while (!pageToken.isNullOrBlank())
        } else {
            for (folder in selectedFolders) {
                totalIndexed += scanFolderRecursively(
                    folderId = folder.folderId,
                    folderName = folder.name,
                    parentFolderName = null,
                    driveId = folder.driveId,
                    depth = 0
                )
                folderDao.markScanned(folder.folderId)
            }
        }

        // Record Drive Changes startPageToken so future refreshes are incremental!
        runCatching {
            val token = driveApi.getStartPageToken().startPageToken
            preferencesStore.setChangesStartPageToken(token)
        }

        mediaDao.pruneOrphanedMedia()
        return totalIndexed
    }

    private suspend fun scanFolderRecursively(
        folderId: String,
        folderName: String,
        parentFolderName: String?,
        driveId: String?,
        depth: Int
    ): Int {
        if (depth > 8) return 0 // guard against cyclical shortcuts
        _status.value = _status.value.copy(message = "Scanning $folderName...")
        val children = listFolderChildren(folderId, driveId).getOrDefault(emptyList())

        var indexed = indexFiles(
            files = children,
            parentName = folderName,
            grandParentName = parentFolderName
        )

        val subfolders = children.filter { it.isFolder }
        for (sub in subfolders) {
            indexed += scanFolderRecursively(
                folderId = sub.id,
                folderName = sub.name,
                parentFolderName = folderName,
                driveId = sub.driveId ?: driveId,
                depth = depth + 1
            )
        }
        return indexed
    }

    private suspend fun runIncrementalChangesSync(startToken: String): Int {
        _status.value = ScanStatus(isScanning = true, message = "Checking Google Drive changes...")
        var pageToken: String? = startToken
        var newStartToken: String? = null
        var updatedCount = 0

        while (!pageToken.isNullOrBlank()) {
            val resp = driveApi.listChanges(pageToken = pageToken)
            for (change in resp.changes) {
                val fid = change.fileId ?: change.file?.id ?: continue
                if (change.removed || change.file == null || change.file.trashed) {
                    mediaDao.deleteVersionByFileId(fid)
                    mediaDao.deleteSubtitleByFileId(fid)
                } else {
                    updatedCount += indexFiles(listOf(change.file), null, null)
                }
            }
            newStartToken = resp.newStartPageToken
            pageToken = resp.nextPageToken
        }

        if (!newStartToken.isNullOrBlank()) {
            preferencesStore.setChangesStartPageToken(newStartToken)
        }
        mediaDao.pruneOrphanedMedia()
        return updatedCount
    }

    suspend fun indexSingleFile(file: DriveFileDto, parentName: String? = null): String? {
        if (!MediaFilenameParser.isVideoFile(file.name, file.mimeType)) return null
        val parsed = MediaFilenameParser.parse(
            fileName = file.name,
            parentFolderName = parentName,
            metadataHeight = file.videoMediaMetadata?.height
        )
        val thumb = file.thumbnailLink?.replace("=s220", "=s640")
        val mediaItem = metadataMatcher.enrichParsedMedia(parsed, thumb)
        mediaDao.upsertMedia(mediaItem)

        val modifiedMs = file.modifiedTime?.let {
            runCatching { Instant.parse(it).toEpochMilli() }.getOrDefault(System.currentTimeMillis())
        } ?: System.currentTimeMillis()

        val version = MediaVersionEntity(
            driveFileId = file.id,
            mediaItemId = mediaItem.id,
            fileName = file.name,
            mimeType = file.mimeType.ifBlank { "video/mp4" },
            sizeBytes = file.sizeBytes,
            parentFolderId = file.parents.firstOrNull(),
            driveId = file.driveId,
            resolutionHeight = parsed.resolutionHeight,
            qualityLabel = parsed.qualityLabel,
            videoCodec = parsed.videoCodec,
            audioCodec = parsed.audioCodec,
            hdrTag = parsed.hdrTag,
            durationMs = file.videoMediaMetadata?.durationMs ?: 0L,
            md5Checksum = file.md5Checksum,
            modifiedTimeMs = modifiedMs
        )
        mediaDao.upsertVersion(version)
        return mediaItem.id
    }

    private suspend fun indexFiles(
        files: List<DriveFileDto>,
        parentName: String?,
        grandParentName: String?
    ): Int {
        val subtitles = mutableListOf<SubtitleFileEntity>()
        var indexedVideos = 0

        for (file in files) {
            if (file.isFolder || file.trashed) continue

            if (MediaFilenameParser.isSubtitleFile(file.name)) {
                val parentId = file.parents.firstOrNull() ?: continue
                subtitles += SubtitleFileEntity(
                    driveFileId = file.id,
                    parentFolderId = parentId,
                    fileName = file.name,
                    languageCode = MediaFilenameParser.parseSubtitleLanguage(file.name),
                    mimeType = when (file.name.substringAfterLast('.', "").lowercase()) {
                        "vtt" -> "text/vtt"
                        "ass", "ssa" -> "text/x-ssa"
                        else -> "application/x-subrip"
                    }
                )
                continue
            }

            if (!MediaFilenameParser.isVideoFile(file.name, file.mimeType)) continue

            val parsed = MediaFilenameParser.parse(
                fileName = file.name,
                parentFolderName = parentName,
                grandParentFolderName = grandParentName,
                metadataHeight = file.videoMediaMetadata?.height
            )
            val thumb = file.thumbnailLink?.replace("=s220", "=s640")
            val mediaItem = metadataMatcher.enrichParsedMedia(parsed, thumb)
            mediaDao.upsertMedia(mediaItem)

            val modifiedMs = file.modifiedTime?.let {
                runCatching { Instant.parse(it).toEpochMilli() }.getOrDefault(System.currentTimeMillis())
            } ?: System.currentTimeMillis()

            mediaDao.upsertVersion(
                MediaVersionEntity(
                    driveFileId = file.id,
                    mediaItemId = mediaItem.id,
                    fileName = file.name,
                    mimeType = file.mimeType.ifBlank { "video/mp4" },
                    sizeBytes = file.sizeBytes,
                    parentFolderId = file.parents.firstOrNull(),
                    driveId = file.driveId,
                    resolutionHeight = parsed.resolutionHeight,
                    qualityLabel = parsed.qualityLabel,
                    videoCodec = parsed.videoCodec,
                    audioCodec = parsed.audioCodec,
                    hdrTag = parsed.hdrTag,
                    durationMs = file.videoMediaMetadata?.durationMs ?: 0L,
                    md5Checksum = file.md5Checksum,
                    modifiedTimeMs = modifiedMs
                )
            )
            indexedVideos++
        }

        if (subtitles.isNotEmpty()) {
            mediaDao.upsertSubtitles(subtitles)
        }
        return indexedVideos
    }

    suspend fun toggleLibraryFolder(folder: DriveFolderEntity) {
        val existing = folderDao.getAllFolders().firstOrNull { it.folderId == folder.folderId }
        if (existing != null) {
            folderDao.delete(folder.folderId)
        } else {
            folderDao.upsert(folder.copy(isSelected = true))
        }
    }
}

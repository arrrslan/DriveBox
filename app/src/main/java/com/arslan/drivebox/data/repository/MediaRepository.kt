package com.arslan.drivebox.data.repository

import com.arslan.drivebox.data.drive.AppDataSyncManager
import com.arslan.drivebox.data.drive.DriveFileDto
import com.arslan.drivebox.data.drive.DriveScanner
import com.arslan.drivebox.data.drive.ScanStatus
import com.arslan.drivebox.data.drive.SharedDriveDto
import com.arslan.drivebox.data.local.DriveFolderDao
import com.arslan.drivebox.data.local.DriveFolderEntity
import com.arslan.drivebox.data.local.MediaDao
import com.arslan.drivebox.data.local.MediaWithDetails
import com.arslan.drivebox.data.local.PreferencesStore
import com.arslan.drivebox.data.local.SubtitleFileEntity
import com.arslan.drivebox.data.local.WatchProgressEntity
import com.arslan.drivebox.data.tmdb.MetadataMatcher
import com.arslan.drivebox.data.tmdb.TmdbSearchCandidate
import com.arslan.drivebox.domain.model.MediaType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

class MediaRepository(
    private val mediaDao: MediaDao,
    private val folderDao: DriveFolderDao,
    private val driveScanner: DriveScanner,
    private val metadataMatcher: MetadataMatcher,
    private val appDataSyncManager: AppDataSyncManager,
    private val preferencesStore: PreferencesStore
) {
    val scanStatus: StateFlow<ScanStatus> = driveScanner.status

    fun observeAllMedia(): Flow<List<MediaWithDetails>> = mediaDao.observeAllMedia()
    fun observeMovies(): Flow<List<MediaWithDetails>> = mediaDao.observeByType(MediaType.MOVIE)
    fun observeEpisodes(): Flow<List<MediaWithDetails>> = mediaDao.observeByType(MediaType.EPISODE)
    fun observeFavorites(): Flow<List<MediaWithDetails>> = mediaDao.observeFavorites()
    fun observeContinueWatching(): Flow<List<MediaWithDetails>> = mediaDao.observeContinueWatching()
    fun observeMediaById(id: String): Flow<MediaWithDetails?> = mediaDao.observeById(id)
    fun observeLibraryFolders(): Flow<List<DriveFolderEntity>> = folderDao.observeFolders()

    fun observeShowEpisodes(item: MediaWithDetails): Flow<List<MediaWithDetails>> {
        val showId = item.item.showTmdbId
        return if (showId != null) {
            mediaDao.observeShowEpisodes(showId)
        } else {
            mediaDao.observeShowEpisodesByTitle(item.item.showTitle ?: item.item.title)
        }
    }

    suspend fun getMediaById(id: String): MediaWithDetails? = mediaDao.getById(id)

    suspend fun getSubtitlesForFolder(folderId: String?): List<SubtitleFileEntity> {
        if (folderId.isNullOrBlank()) return emptyList()
        return mediaDao.getSubtitlesInFolder(folderId)
    }

    suspend fun syncDriveLibrary(forceFullScan: Boolean = false): Result<Int> {
        val prefs = preferencesStore.getSnapshot()
        val scanResult = driveScanner.syncLibrary(forceFullScan = forceFullScan)
        if (prefs.autoSyncAppData) {
            runCatching { appDataSyncManager.syncNow() }
        }
        return scanResult
    }

    suspend fun syncCloudProgress(): Result<Unit> = appDataSyncManager.syncNow()

    suspend fun listSharedDrives(): Result<List<SharedDriveDto>> = driveScanner.listSharedDrives()

    suspend fun listFolderChildren(folderId: String, driveId: String?): Result<List<DriveFileDto>> =
        driveScanner.listFolderChildren(folderId, driveId)

    suspend fun toggleLibraryFolder(folder: DriveFolderEntity) =
        driveScanner.toggleLibraryFolder(folder)

    suspend fun indexAndPrepareFileForPlayback(file: DriveFileDto, parentName: String?): String? =
        driveScanner.indexSingleFile(file, parentName)

    suspend fun toggleFavorite(mediaItemId: String, currentValue: Boolean) {
        mediaDao.setFavorite(mediaItemId, !currentValue)
    }

    suspend fun saveWatchProgress(
        mediaItemId: String,
        driveFileId: String,
        positionMs: Long,
        durationMs: Long
    ) {
        if (mediaItemId.isBlank() || durationMs <= 0L) return
        val isWatched = (positionMs.toDouble() / durationMs.toDouble()) >= 0.90
        mediaDao.upsertProgress(
            WatchProgressEntity(
                mediaItemId = mediaItemId,
                driveFileId = driveFileId,
                positionMs = positionMs.coerceAtLeast(0L),
                durationMs = durationMs,
                isWatched = isWatched,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun searchTmdbCandidates(
        query: String,
        mediaType: MediaType,
        year: Int? = null
    ): Result<List<TmdbSearchCandidate>> = metadataMatcher.searchCandidates(query, mediaType, year)

    suspend fun applyFixMatch(
        mediaItemId: String,
        candidate: TmdbSearchCandidate
    ) = metadataMatcher.applyManualMatch(mediaItemId, candidate).also {
        if (it.isSuccess && preferencesStore.getSnapshot().autoSyncAppData) {
            runCatching { appDataSyncManager.syncNow() }
        }
    }

    suspend fun enrichLibraryWithTmdb(): Result<Int> = runCatching {
        metadataMatcher.enrichExistingLibrary()
    }

    suspend fun clearLocalLibrary() {
        mediaDao.clearAllMedia()
        preferencesStore.setChangesStartPageToken(null)
    }
}

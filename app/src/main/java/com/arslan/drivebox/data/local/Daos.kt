package com.arslan.drivebox.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.arslan.drivebox.domain.model.DownloadStatus
import com.arslan.drivebox.domain.model.MediaType
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaDao {

    @Transaction
    @Query("SELECT * FROM media_items ORDER BY addedAt DESC")
    fun observeAllMedia(): Flow<List<MediaWithDetails>>

    @Transaction
    @Query("SELECT * FROM media_items WHERE mediaType = :type ORDER BY addedAt DESC")
    fun observeByType(type: MediaType): Flow<List<MediaWithDetails>>

    @Transaction
    @Query("SELECT * FROM media_items WHERE isFavorite = 1 ORDER BY updatedAt DESC")
    fun observeFavorites(): Flow<List<MediaWithDetails>>

    @Transaction
    @Query(
        """
        SELECT m.* FROM media_items m
        INNER JOIN watch_progress wp ON m.id = wp.mediaItemId
        WHERE wp.positionMs > 10000 AND wp.isWatched = 0
        ORDER BY wp.updatedAt DESC
        LIMIT 20
        """
    )
    fun observeContinueWatching(): Flow<List<MediaWithDetails>>

    @Transaction
    @Query("SELECT * FROM media_items WHERE id = :id LIMIT 1")
    fun observeById(id: String): Flow<MediaWithDetails?>

    @Transaction
    @Query("SELECT * FROM media_items WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MediaWithDetails?

    @Transaction
    @Query("SELECT * FROM media_items WHERE showTmdbId = :showTmdbId ORDER BY seasonNumber ASC, episodeNumber ASC")
    fun observeShowEpisodes(showTmdbId: Int): Flow<List<MediaWithDetails>>

    @Transaction
    @Query("SELECT * FROM media_items WHERE showTitle = :showTitle AND mediaType = 'EPISODE' ORDER BY seasonNumber ASC, episodeNumber ASC")
    fun observeShowEpisodesByTitle(showTitle: String): Flow<List<MediaWithDetails>>

    @Query("SELECT * FROM media_items")
    suspend fun getAllItemsSnapshot(): List<MediaItemEntity>

    @Query("SELECT * FROM media_versions WHERE driveFileId = :fileId LIMIT 1")
    suspend fun getVersionByFileId(fileId: String): MediaVersionEntity?

    @Query("SELECT * FROM media_versions WHERE mediaItemId = :mediaItemId ORDER BY resolutionHeight ASC")
    suspend fun getVersionsForMedia(mediaItemId: String): List<MediaVersionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMedia(item: MediaItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMediaList(items: List<MediaItemEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVersion(version: MediaVersionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVersions(versions: List<MediaVersionEntity>)

    @Query("DELETE FROM media_versions WHERE driveFileId = :fileId")
    suspend fun deleteVersionByFileId(fileId: String)

    @Query("DELETE FROM media_items WHERE id NOT IN (SELECT DISTINCT mediaItemId FROM media_versions)")
    suspend fun pruneOrphanedMedia()

    @Query("UPDATE media_items SET isFavorite = :favorite, updatedAt = :now WHERE id = :id")
    suspend fun setFavorite(id: String, favorite: Boolean, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM media_items")
    suspend fun clearAllMedia()

    // Subtitles
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSubtitles(subtitles: List<SubtitleFileEntity>)

    @Query("SELECT * FROM subtitle_files WHERE parentFolderId = :folderId")
    suspend fun getSubtitlesInFolder(folderId: String): List<SubtitleFileEntity>

    @Query("DELETE FROM subtitle_files WHERE driveFileId = :fileId")
    suspend fun deleteSubtitleByFileId(fileId: String)

    // Watch Progress
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProgress(progress: WatchProgressEntity)

    @Query("SELECT * FROM watch_progress WHERE mediaItemId = :mediaItemId LIMIT 1")
    suspend fun getProgress(mediaItemId: String): WatchProgressEntity?

    @Query("SELECT * FROM watch_progress")
    suspend fun getAllProgress(): List<WatchProgressEntity>
}

@Dao
interface DownloadDao {

    @Query("SELECT * FROM downloads ORDER BY updatedAt DESC")
    fun observeAllDownloads(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE driveFileId = :fileId LIMIT 1")
    suspend fun getByFileId(fileId: String): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE mediaItemId = :mediaItemId AND status = 'COMPLETED' LIMIT 1")
    suspend fun getCompletedForMedia(mediaItemId: String): DownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(download: DownloadEntity)

    @Query(
        """
        UPDATE downloads
        SET downloadedBytes = :downloaded, totalBytes = :total, status = :status, updatedAt = :now
        WHERE driveFileId = :fileId
        """
    )
    suspend fun updateProgress(
        fileId: String,
        downloaded: Long,
        total: Long,
        status: DownloadStatus,
        now: Long = System.currentTimeMillis()
    )

    @Query("UPDATE downloads SET status = :status, errorMessage = :error, updatedAt = :now WHERE driveFileId = :fileId")
    suspend fun updateStatus(
        fileId: String,
        status: DownloadStatus,
        error: String? = null,
        now: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM downloads WHERE driveFileId = :fileId")
    suspend fun delete(fileId: String)
}

@Dao
interface DriveFolderDao {

    @Query("SELECT * FROM drive_folders ORDER BY driveName ASC, name ASC")
    fun observeFolders(): Flow<List<DriveFolderEntity>>

    @Query("SELECT * FROM drive_folders WHERE isSelected = 1")
    suspend fun getSelectedFolders(): List<DriveFolderEntity>

    @Query("SELECT * FROM drive_folders")
    suspend fun getAllFolders(): List<DriveFolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(folder: DriveFolderEntity)

    @Query("DELETE FROM drive_folders WHERE folderId = :folderId")
    suspend fun delete(folderId: String)

    @Query("UPDATE drive_folders SET lastScannedAt = :timestamp WHERE folderId = :folderId")
    suspend fun markScanned(folderId: String, timestamp: Long = System.currentTimeMillis())
}

package com.arslan.drivebox.data.local

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.arslan.drivebox.domain.model.DownloadStatus
import com.arslan.drivebox.domain.model.MediaType
import kotlinx.serialization.Serializable

@Serializable
data class CastMember(
    val name: String,
    val character: String = "",
    val profileUrl: String? = null
)

@Entity(
    tableName = "media_items",
    indices = [
        Index("tmdbId"),
        Index("showTmdbId"),
        Index("mediaType"),
        Index("addedAt")
    ]
)
data class MediaItemEntity(
    @PrimaryKey val id: String,
    val mediaType: MediaType,
    val title: String,
    val originalTitle: String? = null,
    val tagline: String? = null,
    val overview: String? = null,
    val director: String? = null,
    val castJson: String? = null,
    val year: Int? = null,
    val tmdbId: Int? = null,
    val showTmdbId: Int? = null,
    val showTitle: String? = null,
    val seasonNumber: Int? = null,
    val episodeNumber: Int? = null,
    val episodeTitle: String? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val stillUrl: String? = null,
    val rating: Double? = null,
    val genres: String? = null,
    val runtimeMinutes: Int? = null,
    val isManualMatch: Boolean = false,
    val isFavorite: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "media_versions",
    foreignKeys = [
        ForeignKey(
            entity = MediaItemEntity::class,
            parentColumns = ["id"],
            childColumns = ["mediaItemId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index("mediaItemId"),
        Index("parentFolderId")
    ]
)
data class MediaVersionEntity(
    @PrimaryKey val driveFileId: String,
    val mediaItemId: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val parentFolderId: String? = null,
    val driveId: String? = null,
    val resolutionHeight: Int = 0,
    val qualityLabel: String = "Original",
    val videoCodec: String? = null,
    val audioCodec: String? = null,
    val hdrTag: String? = null,
    val streamUrl: String? = null,
    val durationMs: Long = 0L,
    val md5Checksum: String? = null,
    val modifiedTimeMs: Long = 0L
)

@Entity(
    tableName = "subtitle_files",
    indices = [Index("parentFolderId")]
)
data class SubtitleFileEntity(
    @PrimaryKey val driveFileId: String,
    val parentFolderId: String,
    val fileName: String,
    val languageCode: String? = null,
    val mimeType: String = "application/x-subrip"
)

@Entity(tableName = "watch_progress")
data class WatchProgressEntity(
    @PrimaryKey val mediaItemId: String,
    val driveFileId: String,
    val positionMs: Long,
    val durationMs: Long,
    val isWatched: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

@Entity(
    tableName = "downloads",
    indices = [Index("mediaItemId")]
)
data class DownloadEntity(
    @PrimaryKey val driveFileId: String,
    val mediaItemId: String,
    val title: String,
    val qualityLabel: String,
    val fileName: String,
    val localPath: String,
    val totalBytes: Long,
    val downloadedBytes: Long = 0L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val workId: String? = null,
    val errorMessage: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

@Entity(tableName = "drive_folders")
data class DriveFolderEntity(
    @PrimaryKey val folderId: String,
    val name: String,
    val driveId: String? = null,
    val driveName: String = "My Drive",
    val isSelected: Boolean = true,
    val lastScannedAt: Long = 0L
)

data class MediaWithDetails(
    @Embedded val item: MediaItemEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "mediaItemId"
    )
    val versions: List<MediaVersionEntity>,
    @Relation(
        parentColumn = "id",
        entityColumn = "mediaItemId"
    )
    val progress: WatchProgressEntity?,
    @Relation(
        parentColumn = "id",
        entityColumn = "mediaItemId"
    )
    val downloads: List<DownloadEntity>
) {
    val bestVersion: MediaVersionEntity?
        get() = versions.maxByOrNull { it.resolutionHeight } ?: versions.firstOrNull()

    val completedDownload: DownloadEntity?
        get() = downloads.firstOrNull { it.status == DownloadStatus.COMPLETED }
}

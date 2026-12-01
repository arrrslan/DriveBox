package com.arslan.drivebox.data.drive

import kotlinx.serialization.Serializable

@Serializable
data class DriveFileListResponse(
    val nextPageToken: String? = null,
    val incompleteSearch: Boolean = false,
    val files: List<DriveFileDto> = emptyList()
)

@Serializable
data class DriveFileDto(
    val id: String,
    val name: String,
    val mimeType: String = "",
    val size: String? = null,
    val parents: List<String> = emptyList(),
    val driveId: String? = null,
    val trashed: Boolean = false,
    val md5Checksum: String? = null,
    val modifiedTime: String? = null,
    val thumbnailLink: String? = null,
    val videoMediaMetadata: VideoMediaMetadataDto? = null
) {
    val isFolder: Boolean
        get() = mimeType == FOLDER_MIME_TYPE

    val sizeBytes: Long
        get() = size?.toLongOrNull() ?: 0L

    companion object {
        const val FOLDER_MIME_TYPE = "application/vnd.google-apps.folder"
    }
}

@Serializable
data class VideoMediaMetadataDto(
    val width: Int? = null,
    val height: Int? = null,
    val durationMillis: String? = null
) {
    val durationMs: Long
        get() = durationMillis?.toLongOrNull() ?: 0L
}

@Serializable
data class SharedDriveListResponse(
    val nextPageToken: String? = null,
    val drives: List<SharedDriveDto> = emptyList()
)

@Serializable
data class SharedDriveDto(
    val id: String,
    val name: String
)

@Serializable
data class StartPageTokenResponse(
    val startPageToken: String
)

@Serializable
data class DriveChangesResponse(
    val nextPageToken: String? = null,
    val newStartPageToken: String? = null,
    val changes: List<DriveChangeDto> = emptyList()
)

@Serializable
data class DriveChangeDto(
    val fileId: String? = null,
    val removed: Boolean = false,
    val file: DriveFileDto? = null
)

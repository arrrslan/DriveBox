package com.arslan.drivebox.data.drive

import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

interface DriveApiService {

    @GET("drive/v3/drives")
    suspend fun listSharedDrives(
        @Query("pageSize") pageSize: Int = 100,
        @Query("pageToken") pageToken: String? = null,
        @Query("fields") fields: String = "nextPageToken,drives(id,name)"
    ): SharedDriveListResponse

    @GET("drive/v3/files")
    suspend fun listFiles(
        @Query("q") query: String,
        @Query("pageSize") pageSize: Int = 1000,
        @Query("pageToken") pageToken: String? = null,
        @Query("orderBy") orderBy: String? = "folder,name_natural",
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true,
        @Query("includeItemsFromAllDrives") includeItemsFromAllDrives: Boolean = true,
        @Query("corpora") corpora: String? = null,
        @Query("driveId") driveId: String? = null,
        @Query("spaces") spaces: String = "drive",
        @Query("fields") fields: String = DEFAULT_FILE_FIELDS
    ): DriveFileListResponse

    @GET("drive/v3/files/{fileId}")
    suspend fun getFileMetadata(
        @Path("fileId") fileId: String,
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true,
        @Query("fields") fields: String = SINGLE_FILE_FIELDS
    ): DriveFileDto

    @GET("drive/v3/changes/startPageToken")
    suspend fun getStartPageToken(
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true
    ): StartPageTokenResponse

    @GET("drive/v3/changes")
    suspend fun listChanges(
        @Query("pageToken") pageToken: String,
        @Query("pageSize") pageSize: Int = 1000,
        @Query("supportsAllDrives") supportsAllDrives: Boolean = true,
        @Query("includeItemsFromAllDrives") includeItemsFromAllDrives: Boolean = true,
        @Query("fields") fields: String = CHANGES_FIELDS
    ): DriveChangesResponse

    // AppData Folder sync endpoints
    @GET("drive/v3/files/{fileId}")
    suspend fun downloadFileContent(
        @Path("fileId") fileId: String,
        @Query("alt") alt: String = "media"
    ): ResponseBody

    @Multipart
    @POST("upload/drive/v3/files?uploadType=multipart")
    suspend fun createAppDataFile(
        @Part metadata: MultipartBody.Part,
        @Part media: MultipartBody.Part
    ): DriveFileDto

    @PATCH("upload/drive/v3/files/{fileId}?uploadType=media")
    suspend fun updateAppDataFile(
        @Path("fileId") fileId: String,
        @Body content: RequestBody
    ): DriveFileDto

    companion object {
        const val BASE_URL = "https://www.googleapis.com/"

        const val DEFAULT_FILE_FIELDS =
            "nextPageToken,files(id,name,mimeType,size,parents,driveId,trashed,md5Checksum,modifiedTime,thumbnailLink,videoMediaMetadata(width,height,durationMillis))"

        const val SINGLE_FILE_FIELDS =
            "id,name,mimeType,size,parents,driveId,trashed,md5Checksum,modifiedTime,thumbnailLink,videoMediaMetadata(width,height,durationMillis)"

        const val CHANGES_FIELDS =
            "nextPageToken,newStartPageToken,changes(fileId,removed,file(id,name,mimeType,size,parents,driveId,trashed,md5Checksum,modifiedTime,thumbnailLink,videoMediaMetadata(width,height,durationMillis)))"

        fun mediaStreamUrl(fileId: String): String =
            "${BASE_URL}drive/v3/files/$fileId?alt=media&supportsAllDrives=true&acknowledgeAbuse=true"
    }
}

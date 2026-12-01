package com.arslan.drivebox.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import okhttp3.OkHttpClient
import java.io.File

/**
 * Keys cached video chunks by Google Drive fileId rather than full URLs or auth headers,
 * so cached byte ranges remain 100% reusable across OAuth Bearer token refreshes.
 */
@OptIn(UnstableApi::class)
class DriveFileIdCacheKeyFactory : CacheKeyFactory {
    override fun buildCacheKey(dataSpec: DataSpec): String {
        val explicitKey = dataSpec.key
        if (!explicitKey.isNullOrBlank()) {
            return explicitKey
        }
        return extractCacheKeyFromUri(dataSpec.uri)
    }

    companion object {
        private val DRIVE_FILE_REGEX = Regex("""/drive/v3/files/([^/?#]+)""")

        fun cacheKeyForFileId(fileId: String, qualityTag: String? = null): String =
            if (qualityTag.isNullOrBlank()) "drive_file:$fileId" else "drive_file:$fileId:$qualityTag"

        fun extractCacheKeyFromUri(uri: Uri): String {
            val path = uri.path.orEmpty()
            val match = DRIVE_FILE_REGEX.find(path)
            if (match != null) {
                val fileId = match.groupValues[1]
                val quality = uri.getQueryParameter("quality")
                return cacheKeyForFileId(fileId, quality)
            }
            // Fallback for non-Drive URLs (e.g. transcoder proxy / HLS): strip auth/token params
            val cleanUri = uri.buildUpon().clearQuery().build().toString()
            return "url:$cleanUri"
        }
    }
}

/**
 * Singleton persistent LRU disk cache (512 MB default) using Media3 SimpleCache
 * paired with sequential HTTP byte-range fetching and FLAG_IGNORE_CACHE_ON_ERROR.
 */
@OptIn(UnstableApi::class)
class DriveCacheManager(
    context: Context,
    maxCacheBytes: Long = DEFAULT_CACHE_BYTES
) {
    companion object {
        const val DEFAULT_CACHE_BYTES: Long = 512L * 1024L * 1024L // 512 MB persistent LRU
        const val CACHE_FRAGMENT_SIZE_BYTES: Long = 2L * 1024L * 1024L // 2 MB sequential chunks
    }

    private val appContext = context.applicationContext
    private val cacheDir = File(appContext.cacheDir, "drivebox_media_cache")
    private val databaseProvider = StandaloneDatabaseProvider(appContext)
    private val evictor = LeastRecentlyUsedCacheEvictor(maxCacheBytes)

    val simpleCache: SimpleCache by lazy {
        if (!cacheDir.exists()) cacheDir.mkdirs()
        SimpleCache(cacheDir, evictor, databaseProvider)
    }

    val cacheKeyFactory = DriveFileIdCacheKeyFactory()

    /**
     * Builds a CacheDataSource.Factory that:
     * - Reads/writes through the 512 MB LRU SimpleCache keyed by Drive fileId
     * - Streams upstream via sequential single-connection OkHttp byte-range requests
     * - Uses FLAG_IGNORE_CACHE_ON_ERROR so cache failures fall back cleanly to network streaming
     */
    fun buildCacheDataSourceFactory(streamingOkHttpClient: OkHttpClient): CacheDataSource.Factory {
        val httpFactory = OkHttpDataSource.Factory(streamingOkHttpClient)
            .setUserAgent("DriveBox/1.0 (Android; Media3)")

        // Supports local file:// URIs (offline downloads) as well as https:// Drive streams
        val upstreamFactory = DefaultDataSource.Factory(appContext, httpFactory)

        val cacheSinkFactory = CacheDataSink.Factory()
            .setCache(simpleCache)
            .setFragmentSize(CACHE_FRAGMENT_SIZE_BYTES)

        return CacheDataSource.Factory()
            .setCache(simpleCache)
            .setCacheKeyFactory(cacheKeyFactory)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setCacheWriteDataSinkFactory(cacheSinkFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    fun getUsedBytes(): Long = runCatching { simpleCache.cacheSpace }.getOrDefault(0L)

    fun clearCache() {
        runCatching {
            simpleCache.keys.toList().forEach { key ->
                simpleCache.removeResource(key)
            }
        }
    }

    fun release() {
        runCatching { simpleCache.release() }
    }
}

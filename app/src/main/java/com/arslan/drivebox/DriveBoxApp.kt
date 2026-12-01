package com.arslan.drivebox

import android.app.Application
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.arslan.drivebox.data.auth.DriveAuthInterceptor
import com.arslan.drivebox.data.auth.DriveRateLimitInterceptor
import com.arslan.drivebox.data.auth.DriveTokenAuthenticator
import com.arslan.drivebox.data.auth.GoogleAuthManager
import com.arslan.drivebox.data.download.DownloadRepository
import com.arslan.drivebox.data.drive.AppDataSyncManager
import com.arslan.drivebox.data.drive.DriveApiService
import com.arslan.drivebox.data.drive.DriveScanner
import com.arslan.drivebox.data.local.AppDatabase
import com.arslan.drivebox.data.local.PreferencesStore
import com.arslan.drivebox.data.repository.MediaRepository
import com.arslan.drivebox.data.tmdb.MetadataMatcher
import com.arslan.drivebox.data.tmdb.TmdbApiService
import com.arslan.drivebox.player.DriveCacheManager
import kotlinx.serialization.json.Json
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    val json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    val preferencesStore = PreferencesStore(appContext)
    val database = AppDatabase.build(appContext)
    val authManager = GoogleAuthManager(appContext, preferencesStore)

    private val authInterceptor = DriveAuthInterceptor(authManager)
    private val tokenAuthenticator = DriveTokenAuthenticator(authManager)
    private val rateLimitInterceptor = DriveRateLimitInterceptor()

    /**
     * OkHttp client for Google Drive REST API metadata/folder scanning & AppData sync.
     */
    val driveApiOkHttpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(authInterceptor)
        .addInterceptor(rateLimitInterceptor)
        .authenticator(tokenAuthenticator)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /**
     * Dedicated OkHttp client for Media3 streaming & offline byte-range downloads:
     * - Sequential single-connection per host (maxRequestsPerHost = 1) so parallel
     *   multi-connection chunks never choke slow connections.
     * - Seamless mid-stream 401 Bearer token renewal via DriveTokenAuthenticator.
     * - Long read timeout for slow mobile connections.
     */
    val streamingOkHttpClient: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(
            Dispatcher().apply {
                maxRequestsPerHost = 1
                maxRequests = 2
            }
        )
        .addInterceptor(authInterceptor)
        .authenticator(tokenAuthenticator)
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /**
     * App-wide singleton 512 MB LRU SimpleCache (avoids SimpleCache multi-instance lock errors).
     */
    val cacheManager = DriveCacheManager(
        context = appContext,
        maxCacheBytes = DriveCacheManager.DEFAULT_CACHE_BYTES
    )

    val driveApiService: DriveApiService = Retrofit.Builder()
        .baseUrl(DriveApiService.BASE_URL)
        .client(driveApiOkHttpClient)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(DriveApiService::class.java)

    val tmdbApiService: TmdbApiService = Retrofit.Builder()
        .baseUrl(TmdbApiService.BASE_URL)
        .client(
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .build()
        )
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(TmdbApiService::class.java)

    val metadataMatcher = MetadataMatcher(
        tmdbApi = tmdbApiService,
        mediaDao = database.mediaDao(),
        preferencesStore = preferencesStore
    )

    val driveScanner = DriveScanner(
        driveApi = driveApiService,
        mediaDao = database.mediaDao(),
        folderDao = database.driveFolderDao(),
        metadataMatcher = metadataMatcher,
        preferencesStore = preferencesStore
    )

    val appDataSyncManager = AppDataSyncManager(
        driveApi = driveApiService,
        mediaDao = database.mediaDao(),
        folderDao = database.driveFolderDao(),
        preferencesStore = preferencesStore,
        json = json
    )

    val downloadRepository = DownloadRepository(
        context = appContext,
        downloadDao = database.downloadDao()
    )

    val mediaRepository = MediaRepository(
        mediaDao = database.mediaDao(),
        folderDao = database.driveFolderDao(),
        driveScanner = driveScanner,
        metadataMatcher = metadataMatcher,
        appDataSyncManager = appDataSyncManager,
        preferencesStore = preferencesStore
    )
}

class DriveBoxApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun newImageLoader(context: Context): ImageLoader {
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { container.driveApiOkHttpClient }))
            }
            .build()
    }

    override fun onTerminate() {
        container.cacheManager.release()
        super.onTerminate()
    }
}

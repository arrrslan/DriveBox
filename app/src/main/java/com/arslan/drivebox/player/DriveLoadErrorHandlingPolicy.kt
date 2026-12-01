package com.arslan.drivebox.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/**
 * Exponential backoff retry policy for Media3 streaming from Google Drive.
 * Retries transient timeouts, socket drops, HTTP 429 (rate limit), 500, 502, 503, 504,
 * and 401 fallback with increasing delays rather than failing playback immediately.
 */
@OptIn(UnstableApi::class)
class DriveLoadErrorHandlingPolicy(
    private val maxRetryCount: Int = DEFAULT_MAX_RETRIES
) : DefaultLoadErrorHandlingPolicy(maxRetryCount) {

    companion object {
        const val DEFAULT_MAX_RETRIES = 8
        const val MAX_BACKOFF_MS = 30_000L

        fun computeBackoffDelayMs(errorCount: Int, jitterMs: Long = Random.nextLong(150L, 550L)): Long {
            val exp = (1_000.0 * 2.0.pow((errorCount - 1).coerceAtLeast(0))).toLong()
            return min(exp + jitterMs, MAX_BACKOFF_MS)
        }

        fun isRetryableHttpCode(code: Int): Boolean =
            code == 401 || code == 408 || code == 429 || code == 500 || code == 502 || code == 503 || code == 504
    }

    override fun getMinimumLoadableRetryCount(dataType: Int): Int = maxRetryCount

    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        if (loadErrorInfo.errorCount > maxRetryCount) {
            return C.TIME_UNSET
        }

        return when (val exception = loadErrorInfo.exception) {
            is HttpDataSource.InvalidResponseCodeException -> {
                if (isRetryableHttpCode(exception.responseCode)) {
                    computeBackoffDelayMs(loadErrorInfo.errorCount)
                } else {
                    // Do not waste retries on 404 Not Found or 403 Permanent Permission Denied
                    C.TIME_UNSET
                }
            }
            is SocketTimeoutException,
            is ConnectException,
            is UnknownHostException,
            is HttpDataSource.HttpDataSourceException,
            is IOException -> computeBackoffDelayMs(loadErrorInfo.errorCount)
            else -> super.getRetryDelayMsFor(loadErrorInfo)
        }
    }
}

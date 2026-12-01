package com.arslan.drivebox.player

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl

data class NetworkBufferProfile(
    val label: String,
    val minBufferMs: Int,
    val maxBufferMs: Int,
    val bufferForPlaybackMs: Int,
    val bufferForPlaybackAfterRebufferMs: Int,
    val targetBufferBytes: Int
)

/**
 * Configures drip-feeding Media3 LoadControl tuned specifically for Google Drive streaming:
 * - Equal minBufferMs and maxBufferMs (60_000 ms) so ExoPlayer continuously drip-feeds
 *   whenever bandwidth is available instead of bursting and pausing.
 * - Low bufferForPlaybackMs (2_500 ms) for instant playback start.
 * - Higher bufferForPlaybackAfterRebufferMs (6_000 ms, or 8_000 ms on slow links)
 *   to build a reliable cushion after any network stall.
 * - Dynamic network-aware adaptation using ConnectivityManager.
 */
object DriveLoadControlFactory {

    const val DRIP_FEED_BUFFER_MS = 60_000
    const val METERED_DRIP_FEED_BUFFER_MS = 45_000
    const val FAST_START_BUFFER_MS = 2_500
    const val REBUFFER_CUSHION_MS = 6_000
    const val SLOW_LINK_REBUFFER_CUSHION_MS = 8_000

    fun computeBufferProfile(
        isMetered: Boolean,
        downstreamBandwidthKbps: Int,
        isCellular: Boolean
    ): NetworkBufferProfile {
        val isSlowLink = downstreamBandwidthKbps in 1..4_999
        return when {
            isSlowLink -> NetworkBufferProfile(
                label = "Slow Link Drip-Feed",
                minBufferMs = DRIP_FEED_BUFFER_MS,
                maxBufferMs = DRIP_FEED_BUFFER_MS,
                bufferForPlaybackMs = FAST_START_BUFFER_MS,
                bufferForPlaybackAfterRebufferMs = SLOW_LINK_REBUFFER_CUSHION_MS,
                targetBufferBytes = 48 * 1024 * 1024
            )
            isMetered || isCellular -> NetworkBufferProfile(
                label = "Metered Drip-Feed",
                minBufferMs = METERED_DRIP_FEED_BUFFER_MS,
                maxBufferMs = METERED_DRIP_FEED_BUFFER_MS,
                bufferForPlaybackMs = FAST_START_BUFFER_MS,
                bufferForPlaybackAfterRebufferMs = REBUFFER_CUSHION_MS,
                targetBufferBytes = 40 * 1024 * 1024
            )
            else -> NetworkBufferProfile(
                label = "Continuous Drip-Feed (60s)",
                minBufferMs = DRIP_FEED_BUFFER_MS,
                maxBufferMs = DRIP_FEED_BUFFER_MS,
                bufferForPlaybackMs = FAST_START_BUFFER_MS,
                bufferForPlaybackAfterRebufferMs = REBUFFER_CUSHION_MS,
                targetBufferBytes = 64 * 1024 * 1024
            )
        }
    }

    fun inspectNetworkProfile(context: Context): NetworkBufferProfile {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return computeBufferProfile(isMetered = false, downstreamBandwidthKbps = 25_000, isCellular = false)

        val active = cm.activeNetwork
        val caps = active?.let { cm.getNetworkCapabilities(it) }
        if (caps == null) {
            return computeBufferProfile(isMetered = false, downstreamBandwidthKbps = 10_000, isCellular = false)
        }

        val isMetered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val downstreamKbps = caps.linkDownstreamBandwidthKbps

        return computeBufferProfile(
            isMetered = isMetered,
            downstreamBandwidthKbps = downstreamKbps,
            isCellular = isCellular
        )
    }

    @OptIn(UnstableApi::class)
    fun create(context: Context): Pair<LoadControl, NetworkBufferProfile> {
        val profile = inspectNetworkProfile(context)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                profile.minBufferMs,
                profile.maxBufferMs,
                profile.bufferForPlaybackMs,
                profile.bufferForPlaybackAfterRebufferMs
            )
            .setTargetBufferBytes(profile.targetBufferBytes)
            .setPrioritizeTimeOverSizeThresholds(true)
            .setBackBuffer(15_000, true)
            .build()
        return loadControl to profile
    }
}

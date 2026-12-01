package com.arslan.drivebox.player

import com.arslan.drivebox.data.local.MediaVersionEntity
import com.arslan.drivebox.domain.model.QualityPreference

data class QualityOption(
    val preference: QualityPreference,
    val label: String,
    val subtitle: String,
    val version: MediaVersionEntity? = null,
    val isAvailable: Boolean = true
)

/**
 * Resolves the optimal playback quality (Auto, 480p, 720p, 1080p, up to Original/4K)
 * based on available Drive file versions, adaptive HLS/DASH tracks, optional transcoder
 * proxy configuration, and real-time measured network bandwidth.
 */
object QualityManager {

    /**
     * Maps measured download throughput (in bps) to a sustainable max video height.
     */
    fun targetHeightForBandwidth(bitrateBps: Long): Int {
        if (bitrateBps <= 0L) return 720 // safe startup default if meter has no estimate yet
        val mbps = bitrateBps / 1_000_000.0
        return when {
            mbps < 2.8 -> 480
            mbps < 6.0 -> 720
            mbps < 14.0 -> 1080
            else -> 2160
        }
    }

    /**
     * Picks the best matching MediaVersionEntity for the requested QualityPreference
     * and live network throughput (used when QualityPreference.AUTO is selected).
     */
    fun selectVersion(
        versions: List<MediaVersionEntity>,
        preference: QualityPreference,
        estimatedBitrateBps: Long
    ): MediaVersionEntity? {
        if (versions.isEmpty()) return null
        if (versions.size == 1) return versions.first()

        val sorted = versions.sortedBy {
            if (it.resolutionHeight > 0) it.resolutionHeight else Int.MAX_VALUE
        }

        val targetMaxHeight = when (preference) {
            QualityPreference.AUTO -> targetHeightForBandwidth(estimatedBitrateBps)
            QualityPreference.ORIGINAL -> Int.MAX_VALUE
            else -> preference.maxHeight
        }

        if (targetMaxHeight == Int.MAX_VALUE) {
            return sorted.last()
        }

        // Highest resolution at or below the target cap; if all exceed cap, pick the smallest
        val underCap = sorted.filter { it.resolutionHeight in 1..targetMaxHeight }
        return underCap.lastOrNull() ?: sorted.first()
    }

    /**
     * Builds the Quality Picker menu shown inside the video player:
     * Always shows Auto + available resolutions up to Original (max available).
     */
    fun buildQualityOptions(
        versions: List<MediaVersionEntity>,
        isAdaptiveStream: Boolean,
        hasTranscoderProxy: Boolean,
        estimatedBitrateBps: Long
    ): List<QualityOption> {
        val options = mutableListOf<QualityOption>()
        val autoTarget = targetHeightForBandwidth(estimatedBitrateBps)
        val mbpsText = if (estimatedBitrateBps > 0) {
            String.format("%.1f Mbps", estimatedBitrateBps / 1_000_000.0)
        } else {
            "Measuring..."
        }

        val autoVersion = selectVersion(versions, QualityPreference.AUTO, estimatedBitrateBps)
        options += QualityOption(
            preference = QualityPreference.AUTO,
            label = "Auto (${autoVersion?.qualityLabel ?: "${autoTarget}p"})",
            subtitle = "Adapts to internet speed • $mbpsText",
            version = autoVersion,
            isAvailable = true
        )

        val maxAvailableHeight = versions.maxOfOrNull { it.resolutionHeight } ?: 0
        val tiers = listOf(QualityPreference.P480, QualityPreference.P720, QualityPreference.P1080)

        for (tier in tiers) {
            val matchedVersion = versions.firstOrNull { it.resolutionHeight == tier.maxHeight }
            if (matchedVersion != null) {
                options += QualityOption(
                    preference = tier,
                    label = tier.label,
                    subtitle = formatSizeAndCodec(matchedVersion),
                    version = matchedVersion,
                    isAvailable = true
                )
            } else if (isAdaptiveStream || hasTranscoderProxy) {
                if (maxAvailableHeight == 0 || tier.maxHeight <= maxAvailableHeight) {
                    options += QualityOption(
                        preference = tier,
                        label = tier.label,
                        subtitle = if (isAdaptiveStream) "Adaptive stream track" else "Via transcoder proxy",
                        version = versions.maxByOrNull { it.resolutionHeight },
                        isAvailable = true
                    )
                }
            }
        }

        val best = versions.maxByOrNull { it.resolutionHeight } ?: versions.firstOrNull()
        val originalResLabel = best?.qualityLabel?.takeIf { it != "Original" }?.let { " ($it)" }.orEmpty()
        options += QualityOption(
            preference = QualityPreference.ORIGINAL,
            label = "Original$originalResLabel",
            subtitle = best?.let { formatSizeAndCodec(it) } ?: "Highest available source quality",
            version = best,
            isAvailable = true
        )

        return options
    }

    fun formatSizeAndCodec(version: MediaVersionEntity): String {
        val parts = mutableListOf<String>()
        if (version.sizeBytes > 0L) {
            val gb = version.sizeBytes / (1024.0 * 1024.0 * 1024.0)
            parts += if (gb >= 1.0) String.format("%.2f GB", gb)
            else String.format("%.0f MB", version.sizeBytes / (1024.0 * 1024.0))
        }
        version.videoCodec?.let { parts += it }
        version.hdrTag?.let { parts += it }
        version.audioCodec?.let { parts += it }
        return if (parts.isEmpty()) version.fileName else parts.joinToString(" • ")
    }
}

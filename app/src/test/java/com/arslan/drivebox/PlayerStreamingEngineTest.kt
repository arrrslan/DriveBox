package com.arslan.drivebox

import com.arslan.drivebox.data.local.MediaVersionEntity
import com.arslan.drivebox.domain.model.QualityPreference
import com.arslan.drivebox.player.DriveFileIdCacheKeyFactory
import com.arslan.drivebox.player.DriveLoadControlFactory
import com.arslan.drivebox.player.DriveLoadErrorHandlingPolicy
import com.arslan.drivebox.player.QualityManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerStreamingEngineTest {

    @Test
    fun dripFeedLoadControlMatchesTunedProfileOnWifi() {
        val profile = DriveLoadControlFactory.computeBufferProfile(
            isMetered = false,
            downstreamBandwidthKbps = 50_000,
            isCellular = false
        )
        assertEquals(60_000, profile.minBufferMs)
        assertEquals(60_000, profile.maxBufferMs)
        assertEquals(2_500, profile.bufferForPlaybackMs)
        assertEquals(6_000, profile.bufferForPlaybackAfterRebufferMs)
    }

    @Test
    fun dripFeedLoadControlIncreasesRebufferCushionOnSlowLink() {
        val profile = DriveLoadControlFactory.computeBufferProfile(
            isMetered = false,
            downstreamBandwidthKbps = 2_000,
            isCellular = false
        )
        assertEquals(profile.minBufferMs, profile.maxBufferMs)
        assertEquals(60_000, profile.minBufferMs)
        assertEquals(2_500, profile.bufferForPlaybackMs)
        assertEquals(8_000, profile.bufferForPlaybackAfterRebufferMs)
    }

    @Test
    fun retryPolicyRetriesTransientErrorsAndSkips404() {
        assertTrue(DriveLoadErrorHandlingPolicy.isRetryableHttpCode(429))
        assertTrue(DriveLoadErrorHandlingPolicy.isRetryableHttpCode(503))
        assertTrue(DriveLoadErrorHandlingPolicy.isRetryableHttpCode(401))
        assertFalse(DriveLoadErrorHandlingPolicy.isRetryableHttpCode(404))
        assertFalse(DriveLoadErrorHandlingPolicy.isRetryableHttpCode(403))

        val d1 = DriveLoadErrorHandlingPolicy.computeBackoffDelayMs(1, jitterMs = 0L)
        val d2 = DriveLoadErrorHandlingPolicy.computeBackoffDelayMs(2, jitterMs = 0L)
        val d3 = DriveLoadErrorHandlingPolicy.computeBackoffDelayMs(3, jitterMs = 0L)
        val d10 = DriveLoadErrorHandlingPolicy.computeBackoffDelayMs(10, jitterMs = 0L)
        assertEquals(1_000L, d1)
        assertEquals(2_000L, d2)
        assertEquals(4_000L, d3)
        assertEquals(30_000L, d10)
    }

    @Test
    fun fileIdCacheKeyStaysConstantAcrossTokenRefreshes() {
        val k1 = DriveFileIdCacheKeyFactory.cacheKeyForFileId("1AbCDefGhIjKlMnOp")
        val k2 = DriveFileIdCacheKeyFactory.cacheKeyForFileId("1AbCDefGhIjKlMnOp")
        assertEquals("drive_file:1AbCDefGhIjKlMnOp", k1)
        assertEquals(k1, k2)
    }

    @Test
    fun qualityManagerSelectsAdaptiveTierByInternetSpeed() {
        val versions = listOf(
            MediaVersionEntity("f480", "m1", "movie.480p.mp4", "video/mp4", 300_000_000, resolutionHeight = 480, qualityLabel = "480p"),
            MediaVersionEntity("f720", "m1", "movie.720p.mp4", "video/mp4", 800_000_000, resolutionHeight = 720, qualityLabel = "720p"),
            MediaVersionEntity("f1080", "m1", "movie.1080p.mkv", "video/x-matroska", 2_000_000_000, resolutionHeight = 1080, qualityLabel = "1080p"),
            MediaVersionEntity("f2160", "m1", "movie.2160p.mkv", "video/x-matroska", 8_000_000_000, resolutionHeight = 2160, qualityLabel = "4K")
        )

        // Slow 2 Mbps -> 480p
        assertEquals("f480", QualityManager.selectVersion(versions, QualityPreference.AUTO, 2_000_000L)?.driveFileId)
        // Medium 4.5 Mbps -> 720p
        assertEquals("f720", QualityManager.selectVersion(versions, QualityPreference.AUTO, 4_500_000L)?.driveFileId)
        // Fast 10 Mbps -> 1080p
        assertEquals("f1080", QualityManager.selectVersion(versions, QualityPreference.AUTO, 10_000_000L)?.driveFileId)
        // Very fast 25 Mbps -> 4K Original
        assertEquals("f2160", QualityManager.selectVersion(versions, QualityPreference.AUTO, 25_000_000L)?.driveFileId)

        // Manual overrides
        assertEquals("f720", QualityManager.selectVersion(versions, QualityPreference.P720, 25_000_000L)?.driveFileId)
        assertEquals("f2160", QualityManager.selectVersion(versions, QualityPreference.ORIGINAL, 1_000_000L)?.driveFileId)
    }
}

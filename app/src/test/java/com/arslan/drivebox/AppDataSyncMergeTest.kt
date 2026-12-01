package com.arslan.drivebox

import com.arslan.drivebox.data.drive.AppDataMerger
import com.arslan.drivebox.data.drive.CloudProgressEntry
import com.arslan.drivebox.data.local.WatchProgressEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppDataSyncMergeTest {

    @Test
    fun mergesProgressUsingNewestTimestampPerItem() {
        val local = listOf(
            WatchProgressEntity("m1", "f1", positionMs = 120_000, durationMs = 600_000, isWatched = false, updatedAt = 1000L),
            WatchProgressEntity("m2", "f2", positionMs = 500_000, durationMs = 600_000, isWatched = false, updatedAt = 3000L)
        )
        val remote = listOf(
            // Newer remote progress for m1 -> should win
            CloudProgressEntry("m1", "f1", positionMs = 360_000, durationMs = 600_000, isWatched = false, updatedAt = 2500L),
            // Older remote progress for m2 -> local should win
            CloudProgressEntry("m2", "f2", positionMs = 100_000, durationMs = 600_000, isWatched = false, updatedAt = 2000L),
            // New item only in remote -> should be added
            CloudProgressEntry("m3", "f3", positionMs = 580_000, durationMs = 600_000, isWatched = true, updatedAt = 4000L)
        )

        val merged = AppDataMerger.mergeProgress(local, remote).associateBy { it.mediaItemId }
        assertEquals(3, merged.size)
        assertEquals(360_000L, merged["m1"]?.positionMs)
        assertEquals(500_000L, merged["m2"]?.positionMs)
        assertEquals(580_000L, merged["m3"]?.positionMs)
        assertTrue(merged["m3"]?.isWatched == true)
    }
}

package com.mrboomdev.scrollix.platform.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StreamProgressTrackerTest {
    @Test
    fun firstReadSetsTheRateAndTheEstimate() {
        val tracker = StreamProgressTracker(totalBytes = 1_000_000L)

        // 100 KB in one second, 900 KB still to fetch.
        val progress = tracker.record(
            endOffset = 100_000L,
            readBytes = 100_000,
            elapsedNanos = 1_000_000_000L
        )

        assertEquals(100_000L, progress.bufferedBytes)
        assertEquals(1_000_000L, progress.totalBytes)

        // The first sample is taken as is, so the estimate is exact here.
        assertEquals(100_000L, progress.bytesPerSecond)
        assertEquals(9L, progress.remainingSeconds)
    }

    @Test
    fun theRateIsSmoothedAcrossReads() {
        val tracker = StreamProgressTracker(totalBytes = 1_000_000L)

        tracker.record(100_000L, 100_000, 1_000_000_000L)

        val progress = tracker.record(
            endOffset = 126_400L,
            readBytes = 26_400,
            elapsedNanos = 100_000_000L
        )

        // The instant rate here is 264 KB/s; a single fast window must not
        // replace the 100 KB/s average, only nudge it (70/30 weighting).
        assertTrue(progress.bytesPerSecond in 140_000L..160_000L, "${progress.bytesPerSecond}")
    }

    @Test
    fun aBackwardReadKeepsTheHighestOffset() {
        val tracker = StreamProgressTracker(totalBytes = 1_000_000L)

        tracker.record(500_000L, 500_000, 1_000_000_000L)

        val progress = tracker.record(10_000L, 10_000, 1_000_000_000L)

        assertEquals(500_000L, progress.bufferedBytes)

        // Half the file is still ahead, and the rate stays near 350 KB/s.
        assertTrue(progress.remainingSeconds in 1L..2L, "${progress.remainingSeconds}")
    }

    @Test
    fun theOffsetIsClampedToTheFileSize() {
        val tracker = StreamProgressTracker(totalBytes = 1000L)

        val progress = tracker.record(5000L, 5000, 1_000_000_000L)

        assertEquals(1000L, progress.bufferedBytes)
        assertEquals(0L, progress.remainingSeconds)
    }

    @Test
    fun anUnknownSizeHasNoEstimate() {
        val tracker = StreamProgressTracker(totalBytes = 0L)

        val progress = tracker.record(100_000L, 100_000, 1_000_000_000L)

        assertEquals(100_000L, progress.bufferedBytes)
        assertEquals(0L, progress.totalBytes)
        assertEquals(0L, progress.remainingSeconds)
    }

    @Test
    fun aZeroLengthWindowDoesNotChangeTheRate() {
        val tracker = StreamProgressTracker(totalBytes = 1_000_000L)

        tracker.record(100_000L, 100_000, 1_000_000_000L)

        val progress = tracker.record(100_000L, 0, 1_000_000_000L)

        assertEquals(100_000L, progress.bytesPerSecond)
    }
}

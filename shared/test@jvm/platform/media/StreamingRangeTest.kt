package com.mrboomdev.scrollix.platform.media

import kotlin.test.Test
import kotlin.test.assertEquals

class StreamingRangeTest {
    private val size = 1000L

    @Test
    fun noHeaderAsksForTheWholeFile() {
        assertEquals(RangeResult.None, parseRange(null, size))
        assertEquals(RangeResult.None, parseRange("", size))
        assertEquals(RangeResult.None, parseRange("items=0-10", size))
        assertEquals(RangeResult.None, parseRange("bytes=abc", size))
    }

    @Test
    fun openEndedRangeRunsToTheEnd() {
        assertEquals(
            RangeResult.Satisfiable(0L, 999L),
            parseRange("bytes=0-", size)
        )

        assertEquals(
            RangeResult.Satisfiable(100L, 999L),
            parseRange("bytes=100-", size)
        )
    }

    @Test
    fun closedRangeKeepsItsEnd() {
        assertEquals(
            RangeResult.Satisfiable(100L, 199L),
            parseRange("bytes=100-199", size)
        )
    }

    @Test
    fun endIsClampedToTheFileSize() {
        assertEquals(
            RangeResult.Satisfiable(100L, 999L),
            parseRange("bytes=100-999999", size)
        )
    }

    @Test
    fun suffixRangeCountsFromTheEnd() {
        assertEquals(
            RangeResult.Satisfiable(500L, 999L),
            parseRange("bytes=-500", size)
        )

        // A suffix longer than the file is the whole file, not an error.
        assertEquals(
            RangeResult.Satisfiable(0L, 999L),
            parseRange("bytes=-5000", size)
        )
    }

    @Test
    fun rangePastTheEndIsUnsatisifiable() {
        assertEquals(RangeResult.Unsatisfiable, parseRange("bytes=1000-", size))
        assertEquals(RangeResult.Unsatisfiable, parseRange("bytes=2000-3000", size))
        assertEquals(RangeResult.Unsatisfiable, parseRange("bytes=200-100", size))
        assertEquals(RangeResult.Unsatisfiable, parseRange("bytes=-0", size))
    }

    @Test
    fun onlyTheFirstOfSeveralRangesIsAnswered() {
        assertEquals(
            RangeResult.Satisfiable(10L, 19L),
            parseRange("bytes=10-19, 40-49", size)
        )
    }

    @Test
    fun unknownSizeIgnoresRanges() {
        assertEquals(RangeResult.None, parseRange("bytes=0-", 0L))
    }
}

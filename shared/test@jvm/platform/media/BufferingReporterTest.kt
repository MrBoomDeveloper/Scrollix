package com.mrboomdev.scrollix.platform.media

import kotlin.test.Test
import kotlin.test.assertEquals

class BufferingReporterTest {
    @Test
    fun aQuickReadReportsNothing() {
        val reports = mutableListOf<Boolean>()
        val reporter = BufferingReporter(delayMs = 100L) { reports += it }

        try {
            reporter.begin()
            Thread.sleep(20L)
            reporter.end()

            Thread.sleep(150L)
        } finally {
            reporter.close()
        }

        assertEquals(emptyList(), reports)
    }

    @Test
    fun aSlowReadIsReportedAndThenCleared() {
        val reports = mutableListOf<Boolean>()
        val reporter = BufferingReporter(delayMs = 50L) { reports += it }

        try {
            reporter.begin()
            Thread.sleep(200L)

            assertEquals(listOf(true), reports)

            reporter.end()
        } finally {
            reporter.close()
        }

        assertEquals(listOf(true, false), reports)
    }

    @Test
    fun overlappingReadsShareOneReport() {
        val reports = mutableListOf<Boolean>()
        val reporter = BufferingReporter(delayMs = 40L) { reports += it }

        try {
            reporter.begin()
            reporter.begin()
            Thread.sleep(150L)

            assertEquals(listOf(true), reports)

            reporter.end()
            reporter.end()

            Thread.sleep(80L)
        } finally {
            reporter.close()
        }

        // A second read that starts after the first one cleared must not leave
        // the spinner on with no owner left to take it down.
        assertEquals(listOf(true, false), reports)
    }

    @Test
    fun closingClearsAVisibleSpinner() {
        val reports = mutableListOf<Boolean>()
        val reporter = BufferingReporter(delayMs = 20L) { reports += it }

        reporter.begin()
        Thread.sleep(120L)
        reporter.close()

        assertEquals(listOf(true, false), reports)
    }
}

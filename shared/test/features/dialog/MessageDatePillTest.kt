package com.mrboomdev.scrollix.features.dialog

import com.mrboomdev.scrollix.features.dialog.message.messageDateLabel
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MessageDatePillTest {
    private val today = LocalDate(2026, 12, 9)

    @Test
    fun `today and yesterday keep their short labels`() {
        assertEquals("Today", messageDateLabel(today, today))
        assertEquals("Yesterday", messageDateLabel(LocalDate(2026, 12, 8), today))
    }

    @Test
    fun `a date in this year stays short`() {
        assertEquals("March 3", messageDateLabel(LocalDate(2026, 3, 3), today))
    }

    @Test
    fun `a date in another year always carries it`() {
        val label = messageDateLabel(LocalDate(2025, 12, 9), today)

        assertEquals("December 9, 2025", label)
        assertTrue(label.endsWith("2025"))
    }
}

package com.mrboomdev.scrollix.data.notifications

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotificationCoordinatorTest {
    @Test
    fun `the first observation only seeds the counter`() {
        assertFalse(
            shouldShowMessageNotification(
                previousUnread = null,
                unread = 4,
                isSavedMessages = false,
                scopeMuted = false,
                dialogMuted = false,
                isVisible = false
            )
        )
    }

    @Test
    fun `an increasing unread count notifies`() {
        assertTrue(
            shouldShowMessageNotification(
                previousUnread = 1,
                unread = 2,
                isSavedMessages = false,
                scopeMuted = false,
                dialogMuted = false,
                isVisible = false
            )
        )
    }

    @Test
    fun `the same or a lower count stays silent`() {
        assertFalse(decision(previous = 2, unread = 2))
        assertFalse(decision(previous = 2, unread = 1))
    }

    @Test
    fun `saved messages never notify`() {
        assertFalse(decision(isSavedMessages = true))
    }

    @Test
    fun `a muted scope or chat stays silent`() {
        assertFalse(decision(scopeMuted = true))
        assertFalse(decision(dialogMuted = true))
    }

    @Test
    fun `the visible open chat is suppressed`() {
        assertFalse(decision(isVisible = true))
    }

    @Test
    fun `all conditions pass for a background chat`() {
        assertTrue(decision())
    }

    private fun decision(
        previous: Int? = 1,
        unread: Int = 2,
        isSavedMessages: Boolean = false,
        scopeMuted: Boolean = false,
        dialogMuted: Boolean = false,
        isVisible: Boolean = false
    ): Boolean = shouldShowMessageNotification(
        previousUnread = previous,
        unread = unread,
        isSavedMessages = isSavedMessages,
        scopeMuted = scopeMuted,
        dialogMuted = dialogMuted,
        isVisible = isVisible
    )
}

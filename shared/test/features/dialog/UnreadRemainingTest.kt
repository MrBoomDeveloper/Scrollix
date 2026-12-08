package com.mrboomdev.scrollix.features.dialog

import com.mrboomdev.scrollix.data.model.ChatMessage
import kotlin.test.Test
import kotlin.test.assertEquals

class UnreadRemainingTest {
    @Test
    fun `nothing is passed before the boundary is reached`() {
        val messages = listOf(message(1), message(2), message(3))

        assertEquals(
            expected = 3,
            actual = unreadRemaining(messages, anchorRowIndex = 1, firstVisibleIndex = 1, unreadAtOpen = 3)
        )
    }

    @Test
    fun `scrolling past unread rows subtracts them`() {
        val messages = listOf(message(1), message(2), message(3), message(4))

        assertEquals(
            expected = 1,
            actual = unreadRemaining(messages, anchorRowIndex = 1, firstVisibleIndex = 3, unreadAtOpen = 3)
        )
    }

    @Test
    fun `own and service rows are not unread`() {
        val messages = listOf(
            message(1),
            message(2, incoming = false),
            message(3, service = true),
            message(4)
        )

        // Boundary plus one incoming message are unread; the outgoing and
        // service rows in between must not lower the count twice.
        assertEquals(
            expected = 1,
            actual = unreadRemaining(messages, anchorRowIndex = 0, firstVisibleIndex = 3, unreadAtOpen = 2)
        )
    }

    @Test
    fun `an album is one row but several unread messages`() {
        val messages = listOf(
            message(1),
            message(2, albumIds = listOf(2, 3, 4)),
            message(5)
        )

        assertEquals(
            expected = 1,
            actual = unreadRemaining(messages, anchorRowIndex = 1, firstVisibleIndex = 2, unreadAtOpen = 4)
        )
    }

    @Test
    fun `the count never goes below zero or above the opened count`() {
        val messages = listOf(message(1), message(2), message(3), message(4))

        assertEquals(
            expected = 0,
            actual = unreadRemaining(messages, anchorRowIndex = 1, firstVisibleIndex = 4, unreadAtOpen = 1)
        )

        assertEquals(
            expected = 1,
            actual = unreadRemaining(messages, anchorRowIndex = 1, firstVisibleIndex = 1, unreadAtOpen = 1)
        )
    }

    @Test
    fun `an unresolved anchor keeps the provider count`() {
        assertEquals(
            expected = 7,
            actual = unreadRemaining(emptyList(), anchorRowIndex = -1, firstVisibleIndex = 0, unreadAtOpen = 7)
        )
    }

    private fun message(
        id: Long,
        incoming: Boolean = true,
        service: Boolean = false,
        albumIds: List<Long> = emptyList()
    ) = ChatMessage(
        providerId = "test",
        accountId = "account",
        providerDialogId = "dialog",
        messageId = id,
        senderId = 1,
        text = "",
        timestamp = id,
        isOutgoing = !incoming,
        isService = service,
        messageIds = albumIds
    )
}

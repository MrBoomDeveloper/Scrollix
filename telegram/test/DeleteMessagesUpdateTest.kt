package com.mrboomdev.scrollix.data.api

import dev.g000sha256.tdl.dto.UpdateDeleteMessages

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * TDLib sends the same update for permanent deletes, inaccessible messages and
 * an unload of messages from its own memory cache. Only the last one says
 * nothing about the server history, and treating it as a delete used to hide
 * live messages until the process restarted.
 */
class DeleteMessagesUpdateTest {
    @Test
    fun `a permanent delete removes the messages`() {
        assertTrue(update(isPermanent = true, fromCache = false).affectsHistory())
    }

    @Test
    fun `a message this account can no longer access is removed`() {
        assertTrue(update(isPermanent = false, fromCache = false).affectsHistory())
    }

    @Test
    fun `a cache-only unload keeps the messages`() {
        assertFalse(update(isPermanent = false, fromCache = true).affectsHistory())
    }

    private fun update(isPermanent: Boolean, fromCache: Boolean): UpdateDeleteMessages {
        return UpdateDeleteMessages(
            chatId = 1L,
            messageIds = longArrayOf(42L),
            isPermanent = isPermanent,
            fromCache = fromCache
        )
    }
}

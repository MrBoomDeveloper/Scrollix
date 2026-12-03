package com.mrboomdev.scrollix.data.api

import dev.g000sha256.tdl.dto.UpdateDeleteMessages

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * TDLib sends the same update for permanent deletes, messages that just became
 * inaccessible and an unload of messages from its own memory cache after
 * `message_unload_delay`. Only a permanent delete says the message is gone;
 * removing the others made an open chat empty itself while the user watched it.
 */
class DeleteMessagesUpdateTest {
    @Test
    fun `a permanent delete removes the messages`() {
        assertTrue(update(isPermanent = true, fromCache = false).affectsHistory())
    }

    @Test
    fun `a cache-only unload keeps the messages`() {
        assertFalse(update(isPermanent = false, fromCache = true).affectsHistory())
    }

    @Test
    fun `a message that only became inaccessible stays in the open window`() {
        assertFalse(update(isPermanent = false, fromCache = false).affectsHistory())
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

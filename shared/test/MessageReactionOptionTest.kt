package com.mrboomdev.scrollix

import com.mrboomdev.scrollix.data.model.MessageReactionOption
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class MessageReactionOptionTest {
    @Test
    fun `a heart with a variation selector is sent without it`() {
        val option = MessageReactionOption("❤️")

        assertEquals("❤", option.sendableEmoji)
    }

    @Test
    fun `the same heart keys the same with and without the selector`() {
        // The server lists "❤" while the pinned bar carries "❤️"; comparing
        // them as different strings made the chosen state and the send fail.
        assertEquals(
            MessageReactionOption("❤").key,
            MessageReactionOption("❤️").key
        )
    }

    @Test
    fun `different emoji keep different keys`() {
        assertNotEquals(
            MessageReactionOption("👍").key,
            MessageReactionOption("❤").key
        )
    }
}

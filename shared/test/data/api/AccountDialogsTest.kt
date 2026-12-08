package com.mrboomdev.scrollix.data.api

import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogIdentity
import com.mrboomdev.scrollix.data.model.DialogKind

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccountDialogsTest {
    @Test
    fun `cached rows survive a partial live list`() {
        val cached = listOf(
            dialog("A", timestamp = 300),
            dialog("B", timestamp = 200),
            dialog("C", timestamp = 100)
        )

        val visible = mergeVisibleDialogs(
            cached = cached,
            live = listOf(dialog("B", timestamp = 250)),
            synced = false
        )

        assertEquals(listOf("A", "B", "C"), visible.map { it.title })
        // The live copy replaces the cached row in place instead of moving it.
        assertEquals(250, visible.first { it.title == "B" }.timestamp)
    }

    @Test
    fun `a full sync lets the provider remove rows`() {
        val cached = listOf(
            dialog("A", timestamp = 300),
            dialog("B", timestamp = 200)
        )

        val visible = mergeVisibleDialogs(
            cached = cached,
            live = listOf(dialog("B", timestamp = 250)),
            synced = true
        )

        assertEquals(listOf("B"), visible.map { it.title })
    }

    @Test
    fun `new live chats appear immediately at the end of the protected list`() {
        val visible = mergeVisibleDialogs(
            cached = listOf(dialog("A", timestamp = 300)),
            live = listOf(
                dialog("A", timestamp = 300),
                dialog("New", timestamp = 400)
            ),
            synced = false
        )

        assertEquals(listOf("A", "New"), visible.map { it.title })
    }

    @Test
    fun `a shown bot keeps its tab when the user loads later`() {
        val cached = listOf(dialog("Bot", timestamp = 100, kind = DialogKind.Bot))
        val state = AccountDialogs(cached = cached).withVisible()
            .copy(live = listOf(dialog("Bot", timestamp = 100, kind = DialogKind.Direct)))

        assertEquals(DialogKind.Bot, state.visible.single().kind)
    }

    @Test
    fun `a deleted chat is dropped from both lists`() {
        val state = AccountDialogs(
            cached = listOf(dialog("A", timestamp = 100)),
            live = listOf(dialog("A", timestamp = 100)),
            synced = false
        )

        val dropped = state.copy(
            cached = state.cached.withoutDialog("A"),
            live = state.live.withoutDialog("A"),
            kinds = state.kinds - "A"
        )

        assertTrue(dropped.visible.isEmpty())
        assertFalse(state.visible.isEmpty())
    }

    private fun dialog(
        title: String,
        timestamp: Long,
        kind: DialogKind = DialogKind.Direct
    ): Dialog {
        return Dialog(
            providerId = "telegram",
            accountId = "account",
            providerDialogId = title,
            identity = DialogIdentity(
                providerId = "telegram",
                remoteId = "user:$title"
            ),
            kind = kind,
            title = title,
            preview = "",
            timestamp = timestamp
        )
    }
}

package com.mrboomdev.scrollix.features.home

import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.data.model.AccountRecord
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogIdentity
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.storage.MergedChatGroup
import kotlin.test.Test
import kotlin.test.assertEquals

class HomeMergedChatsTest {
    private fun entry(
        accountId: String,
        dialogId: String,
        isSavedMessages: Boolean = false
    ): AccountDialogEntry {
        val account = AccountRecord(
            id = accountId,
            providerId = "telegram",
            displayName = accountId,
            isPending = false,
            addedAt = 0,
            lastUsedAt = 0
        )

        return AccountDialogEntry(
            account = account,
            dialog = Dialog(
                providerId = "telegram",
                accountId = accountId,
                providerDialogId = dialogId,
                identity = DialogIdentity("telegram", dialogId),
                kind = DialogKind.Direct,
                title = if (isSavedMessages) "Saved Messages" else dialogId,
                preview = "",
                timestamp = 0,
                isSavedMessages = isSavedMessages
            )
        )
    }

    @Test
    fun `a local group keeps its members in one row`() {
        val chats = listOf(entry("a", "1"), entry("a", "2"), entry("a", "3"))
        val rows = groupDialogs(
            entries = chats,
            mergeDuplicates = false,
            customGroups = listOf(MergedChatGroup(members = listOf("a:1", "a:3"))),
            separated = emptySet()
        )

        assertEquals(listOf("1", "3"), rows.first().map { it.dialog.providerDialogId })
        assertEquals(listOf("2"), rows[1].map { it.dialog.providerDialogId })
    }

    @Test
    fun `a separated copy never joins the group again`() {
        val chats = listOf(entry("a", "1"), entry("a", "2"))
        val rows = groupDialogs(
            entries = chats,
            mergeDuplicates = true,
            customGroups = listOf(MergedChatGroup(members = listOf("a:1", "a:2"))),
            separated = setOf("a:2")
        )

        assertEquals(2, rows.size)
        assertEquals(listOf("1"), rows[0].map { it.dialog.providerDialogId })
        assertEquals(listOf("2"), rows[1].map { it.dialog.providerDialogId })
    }

    @Test
    fun `automatic duplicates still merge when no local group exists`() {
        val chats = listOf(entry("a", "1"), entry("b", "1"), entry("a", "2"))
        val rows = groupDialogs(
            entries = chats,
            mergeDuplicates = true,
            customGroups = emptyList(),
            separated = emptySet()
        )

        assertEquals(listOf("a", "b"), rows.first().map { it.account.id })
        assertEquals(listOf("2"), rows[1].map { it.dialog.providerDialogId })
    }

    @Test
    fun `saved messages of every account share one row when merging is on`() {
        val chats = listOf(
            entry("a", "saved", isSavedMessages = true),
            entry("b", "saved", isSavedMessages = true),
            entry("a", "1")
        )
        val rows = groupDialogs(
            entries = chats,
            mergeDuplicates = true,
            customGroups = emptyList(),
            separated = emptySet()
        )

        assertEquals(2, rows.size)
        assertEquals(listOf("a", "b"), rows.first().map { it.account.id })
    }

    @Test
    fun `saved messages stay apart when merging is off`() {
        val chats = listOf(
            entry("a", "saved", isSavedMessages = true),
            entry("b", "saved", isSavedMessages = true)
        )
        val rows = groupDialogs(
            entries = chats,
            mergeDuplicates = false,
            customGroups = emptyList(),
            separated = emptySet()
        )

        assertEquals(2, rows.size)
    }

    @Test
    fun `a chat in a custom group is not stolen by auto merging`() {
        val chats = listOf(entry("a", "1"), entry("b", "1"), entry("a", "2"))
        val rows = groupDialogs(
            entries = chats,
            // Both copies of chat 1 have the same identity, and chat a:2 was
            // merged with b:1 by hand. The auto merge must not take b:1 away
            // and leave a:2 behind.
            mergeDuplicates = true,
            customGroups = listOf(MergedChatGroup(members = listOf("b:1", "a:2"))),
            separated = emptySet()
        )

        assertEquals(2, rows.size)
        assertEquals(listOf("a:1"), rows[0].map { it.mergedKey() })
        assertEquals(listOf("b:1", "a:2"), rows[1].map { it.mergedKey() })
    }
}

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
    private fun entry(accountId: String, dialogId: String): AccountDialogEntry {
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
                title = dialogId,
                preview = "",
                timestamp = 0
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
}

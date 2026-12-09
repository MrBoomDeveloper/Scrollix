package com.mrboomdev.scrollix.features.home

import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.data.model.AccountRecord
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogIdentity
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.storage.MergedChatGroup
import kotlin.test.Test
import kotlin.test.assertEquals

class GroupDialogsTest {
    @Test
    fun `a custom merge plus a separate chat keeps every dialog`() {
        val savedFirst = entry("tg1", "1", "Saved Messages", saved = true, timestamp = 10)
        val savedSecond = entry("tg2", "2", "Saved Messages", saved = true, timestamp = 20)
        val maxChat = entry("max", "3", "MAX chat", timestamp = 30)

        val entries = listOf(savedFirst, savedSecond, maxChat)
        val rows = groupDialogs(
            entries = entries,
            mergeDuplicates = false,
            customGroups = listOf(MergedChatGroup(listOf("tg1:1", "max:3"))),
            separated = emptySet()
        )

        assertEveryEntryOnce(entries, rows)
        assertEquals(2, rows.size)
        assertEquals(listOf("tg2:2"), rows.single { row -> row.size == 1 }.map(::key))
    }

    @Test
    fun `separating a copy from a merge never hides it`() {
        val first = entry("tg1", "1", "Chat", timestamp = 10)
        val second = entry("tg2", "2", "Chat", timestamp = 20)

        val rows = groupDialogs(
            entries = listOf(first, second),
            mergeDuplicates = true,
            customGroups = listOf(MergedChatGroup(listOf("tg1:1", "tg2:2"))),
            separated = setOf("tg2:2")
        )

        assertEveryEntryOnce(listOf(first, second), rows)
        assertEquals(2, rows.size)
    }

    @Test
    fun `the same phone number merges a person from two messengers`() {
        val telegram = entry(
            accountId = "tg1",
            dialogId = "1",
            title = "Denis",
            timestamp = 10,
            phone = "+7 (999) 123-45-67"
        )
        val max = entry(
            accountId = "max",
            dialogId = "2",
            title = "Denis",
            timestamp = 20,
            phone = "79991234567"
        )

        val merged = groupDialogs(
            entries = listOf(telegram, max),
            mergeDuplicates = true,
            customGroups = emptyList(),
            separated = emptySet()
        )

        assertEquals(1, merged.size)
        assertEquals(2, merged.single().size)

        val unmerged = groupDialogs(
            entries = listOf(telegram, max),
            mergeDuplicates = false,
            customGroups = emptyList(),
            separated = emptySet()
        )

        assertEquals(2, unmerged.size)
    }

    @Test
    fun `a shared service code does not merge unrelated chats`() {
        val first = entry("tg1", "1", "Chat", timestamp = 10, phone = "+1 800")
        val second = entry("max", "2", "Other chat", timestamp = 20, phone = "+1 800")

        val rows = groupDialogs(
            entries = listOf(first, second),
            mergeDuplicates = true,
            customGroups = emptyList(),
            separated = emptySet()
        )

        assertEquals(2, rows.size)
    }

    @Test
    fun `stale group members do not hide the live copies`() {
        val first = entry("tg1", "1", "Chat", timestamp = 10)
        val second = entry("tg2", "2", "Chat", timestamp = 20)

        val rows = groupDialogs(
            entries = listOf(first, second),
            mergeDuplicates = false,
            customGroups = listOf(
                MergedChatGroup(listOf("tg1:1", "removed-account:9"))
            ),
            separated = emptySet()
        )

        assertEveryEntryOnce(listOf(first, second), rows)
    }

    private fun assertEveryEntryOnce(
        entries: List<AccountDialogEntry>,
        rows: List<List<AccountDialogEntry>>
    ) {
        val flat = rows.flatten().map(::key)

        assertEquals(entries.size, flat.size, "A dialog was rendered twice or disappeared")
        assertEquals(entries.map(::key).toSet(), flat.toSet())
    }

    private fun key(entry: AccountDialogEntry): String =
        "${entry.account.id}:${entry.dialog.providerDialogId}"

    private fun entry(
        accountId: String,
        dialogId: String,
        title: String,
        saved: Boolean = false,
        timestamp: Long,
        phone: String? = null
    ) = AccountDialogEntry(
        account = AccountRecord(
            id = accountId,
            providerId = "telegram",
            displayName = accountId,
            addedAt = 0,
            lastUsedAt = 0
        ),
        dialog = Dialog(
            providerId = "telegram",
            accountId = accountId,
            providerDialogId = dialogId,
            identity = DialogIdentity(
                providerId = "telegram",
                remoteId = if (saved) "self:$accountId" else "peer:$dialogId"
            ),
            kind = DialogKind.Direct,
            title = title,
            preview = "",
            phoneNumber = phone,
            timestamp = timestamp,
            isSavedMessages = saved
        )
    )
}

package com.mrboomdev.scrollix.data.workspaces

import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.data.model.AccountRecord
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogIdentity
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.storage.AppSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorkspaceTest {
    @Test
    fun `an account workspace wins over an explicit membership`() {
        val settings = AppSettings(
            workspaces = defaultWorkspaces() + Workspace(
                id = "work-account",
                name = "Work account",
                type = WorkspaceType.Account,
                accountId = "tg1"
            ),
            dialogWorkspaces = mapOf("tg1:1" to "private")
        ).withWorkspace(Workspace(id = "private", name = "Private"))

        assertEquals(
            "work-account",
            settings.effectiveWorkspaceId("tg1", "tg1:1")
        )
    }

    @Test
    fun `an explicit membership decides without an account workspace`() {
        val settings = AppSettings(
            workspaces = defaultWorkspaces() + Workspace(id = "work", name = "Work"),
            dialogWorkspaces = mapOf("tg1:1" to "work")
        )

        assertEquals("work", settings.effectiveWorkspaceId("tg1", "tg1:1"))
        assertEquals(HomeWorkspaceId, settings.effectiveWorkspaceId("tg1", "tg1:2"))
    }

    @Test
    fun `a stale membership falls back to Home`() {
        val settings = AppSettings(
            dialogWorkspaces = mapOf("tg1:1" to "deleted")
        )

        assertEquals(HomeWorkspaceId, settings.effectiveWorkspaceId("tg1", "tg1:1"))
    }

    @Test
    fun `deleting a workspace sends its chats to Home and repairs the active id`() {
        val settings = AppSettings(
            workspaces = defaultWorkspaces() + Workspace(id = "work", name = "Work"),
            dialogWorkspaces = mapOf("tg1:1" to "work", "tg2:2" to "work"),
            activeWorkspaceId = "work"
        )

        val deleted = settings.deleteWorkspace("work")

        assertEquals(listOf(HomeWorkspaceId), deleted.workspaces.map { it.id })
        assertTrue(deleted.dialogWorkspaces.isEmpty())
        assertEquals(HomeWorkspaceId, deleted.activeWorkspaceId)
        assertEquals(HomeWorkspaceId, deleted.effectiveWorkspaceId("tg1", "tg1:1"))
    }

    @Test
    fun `Home cannot be deleted`() {
        val settings = AppSettings()

        assertEquals(settings, settings.deleteWorkspace(HomeWorkspaceId))
    }

    @Test
    fun `creating an account workspace clears existing memberships and warns`() {
        val settings = AppSettings(
            workspaces = defaultWorkspaces() +
                Workspace(id = "work", name = "Work") +
                Workspace(id = "private", name = "Private"),
            dialogWorkspaces = mapOf(
                "tg1:1" to "work",
                "tg1:2" to "private",
                "tg2:9" to "work"
            )
        )

        val plan = settings.planAccountWorkspace(
            id = "tg1-account",
            name = " TG1 ",
            iconName = null,
            accountId = "tg1"
        )

        assertEquals(2, plan.assignedDialogCount)
        assertTrue(plan.needsConfirmation)

        val applied = settings.applyAccountWorkspace(plan)

        assertEquals("TG1", applied.workspaceById("tg1-account")?.name)
        assertEquals(
            mapOf("tg2:9" to "work"),
            applied.dialogWorkspaces
        )
        assertEquals("tg1-account", applied.effectiveWorkspaceId("tg1", "tg1:1"))
        assertEquals("work", applied.effectiveWorkspaceId("tg2", "tg2:9"))
    }

    @Test
    fun `an account owns at most one special workspace after normalization`() {
        val settings = AppSettings(
            workspaces = defaultWorkspaces() +
                Workspace(
                    id = "a",
                    name = "A",
                    type = WorkspaceType.Account,
                    accountId = "tg1"
                ) +
                Workspace(
                    id = "b",
                    name = "B",
                    type = WorkspaceType.Account,
                    accountId = "tg1"
                )
        )

        val normalized = normalizeWorkspaces(settings)

        assertEquals(
            listOf("a"),
            normalized.workspaces
                .filter { it.type == WorkspaceType.Account }
                .map { it.id }
        )
    }

    @Test
    fun `normalization puts Home first and keeps a valid active workspace`() {
        val settings = AppSettings(
            workspaces = listOf(Workspace(id = "work", name = "Work")),
            activeWorkspaceId = "work"
        )

        val normalized = normalizeWorkspaces(settings)

        assertEquals(HomeWorkspaceId, normalized.workspaces.first().id)
        assertEquals("work", normalized.activeWorkspaceId)
    }

    @Test
    fun `removing an account deletes its specials and prunes its keys`() {
        val settings = AppSettings(
            workspaces = defaultWorkspaces() +
                Workspace(id = "work", name = "Work") +
                Workspace(
                    id = "tg1-account",
                    name = "TG1",
                    type = WorkspaceType.Account,
                    accountId = "tg1"
                ),
            dialogWorkspaces = mapOf("tg1:1" to "work", "tg2:2" to "work"),
            activeWorkspaceId = "tg1-account"
        )

        val removed = settings.removeAccountWorkspaces("tg1")

        assertEquals(
            listOf(HomeWorkspaceId, "work"),
            removed.workspaces.map { it.id }
        )
        assertEquals(mapOf("tg2:2" to "work"), removed.dialogWorkspaces)
        assertEquals(HomeWorkspaceId, removed.activeWorkspaceId)
    }

    @Test
    fun `moving to Home removes the membership and moving to a normal workspace writes it`() {
        val settings = AppSettings(
            workspaces = defaultWorkspaces() + Workspace(id = "work", name = "Work")
        )

        val moved = settings.moveDialogsToWorkspace(listOf("tg1:1"), "work")
        assertEquals("work", moved.dialogWorkspaces["tg1:1"])

        val back = moved.moveDialogsToWorkspace(listOf("tg1:1"), HomeWorkspaceId)
        assertTrue(back.dialogWorkspaces.isEmpty())
    }

    @Test
    fun `an account workspace never accepts manual moves`() {
        val settings = AppSettings(
            workspaces = defaultWorkspaces() + Workspace(
                id = "tg1-account",
                name = "TG1",
                type = WorkspaceType.Account,
                accountId = "tg1"
            )
        )

        val moved = settings.moveDialogsToWorkspace(listOf("tg2:2"), "tg1-account")

        assertTrue(moved.dialogWorkspaces.isEmpty())
    }

    @Test
    fun `move targets exclude the current workspace and every special`() {
        val settings = AppSettings(
            workspaces = defaultWorkspaces() +
                Workspace(id = "work", name = "Work") +
                Workspace(
                    id = "tg1-account",
                    name = "TG1",
                    type = WorkspaceType.Account,
                    accountId = "tg1"
                )
        )

        assertEquals(
            listOf(HomeWorkspaceId),
            settings.moveTargetsFrom("work").map { it.id }
        )
        assertEquals(
            listOf("work"),
            settings.moveTargetsFrom(HomeWorkspaceId).map { it.id }
        )
    }

    @Test
    fun `a row can move only when every copy is in the current workspace`() {
        val settings = AppSettings(
            workspaces = defaultWorkspaces() + Workspace(id = "work", name = "Work"),
            dialogWorkspaces = mapOf("tg1:1" to "work")
        )

        val inWork = entry("tg1", "1")
        val inHome = entry("tg2", "2")

        assertTrue(settings.canMoveToWorkspace(listOf(inWork), "work"))
        assertFalse(settings.canMoveToWorkspace(listOf(inWork), HomeWorkspaceId))
        assertFalse(settings.canMoveToWorkspace(listOf(inWork, inHome), "work"))
    }

    @Test
    fun `unread counts deduplicate identities and include muted specials and marked unread`() {
        val accountWorkspace = Workspace(
            id = "tg1-account",
            name = "TG1",
            type = WorkspaceType.Account,
            accountId = "tg1",
            notificationsMuted = true
        )

        val settings = AppSettings(
            workspaces = defaultWorkspaces() +
                Workspace(id = "work", name = "Work", notificationsMuted = true) +
                accountWorkspace,
            dialogWorkspaces = mapOf("tg3:3" to "work")
        )

        val entries = listOf(
            // Same Telegram peer in two accounts, one in Home and one in a
            // normal workspace: the total must count the chat once.
            entry("tg1", "1", remoteId = "peer:42", unread = 2),
            entry("tg2", "1", remoteId = "peer:42", unread = 1),
            // Marked as unread without messages.
            entry("tg3", "3", remoteId = "peer:7", unread = 0, markedUnread = true),
            // Read: never counted.
            entry("tg3", "4", remoteId = "peer:8", unread = 0)
        )

        val counts = settings.workspaceUnreadCounts(entries)

        // tg1 peer 42 is in the special; tg2 peer 42 dedupes against it.
        assertEquals(2, counts.total)
        assertEquals(1, counts.byWorkspace[HomeWorkspaceId])
        assertEquals(1, counts.byWorkspace["work"])
        assertEquals(1, counts.byWorkspace["tg1-account"])
    }

    @Test
    fun `workspace names are unique case-insensitively`() {
        val settings = AppSettings(
            workspaces = defaultWorkspaces() + Workspace(id = "work", name = "Work")
        )

        assertTrue(settings.workspaceNameExists(" work "))
        assertFalse(settings.workspaceNameExists(" work ", exceptId = "work"))
        assertEquals(
            "A workspace with this name already exists.",
            settings.workspaceNameError("WORK")
        )
        assertEquals(
            "Enter a workspace name.",
            settings.workspaceNameError("   ")
        )
    }

    private fun AppSettings.withWorkspace(workspace: Workspace): AppSettings =
        copy(workspaces = workspaces + workspace)

    private fun entry(
        accountId: String,
        dialogId: String,
        remoteId: String = "peer:$dialogId",
        unread: Int = 0,
        markedUnread: Boolean = false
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
                remoteId = remoteId
            ),
            kind = DialogKind.Direct,
            title = "Chat $dialogId",
            preview = "",
            timestamp = 0,
            unreadCount = unread,
            isMarkedAsUnread = markedUnread
        )
    )
}

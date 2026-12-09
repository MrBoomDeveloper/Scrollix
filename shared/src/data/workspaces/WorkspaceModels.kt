package com.mrboomdev.scrollix.data.workspaces

import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.data.storage.AppSettings
import kotlinx.serialization.Serializable

/** The built-in workspace that always exists, cannot be deleted and catches unrouted chats. */
const val HomeWorkspaceId = "home"

/** Longest workspace name accepted by the editor. */
const val WorkspaceNameMaxLength = 40

@Serializable
enum class WorkspaceType {
    Normal,
    Account
}

/**
 * One chat-list scope. A [WorkspaceType.Account] workspace mirrors every dialog
 * of [accountId] live and is never a manual move target.
 */
@Serializable
data class Workspace(
    val id: String,
    val name: String,
    /** Material Symbols name resolved through the bundled icon catalog. */
    val iconName: String? = null,
    val type: WorkspaceType = WorkspaceType.Normal,
    val accountId: String? = null,
    /**
     * The only notification switch for this workspace. It suppresses OS alerts
     * without touching any provider-side notification setting.
     */
    val notificationsMuted: Boolean = false
)

/** A fresh Home. Kept as a function so callers never share a mutable default. */
fun defaultWorkspaces(): List<Workspace> = listOf(
    Workspace(id = HomeWorkspaceId, name = "Home")
)

/** Stable key of one account's copy of a chat, shared with pins and merges. */
fun workspaceDialogKey(accountId: String, providerDialogId: String): String =
    "$accountId:$providerDialogId"

fun AppSettings.workspaceById(id: String?): Workspace? =
    workspaces.firstOrNull { workspace -> workspace.id == id }

fun AppSettings.homeWorkspace(): Workspace? =
    workspaceById(HomeWorkspaceId)

/**
 * The workspace a dialog is actually shown in. A live account workspace always
 * wins; otherwise an explicit membership decides; anything stale or missing
 * falls back to Home.
 */
fun AppSettings.effectiveWorkspaceId(accountId: String, dialogKey: String): String {
    workspaces.firstOrNull { workspace ->
        workspace.type == WorkspaceType.Account && workspace.accountId == accountId
    }?.let { workspace -> return workspace.id }

    val explicit = dialogWorkspaces[dialogKey]
    return explicit?.takeIf { id -> workspaces.any { workspace -> workspace.id == id } }
        ?: HomeWorkspaceId
}

fun AppSettings.effectiveWorkspace(accountId: String, dialogKey: String): Workspace {
    val id = effectiveWorkspaceId(accountId, dialogKey)
    return workspaceById(id)
        ?: homeWorkspace()
        ?: defaultWorkspaces().first()
}

fun AppSettings.effectiveWorkspaceId(entry: AccountDialogEntry): String =
    effectiveWorkspaceId(
        accountId = entry.account.id,
        dialogKey = workspaceDialogKey(entry.account.id, entry.dialog.providerDialogId)
    )

/** A workspace whose notifications were turned off. */
fun AppSettings.isWorkspaceMuted(accountId: String, dialogKey: String): Boolean =
    effectiveWorkspace(accountId, dialogKey).notificationsMuted

/** Normal workspaces a dialog may be moved to from [currentWorkspaceId]. */
fun AppSettings.moveTargetsFrom(currentWorkspaceId: String): List<Workspace> =
    workspaces.filter { workspace ->
        workspace.type == WorkspaceType.Normal && workspace.id != currentWorkspaceId
    }

/** Home plus every normal workspace; account workspaces are never manual targets. */
fun AppSettings.normalWorkspaces(): List<Workspace> =
    workspaces.filter { workspace -> workspace.type == WorkspaceType.Normal }

fun AppSettings.isAccountWorkspace(workspaceId: String): Boolean =
    workspaceById(workspaceId)?.type == WorkspaceType.Account

/** Case-insensitive uniqueness check used by the create and rename dialogs. */
fun AppSettings.workspaceNameExists(name: String, exceptId: String? = null): Boolean {
    val normalized = name.trim()
    return workspaces.any { workspace ->
        workspace.id != exceptId && workspace.name.equals(normalized, ignoreCase = true)
    }
}

/** Validates a name for create/rename; returns a user-facing error or null. */
fun AppSettings.workspaceNameError(name: String, exceptId: String? = null): String? {
    val normalized = name.trim()

    return when {
        normalized.isEmpty() -> "Enter a workspace name."
        normalized.length > WorkspaceNameMaxLength ->
            "Names can be at most $WorkspaceNameMaxLength characters."
        workspaceNameExists(normalized, exceptId) -> "A workspace with this name already exists."
        else -> null
    }
}

/** Entries of one workspace, in the same order they arrived. */
fun AppSettings.entriesForWorkspace(
    entries: List<AccountDialogEntry>,
    workspaceId: String
): List<AccountDialogEntry> = entries.filter { entry ->
    effectiveWorkspaceId(entry) == workspaceId
}

/** Distinct unread dialogs, deduplicated by provider identity across accounts. */
data class WorkspaceUnreadCounts(
    /** All unread chats in every workspace, each identity counted once. */
    val total: Int = 0,
    /** Unread chats per workspace id, each identity counted once per workspace. */
    val byWorkspace: Map<String, Int> = emptyMap()
)

private fun AccountDialogEntry.unreadIdentityKey(): String {
    val identity = dialog.identity
    return if (identity.remoteId.isBlank()) {
        workspaceDialogKey(account.id, dialog.providerDialogId)
    } else {
        "${identity.providerId}:${identity.remoteId}"
    }
}

private fun AccountDialogEntry.isUnreadDialog(): Boolean =
    dialog.unreadCount > 0 || dialog.isMarkedAsUnread

fun AppSettings.workspaceUnreadCounts(
    entries: List<AccountDialogEntry>
): WorkspaceUnreadCounts {
    val totalIdentities = mutableSetOf<String>()
    val perWorkspace = workspaces.associate { workspace ->
        workspace.id to mutableSetOf<String>()
    }.toMutableMap()

    entries.forEach { entry ->
        if (!entry.isUnreadDialog()) return@forEach

        val identityKey = entry.unreadIdentityKey()
        totalIdentities += identityKey

        val workspaceId = effectiveWorkspaceId(entry)
        perWorkspace.getOrPut(workspaceId) { mutableSetOf() } += identityKey
    }

    return WorkspaceUnreadCounts(
        total = totalIdentities.size,
        byWorkspace = perWorkspace.mapValues { (_, identities) -> identities.size }
    )
}

/**
 * Repairs a decoded settings object: exactly one Home first, unique ids,
 * at most one account workspace per account, no dangling memberships and a
 * valid active workspace. Pure so it can run on migration and on import.
 */
internal fun normalizeWorkspaces(settings: AppSettings): AppSettings {
    val existingHome = settings.workspaces.firstOrNull { workspace ->
        workspace.id == HomeWorkspaceId
    }

    val home = (existingHome ?: Workspace(id = HomeWorkspaceId, name = "Home")).let { workspace ->
        workspace.copy(
            id = HomeWorkspaceId,
            name = workspace.name.trim().ifEmpty { "Home" },
            type = WorkspaceType.Normal,
            accountId = null
        )
    }

    val seenIds = mutableSetOf(HomeWorkspaceId)
    val seenAccountIds = mutableSetOf<String>()
    val others = mutableListOf<Workspace>()

    settings.workspaces.forEach { workspace ->
        if (workspace.id == HomeWorkspaceId) return@forEach
        if (workspace.id.isBlank() || !seenIds.add(workspace.id)) return@forEach

        val name = workspace.name.trim().ifEmpty {
            "Workspace ${others.size + 1}"
        }

        if (workspace.type == WorkspaceType.Account) {
            val accountId = workspace.accountId?.takeIf { id -> id.isNotBlank() }
                ?: return@forEach

            if (!seenAccountIds.add(accountId)) return@forEach

            others += workspace.copy(
                name = name,
                type = WorkspaceType.Account,
                accountId = accountId
            )
        } else {
            others += workspace.copy(
                name = name,
                type = WorkspaceType.Normal,
                accountId = null
            )
        }
    }

    val workspaces = listOf(home) + others
    val ids = workspaces.mapTo(mutableSetOf()) { workspace -> workspace.id }

    val memberships = settings.dialogWorkspaces
        .filterKeys { key -> key.isNotBlank() && ':' in key }
        .filterValues { id -> id != HomeWorkspaceId && id in ids }

    val active = settings.activeWorkspaceId.takeIf { id -> id in ids }
        ?: HomeWorkspaceId

    return settings.copy(
        workspaces = workspaces,
        dialogWorkspaces = memberships,
        activeWorkspaceId = active
    )
}

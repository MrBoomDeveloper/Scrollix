package com.mrboomdev.scrollix.data.workspaces

import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.data.storage.AppSettings
import com.mrboomdev.scrollix.data.storage.AppSettingsStore

/** What creating an account workspace will change, shown to the user first. */
data class AccountWorkspacePlan(
    val workspace: Workspace,
    /** Dialogs currently assigned to non-Home workspaces that the special takes over. */
    val assignedDialogCount: Int,
    val dialogKeysToClear: List<String>
) {
    val needsConfirmation: Boolean
        get() = assignedDialogCount > 0
}

/**
 * Plans a live account workspace. Callers must reject an account that already
 * owns one; [workspaceNameError] covers the name and creation order is kept.
 */
fun AppSettings.planAccountWorkspace(
    id: String,
    name: String,
    iconName: String?,
    accountId: String
): AccountWorkspacePlan {
    val prefix = "$accountId:"

    val accountKeys = dialogWorkspaces
        .filterKeys { key -> key.startsWith(prefix) }
        .keys
        .toList()

    val assignedCount = accountKeys.count { key ->
        dialogWorkspaces[key] != HomeWorkspaceId
    }

    return AccountWorkspacePlan(
        workspace = Workspace(
            id = id,
            name = name.trim(),
            iconName = iconName,
            type = WorkspaceType.Account,
            accountId = accountId
        ),
        assignedDialogCount = assignedCount,
        dialogKeysToClear = accountKeys
    )
}

/** Applies a plan after the user confirmed the chat count. */
fun AppSettings.applyAccountWorkspace(plan: AccountWorkspacePlan): AppSettings {
    return copy(
        workspaces = workspaces + plan.workspace,
        dialogWorkspaces = dialogWorkspaces - plan.dialogKeysToClear.toSet()
    )
}

fun AppSettings.createNormalWorkspace(
    id: String,
    name: String,
    iconName: String?
): AppSettings = copy(
    workspaces = workspaces + Workspace(
        id = id,
        name = name.trim(),
        iconName = iconName,
        type = WorkspaceType.Normal
    )
)

/** Account workspaces already owned by [accountId], the duplicate-create guard. */
fun AppSettings.accountWorkspaceFor(accountId: String): Workspace? =
    workspaces.firstOrNull { workspace ->
        workspace.type == WorkspaceType.Account && workspace.accountId == accountId
    }

fun AppSettings.renameWorkspace(
    workspaceId: String,
    name: String,
    iconName: String?
): AppSettings = copy(
    workspaces = workspaces.map { workspace ->
        if (workspace.id != workspaceId) {
            workspace
        } else {
            workspace.copy(
                name = name.trim(),
                iconName = iconName,
                type = workspace.type,
                accountId = workspace.accountId
            )
        }
    }
)

/**
 * Deletes a workspace and sends its chats to Home. Home itself cannot be
 * deleted. Deleting an account workspace needs no membership pass because its
 * dialogs were never stored under it.
 */
fun AppSettings.deleteWorkspace(workspaceId: String): AppSettings {
    if (workspaceId == HomeWorkspaceId) return this

    val workspace = workspaceById(workspaceId) ?: return this
    val accountPrefix = workspace.accountId?.let { accountId -> "$accountId:" }

    return copy(
        workspaces = workspaces.filterNot { item -> item.id == workspaceId },
        dialogWorkspaces = dialogWorkspaces
            .filterValues { target -> target != workspaceId }
            .filterKeys { key ->
                workspace.type != WorkspaceType.Account ||
                    accountPrefix == null ||
                    !key.startsWith(accountPrefix)
            },
        activeWorkspaceId = if (activeWorkspaceId == workspaceId) {
            HomeWorkspaceId
        } else {
            activeWorkspaceId
        }
    )
}

/**
 * Removes everything owned by an account that left the app. Its special
 * workspace disappears without a confirmation because its dialogs are gone too.
 */
fun AppSettings.removeAccountWorkspaces(accountId: String): AppSettings {
    val prefix = "$accountId:"
    val removedIds = workspaces
        .filter { workspace ->
            workspace.type == WorkspaceType.Account && workspace.accountId == accountId
        }
        .mapTo(mutableSetOf()) { workspace -> workspace.id }

    return copy(
        workspaces = workspaces.filterNot { workspace -> workspace.id in removedIds },
        dialogWorkspaces = dialogWorkspaces
            .filterKeys { key -> !key.startsWith(prefix) }
            .filterValues { target -> target !in removedIds },
        activeWorkspaceId = if (activeWorkspaceId in removedIds) {
            HomeWorkspaceId
        } else {
            activeWorkspaceId
        }
    )
}

fun AppSettings.toggleWorkspaceNotifications(workspaceId: String): AppSettings = copy(
    workspaces = workspaces.map { workspace ->
        if (workspace.id != workspaceId) {
            workspace
        } else {
            workspace.copy(notificationsMuted = !workspace.notificationsMuted)
        }
    }
)

/** Moves every key to [targetId]; Home removes the explicit membership instead. */
fun AppSettings.moveDialogsToWorkspace(
    dialogKeys: Collection<String>,
    targetId: String
): AppSettings {
    if (dialogKeys.isEmpty()) return this

    val target = workspaceById(targetId) ?: return this
    if (target.type != WorkspaceType.Normal) return this

    if (targetId == HomeWorkspaceId) {
        return copy(dialogWorkspaces = dialogWorkspaces - dialogKeys.toSet())
    }

    // A live account workspace would win anyway; never write a shadow entry.
    val accountWorkspaceIds = workspaces
        .filter { workspace -> workspace.type == WorkspaceType.Account }
        .mapNotNull { workspace -> workspace.accountId }
        .toSet()

    val movable = dialogKeys.filterNot { key ->
        key.substringBefore(':') in accountWorkspaceIds
    }

    if (movable.isEmpty()) return this

    return copy(
        dialogWorkspaces = dialogWorkspaces + movable.associateWith { targetId }
    )
}

/**
 * A row may move only while every visible copy currently lives in
 * [currentWorkspaceId] and no copy belongs to an account workspace. The UI
 * also hides the action when there is no eligible target.
 */
fun AppSettings.canMoveToWorkspace(
    entries: List<AccountDialogEntry>,
    currentWorkspaceId: String
): Boolean {
    if (entries.isEmpty()) return false
    if (moveTargetsFrom(currentWorkspaceId).isEmpty()) return false
    if (isAccountWorkspace(currentWorkspaceId)) return false

    return entries.all { entry ->
        effectiveWorkspaceId(entry) == currentWorkspaceId &&
            accountWorkspaceFor(entry.account.id) == null
    }
}

/**
 * Switches to the dialog's workspace before anything opens it from outside the
 * chat list: an OS notification, the in-app hub, a search result, a deep link
 * or a keyboard shortcut. A dialog that is not loaded yet still resolves
 * through its account workspace or falls back to Home.
 */
fun activateWorkspaceForDialog(accountId: String, providerDialogId: String) {
    val settings = AppSettingsStore.state.value
    val target = settings.effectiveWorkspaceId(
        accountId = accountId,
        dialogKey = workspaceDialogKey(accountId, providerDialogId)
    )

    if (settings.activeWorkspaceId != target) {
        AppSettingsStore.update { current -> current.copy(activeWorkspaceId = target) }
    }
}

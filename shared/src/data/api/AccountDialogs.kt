package com.mrboomdev.scrollix.data.api

import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogKind

/**
 * The dialog list of one account as the chat list sees it.
 *
 * A session re-emits its whole list on every chat update, and the first
 * emissions after a restart are partial: TDLib is still replaying chats, VK
 * answers with a single page, MAX fills its chat map page by page. Replacing
 * the shown list with each of those made rows disappear and come back, so the
 * persisted snapshot of the previous run is kept next to the live list and a
 * cached row survives until the session reports its first full load.
 *
 * [kinds] pins the tab of every row that was already shown. Telegram only
 * learns that a private chat is a bot after loading its user, and without this
 * the row moved from "Direct" to "Bots" while the list was still syncing.
 */
internal data class AccountDialogs(
    val cached: List<Dialog> = emptyList(),
    val live: List<Dialog> = emptyList(),
    val synced: Boolean = false,
    val kinds: Map<String, DialogKind> = emptyMap()
) {
    /** What the home screen lists: the live list plus the cache until synced. */
    val visible: List<Dialog>
        get() = mergeVisibleDialogs(cached, live, synced, kinds)

    /** Records the kind of every visible row, then prunes the ones gone. */
    fun withVisible(): AccountDialogs {
        val shown = visible
        val shownIds = shown.mapTo(HashSet()) { dialog -> dialog.providerDialogId }
        val stable = shown.associate { dialog ->
            dialog.providerDialogId to dialog.kind
        } + kinds.filterKeys { key -> key in shownIds }

        return copy(kinds = stable)
    }
}

/**
 * Merges the cached snapshot with what the provider delivered so far.
 *
 * While [synced] is false the cached order is kept and a live row replaces the
 * cached one in place, so rows do not jump when a partial page arrives; rows
 * the live list added are appended. Once the first full load finished the
 * provider is the only source of truth, which is when deleted, left and
 * archived chats are allowed to disappear.
 */
internal fun mergeVisibleDialogs(
    cached: List<Dialog>,
    live: List<Dialog>,
    synced: Boolean,
    kinds: Map<String, DialogKind> = emptyMap()
): List<Dialog> {
    if (synced) return live.map { dialog -> dialog.withShownKind(kinds) }

    val liveById = live.associateBy { dialog -> dialog.providerDialogId }
    val merged = ArrayList<Dialog>(cached.size + live.size)
    val placed = HashSet<String>(cached.size + live.size)

    cached.forEach { row ->
        val shown = liveById[row.providerDialogId] ?: row
        merged += shown
        placed += row.providerDialogId
    }

    live.forEach { row ->
        if (placed.add(row.providerDialogId)) merged += row
    }

    return merged.map { dialog -> dialog.withShownKind(kinds) }
}

private fun Dialog.withShownKind(kinds: Map<String, DialogKind>): Dialog {
    val shown = kinds[providerDialogId] ?: return this
    return if (shown == kind) this else copy(kind = shown)
}

/** Drops a chat that this device deleted from both lists. */
internal fun List<Dialog>.withoutDialog(providerDialogId: String): List<Dialog> {
    return filterNot { dialog -> dialog.providerDialogId == providerDialogId }
}

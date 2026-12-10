package com.mrboomdev.scrollix.features.home

import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.storage.MergedChatGroup
import com.mrboomdev.scrollix.data.storage.mergedChatKey

/** Local key of one account's copy of a chat. */
internal fun AccountDialogEntry.mergedKey(): String =
    mergedChatKey(account.id, dialog.providerDialogId)

/**
 * A phone number in the shape two providers can agree on. Providers format the
 * same number differently (`+7 999 123-45-67`, `79991234567`), so only the
 * digits count. A very short value is a service code, not a person, and never
 * merges chats.
 */
internal fun Dialog.mergeablePhoneNumber(): String? {
    val digits = phoneNumber
        ?.filter { character -> character.isDigit() }
        ?.trimStart('0')

    return digits?.takeIf { it.length >= 10 }
}

/**
 * Builds the rows of the chat list. Custom merges come first and win over the
 * automatic duplicate grouping; a copy the user separated never joins either
 * kind of group again. Rows keep the order of their first member, so merging
 * does not move chats around.
 */
internal fun groupDialogs(
    entries: List<AccountDialogEntry>,
    mergeDuplicates: Boolean,
    customGroups: List<MergedChatGroup>,
    separated: Set<String>
): List<List<AccountDialogEntry>> {
    if (entries.isEmpty()) return emptyList()

    val byKey = entries.associateBy { entry -> entry.mergedKey() }
    val used = mutableSetOf<String>()
    val rows = mutableListOf<List<AccountDialogEntry>>()

    val customMembers = customGroups
        .flatMap { group -> group.members }
        .toSet()

    for (entry in entries) {
        val key = entry.mergedKey()
        if (key in used) continue

        // A custom group is emitted as one block at the position of its first
        // member that appears on the page. Emitting it earlier would move the
        // row, and letting the loop handle its members one by one would let
        // an automatic duplicate row swallow one of them.
        val group = customGroups.firstOrNull { candidate ->
            key in candidate.members
        }

        if (group != null) {
            val row = group.members
                .asSequence()
                .filter { member -> member !in separated }
                .mapNotNull { member -> byKey[member] }
                .filter { member -> member.mergedKey() !in used }
                .distinctBy { member -> member.mergedKey() }
                // The order of the group is the order of its members, not of
                // the page, so a refreshed chat list never reorders a merge.
                .toList()

            if (row.isEmpty()) continue

            used += row.map { member -> member.mergedKey() }
            rows += row
            continue
        }

        used += key

        val duplicates = if (mergeDuplicates) {
            entries.filter { candidate ->
                val candidateKey = candidate.mergedKey()
                candidateKey != key &&
                    candidateKey !in separated &&
                    candidateKey !in used &&
                    candidateKey !in customMembers &&
                    (
                        candidate.dialog.identity == entry.dialog.identity ||
                            // The same person can be a contact in several
                            // messengers under different ids; one phone number
                            // is enough to know it is them.
                            entry.dialog.mergeablePhoneNumber()?.let { phone ->
                                phone == candidate.dialog.mergeablePhoneNumber()
                            } == true ||
                            // Saved Messages exist once per account and always
                            // talk to the same person - the account itself -
                            // so they belong in one row when merging is on.
                            (entry.dialog.isSavedMessages &&
                                candidate.dialog.isSavedMessages)
                        )
            }
        } else {
            emptyList()
        }

        if (duplicates.isNotEmpty()) {
            val row = listOf(entry) + duplicates
            used += row.map { member -> member.mergedKey() }
            rows += row
        } else {
            rows += listOf(entry)
        }
    }

    // A stale group entry or a duplicate key must never hide a chat:
    // anything not emitted above still gets its own row.
    val missing = entries.filter { entry -> entry.mergedKey() !in used }
    if (missing.isNotEmpty()) {
        rows += missing.map { entry -> listOf(entry) }
    }

    return rows
}

internal fun List<MergedChatGroup>.containing(key: String): MergedChatGroup? =
    firstOrNull { group -> key in group.members }

/**
 * Canonical form of the saved groups: a dialog key belongs to at most one
 * group, groups never repeat a member and a group that lost all but one chat
 * is gone. Kept pure so the merge/separate actions and the settings migration
 * share one rule.
 */
internal fun List<MergedChatGroup>.normalizedMergedGroups(): List<MergedChatGroup> {
    val claimed = mutableSetOf<String>()

    return mapNotNull { group ->
        val members = group.members
            .distinct()
            .filter { key -> claimed.add(key) }

        members.takeIf { it.size >= 2 }?.let { kept ->
            MergedChatGroup(
                members = kept,
                // A merged id is re-derived so it always matches the members
                // that actually survived.
                id = if (group.id.isBlank()) kept.sorted().joinToString("|") else group.id
            )
        }
    }
}

/**
 * Merges [keys] (plus [baseKey]) into one group. Every group that contains
 * any of them is folded in, so merging with a chat that already belongs to a
 * group never splits that group.
 */
internal fun List<MergedChatGroup>.mergeIntoGroup(
    baseKey: String,
    keys: Collection<String>
): List<MergedChatGroup> {
    val wanted = (listOf(baseKey) + keys).distinct()
    val affected = filter { group -> group.members.any { member -> member in wanted } }
    val inherited = affected.flatMap { group -> group.members }
    val members = (inherited + wanted).distinct()

    val remaining = filterNot { group -> group in affected }

    return (remaining + MergedChatGroup(members = members))
        .normalizedMergedGroups()
}

/** Removes one chat from its group; a group left with one member is dropped. */
internal fun List<MergedChatGroup>.removeFromGroup(key: String): List<MergedChatGroup> =
    mapNotNull { group ->
        if (key !in group.members) return@mapNotNull group

        group.members
            .filterNot { member -> member == key }
            .takeIf { members -> members.size >= 2 }
            ?.let { members -> group.copy(members = members) }
    }.normalizedMergedGroups()

/**
 * Drops members whose dialogs no longer exist and then the groups that have
 * fewer than two chats left. A group must disappear with its last chat.
 */
internal fun List<MergedChatGroup>.prunedTo(existingKeys: Set<String>): List<MergedChatGroup> =
    mapNotNull { group ->
        val members = group.members.filter { key -> key in existingKeys }
        group.copy(members = members)
    }
        .filter { group -> group.members.size >= 2 }
        .normalizedMergedGroups()

/**
 * Moves the block of [fromRowKey] into [toRowKey]'s place in the pinned order.
 * Row keys are `|`-joined `accountId:providerDialogId` lists, so every copy of
 * a merged row moves as one unit and the row keeps its members.
 */
internal fun movePinnedRowInOrder(
    order: List<String>,
    fromRowKey: String,
    toRowKey: String
): List<String> {
    val from = fromRowKey.split('|')
    val to = toRowKey.split('|')

    val moving = order.filter { key -> key in from }
    if (moving.isEmpty()) return order

    val fromIndex = order.indexOfFirst { key -> key in from }
    val toIndex = order.indexOfFirst { key -> key in to }
    if (toIndex < 0) return order

    val rest = order.filterNot { key -> key in from }

    val insertAt = if (fromIndex < toIndex) {
        // Dragged down: the row lands after the whole target row.
        rest.indexOfLast { key -> key in to }.let { index ->
            if (index >= 0) index + 1 else rest.size
        }
    } else {
        rest.indexOfFirst { key -> key in to }.coerceAtLeast(0)
    }

    return rest.take(insertAt) + moving + rest.drop(insertAt)
}

/** A row is pinned only when every copy in it is pinned locally. */
internal fun List<AccountDialogEntry>.isPinnedRow(pinnedChats: Collection<String>): Boolean =
    isNotEmpty() && all { entry -> entry.mergedKey() in pinnedChats }

/**
 * Moves locally pinned rows to the top in their saved order. Pinning a merge
 * pins all of its copies, so one group can occupy several slots in
 * [pinnedChats]; the earliest one is the group's rank. Unpinned rows keep the
 * last-message order they were grouped in.
 */
internal fun sortDialogRows(
    rows: List<List<AccountDialogEntry>>,
    pinnedChats: List<String>
): List<List<AccountDialogEntry>> {
    if (pinnedChats.isEmpty()) return rows

    val ranks = pinnedChats
        .withIndex()
        .associate { (index, key) -> key to index }

    return rows.sortedWith(
        compareByDescending<List<AccountDialogEntry>> { row ->
            row.isPinnedRow(ranks.keys)
        }
            .thenBy { row ->
                row.minOfOrNull { entry -> ranks[entry.mergedKey()] ?: Int.MAX_VALUE }
                    ?: Int.MAX_VALUE
            }
            .thenByDescending { row -> row.maxOf { entry -> entry.dialog.timestamp } }
            .thenBy { row -> row.minOf { entry -> entry.mergedKey() } }
    )
}

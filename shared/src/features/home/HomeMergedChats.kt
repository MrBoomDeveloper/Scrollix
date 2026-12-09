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

    // A chat the user merged by hand must not be pulled into an automatic
    // duplicate row before its own group is reached: that is how the third
    // member of a merge used to disappear.
    val customMembers = customGroups
        .flatMap { group -> group.members }
        .toSet()

    for (entry in entries) {
        val key = entry.mergedKey()
        if (key in used) continue

        if (key !in separated) {
            val group = customGroups.firstOrNull { candidate ->
                key in candidate.members &&
                    candidate.members.count { member ->
                        member !in separated && member in byKey
                    } >= 2
            }

            if (group != null) {
                val row = group.members
                    .asSequence()
                    .filter { member -> member !in separated }
                    .mapNotNull { member -> byKey[member] }
                    .distinctBy { member -> member.mergedKey() }
                    .toList()

                if (row.size >= 2) {
                    used += row.map { member -> member.mergedKey() }
                    rows += row
                    continue
                }
            }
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

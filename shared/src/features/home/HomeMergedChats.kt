package com.mrboomdev.scrollix.features.home

import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.data.storage.MergedChatGroup
import com.mrboomdev.scrollix.data.storage.mergedChatKey

/** Local key of one account's copy of a chat. */
internal fun AccountDialogEntry.mergedKey(): String =
    mergedChatKey(account.id, dialog.providerDialogId)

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
                    candidate.dialog.identity == entry.dialog.identity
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

    return rows
}

internal fun List<MergedChatGroup>.containing(key: String): MergedChatGroup? =
    firstOrNull { group -> key in group.members }

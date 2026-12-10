package com.mrboomdev.scrollix.features.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.data.storage.MergedChatGroup
import com.mrboomdev.scrollix.data.storage.mergedChatKey
import com.mrboomdev.scrollix.ui.components.AvatarImage

/** One selectable row: a single chat or an already merged block of chats. */
private data class MergeCandidate(
    val key: String,
    val title: String,
    val subtitle: String,
    val members: List<String>,
    val avatar: AccountDialogEntry?
)

/**
 * Picks the chats to merge with one entry. Only chats of the page the user
 * opened the menu from are offered, so a merge never silently pulls a chat
 * from another folder.
 *
 * Chats that already form a merge are shown as one candidate. Selecting it
 * keeps the whole block together: merging one chat of a group into another
 * chat must never split the group and hide one of its members.
 */
@Composable
internal fun MergeChatsDialog(
    entries: List<AccountDialogEntry>,
    base: AccountDialogEntry,
    groups: List<MergedChatGroup> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (List<AccountDialogEntry>) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val baseKey = base.mergedKey()

    val byKey = remember(entries) {
        entries.associateBy { entry -> entry.mergedKey() }
    }

    // Existing groups stay blocks, but only while at least two of their
    // members are in this page. A group whose other copy lives elsewhere is
    // not offered as a block, so the modal never creates an invisible merge
    // with a chat the reader cannot see.
    val groupCandidates = remember(entries, groups, baseKey) {
        groups.mapNotNull { group ->
            val members = group.members.filter { key -> key != baseKey }
            val present = members.mapNotNull { key -> byKey[key] }

            // A group whose chats are not on this page has no names to show.
            // Offering it anyway fell back to raw accountId:dialogId keys.
            if (present.size < 2) return@mapNotNull null

            MergeCandidate(
                key = "group:${group.id}",
                title = present
                    .map { entry -> entry.dialog.title }
                    .joinToString(" + "),
                subtitle = "Merged chats",
                members = members,
                avatar = present.firstOrNull()
            )
        }
    }

    val groupedKeys = remember(groupCandidates) {
        groupCandidates.flatMap { candidate -> candidate.members }.toSet()
    }

    val candidates = remember(entries, baseKey, query, groupedKeys) {
        entries
            .filter { entry ->
                val key = entry.mergedKey()

                key != baseKey &&
                    key !in groupedKeys &&
                    (query.isBlank() || entry.dialog.title.contains(query, ignoreCase = true))
            }
            .distinctBy { entry -> entry.mergedKey() }
            .map { entry ->
                MergeCandidate(
                    key = entry.mergedKey(),
                    title = entry.dialog.title,
                    subtitle = entry.account.displayName,
                    members = listOf(entry.mergedKey()),
                    avatar = entry
                )
            }
    }

    var selected by remember(baseKey) { mutableStateOf<Set<String>>(emptySet()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Merge chats") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "New messages from the selected chats will appear in one row. " +
                        "You can separate any of them later.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )

                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = query,
                    onValueChange = { value -> query = value },
                    singleLine = true,
                    label = { Text("Search chats") }
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                ) {
                    items(groupCandidates, key = { candidate -> candidate.key }) { candidate ->
                        val checked = candidate.members.all { key -> key in selected }

                        MergeCandidateRow(
                            candidate = candidate,
                            checked = checked,
                            onToggle = { value ->
                                selected = if (value) {
                                    selected + candidate.members
                                } else {
                                    selected - candidate.members.toSet()
                                }
                            }
                        )
                    }

                    items(candidates, key = { candidate -> candidate.key }) { candidate ->
                        val checked = candidate.key in selected

                        MergeCandidateRow(
                            candidate = candidate,
                            checked = checked,
                            onToggle = { value ->
                                selected = if (value) {
                                    selected + candidate.key
                                } else {
                                    selected - candidate.key
                                }
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected.isNotEmpty(),
                onClick = {
                    onConfirm(
                        entries.filter { entry -> entry.mergedKey() in selected }
                    )
                }
            ) {
                Text("Merge")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun MergeCandidateRow(
    candidate: MergeCandidate,
    checked: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onToggle
        )

        candidate.avatar?.let { entry ->
            AvatarImage(
                modifier = Modifier.size(32.dp),
                avatar = entry.dialog.avatar
            )
        }

        Column(Modifier.weight(1f)) {
            Text(
                text = candidate.title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = candidate.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

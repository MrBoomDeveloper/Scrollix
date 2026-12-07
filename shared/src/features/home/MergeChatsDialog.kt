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
import com.mrboomdev.scrollix.ui.components.AvatarImage

/**
 * Picks the chats to merge with one entry. Only chats of the page the user
 * opened the menu from are offered, so a merge never silently pulls a chat
 * from another folder.
 */
@Composable
internal fun MergeChatsDialog(
    entries: List<AccountDialogEntry>,
    base: AccountDialogEntry,
    onDismiss: () -> Unit,
    onConfirm: (List<AccountDialogEntry>) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val baseKey = base.mergedKey()
    val candidates = remember(entries, baseKey, query) {
        entries
            .filter { entry ->
                entry.mergedKey() != baseKey &&
                    (query.isBlank() || entry.dialog.title.contains(query, ignoreCase = true))
            }
            .distinctBy { entry -> entry.mergedKey() }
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
                    items(candidates, key = { entry -> entry.mergedKey() }) { entry ->
                        val key = entry.mergedKey()
                        val checked = key in selected

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = { value ->
                                    selected = if (value) selected + key else selected - key
                                }
                            )

                            AvatarImage(
                                modifier = Modifier.size(32.dp),
                                avatar = entry.dialog.avatar
                            )

                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = entry.dialog.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )

                                Text(
                                    text = entry.account.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.secondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected.isNotEmpty(),
                onClick = {
                    onConfirm(entries.filter { entry -> entry.mergedKey() in selected })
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

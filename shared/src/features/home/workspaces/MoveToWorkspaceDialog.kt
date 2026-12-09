package com.mrboomdev.scrollix.features.home.workspaces

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.workspaces.effectiveWorkspaceId
import com.mrboomdev.scrollix.data.workspaces.moveTargetsFrom

/**
 * Target picker for one chat or a whole merged row. A tap moves immediately;
 * account workspaces and the current workspace are never listed.
 */
@Composable
internal fun MoveToWorkspaceDialog(
    entries: List<AccountDialogEntry>,
    onDismiss: () -> Unit,
    onMove: (targetWorkspaceId: String) -> Unit
) {
    val settings by AppSettingsStore.state.collectAsState()
    val first = entries.firstOrNull() ?: return
    val currentId = settings.effectiveWorkspaceId(first)
    val targets = settings.moveTargetsFrom(currentId)
    val subtitle = if (entries.size == 1) {
        first.dialog.title
    } else {
        "${entries.size} chats"
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(Modifier.padding(vertical = 16.dp)) {
                Text(
                    modifier = Modifier.padding(horizontal = 24.dp),
                    text = "Move to workspace",
                    style = MaterialTheme.typography.titleLarge
                )

                Text(
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(Modifier.height(8.dp))

                if (targets.isEmpty()) {
                    Text(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                        text = "No other workspaces. Create one from the workspace menu first.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                } else {
                    LazyColumn {
                        items(
                            items = targets,
                            key = { workspace -> workspace.id }
                        ) { workspace ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onMove(workspace.id)
                                        onDismiss()
                                    }
                                    .padding(horizontal = 24.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                WorkspaceIconImage(
                                    iconName = workspace.iconName,
                                    size = 22.dp
                                )

                                Text(
                                    modifier = Modifier.weight(1f),
                                    text = workspace.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                TextButton(
                    modifier = Modifier
                        .align(Alignment.End)
                        .padding(horizontal = 16.dp),
                    onClick = onDismiss
                ) {
                    Text("Cancel")
                }
            }
        }
    }
}

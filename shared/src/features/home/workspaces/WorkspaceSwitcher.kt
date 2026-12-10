package com.mrboomdev.scrollix.features.home.workspaces

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.workspaces.HomeWorkspaceId
import com.mrboomdev.scrollix.data.workspaces.Workspace
import com.mrboomdev.scrollix.ui.icons.*

/**
 * The Home header title: active workspace name, total unread badge and the
 * switcher. It replaces the Scrollix logo only on the chat list.
 */
@Composable
internal fun WorkspaceHeader(
    modifier: Modifier = Modifier,
    workspace: Workspace,
    unreadTotal: Int,
    workspaces: List<Workspace>,
    unreadByWorkspace: Map<String, Int>,
    onSelect: (String) -> Unit,
    onCreate: () -> Unit,
    onRename: (Workspace) -> Unit,
    onToggleNotifications: (String) -> Unit,
    onDelete: (Workspace) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var rowMenuId by remember { mutableStateOf<String?>(null) }

    Surface(
		modifier = modifier,
		shape = MaterialTheme.shapes.small,
		color = Color.Transparent,
		onClick = { expanded = !expanded }
	) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp, horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            WorkspaceIconImage(
                iconName = workspace.iconName,
                size = 22.dp,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text(
                text = workspace.name,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )

            if (unreadTotal > 0) {
                WorkspaceUnreadBadge(count = unreadTotal)
            }

            Icon(
                modifier = Modifier.size(20.dp),
                imageVector = expand_more_icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = {
                expanded = false
                rowMenuId = null
            },
            modifier = Modifier.widthIn(min = 264.dp, max = 360.dp),
            shape = MaterialTheme.shapes.extraLarge
        ) {
            workspaces.forEach { item ->
                val selected = item.id == workspace.id
                val unread = unreadByWorkspace[item.id] ?: 0

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            expanded = false
                            rowMenuId = null
                            onSelect(item.id)
                        }
                        .padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WorkspaceIconImage(
                        iconName = item.iconName,
                        size = 20.dp
                    )

                    Text(
                        modifier = Modifier.weight(1f),
                        text = item.name,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

					if (selected) {
						Icon(
							modifier = Modifier.size(18.dp),
							imageVector = check_icon,
							contentDescription = "Selected",
							tint = MaterialTheme.colorScheme.primary
						)
					}

                    if (unread > 0) {
                        WorkspaceUnreadBadge(count = unread)
                    }

                    Box {
                        IconButton(
                            modifier = Modifier.size(40.dp),
                            onClick = { rowMenuId = item.id }
                        ) {
                            Icon(
                                modifier = Modifier.size(20.dp),
                                imageVector = more_vertical_icon,
                                contentDescription = "Workspace options"
                            )
                        }

                        WorkspaceRowMenu(
                            expanded = rowMenuId == item.id,
                            workspace = item,
                            onDismiss = { rowMenuId = null },
                            onRename = {
                                rowMenuId = null
                                expanded = false
                                onRename(item)
                            },
                            onToggleNotifications = {
                                rowMenuId = null
                                onToggleNotifications(item.id)
                            },
                            onDelete = {
                                rowMenuId = null
                                expanded = false
                                onDelete(item)
                            }
                        )
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 6.dp))

            DropdownMenuItem(
                leadingIcon = {
                    Icon(imageVector = add_icon, contentDescription = null)
                },
                text = { Text("New workspace") },
                onClick = {
                    expanded = false
                    onCreate()
                }
            )
        }
    }
}

@Composable
private fun WorkspaceRowMenu(
    expanded: Boolean,
    workspace: Workspace,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onToggleNotifications: () -> Unit,
    onDelete: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge
    ) {
        DropdownMenuItem(
            leadingIcon = {
                Icon(imageVector = edit_icon, contentDescription = null)
            },
            text = { Text("Rename") },
            onClick = onRename
        )

        DropdownMenuItem(
            leadingIcon = {
                Icon(
                    imageVector = if (workspace.notificationsMuted) {
                        notifications_icon
                    } else {
                        notifications_off_icon
                    },
                    contentDescription = null
                )
            },
            text = {
                Text(
                    if (workspace.notificationsMuted) {
                        "Unmute notifications"
                    } else {
                        "Mute notifications"
                    }
                )
            },
            onClick = onToggleNotifications
        )

        if (workspace.id != HomeWorkspaceId) {
            DropdownMenuItem(
                leadingIcon = {
                    Icon(
                        imageVector = delete_icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                },
                text = {
                    Text(
                        text = "Delete",
                        color = MaterialTheme.colorScheme.error
                    )
                },
                onClick = onDelete
            )
        }
    }
}

/** Header badge: total unread chats, quieter than the primary folder badge. */
@Composable
private fun WorkspaceUnreadBadge(count: Int) {
    val textStyle = MaterialTheme.typography.labelSmall
    val shape = RoundedCornerShape(50)

    Box(
        modifier = Modifier
            .background(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = shape
            )
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .widthIn(min = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = count.toString(),
            style = textStyle,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSecondaryContainer
        )
    }
}
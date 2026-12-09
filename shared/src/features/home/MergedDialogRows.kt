package com.mrboomdev.scrollix.features.home

import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.formatTime
import com.mrboomdev.scrollix.data.workspaces.canMoveToWorkspace
import com.mrboomdev.scrollix.onSecondaryClick
import com.mrboomdev.scrollix.ui.components.AvatarImage
import com.mrboomdev.scrollix.ui.components.SavedMessagesAvatar
import com.mrboomdev.scrollix.ui.components.avatarShape
import com.mrboomdev.scrollix.ui.icons.*
import kotlinx.collections.immutable.ImmutableList

/**
 * One row for a chat that several accounts share. Tapping it expands the row
 * in place instead of opening a chooser popup: every account's copy is listed
 * underneath with its own avatar, the account badge, the time and the last
 * message, and tapping one opens that dialog. Tapping the summary again folds
 * the row back.
 *
 * While open the whole block is tinted, so the copies read as one group.
 */
@Composable
internal fun MergedDialogItem(
    entries: ImmutableList<AccountDialogEntry>,
	selectedEntry: AccountDialogEntry?,
    isSelected: Boolean,
    isPinned: Boolean = false,
    onTogglePin: () -> Unit = {},
    onReorderPinned: () -> Unit = {},
    onOpenDialog: (AccountDialogEntry) -> Unit,
    onMerge: (AccountDialogEntry) -> Unit = {},
    onSeparate: (AccountDialogEntry) -> Unit = {},
    onMoveToWorkspace: () -> Unit = {},
    /** Replaces the tap and context gestures while the pinned order is edited. */
    reorderHandle: Modifier? = null
) {
    val latest = remember(entries) {
        entries.maxByOrNull { entry -> entry.dialog.timestamp } ?: entries.first()
    }
    val dialog = latest.dialog
    val session = remember(dialog.accountId) { ApiManager.session(dialog.accountId) }
    val settings by AppSettingsStore.state.collectAsState()
    val avatarSize = if (settings.largeChatRows) 54.dp else 48.dp
    // Not keyed on the entries: that list changes on every new message, and
    // keying on it folded a row the user had just opened.
    var expanded by rememberSaveable { mutableStateOf(false) }
    var menuExpanded by rememberSaveable { mutableStateOf(false) }

    Surface(
        modifier = Modifier
			.fillMaxWidth()
			.padding(horizontal = 2.dp),

		shape = if(expanded) {
			MaterialTheme.shapes.large
		} else RectangleShape,

		border = if(expanded) {
			BorderStroke(1.dp, SolidColor(MaterialTheme.colorScheme.outlineVariant))
		} else null,

        color = Color.Transparent
    ) {
        Column {
            // A tap folds the group open; a long press or a right click opens
            // the group's own menu (pin, reorder). The click handling stays on
            // the summary row, not on the whole group: a right click on an
            // expanded child belongs to that child's menu.
            Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        reorderHandle ?: Modifier
                            .combinedClickable(
                                onClick = { expanded = !expanded },
                                onLongClick = { menuExpanded = true }
                            )
                            .onSecondaryClick { menuExpanded = true }
                    )
                    .padding(8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(end = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
					Box {
						if (dialog.isSavedMessages) {
							SavedMessagesAvatar(size = avatarSize)
						} else {
							AvatarImage(
								modifier = Modifier.size(avatarSize),
								avatar = dialog.avatar ?: Avatar.fromName(dialog.title)
							)
						}

						Column(
							modifier = Modifier
								.align(Alignment.BottomEnd)
								.offset(x = 8.dp, y = 8.dp)
						) {
							entries.forEach { entry ->
								Box(
									modifier = Modifier
										.size(18.dp)
										.clip(avatarShape())
										.background(MaterialTheme.colorScheme.background)
										.padding(1.5.dp)
								) {
									AvatarImage(
										modifier = Modifier.size(15.dp),
										avatar = entry.account.avatar ?: Avatar.fromName(entry.account.displayName)
									)
								}
							}
						}
					}
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            modifier = Modifier.weight(1f, fill = false),
                            text = dialog.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (dialog.isVerified) {
                            Icon(
                                modifier = Modifier.size(15.dp),
                                tint = MaterialTheme.colorScheme.primary,
                                imageVector = verified_icon,
                                contentDescription = "Verified"
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        dialog.lastMessageMedia?.let { media ->
                            DialogMediaPreview(
                                media = media,
                                session = session,
                                size = 20.dp
                            )
                        }

                        DialogPreviewText(
                            modifier = Modifier.weight(1f),
                            dialog = dialog,
                            session = session,
                            maxLines = if (settings.largeChatRows) 2 else 1
                        )
                    }
                }

                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = formatTime(dialog.timestamp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )

					Row(
						horizontalArrangement = Arrangement.spacedBy(4.dp),
						verticalAlignment = Alignment.CenterVertically
					) {
						val unread = entries.sumOf { entry -> entry.dialog.unreadCount }

						Icon(
							modifier = Modifier
								.size(16.dp)
								.rotate(if (expanded) 90f else -90f),
							tint = MaterialTheme.colorScheme.secondary,
							imageVector = arrow_back_icon,
							contentDescription = if (expanded) "Collapse" else "Expand"
						)

						if(isPinned) {
							Icon(
								modifier = Modifier.size(16.dp),
								tint = MaterialTheme.colorScheme.primary,
								imageVector = keep_icon,
								contentDescription = "Pinned merge"
							)
						}

						if (unread > 0) {
							UnreadCountBadge(count = unread, selected = isSelected)
						}
					                    }
                }
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                shape = MaterialTheme.shapes.extraLarge
            ) {
                DropdownMenuItem(
                    leadingIcon = {
                        Icon(imageVector = keep_icon, contentDescription = null)
                    },
                    text = {
                        Text(text = if(isPinned) "Unpin chat" else "Pin chat")
                    },
                    onClick = {
                        menuExpanded = false
                        onTogglePin()
                    }
                )

                if (settings.canMoveToWorkspace(entries, settings.activeWorkspaceId)) {
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(imageVector = folder_icon, contentDescription = null)
                        },
                        text = { Text("Move to another workspace") },
                        onClick = {
                            menuExpanded = false
                            onMoveToWorkspace()
                        }
                    )
                }

                // Only a pinned merge can start a pinned-order edit.
                if(isPinned) {
                    DropdownMenuItem(
                        leadingIcon = {
                            Icon(imageVector = view_list_icon, contentDescription = null)
                        },
                        text = {
                            Text(text = "Reorder pinned")
                        },
                        onClick = {
                            menuExpanded = false
                            onReorderPinned()
                        }
                    )
                }
            }
            }

            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    entries.forEach { entry ->
                        MergedEntryRow(
                            entry = entry,
                            onClick = { onOpenDialog(entry) },
                            onMerge = { onMerge(entry) },
                            onSeparate = { onSeparate(entry) },
							isSelected = entry == selectedEntry
                        )
                    }
                }
            }
        }
    }
}

/**
 * One account's copy of a merged chat. The contact avatar carries the account
 * badge exactly like a regular chat row, so the copies are told apart by whose
 * account they belong to.
 */
@Composable
private fun MergedEntryRow(
    entry: AccountDialogEntry,
    onClick: () -> Unit,
    onMerge: () -> Unit,
    onSeparate: () -> Unit,
	isSelected: Boolean
) {
    val dialog = entry.dialog
    val session = remember(dialog.accountId) { ApiManager.session(dialog.accountId) }
    var menuExpanded by remember(dialog.providerDialogId) { mutableStateOf(false) }

    Box {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = { menuExpanded = true }
                )
                .onSecondaryClick { menuExpanded = true },

            color = if(isSelected) {
				MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
			} else Color.Transparent
        ) {
            Row(
            modifier = Modifier.padding(start = 20.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                if (dialog.isSavedMessages) {
                    SavedMessagesAvatar(size = 40.dp)
                } else {
                    AvatarImage(
						modifier = Modifier.size(40.dp),
                        avatar = dialog.avatar ?: Avatar.fromName(dialog.title)
                    )
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 3.dp, y = 3.dp)
                        .size(17.dp)
                        .clip(avatarShape())
                        .background(MaterialTheme.colorScheme.background)
                        .padding(1.5.dp)
                ) {
                    AvatarImage(
						modifier = Modifier.size(14.dp),
                        avatar = entry.account.avatar ?: Avatar.fromName(entry.account.displayName)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        modifier = Modifier.weight(1f, fill = false),
                        text = dialog.title,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    // The peer lives on the chat's own provider, so the small
                    // brand mark says where this copy of the conversation is
                    // without repeating the account badge.
                    ProviderLogoIcon(
                        providerId = dialog.providerId,
                        size = 13.dp
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DialogLastMessageAuthor(
                        dialog = dialog,
                        account = entry.account,
                        compact = true
                    )

                    dialog.lastMessageMedia?.let { media ->
                        DialogMediaPreview(
                            media = media,
                            session = session,
                            size = 16.dp
                        )
                    }

                    DialogPreviewText(
                        modifier = Modifier.weight(1f),
                        dialog = dialog,
                        session = session
                    )
                }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.End
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (dialog.lastMessageIsOutgoing && !dialog.isSavedMessages) {
                        Icon(
                            modifier = Modifier.size(13.dp),
                            tint = if (dialog.lastMessageIsRead) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.secondary
                            },
                            imageVector = if (dialog.lastMessageIsRead) {
                                done_all_icon
                            } else {
                                check_icon
                            },
                            contentDescription = null
                        )
                    }

                    Text(
                        text = formatTime(dialog.timestamp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                if (dialog.unreadCount > 0) {
                    UnreadCountBadge(count = dialog.unreadCount, selected = false)
                }
            }
            }
        }

        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
            shape = MaterialTheme.shapes.extraLarge
        ) {
            DropdownMenuItem(
                text = { Text("Open chat") },
                onClick = {
                    menuExpanded = false
                    onClick()
                }
            )

            DropdownMenuItem(
                leadingIcon = {
                    Icon(imageVector = merge_icon, contentDescription = null)
                },
                text = { Text("Merge with chat…") },
                onClick = {
                    menuExpanded = false
                    onMerge()
                }
            )

            DropdownMenuItem(
                leadingIcon = {
                    Icon(imageVector = close_icon, contentDescription = null)
                },
                text = { Text("Remove from merge") },
                onClick = {
                    menuExpanded = false
                    onSeparate()
                }
            )
        }
    }
}
package com.mrboomdev.scrollix.features.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.*
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.formatTime
import com.mrboomdev.scrollix.data.workspaces.canMoveToWorkspace
import com.mrboomdev.scrollix.features.dialog.bots.MainMiniAppDialog
import com.mrboomdev.scrollix.features.dialog.message.CustomEmojiMessageText
import com.mrboomdev.scrollix.onSecondaryClick
import com.mrboomdev.scrollix.ui.components.AvatarImage
import com.mrboomdev.scrollix.ui.components.SavedMessagesAvatar
import com.mrboomdev.scrollix.ui.components.avatarShape
import com.mrboomdev.scrollix.ui.components.dialog.ConfirmDeleteDialog
import com.mrboomdev.scrollix.ui.icons.*
import com.mrboomdev.scrollix.ui.notice.NoticeCenter
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch

internal fun Dialog.hasUnreadIndicator(): Boolean = unreadCount > 0 || isMarkedAsUnread

/**
 * Author of the last message in a group preview: the sender's avatar and
 * name, or the account's own avatar and "You:" for an outgoing message.
 * Direct chats have no meaningful author here, so they show nothing.
 */
/** Author prefix of a group preview, or null when the chat has no author. */
internal fun dialogPreviewAuthor(dialog: Dialog): String? {
	if (dialog.kind != DialogKind.Group) return null

	return if (dialog.lastMessageIsOutgoing) {
		"You: "
	} else {
		dialog.lastMessageSenderName
			?.takeIf { name -> name.isNotBlank() }
			?.let { name -> "$name: " }
	}
}

@Composable
internal fun DialogLastMessageAuthor(
    dialog: Dialog,
    account: AccountRecord,
    compact: Boolean = false
) {
    if (dialog.kind != DialogKind.Group) return
    if (!dialog.lastMessageIsOutgoing && dialog.lastMessageSenderName.isNullOrBlank()) return

    val isOutgoing = dialog.lastMessageIsOutgoing
    val name = if (isOutgoing) {
        "You:"
    } else {
        dialog.lastMessageSenderName + ":"
    }
    val avatar = if (isOutgoing) {
        account.avatar ?: Avatar.fromName(account.displayName)
    } else {
        dialog.lastMessageSenderAvatar ?: Avatar.fromName(dialog.lastMessageSenderName.orEmpty())
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AvatarImage(
            modifier = Modifier.size(if (compact) 14.dp else 16.dp),
            avatar = avatar
        )

        Text(
            style = if (compact) {
                MaterialTheme.typography.labelSmall
            } else {
                MaterialTheme.typography.bodySmall
            },
            color = MaterialTheme.colorScheme.secondary,
            text = name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun DialogPreviewText(
	modifier: Modifier = Modifier,
	dialog: Dialog,
	session: AccountSession?,
	maxLines: Int = 1,
	/** Author prefix rendered inside the same text flow, e.g. "You: ". */
	leadingText: String? = null
) {
	val emojis = dialog.previewCustomEmojis
	var data by remember(dialog.providerDialogId, emojis) {
		mutableStateOf<Map<Long, ByteArray>>(emptyMap())
	}
	var adaptive by remember(dialog.providerDialogId, emojis) {
		mutableStateOf<Set<Long>>(emptySet())
	}

	LaunchedEffect(session, emojis) {
		val currentSession = session ?: return@LaunchedEffect
		val missing = emojis.map { span -> span.emojiId }.distinct().filter { id -> id !in data }

		if(missing.isEmpty()) return@LaunchedEffect

		val loaded = missing.mapNotNull { id ->
			currentSession.loadCustomEmoji(id)?.let { asset -> id to asset }
		}.toMap()

		if(loaded.isNotEmpty()) {
			data = data + loaded.mapValues { (_, asset) -> asset.data }
			adaptive = adaptive + loaded.filterValues { asset -> asset.needsRepainting }.keys
		}
	}

	CustomEmojiMessageText(
		modifier = modifier,
		text = dialog.preview,
		emojis = emojis,
		formatting = dialog.previewFormatting,
		data = data,
		adaptiveEmojis = adaptive,
		style = MaterialTheme.typography.bodyMedium,
		color = MaterialTheme.colorScheme.secondary,
		maxLines = maxLines,
		overflow = TextOverflow.Ellipsis,
		spoilersPermanentlyHidden = true,
		// A tap anywhere on the row opens the chat; a preview link must not
		// swallow it and navigate away from the list.
		linksClickable = false,
		leadingText = leadingText
	)
}

@Composable
internal fun UnreadCountBadge(
	count: Int, selected: Boolean
) {
	val textStyle = MaterialTheme.typography.labelSmall
	val textSizeDp = with(LocalDensity.current) { textStyle.fontSize.toDp() }

	Box(
		modifier = Modifier
			.background(
				color = if(selected) {
					MaterialTheme.colorScheme.onPrimary
				} else {
					MaterialTheme.colorScheme.primary
				}, shape = RoundedCornerShape(textSizeDp)
			)
			.padding(vertical = 1.dp, horizontal = 4.dp)
			.widthIn(min = textSizeDp), contentAlignment = Alignment.Center
	) {
		Text(
			style = textStyle, fontWeight = FontWeight.Bold, color = if(selected) {
				MaterialTheme.colorScheme.primary
			} else {
				MaterialTheme.colorScheme.onPrimary
			}, text = count.toString()
		)
	}
}

@Composable
internal fun DialogItem(
	entry: AccountDialogEntry,
	isSelected: Boolean,
	onClick: () -> Unit,
	onReorderPinned: () -> Unit,
	isPinned: Boolean = false,
	onTogglePin: () -> Unit = {},
	    isMerged: Boolean = false,
    onMerge: () -> Unit = {},
    onSeparate: () -> Unit = {},
    onMoveToWorkspace: () -> Unit = {},
    /** Replaces the tap and context gestures while the pinned order is edited. */
	reorderHandle: Modifier? = null
) {
	val dialog = entry.dialog

	// The same chat can be open on more than one account (and every account
	// has its own "Saved messages"). Such rows carry the account avatar on the
	// corner of the chat avatar so the copies stay distinguishable.
	val scope = rememberCoroutineScope()
	val session = remember(dialog.accountId) { ApiManager.session(dialog.accountId) }
	val settings by AppSettingsStore.state.collectAsState()
	val avatarSize = if (settings.largeChatRows) 54.dp else 48.dp
	var menuExpanded by remember(dialog.providerDialogId) { mutableStateOf(false) }
	var confirmDelete by remember(dialog.providerDialogId) { mutableStateOf(false) }
	var showMainWebApp by remember(dialog.providerDialogId) { mutableStateOf(false) }
	var isMuted by remember(dialog.providerDialogId) { mutableStateOf<Boolean?>(null) }

	LaunchedEffect(menuExpanded, dialog.providerDialogId, session) {
		// Providers learn the mute state with the dialog page; re-read it when
		// the menu opens so a refresh that landed after this row was composed
		// still shows Unmute for an already muted chat.
		if (menuExpanded || isMuted == null) {
			isMuted = session?.isDialogMuted(dialog.providerDialogId)
		}
	}

	Box {
		Surface(
			modifier = Modifier
				.fillMaxWidth()
				.then(
					reorderHandle ?: Modifier
						.combinedClickable(
							onClick = onClick, onLongClick = { menuExpanded = true })
						.onSecondaryClick { menuExpanded = true }
				),
			color = if(isSelected) {
				MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
			} else Color.Transparent
		) {
			Row(
				modifier = Modifier.padding(8.dp)
			) {
				Box {
					// A thin ring marks a peer who is online right now. It is drawn
					// outside the avatar with a 2 dp gap, so a round picture keeps
					// its own edge and the ring never covers it.
					val isOnline = dialog.statusText.equals("online", ignoreCase = true)

					Box(
						modifier = Modifier
							.padding(end = 2.dp)
							.size(avatarSize)
							.then(
								if (isOnline) {
									Modifier
										.border(
											width = 2.dp,
											color = MaterialTheme.colorScheme.primary,
											shape = avatarShape()
										)
										.padding(2.dp)
								} else {
									Modifier
								}
							)
					) {
						val innerSize = if (isOnline) avatarSize - 4.dp else avatarSize

						if(dialog.isSavedMessages) {
							SavedMessagesAvatar(size = innerSize)
						} else {
							AvatarImage(
								modifier = Modifier.size(innerSize),
								avatar = dialog.avatar ?: Avatar.fromName(dialog.title)
							)
						}
					}

					Box(
						modifier = Modifier
							.align(Alignment.BottomEnd)
							.offset(x = 4.dp, y = 4.dp)
							.size(if(settings.largeChatRows) 20.dp else 18.dp)
							.clip(avatarShape())
							.background(MaterialTheme.colorScheme.background)
							.padding(1.5.dp)
					) {
						AvatarImage(
							modifier = Modifier.size(if(settings.largeChatRows) 17.dp else 15.dp),
							avatar = entry.account.avatar ?: Avatar.fromName(entry.account.displayName)
						)
					}

					//                if (dialog.statusText == "online" && dialog.kind != DialogKind.Bot) {
					//                    // The online dot sits just left of the account badge (with
					//                    // a small gap) instead of covering it.
					//                    Box(
					//                        modifier = Modifier
					//                            .align(Alignment.BottomEnd)
					//                            .offset(
					//                                x = if (showAccountAvatarBadge) (-18).dp else 4.dp,
					//                                y = 4.dp
					//                            )
					//                            .size(16.dp)
					//                            .clip(CircleShape)
					//                            .background(MaterialTheme.colorScheme.background)
					//                            .padding(3.dp)
					//                    ) {
					//                        Spacer(
					//                            modifier = Modifier
					//                                .clip(CircleShape)
					//                                .background(MaterialTheme.colorScheme.primary)
					//                                .fillMaxSize()
					//                        )
					//                    }
					//                }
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

						if(dialog.isVerified) {
							Icon(
								modifier = Modifier.size(15.dp),
								tint = MaterialTheme.colorScheme.primary,
								imageVector = verified_icon,
								contentDescription = "Verified"
							)
						}

						dialog.emojiStatusId?.let { emojiId ->
							EmojiStatusIcon(
								emojiId = emojiId, session = session, size = 16.dp
							)
						}

					}

					Row(
						horizontalArrangement = Arrangement.spacedBy(4.dp),
						verticalAlignment = Alignment.CenterVertically
					) {
						val typingText = dialog.typingText

						if(typingText != null) {
							Text(
								modifier = Modifier.weight(1f),
								style = MaterialTheme.typography.bodyMedium,
								color = MaterialTheme.colorScheme.primary,
								text = typingText,
								maxLines = 1,
								overflow = TextOverflow.Ellipsis
							)
						} else {
							// Large rows put the author inside the preview text: a
							// separate avatar and name column left the wrapped second
							// line hanging under it.
							val large = settings.largeChatRows

							if (!large) {
								DialogLastMessageAuthor(dialog = dialog, account = entry.account)
							}

							dialog.lastMessageMedia?.let { media ->
								DialogMediaPreview(
									media = media, session = session, size = 20.dp
								)
							}

							DialogPreviewText(
								modifier = Modifier.weight(1f),
								dialog = dialog,
								session = session,
								maxLines = if(large) 2 else 1,
								leadingText = if(large) {
									dialogPreviewAuthor(dialog)
								} else {
									null
								}
							)
						}
					}
				}

				Column(
					verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.End
				) {
					Row(
						horizontalArrangement = Arrangement.spacedBy(8.dp),
						verticalAlignment = Alignment.CenterVertically
					) {
						if(dialog.lastMessageIsOutgoing && !dialog.isSavedMessages) {
							Icon(
								modifier = Modifier.size(14.dp), tint = if(dialog.lastMessageIsRead) {
									MaterialTheme.colorScheme.primary
								} else {
									MaterialTheme.colorScheme.secondary
								}, imageVector = if(dialog.lastMessageIsRead) {
									done_all_icon
								} else {
									check_icon
								}, contentDescription = if(dialog.lastMessageIsRead) {
									"Read"
								} else {
									"Sent"
								}
							)
						}

						Text(
							style = MaterialTheme.typography.bodySmall,
							color = MaterialTheme.colorScheme.secondary,
							text = formatTime(dialog.timestamp)
						)
					}

					Row(
						horizontalArrangement = Arrangement.spacedBy(4.dp),
						verticalAlignment = Alignment.CenterVertically
					) {
						// A merged child never shows its own pin: the group row does.
						if(isPinned && !isMerged) {
							Icon(
								modifier = Modifier.size(16.dp),
								tint = MaterialTheme.colorScheme.secondary,
								imageVector = keep_icon,
								contentDescription = "Pinned"
							)
						}

						if(dialog.unreadCount > 0) {
							val textStyle = MaterialTheme.typography.labelMedium
							val textSizeDp = with(LocalDensity.current) { textStyle.fontSize.toDp() }

							Box(
								modifier = Modifier
									.background(
										MaterialTheme.colorScheme.primary, RoundedCornerShape(textSizeDp)
									)
									.padding(vertical = 2.dp, horizontal = 4.dp)
									.widthIn(min = textSizeDp),
								contentAlignment = Alignment.Center
							) {
								Text(
									style = textStyle,
									fontWeight = FontWeight.Bold,
									color = MaterialTheme.colorScheme.onPrimary,
									text = dialog.unreadCount.toString()
								)
							}
						}

						if(dialog.kind == DialogKind.Bot && dialog.hasMainWebApp) {
							CompositionLocalProvider(
								LocalMinimumInteractiveComponentSize provides Dp.Unspecified
							) {
								Button(
									modifier = Modifier.heightIn(min = 24.dp),
									contentPadding = PaddingValues(),

									onClick = {
										showMainWebApp = true
									}
								) {
									Text(
										text = "Open",
										style = MaterialTheme.typography.labelMedium
									)
								}
							}
						}
					}
				}
			}
		}

		DropdownMenu(
			expanded = menuExpanded,
			onDismissRequest = { menuExpanded = false },
			shape = MaterialTheme.shapes.extraLarge
		) {
			if(isMuted != null) {
				DropdownMenuItem(
					leadingIcon = {
						Icon(
							imageVector = if(isMuted == true) {
								notifications_icon
							} else {
								notifications_off_icon
							}, contentDescription = null
						)
					},

					text = {
						Text(text = if(isMuted == true) "Unmute" else "Mute")
					},

					onClick = {
						menuExpanded = false
						scope.launch {
							val muted = isMuted != true

							session?.setDialogMuted(dialog.providerDialogId, muted)?.onSuccess { isMuted = muted }
								?.onFailure { failure ->
									NoticeCenter.error(
										message = failure.message ?: "Could not change notifications"
									)
								}
						}
					})
			}
			
			// A copy of a merged chat is pinned as part of its row, never on
			// its own: the pin belongs to the group.
			if (!isMerged) {
				DropdownMenuItem(
					leadingIcon = {
						Icon(
							imageVector = keep_icon, contentDescription = null
						)
					},

					text = {
						Text(
							text = if(isPinned) "Unpin chat" else "Pin chat"
						)
					},

					onClick = {
						menuExpanded = false
						onTogglePin()
					})
			}

            if (settings.canMoveToWorkspace(listOf(entry), settings.activeWorkspaceId)) {
                DropdownMenuItem(
                    leadingIcon = {
                        Icon(
                            imageVector = folder_icon,
                            contentDescription = null
                        )
                    },
                    text = { Text("Move to another workspace") },
                    onClick = {
                        menuExpanded = false
                        onMoveToWorkspace()
                    }
                )
            }

			DropdownMenuItem(
				leadingIcon = {
					Icon(
						imageVector = merge_icon, contentDescription = null
					)
				},

				text = {
					Text(text = "Merge with chat…")
				},

				onClick = {
					menuExpanded = false
					onMerge()
				})

			if (isMerged) {
				DropdownMenuItem(
					leadingIcon = {
						Icon(
							imageVector = close_icon, contentDescription = null
						)
					},

					text = {
						Text(text = "Remove from merge")
					},

					onClick = {
						menuExpanded = false
						onSeparate()
					})
			}

			// Only a pinned chat can start a pinned-order edit; the unpinned
			// ones are not part of that list.
			if(isPinned) {
				DropdownMenuItem(
					leadingIcon = {
						Icon(
							imageVector = view_list_icon, contentDescription = null
						)
					},

					text = {
						Text(text = "Reorder pinned")
					},

					onClick = {
						menuExpanded = false
						onReorderPinned()
					})
			}

			// The owner cannot leave their own group or channel; the chat is
			// removed only through "Delete for everyone" on the manage screen.
			val isSharedChat = dialog.kind == DialogKind.Group || dialog.kind == DialogKind.Channel

			if(!(isSharedChat && dialog.role == ChatRole.Owner)) {
				DropdownMenuItem(
					leadingIcon = {
						Icon(
							imageVector = delete_icon, contentDescription = null
						)
					},

					text = {
						Text(text = if(isSharedChat) "Leave chat" else "Delete chat")
					},

					onClick = {
						menuExpanded = false
						confirmDelete = true
					})
			}
		}
	}

	if(showMainWebApp && session != null) {
		MainMiniAppDialog(
			session = session,
			providerDialogId = dialog.providerDialogId,
			title = dialog.title,
			onDismiss = { showMainWebApp = false })
	}

	if(confirmDelete) {
		val isSharedChat = dialog.kind == DialogKind.Group || dialog.kind == DialogKind.Channel

		// Deleting a group or channel for everybody lives only on the
		// management screen, behind its typed confirmation and countdown.
		ConfirmDeleteDialog(
			title = if(isSharedChat) "Leave chat" else "Delete chat",
			message = if(isSharedChat) {
				"Leave \"${dialog.title}\" and remove it from your chat list?"
			} else {
				"Delete the conversation with \"${dialog.title}\" for both sides?"
			},
			confirmLabel = if(isSharedChat) "Leave" else "Delete",
			onConfirm = { // The row disappears at once but the provider call waits for
				// the undo window; Undo brings the row back untouched.
				ApiManager.hideDialog(
					accountId = entry.account.id, providerDialogId = dialog.providerDialogId
				)

				NoticeCenter.undo(
					message = if(isSharedChat) {
					"Left \"${dialog.title}\""
				} else {
					"Chat deleted"
				}, undo = {
					ApiManager.restoreHiddenDialog(
						accountId = entry.account.id, providerDialogId = dialog.providerDialogId
					)
				}, commit = {
					ApiManager.deleteHiddenDialog(
						accountId = entry.account.id, providerDialogId = dialog.providerDialogId
					)
				})
			},
			onDismiss = { confirmDelete = false })
	}
}

internal fun AccountDialogEntry.key(): String = "${account.id}:${dialog.providerDialogId}"

/**
 * Mixes chats of every account by their last message time. Pins are applied
 * after grouping, by [sortDialogRows], because pinning belongs to this install
 * and not to the provider. `Dialog.order` cannot be compared across providers:
 * TDLib uses a huge int64 sort key while MAX stores the last event time there.
 */
internal fun sortDialogs(entries: List<AccountDialogEntry>): ImmutableList<AccountDialogEntry> {
	return entries.sortedWith(
		compareByDescending<AccountDialogEntry> { entry -> entry.dialog.timestamp }
			// A stable tail keeps two chats that share a timestamp (or a title)
			// from swapping places between updates.
			.thenBy { entry -> entry.key() }
	).toImmutableList()
}
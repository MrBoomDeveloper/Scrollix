package com.mrboomdev.scrollix.features.dialog

import androidx.compose.animation.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.model.ChatActivity
import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.storage.currentTimeMillis
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.features.dialog.message.ReplyMediaThumbnail
import com.mrboomdev.scrollix.data.storage.CircleVideoCamera
import com.mrboomdev.scrollix.features.dialog.bots.applyBotCommand
import com.mrboomdev.scrollix.features.dialog.bots.openReplyKeyboardWebApp
import com.mrboomdev.scrollix.features.dialog.bots.sendInlineBotResult
import com.mrboomdev.scrollix.features.dialog.bots.sendReplyKeyboardText
import com.mrboomdev.scrollix.features.dialog.composer.*
import com.mrboomdev.scrollix.features.dialog.viewmodel.*
import com.mrboomdev.scrollix.isDesktopPlatform
import com.mrboomdev.scrollix.isLocationSupported
import com.mrboomdev.scrollix.platform.files.FilePicker
import com.mrboomdev.scrollix.platform.files.PickedFile
import com.mrboomdev.scrollix.platform.files.readClipboardImages
import com.mrboomdev.scrollix.platform.media.CameraFacing
import com.mrboomdev.scrollix.platform.media.MediaRecordingController
import com.mrboomdev.scrollix.platform.media.MediaRecordingKind
import com.mrboomdev.scrollix.platform.media.RecordedMedia
import com.mrboomdev.scrollix.ui.components.AnchoredPickerPopup
import com.mrboomdev.scrollix.ui.components.EmojiPicker
import com.mrboomdev.scrollix.ui.components.rememberPickerHeight
import com.mrboomdev.scrollix.ui.icons.close_icon
import com.mrboomdev.scrollix.ui.icons.reply_icon
import com.mrboomdev.scrollix.ui.icons.send_icon
import com.mrboomdev.scrollix.ui.notice.NoticeCenter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun BoxScope.DialogComposer(
	ui: DialogScreenViewModel,
	providerDialogId: String,
	session: AccountSession?,
	allSessions: Map<String, AccountSession>,
	dialog: Dialog?,
	scope: CoroutineScope,
	mediaRecorder: MediaRecordingController,
	filePicker: FilePicker,
	emojiPickerAnchor: MutableState<Rect?>,
	emojiButtonInteraction: MutableInteractionSource,
	insertIntoComposer: (String, Long?) -> Unit,
	addAttachments: (List<PickedFile>, Boolean) -> Unit,
	stopRecording: () -> Unit,
	cancelRecording: () -> Unit,
	beginRecording: (MediaRecordingKind) -> Unit,
	send: () -> Unit,
	sendRecording: (RecordedMedia) -> Unit
) = with(ui) {
	val inputFocusRequester = remember { FocusRequester() }
	var pendingCircleCameraKind by remember { mutableStateOf<MediaRecordingKind?>(null) }

	// Desktop opens the picker as soon as the pointer rests on the button and
	// folds it once the pointer leaves both the button and the panel. The
	// panel reports its own hover, so moving into it keeps it open.
	val isDesktop = isDesktopPlatform()
	val pickerInteraction = remember { MutableInteractionSource() }
	val isEmojiButtonHovered by emojiButtonInteraction.collectIsHoveredAsState()
	val isPickerHovered by pickerInteraction.collectIsHoveredAsState()

	LaunchedEffect(isEmojiButtonHovered, isPickerHovered, isDesktop) {
		if(!isDesktop) return@LaunchedEffect

		if(isEmojiButtonHovered || isPickerHovered) {
			// A hover only opens the panel; the keyboard closes when the
			// pointer leaves, which is the click's job on touch screens.
			if(isEmojiButtonHovered && !showEmojiPicker) showEmojiPicker = true

			return@LaunchedEffect
		}

		if(!showEmojiPicker) return@LaunchedEffect

		// The grace period lets the pointer travel from the button into the
		// panel without folding it on the way.
		delay(220)

		if(!isEmojiButtonHovered && !isPickerHovered) showEmojiPicker = false
	}

	// Desktop opens a chat ready for typing; mobile keeps its keyboard hidden
	// until the field is tapped.
	LaunchedEffect(providerDialogId) {
		if(!isDesktopPlatform()) return@LaunchedEffect

		withFrameNanos { }
		runCatching { inputFocusRequester.requestFocus() }
	}

	// The other side sees "typing…" while the draft grows. Providers expire
	// the hint after a few seconds, so it is repeated no more often than the
	// interval instead of sending a request per keystroke.
	val typingHintSentAt = remember(providerDialogId) {
		mutableLongStateOf(0L)
	}

	LaunchedEffect(input) {
		if(input.isBlank()) return@LaunchedEffect

		val current = session ?: return@LaunchedEffect
		val now = currentTimeMillis()

		if(now - typingHintSentAt.longValue < ChatActivityHintIntervalMillis) {
			return@LaunchedEffect
		}

		typingHintSentAt.longValue = now
		current.sendChatActivity(providerDialogId, ChatActivity.Typing)
	}

	pendingCircleCameraKind?.let { kind ->
		AlertDialog(
			onDismissRequest = { pendingCircleCameraKind = null },
			containerColor = MaterialTheme.colorScheme.surfaceContainer,
			title = { Text("Choose a camera") },
			text = { Text("Which camera should this circle use?") },
			confirmButton = {
				TextButton(
					onClick = {
						pendingCircleCameraKind = null
						mediaRecorder.setNextCamera(CameraFacing.Front)
						beginRecording(kind)
					}
				) {
					Text("Front")
				}
			},
			dismissButton = {
				Row {
					TextButton(onClick = { pendingCircleCameraKind = null }) {
						Text("Cancel")
					}

					TextButton(
						onClick = {
							pendingCircleCameraKind = null
							mediaRecorder.setNextCamera(CameraFacing.Back)
							beginRecording(kind)
						}
					) {
						Text("Back")
					}
				}
			}
		)
	}

	Column(
		modifier = Modifier
			.align(Alignment.BottomCenter)
			.fillMaxWidth()
			.onSizeChanged { composerHeightPx = it.height }
	) {
		error?.let { message ->
			// A failure used to stay under the composer forever. It is a
			// transient hint now: it hides itself and a tap dismisses it
			// instead of pushing the composer down for the whole session.
			LaunchedEffect(message) {
				delay(6_000)
				if(error == message) error = null
			}

			Text(
				modifier = Modifier
					.fillMaxWidth()
					.clickable { error = null }
					.padding(horizontal = 12.dp),
				text = message,
				color = MaterialTheme.colorScheme.error,
				style = MaterialTheme.typography.bodySmall
			)
		}

		editingMessage?.let { message ->
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.padding(horizontal = 12.dp),
				verticalAlignment = Alignment.CenterVertically
			) {
				Text(
					modifier = Modifier.weight(1f),
					text = if(message.editsCaption) {
						"Editing caption" +
								message.text.take(40).takeIf { it.isNotBlank() }
									?.let { " — $it" }
									.orEmpty()
					} else {
						"Editing: ${message.text.take(40)}"
					},
					style = MaterialTheme.typography.labelMedium,
					color = MaterialTheme.colorScheme.secondary,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)

				TextButton(
					onClick = {
						editingMessage = null
						clearComposer()
					}
				) {
					Text("Cancel")
				}
			}
		}

		replyingTo?.let { message ->
			ReplyBanner(
				message = message,
				quote = replyQuote?.text,
				session = session,
				onDismiss = {
					replyingTo = null
					replyQuote = null
				}
			)
		}

		val emojiPickerContent: @Composable (Modifier) -> Unit = { pickerModifier ->
			if(session != null) {
				EmojiPicker(
					modifier = pickerModifier,
					session = session,
					onStickerTabOpened = {
						if(session.supportsChoosingStickerActivity) {
							scope.launch {
								session.sendChatActivity(
									providerDialogId,
									ChatActivity.ChoosingSticker
								)
							}
						}
					},
					onEmojiSelected = { emoji ->
						insertIntoComposer(emoji, null)
					},
					onCustomEmojiSelected = { emojiId, fallback ->
						insertIntoComposer(fallback, emojiId)
					},
					onStickerSelected = { sticker ->
						showEmojiPicker = false

						scope.launch {
							session.sendSticker(providerDialogId, sticker)
								.onSuccess {
									scrollRequest = ScrollRequest.Latest
								}
								.onFailure {
									error = it.message ?: "Failed to send the sticker"
								}
						}
					},
					otherSessions = allSessions.values.filter { other ->
						other.accountId != session.accountId
					},
					onCrossProviderStickerSelected = { source, sticker ->
						showEmojiPicker = false

						scope.launch {
							val bytes = source.loadMediaBytes(
								fileId = sticker.stickerFileId ?: sticker.fileId,
								uniqueId = sticker.stickerUniqueId
									?: sticker.fileUniqueId
							)

							if(bytes == null) {
								error = "Could not load the sticker"
							} else {
								session.sendStickerBytes(
									providerDialogId = providerDialogId,
									bytes = bytes,
									format = sticker.stickerFormat,
									width = sticker.width,
									height = sticker.height
								).onSuccess {
									scrollRequest = ScrollRequest.Latest
								}.onFailure {
									error = it.message ?: "Failed to send the sticker"
								}
							}
						}
					},
					onAnimationSelected = { animation ->
						showEmojiPicker = false

						scope.launch {
							session.sendAnimation(providerDialogId, animation)
								.onSuccess {
									scrollRequest = ScrollRequest.Latest
								}
								.onFailure {
									error = it.message ?: "Failed to send the GIF"
								}
						}
					},
					onCrossProviderAnimationSelected = { source, animation ->
						showEmojiPicker = false

						scope.launch {
							val bytes = source.loadMediaBytes(
								fileId = animation.fileId,
								uniqueId = animation.fileUniqueId
							)

							if(bytes == null) {
								error = "Could not load the GIF"
							} else {
								session.sendAnimationBytes(
									providerDialogId = providerDialogId,
									bytes = bytes,
									mimeType = animation.mimeType,
									width = animation.width,
									height = animation.height,
									durationSeconds = animation.durationSeconds
								).onSuccess {
									scrollRequest = ScrollRequest.Latest
								}.onFailure {
									error = it.message ?: "Failed to send the GIF"
								}
							}
						}
					}
				)
			}
		}

		if(dialog?.hasMainWebApp == true) {
			Row(
				modifier = Modifier
					.fillMaxWidth()
					.padding(horizontal = 12.dp, vertical = 4.dp),
				horizontalArrangement = Arrangement.End
			) {

				Button(
					onClick = { showMainWebApp = true },
					contentPadding = PaddingValues(
						horizontal = 16.dp,
						vertical = 6.dp
					)
				) {
					Text("Open")
				}
			}
		}

		if(dialog?.canSendMessages == false) {
//			NotSendableNotice()
		} else Column {
			// A bot's command menu opens as soon as the draft starts with a
			// slash, listing only what the bot actually supports.
			val commandSuggestions = filterBotCommands(botCommands, input)

			if(commandSuggestions.isNotEmpty()) {
				BotCommandSuggestions(
					modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
					commands = commandSuggestions,
					onPick = ::applyBotCommand
				)
			}

			// The formatting row shows up while a range is selected, so it
			// does not take vertical space from every chat.
			if(!inputSelection.collapsed || inputFormatting.isNotEmpty()) {
				ComposerFormattingBar(
					formatting = inputFormatting,
					selection = inputSelection,
					onToggle = { style -> toggleComposerFormat(style) },
					onEditLink = { showLinkDialog = true },
					onClearFormatting = { clearComposerSelectionFormatting() }
				)
			}

			if(showLinkDialog) {
				ComposerLinkDialog(
					initialUrl = inputFormatting
						.linkAt(inputSelection)
						.orEmpty(),
					onDismiss = { showLinkDialog = false },
					onConfirm = { url -> applyComposerLink(url) }
				)
			}

			if(showSchedulePicker) {
				ScheduleMessageDialog(
					title = "Schedule message",
					onDismiss = { showSchedulePicker = false },
					onSchedule = { scheduling ->
						showSchedulePicker = false
						sendMessage(
							keyboardController = null,
							scheduling = scheduling
						)
					}
				)
			}
			// The composer slides away while recording, leaving a slim
			// bar with the elapsed time and a pause action.
			AnimatedVisibility(
				visible = !isRecording,
				enter = fadeIn() + expandVertically(),
				exit = fadeOut() + shrinkVertically()
			) {
				Column {
					InlineBotResultStrip(
						results = inlineBotResults,
						session = session,
						isLoading = inlineBotLoading,
						sendingId = inlineBotSending,
						onPick = ::sendInlineBotResult
					)

					replyKeyboardOf(messages)?.let { keyboard ->
						ReplyKeyboardBar(
							modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
							keyboard = keyboard,
							onText = ::sendReplyKeyboardText,
							onLocation = { showLocationDialog = true },
							// Sharing the account's number needs contact access
							// that only a phone gives; the action opens the picker
							// that sends a location instead of pretending to work.
							onPhoneNumber = {
								NoticeCenter.error("Phone number sharing is not available in this app")
							},
							onPoll = { showPollDialog = true },
							onWebApp = ::openReplyKeyboardWebApp
						)
					}

					// A recorder that refused to start says so instead of
					// vanishing: the bar used to disappear without a word.
					recordingError?.let { message ->
						Row(
							modifier = Modifier
								.fillMaxWidth()
								.padding(horizontal = 16.dp, vertical = 4.dp),
							verticalAlignment = Alignment.CenterVertically,
							horizontalArrangement = Arrangement.spacedBy(8.dp)
						) {
							Text(
								modifier = Modifier.weight(1f),
								text = message,
								style = MaterialTheme.typography.bodySmall,
								color = MaterialTheme.colorScheme.error
							)

							TextButton(onClick = { dismissRecordingError() }) {
								Text("Dismiss")
							}
						}
					}

					ComposerInputRow(
						input = input,
						inputSelection = inputSelection,
						inputCustomEmojis = inputCustomEmojis,
						inputEmojiData = inputEmojiData,
						inputEmojiAdaptive = inputEmojiAdaptive,
						isSending = isSending,
						canAttach = editingMessage == null,
						hasAttachments = pendingAttachments.isNotEmpty(),
						showAttachmentMenu = showAttachmentMenu,
						showEmojiPicker = showEmojiPicker,
						videoMessageMode = videoMessageMode,
						supportsVideoMessages = mediaRecorder.supportsVideo,
						isRecording = isRecording,
						emojiButtonInteraction = emojiButtonInteraction,
						onAttachmentMenuChange = { expanded ->
							showAttachmentMenu = expanded
						},
						onPickImages = { filePicker.pickImages() },
						onPickFiles = { filePicker.pickFiles() },
						onAddPoll = { showPollDialog = true },
						onAddChecklist = if(session?.supportsChecklistAuthoring == true) {
							{ showChecklistDialog = true }
						} else {
							null
						},
						// Hidden entirely when the device has no location source,
						// since there would be nothing to offer or to turn on.
						onAddLocation = if(isLocationSupported()) {
							{ showLocationDialog = true }
						} else {
							null
						},
						onEmojiAnchorChanged = { anchor -> emojiPickerAnchor.value = anchor },
						onToggleEmojiPicker = {
							showEmojiPicker = !showEmojiPicker
						},
						onEditorFocused = {
							// Typing takes the keyboard's place, so the picker
							// closes instead of stacking above the keyboard.
							showEmojiPicker = false
						},
						onInputChange = { value, selection ->
							updateInput(value, selection)
						},
						onPasteImages = {
							val images = readClipboardImages()

							if(images.isEmpty()) {
								false
							} else {
								addAttachments(images, true)
								true
							}
						},
						onToggleVideoMessageMode = {
							videoMessageMode = !videoMessageMode
						},
						onBeginRecording = { kind ->
							if(
								kind == MediaRecordingKind.VideoNote &&
								settings.circleVideoCamera == CircleVideoCamera.Ask
							) {
								pendingCircleCameraKind = kind
							} else {
								beginRecording(kind)
							}
						},
						onSend = send,
						onSchedule = if(
							editingMessage == null &&
							dialog?.isSavedMessages != true &&
							session?.supportsScheduling == true
						) {
							{ showSchedulePicker = true }
						} else {
							null
						},
						onSendSilently = if(
							editingMessage == null &&
							session?.supportsSilentSend == true
						) {
							{ sendMessage(keyboardController = null, silent = true) }
						} else {
							null
						},
						canUndo = canUndoComposer,
						canRedo = canRedoComposer,
						onUndo = { undoComposer() },
						onRedo = { redoComposer() },
						focusRequester = inputFocusRequester,
						autoFocus = isDesktopPlatform()
					)
				}
			}

			// A circle video message takes over the whole screen while it
			// is recorded; only a voice note keeps this slim bar.
			AnimatedVisibility(
				visible = isRecording && recordingKind == MediaRecordingKind.Voice,
				enter = fadeIn() + expandVertically(),
				exit = fadeOut() + shrinkVertically()
			) {
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.padding(horizontal = 16.dp, vertical = 10.dp),
					verticalAlignment = Alignment.CenterVertically,
					horizontalArrangement = Arrangement.spacedBy(12.dp)
				) {
					val seconds = recordingElapsedMs / 1000L

					Text(
						text = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}",
						color = MaterialTheme.colorScheme.error,
						style = MaterialTheme.typography.titleMedium
					)

					RecordingWaveform(
						modifier = Modifier.weight(1f),
						levels = recordingWaveform,
						color = MaterialTheme.colorScheme.error
					)

					TextButton(onClick = { cancelRecording() }) {
						Text("Cancel")
					}

					FilledIconButton(
						enabled = recordingActive && !isSendingRecording,
						onClick = {
							// Send straight from the recording bar; the
							// review dialog only appears when sending
							// fails and the note has to be retried.
							stopRecording()
							recordedMedia?.let { recorded ->
								sendRecording(recorded)
							}
						}
					) {
						Icon(
							imageVector = send_icon,
							contentDescription = "Send"
						)
					}
				}
			}
		}

		// The emoji, sticker and GIF picker is part of the composer
		// layout on every screen size: it grows the composer instead
		// of floating over the chat and covering it.
		if(isDesktop && session != null) {
			// Desktop floats the picker above the button, so opening it
			// does not resize the whole chat. The panel is composed even
			// while closed: it has to animate out instead of vanishing.
			AnchoredPickerPopup(
				anchor = emojiPickerAnchor.value,
				visible = showEmojiPicker,
				onDismiss = { showEmojiPicker = false }
			) {
				emojiPickerContent(
					Modifier
						.width(380.dp)
						.heightIn(max = 420.dp)
						// The panel keeps its own hover alive, so the
						// pointer moving into it does not close it.
						.hoverable(pickerInteraction)
				)
			}
		} else if(showEmojiPicker && session != null) {
			// On a phone the picker takes half of the window, as in
			// Telegram, instead of a fixed strip at the bottom.
			emojiPickerContent(
				Modifier
					.fillMaxWidth()
					.height(rememberPickerHeight())
			)
		}
	}
}

/**
 * A typing hint is repeated no more often than this: providers drop it after
 * about five seconds, and one request per keystroke is wasteful.
 */
private const val ChatActivityHintIntervalMillis = 3_000L

/**
 * The bar above the composer that says which message is being replied to.
 * It keeps the sender's name, a preview of the quoted message (and the chosen
 * passage, when the reply quotes one) and the replied media as a thumbnail,
 * so the composer shows exactly what is attached to the next send.
 */
@Composable
private fun ReplyBanner(
	message: ChatMessage,
	quote: String?,
	session: AccountSession?,
	onDismiss: () -> Unit
) {
	val media = message.allMedia.firstOrNull()
	val sender = message.senderName?.takeIf { it.isNotBlank() }
		?: if (message.isOutgoing) "yourself" else "message"
	val preview = quote?.takeIf { it.isNotBlank() }
		?: message.text.takeIf { it.isNotBlank() }
		?: replyMediaLabel(message)

	Surface(
		modifier = Modifier
			.fillMaxWidth()
			.padding(horizontal = 8.dp, vertical = 4.dp),
		shape = RoundedCornerShape(12.dp),
		color = MaterialTheme.colorScheme.surfaceContainerHigh
	) {
		Row(
			modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(8.dp)
		) {
			Icon(
				modifier = Modifier.size(20.dp),
				imageVector = reply_icon,
				contentDescription = null,
				tint = MaterialTheme.colorScheme.primary
			)

			if (media != null) {
				Box(
					modifier = Modifier
						.size(36.dp)
						.clip(RoundedCornerShape(6.dp))
				) {
					ReplyMediaThumbnail(media = media, session = session)
				}
			}

			Column(modifier = Modifier.weight(1f)) {
				Text(
					text = "Reply to $sender",
					style = MaterialTheme.typography.labelLarge,
					fontWeight = FontWeight.SemiBold,
					color = MaterialTheme.colorScheme.primary,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)

				Text(
					text = preview.replace('\n', ' ').trim(),
					style = MaterialTheme.typography.bodySmall,
					color = MaterialTheme.colorScheme.secondary,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)
			}

			IconButton(
				modifier = Modifier.size(32.dp),
				onClick = onDismiss
			) {
				Icon(
					modifier = Modifier.size(18.dp),
					imageVector = close_icon,
					contentDescription = "Cancel reply",
					tint = MaterialTheme.colorScheme.secondary
				)
			}
		}
	}
}

/** Names a media-only message the way the chat row does. */
private fun replyMediaLabel(message: ChatMessage): String {
	val kinds = message.allMedia.map { media -> media.kind }.distinct()

	return when {
		message.allMedia.size > 1 -> "${message.allMedia.size} attachments"
		kinds.singleOrNull() == MessageMediaKind.Photo -> "Photo"
		kinds.singleOrNull() == MessageMediaKind.Video -> "Video"
		kinds.singleOrNull() == MessageMediaKind.Animation -> "GIF"
		kinds.singleOrNull() == MessageMediaKind.VoiceNote -> "Voice message"
		kinds.singleOrNull() == MessageMediaKind.VideoNote -> "Video message"
		kinds.singleOrNull() == MessageMediaKind.Sticker -> "Sticker"
		kinds.singleOrNull() == MessageMediaKind.Audio -> "Audio"
		kinds.singleOrNull() == MessageMediaKind.File -> "File"
		else -> "Message"
	}
}
package com.mrboomdev.scrollix.features.dialog

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mrboomdev.scrollix.data.model.ChatTopic
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.DialogScrollPositionStore
import com.mrboomdev.scrollix.data.storage.currentTimeMillis
import com.mrboomdev.scrollix.features.dialog.composer.VideoNoteRecordingOverlay
import com.mrboomdev.scrollix.features.dialog.message.MessageActionOverlayHost
import com.mrboomdev.scrollix.features.dialog.search.DialogSearchBar
import com.mrboomdev.scrollix.features.dialog.viewmodel.*
import com.mrboomdev.scrollix.features.home.EmojiStatusIcon
import com.mrboomdev.scrollix.isTwoPaneLayout
import com.mrboomdev.scrollix.openDialer
import com.mrboomdev.scrollix.platform.PlatformBackHandler
import com.mrboomdev.scrollix.platform.files.rememberFilePicker
import com.mrboomdev.scrollix.platform.media.MediaRecordingKind
import com.mrboomdev.scrollix.platform.media.rememberMediaRecorder
import com.mrboomdev.scrollix.screenBlur
import com.mrboomdev.scrollix.ui.AdaptiveLayoutSize
import com.mrboomdev.scrollix.ui.components.AvatarImage
import com.mrboomdev.scrollix.ui.components.SavedMessagesAvatar
import com.mrboomdev.scrollix.ui.currentAdaptiveLayoutInfo
import com.mrboomdev.scrollix.ui.icons.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The chat screen: header, banners, search, message list, composer and every
 * dialog the chat opens. Its state and every mutation live in
 * [DialogScreenViewModel]; this file only lays them out and forwards gestures.
 */
@Composable
internal fun DialogScreen(
    accountId: String,
    providerDialogId: String,
    initialMessageId: Long? = null,
    onOpenProfile: () -> Unit = {},
    onOpenUserProfile: (Long) -> Unit = {},
    onOpenHashtag: (String) -> Unit = {},
    /** Opens another chat of this account, e.g. the source of a forward. */
    onOpenDialog: (String) -> Unit = {},
    /** Opens a channel post's discussion on the comments screen. */
    onOpenComments: (messageId: Long) -> Unit = {},
    /** Opens the management screen of a group or channel. */
    onManageChat: (() -> Unit)? = null,
    onBack: () -> Unit
) {
    val topicSelectionKey = "$accountId:$providerDialogId"

    // The last topic this chat was left in survives a reopen, exactly like a
    // chat's scroll position. 0 means the chat itself.
    var activeTopicId by remember(topicSelectionKey) {
        mutableLongStateOf(
            AppSettingsStore.state.value.forumTopicSelection[topicSelectionKey] ?: 0L
        )
    }

    // One view model per thread: the history window, draft, paging and queued
    // sends of a topic must never be shared with the chat or another topic.
    val viewModel: DialogScreenViewModel = viewModel(
        key = "$topicSelectionKey:$activeTopicId"
    ) {
        DialogScreenViewModel(
            accountId = accountId,
            providerDialogId = providerDialogId,
            threadId = activeTopicId
        )
    }

    val isTwoPaneWindow = isTwoPaneLayout()

    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val mediaRecorder = rememberMediaRecorder()
    val filePicker = rememberFilePicker(
        onImagesPicked = { picked -> viewModel.addAttachments(picked, asPhoto = true) },
        onFilesPicked = { picked -> viewModel.addAttachments(picked, asPhoto = false) }
    )

    val composerInset = with(LocalDensity.current) { viewModel.composerHeightPx.toDp() }

    // Read before imePadding() consumes the inset: the message list needs to
    // know when the keyboard takes the viewport, not how much padding the
    // column already applied.
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
    val emojiPickerAnchor = remember { mutableStateOf<Rect?>(null) }
    val emojiButtonInteraction = remember { MutableInteractionSource() }

	val layoutInfo = currentAdaptiveLayoutInfo()
    val isMobileLayout = layoutInfo.size < AdaptiveLayoutSize.EXPANDED

    LaunchedEffect(viewModel) {
        viewModel.begin()
    }

    // Leaving the screen must not leave the microphone running.
    DisposableEffect(viewModel) {
        onDispose { viewModel.cancelRecording() }
    }

    // Navigation is frozen for the whole recording.
    PlatformBackHandler(enabled = viewModel.isRecording) {
        // Consume back while a note is being recorded.
    }

    // The message context overlay owns back while it is open.
    PlatformBackHandler(enabled = viewModel.actionMenuMessage != null) {
        viewModel.actionMenuMessage = null
    }

    // Starting is deferred by a frame (and a short pause for video) so the
    // circular preview has attached its surface before MediaRecorder prepares
    // the camera. Without it the preview would stay black.
    LaunchedEffect(viewModel.isRecording, viewModel.recordingKind) {
        if (!viewModel.isRecording) return@LaunchedEffect
        if (viewModel.recordingKind == MediaRecordingKind.VideoNote) withFrameNanos { }
        viewModel.startRecording(mediaRecorder)
    }

    val messageListState = rememberDialogMessageListState(
        providerDialogId = viewModel.scrollPositionKey,
        history = viewModel.history,
        displayMessages = viewModel.displayMessages,
        initialMessageId = if (viewModel.isTopic) null else initialMessageId,
        unreadAnchorMessageId = viewModel.unreadAnchorMessageId,
        // The dialog list can arrive after the cached history: the provider
        // count keeps the first landing from settling at the bottom until
        // the boundary is resolved. A topic counts its own unread messages;
        // it opens at the newest row and marks what the reader reaches.
        unreadAtOpen = if (viewModel.isTopic) {
            0
        } else {
            viewModel.unreadAtOpen ?: viewModel.dialog?.unreadCount
        },
        savedPosition = remember(accountId, viewModel.scrollPositionKey) {
            DialogScrollPositionStore.get(accountId, viewModel.scrollPositionKey)
        },
        trackPosition = viewModel.searchQuery.text.isBlank(),
        loadOlder = { viewModel.loadOlderMessages() },
        loadBeginning = { viewModel.loadBeginning() },
        loadUntilLoaded = { messageId -> viewModel.loadUntilLoaded(messageId) },
        loadAround = { messageId -> viewModel.loadAround(messageId) },
        loadLatest = { viewModel.loadLatest() },
        loadNewer = { viewModel.loadNewerMessages() },
        onPositionChanged = { position ->
            DialogScrollPositionStore.save(accountId, viewModel.scrollPositionKey, position)
        },
        onError = { throwable -> viewModel.reportError(throwable) }
    )

    // A jump can arrive on an already open chat: shared media opens the same
    // dialog with a new target, and the list state survives because the chat
    // id did not change. Without this the new target was ignored and the
    // reader stayed where they were.
    LaunchedEffect(initialMessageId) {
        val target = initialMessageId ?: return@LaunchedEffect
        if (!messageListState.isReady) return@LaunchedEffect

        viewModel.scrollRequest = ScrollRequest.Message(target)
    }

    // Search results and history have different item counts and keys. Sharing
    // one LazyListState applied the history index to the search list and vice
    // versa, which is what made switching modes jump.
    val searchListState = rememberLazyListState()
    val listState = if (viewModel.searchQuery.text.isBlank()) {
        messageListState.listState
    } else {
        searchListState
    }

    // All scrolling intents go through one queue. Waiting for the search field
    // to be cleared guarantees that the LazyColumn already shows the full
    // history again before a jump starts animating.
    //
    // The jump runs in the screen scope on purpose: clearing the request
    // restarts this effect, and a restart cancels its body — which would stop
    // the jump animation on its first frame and make the buttons do nothing.
    LaunchedEffect(viewModel.scrollRequest, viewModel.searchQuery.text) {
        if (viewModel.searchQuery.text.isNotBlank()) return@LaunchedEffect

        val request = viewModel.takeScrollRequest() ?: return@LaunchedEffect

        scope.launch {
            when (request) {
                is ScrollRequest.Message -> {
                    if (messageListState.jumpToMessage(request.messageId)) {
                        // The reader has to see where the jump landed: the row
                        // flashes once on arrival, then fades out.
                        viewModel.flashMessage(request.messageId)
                        delay(MessageFlashDurationMillis)
                        viewModel.clearFlash(request.messageId)
                    } else {
                        viewModel.error = "Couldn't load the message"
                    }
                }

                ScrollRequest.Latest -> messageListState.jumpToLatest()
                ScrollRequest.First -> {
                    messageListState.jumpToFirstMessage()

                    // One extra page is fetched silently, so the retained tail
                    // is already closer by the time the user scrolls into the
                    // seam.
                    viewModel.loadNewerMessages()
                }
            }
        }
    }

    with(viewModel) {
        // The live-location banner must disappear when the share expires, so
        // the clock that gates it keeps ticking while the chat is open.
        var liveClock by remember { mutableLongStateOf(currentTimeMillis()) }

        // Forum chats keep their topics on screen all the time, on every
        // window size: the rail is the primary way to move between them.
        var forumTopics by remember(providerDialogId) {
            mutableStateOf<List<ChatTopic>>(emptyList())
        }
        var isForumLoading by remember(providerDialogId) { mutableStateOf(false) }
        var activeForumTopic by remember(providerDialogId) {
            mutableStateOf<ChatTopic?>(null)
        }
        // A channel with direct messages is a monoforum: its conversations
        // live in topics, but TDLib reports it as a plain channel and not as
        // a "forum" chat. Probing the topic list once tells the screen which
        // kind it opened, so the rail and its button are not tied to isForum.
        var topicsSupported by remember(providerDialogId) {
            mutableStateOf(dialog?.isForum == true)
        }
        val forumTopicKey = "$accountId:$providerDialogId"

        // The rail is the only place that shows a topic's unread counter, so
        // the list has to be re-read when the chat's counter changes: a new
        // message in any topic raises it, reading a topic lowers it again.
        LaunchedEffect(dialog?.isForum, dialog?.kind, dialog?.unreadCount, session) {
            val currentSession = session ?: return@LaunchedEffect
            val isForum = dialog?.isForum == true
            val canBeMonoforum = dialog?.kind == DialogKind.Channel

            if (!isForum && !canBeMonoforum) return@LaunchedEffect

            isForumLoading = true
            currentSession.loadTopics(providerDialogId)
                .onSuccess { topics ->
                    // A channel without direct messages answers with an empty
                    // list; the probe must not grow a Topics button there.
                    if (!isForum && topics.isEmpty()) return@onSuccess

                    topicsSupported = true
                    forumTopics = topics

                    val stored = AppSettingsStore.state.value
                        .forumTopicSelection[forumTopicKey]

                    // The active topic is already the one this screen is
                    // scoped to; a fresh chat falls back to the stored or the
                    // most recently active topic.
                    val chosen = topics.firstOrNull { topic ->
                        topic.id == activeTopicId
                    } ?: topics.firstOrNull { topic ->
                        topic.id == stored
                    } ?: topics.maxByOrNull { topic ->
                        topic.lastMessageTimestamp
                    } ?: topics.firstOrNull()

                    activeForumTopic = chosen

                    if (chosen != null && chosen.id != activeTopicId) {
                        activeTopicId = chosen.id
                        AppSettingsStore.update { current ->
                            current.copy(
                                forumTopicSelection = current.forumTopicSelection +
                                    (forumTopicKey to chosen.id)
                            )
                        }
                    }
                }
                .onFailure { failure ->
                    if (isForum) viewModel.reportError(failure)
                }

            isForumLoading = false
        }

        LaunchedEffect(Unit) {
            while (true) {
                delay(30_000)
                liveClock = currentTimeMillis()
            }
        }

        // A circle video message owns the whole screen while it is recorded,
        // exactly like the message menu does.
        val isVideoNoteRecording =
            isRecording && recordingKind == MediaRecordingKind.VideoNote

        // The chat falls out of focus while the overlay is open. The overlay is
        // a sibling of this column, so the selected bubble stays sharp.
        val actionBlur by animateDpAsState(
            targetValue = if (actionMenuMessage != null || isVideoNoteRecording) {
                24.dp
            } else {
                0.dp
            },
            animationSpec = tween(220),
            label = "messageActionBlur"
        )

        Box(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
				.fillMaxSize()
				.screenBlur(actionBlur)
				.windowInsetsPadding(
					WindowInsets.safeDrawing.only(
						WindowInsetsSides.Top + WindowInsetsSides.Horizontal
					)
				)
				.imePadding()
        ) {
            if (topicsSupported) {
                ForumTopicRail(
					modifier = if(layoutInfo.isTwoPane) {
						Modifier
							.background(MaterialTheme.colorScheme.outlineVariant)
							.padding(start = 1.dp)
							.background(MaterialTheme.colorScheme.surface)
					} else Modifier,

                    topics = forumTopics,
                    activeTopicId = activeForumTopic?.id,
                    isLoading = isForumLoading,
                    session = session,

                    onSelect = { topic ->
                        activeForumTopic = topic
                        activeTopicId = topic.id
                        AppSettingsStore.update { current ->
                            current.copy(
                                forumTopicSelection = current.forumTopicSelection +
                                    (forumTopicKey to topic.id)
                            )
                        }
                    },

                    onManage = {
						showTopics = true
					}
                )
            }

        Column(
            modifier = Modifier
				.weight(1f)
				.fillMaxHeight()
        ) {
            // Search owns the top of the screen: the header and the pins
            // would compete with the results for the little vertical space a
            // phone has, so they step aside while it is open.
            if (!searchOpen) {
                DialogHeader(
                    accountId = accountId,
                    providerDialogId = providerDialogId,
                    isTwoPaneWindow = isTwoPaneWindow,
                    isMobileLayout = isMobileLayout,
                    onOpenProfile = onOpenProfile,
                    onManageChat = onManageChat,
                    onBack = onBack,
                    topicTitle = activeForumTopic
                        ?.takeIf { activeTopicId != 0L }
                        ?.title,
                    ui = viewModel
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)

                activeLiveLocation(liveClock)?.let { liveMessage ->
                    LiveLocationBanner(
                        onOpen = {
                            searchOpen = false
                            searchQuery.clearText()
                            scrollRequest = ScrollRequest.Message(liveMessage.messageId)
                        },
                        onStop = { stopLiveLocation(liveMessage.messageId) }
                    )
                }

                // A chat pin is not a pin of the topic that is open.
                dialog?.pinnedMessageId?.takeIf { activeTopicId == 0L }?.let { pinnedId ->
                    PinnedMessageBanner(
                        preview = pinnedPreview,
                        customEmojis = pinnedMessage?.customEmojis.orEmpty(),
                        customEmojiData = customEmojiData,
                        customEmojiAdaptive = customEmojiAdaptive,
                        onOpen = {
                            searchOpen = false
                            searchQuery.clearText()
                            scrollRequest = ScrollRequest.Message(pinnedId)
                        },
                        onUnpin = { showUnpinConfirmation = true }
                    )
                }
            }

            DialogSearchBar(
                ui = viewModel,
                onOpenFilters = { showSearchFilters = true }
            )

            // Translating a chat fans out into one request per message; the
            // row shows how far it got and lets the user stop early.
            translationProgress?.takeIf { isTranslatingChat }?.let { progress ->
                Row(
                    modifier = Modifier
						.fillMaxWidth()
						.padding(horizontal = 16.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        modifier = Modifier.weight(1f),
                        text = "Translating ${progress.done} of ${progress.total}…",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )

                    TextButton(onClick = { cancelChatTranslation() }) {
                        Text("Cancel")
                    }
                }
            }

            Box(
                modifier = Modifier
					.fillMaxWidth()
					.weight(1f)
            ) {
                DialogChatBackground(
                    wallpaper = dialog?.wallpaper,
                    wallpaperImage = wallpaperImage,
                    wallpaperPending = wallpaperPending,
                    appWallpaper = appWallpaper
                )

                Column(Modifier.fillMaxSize()) {
                    AnimatedVisibility(visible = selectedMessageIds.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                modifier = Modifier.weight(1f),
                                text = "$selectedMessageCount selected",
                                style = MaterialTheme.typography.bodyMedium
                            )

                            if (selectionCopyText.isNotEmpty()) {
                                TextButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(selectionCopyText))
                                        selectedMessageIds = emptySet()
                                    }
                                ) {
                                    Text("Copy")
                                }
                            }

                            if (canForwardSelection) {
                                TextButton(
                                    onClick = {
                                        openForwardPicker(selectedMessageIds.toLongArray())
                                    }
                                ) {
                                    Text("Forward")
                                }
                            }

                            if (canDeleteSelection) {
                                TextButton(
                                    onClick = { requestDelete(selectedMessageIds.toLongArray()) }
                                ) {
                                    Text("Delete")
                                }
                            }

                            IconButton(onClick = { selectedMessageIds = emptySet() }) {
                                Icon(
                                    imageVector = close_icon,
                                    contentDescription = "Cancel selection"
                                )
                            }
                        }
                    }

                    DialogMessageArea(
                        ui = viewModel,
                        providerDialogId = providerDialogId,
                        showTopicRail = topicsSupported,
                        onOpenUserProfile = onOpenUserProfile,
                        onOpenHashtag = onOpenHashtag,
                        onOpenDialog = onOpenDialog,
                        session = session,
                        history = history,
                        messages = messages,
                        dialog = dialog,
                        settings = settings,
                        scope = scope,
                        searchQuery = searchQuery,
                        imeBottom = imeBottom,
                        composerInset = composerInset,
                        messageListState = messageListState,
                        listState = listState,
                        threadRailItems = threadRailItems,
                        messagesById = messagesById,
                        gapRowId = gapRowId,
                        isMobileLayout = isMobileLayout,
                        doubleTapReaction = doubleTapReaction,
                        visibleMessages = visibleMessages,
                        onRequestDelete = viewModel::requestDelete,
                        onPinMessage = viewModel::pinMessage,
                        onApplyReaction = viewModel::applyMessageReaction,
                        onCancelPendingMessage = viewModel::cancelPendingMessage,
                        onOpenActionMenu = { message, bounds ->
                            actionMenuMessage = message
                            actionMenuAnchor = bounds
                        },
                        composer = {
                            DialogComposer(
                                ui = viewModel,
                                providerDialogId = providerDialogId,
                                session = session,
                                allSessions = allSessions,
                                dialog = dialog,
                                scope = scope,
                                mediaRecorder = mediaRecorder,
                                filePicker = filePicker,
                                emojiPickerAnchor = emojiPickerAnchor,
                                emojiButtonInteraction = emojiButtonInteraction,
                                insertIntoComposer = viewModel::insertIntoComposer,
                                addAttachments = viewModel::addAttachments,
                                stopRecording = viewModel::stopRecording,
                                cancelRecording = viewModel::cancelRecording,
                                beginRecording = viewModel::beginRecording,
                                send = { viewModel.sendMessage(keyboardController) },
                                sendRecording = viewModel::sendRecordedMedia
                            )
                        }
                    )
                }
            }
        }
        }

            if (isVideoNoteRecording) {
                VideoNoteRecordingOverlay(
                    controller = mediaRecorder,
                    elapsedMs = recordingElapsedMs,
                    waveform = recordingWaveform,
                    isActive = recordingActive,
                    isSending = isSendingRecording,
                    canSwitchCamera = mediaRecorder.canSwitchCamera,
                    onSwitchCamera = { mediaRecorder.switchCamera() },
                    onCancel = { cancelRecording() },
                    onSend = {
                        stopRecording()
                        recordedMedia?.let { recorded -> sendRecordedMedia(recorded) }
                    }
                )
            }

            MessageActionOverlayHost(
                ui = viewModel,
                message = actionMenuMessage,
                anchor = actionMenuAnchor,
                dialog = dialog,
                session = session,
                settings = settings
            )
        }

        DialogChatOverlays(
            ui = viewModel,
            providerDialogId = providerDialogId,
            isMobileLayout = isMobileLayout,
            mediaRecorder = mediaRecorder,
            filePicker = filePicker,
            onOpenComments = onOpenComments,
            onOpenTopic = { topicId ->
                activeForumTopic = forumTopics.firstOrNull { topic -> topic.id == topicId }
                activeTopicId = topicId
            },
            onSend = { viewModel.sendMessage(keyboardController) }
        )
    }
}

@Composable
private fun DialogHeader(
    accountId: String,
    providerDialogId: String,
    isTwoPaneWindow: Boolean,
    isMobileLayout: Boolean,
    onOpenProfile: () -> Unit,
    onManageChat: (() -> Unit)? = null,
    onBack: () -> Unit,
    /** Title of the open topic; the header shows it instead of the chat. */
    topicTitle: String? = null,
    ui: DialogScreenViewModel
) = with(ui) {
    Row(
        modifier = Modifier
            .clickable(onClick = onOpenProfile)
            .fillMaxWidth()
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!isTwoPaneWindow) {
            IconButton(onClick = { if (!isRecording) onBack() }) {
                Icon(
                    tint = MaterialTheme.colorScheme.secondary,
                    imageVector = arrow_back_icon,
                    contentDescription = "Back"
                )
            }
        }

        if (dialog?.isSavedMessages == true) {
            SavedMessagesAvatar(size = 40.dp)
        } else {
            AvatarImage(
				modifier = Modifier.size(40.dp),
                avatar = dialog?.avatar ?: com.mrboomdev.scrollix.data.model.Avatar.fromName(
                    dialog?.title ?: "Dialog"
                )
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    modifier = Modifier.weight(1f, fill = false),
                    text = topicTitle ?: dialog?.title ?: "Dialog",
                    style = MaterialTheme.typography.titleMedium,
                    lineHeight = MaterialTheme.typography.titleMedium.fontSize,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (dialog?.isVerified == true) {
                    Icon(
                        modifier = Modifier
                            .padding(start = 4.dp)
                            .size(16.dp),
                        tint = MaterialTheme.colorScheme.primary,
                        imageVector = verified_icon,
                        contentDescription = "Verified"
                    )
                }

                dialog?.emojiStatusId?.let { emojiId ->
                    EmojiStatusIcon(
                        modifier = Modifier.padding(start = 4.dp),
                        emojiId = emojiId,
                        session = session
                    )
                }
            }

            headerStatus?.let { status ->
                Text(
                    text = status.text,
                    style = MaterialTheme.typography.bodyMedium,
                    lineHeight = MaterialTheme.typography.bodyMedium.fontSize,
                    color = if (status.accent) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.secondary
                    }
                )
            }
        }

        IconButton(
            onClick = {
                searchOpen = !searchOpen

                if (!searchOpen) {
                    searchQuery.clearText()
                }
            }
        ) {
            Icon(
                tint = MaterialTheme.colorScheme.secondary,
                imageVector = search_icon,
                contentDescription = "Search in chat"
            )
        }

        val callNumber = dialog?.phoneNumber

        // Saved Messages carries the user's own number, but it is not a chat
        // that can be called.
        if (
            isMobileLayout &&
            !com.mrboomdev.scrollix.isDesktopPlatform() &&
            dialog?.isSavedMessages != true &&
            dialog?.kind == com.mrboomdev.scrollix.data.model.DialogKind.Direct &&
            !callNumber.isNullOrBlank()
        ) {
            IconButton(onClick = { openDialer(callNumber) }) {
                Icon(
                    tint = MaterialTheme.colorScheme.secondary,
                    imageVector = call_icon,
                    contentDescription = "Call"
                )
            }
        }

        Box {
            IconButton(onClick = { showMoreMenu = true }) {
                Icon(
                    tint = MaterialTheme.colorScheme.secondary,
                    imageVector = more_vertical_icon,
                    contentDescription = "Chat options"
                )
            }

            DropdownMenu(
                expanded = showMoreMenu,
                onDismissRequest = { showMoreMenu = false },
                shape = MaterialTheme.shapes.extraLarge
            ) {
                DropdownMenuItem(
					leadingIcon = {
						Icon(
							modifier = Modifier.rotate(180f),
							imageVector = arrow_downward_icon,
							contentDescription = null
						)
					},
                    text = { Text("Scroll to first message") },
                    onClick = {
                        showMoreMenu = false
                        scrollRequest = ScrollRequest.First
                    }
                )

                if (session?.supportsScheduling == true && dialog?.isSavedMessages != true) {
                    DropdownMenuItem(
						leadingIcon = {
							Icon(
								imageVector = schedule_icon,
								contentDescription = null
							)
						},
                        text = { Text("Scheduled messages") },
                        onClick = {
                            showMoreMenu = false
                            showScheduledMessages = true
                        }
                    )
                }

                if (session?.supportsTranslation == true) {
                    DropdownMenuItem(
						leadingIcon = {
							Icon(
								imageVector = translate_icon,
								contentDescription = null
							)
						},
                        text = { Text("Translate chat") },
                        onClick = {
                            showMoreMenu = false
                            showTranslationLanguage = true
                        }
                    )
                }

                if (hasTranslations) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (allTranslationsHidden) {
                                    "Show translations"
                                } else {
                                    "Hide translations"
                                }
                            )
                        },
                        onClick = {
                            showMoreMenu = false
                            setTranslationsVisible(allTranslationsHidden)
                        }
                    )
                }

				if (canSetAutoDelete(dialog, session?.supportsMessageAutoDelete == true)) {
					DropdownMenuItem(
						leadingIcon = {
							Icon(
								imageVector = auto_delete_icon,
								contentDescription = null
							)
						},
						text = { Text("Auto-delete messages") },
						onClick = {
							showMoreMenu = false
							showAutoDeleteTime = true
						}
					)
				}

                if (
                    onManageChat != null &&
                    session?.supportsChatManagement == true &&
                    (
                        dialog?.kind == com.mrboomdev.scrollix.data.model.DialogKind.Group ||
                            dialog?.kind == com.mrboomdev.scrollix.data.model.DialogKind.Channel
                        )
                ) {
                    DropdownMenuItem(
                        text = { Text("Manage group") },
                        onClick = {
                            showMoreMenu = false
                            onManageChat()
                        }
                    )
                }
            }
        }
    }
}
/** How long a jumped-to row stays marked, a little past its fade-out. */
private const val MessageFlashDurationMillis = 2_200L
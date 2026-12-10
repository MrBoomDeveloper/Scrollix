package com.mrboomdev.scrollix.features.dialog

import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.model.MessageHistory
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.model.MessageReactionOption
import com.mrboomdev.scrollix.data.model.MessageSendState
import com.mrboomdev.scrollix.data.model.UndiscoveredMessagesMessageId
import com.mrboomdev.scrollix.data.outbox.OutboxManager
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.data.storage.AppSettings
import com.mrboomdev.scrollix.features.dialog.bots.pressBotButton
import com.mrboomdev.scrollix.features.dialog.media.ChatAnimationPreview
import com.mrboomdev.scrollix.features.dialog.media.ChatSticker
import com.mrboomdev.scrollix.features.dialog.media.ChatVideoPreview
import com.mrboomdev.scrollix.features.dialog.media.MessageGallery
import com.mrboomdev.scrollix.features.dialog.message.MessageBubble
import com.mrboomdev.scrollix.features.dialog.message.MessageBubbleConnection
import com.mrboomdev.scrollix.features.dialog.message.MessageChecklistCard
import com.mrboomdev.scrollix.features.dialog.message.MessageDatePill
import com.mrboomdev.scrollix.features.dialog.message.StickyMessageDatePill
import com.mrboomdev.scrollix.features.dialog.message.MessageFileCard
import com.mrboomdev.scrollix.features.dialog.message.ReplyMediaThumbnail
import com.mrboomdev.scrollix.features.dialog.message.messageDate
import com.mrboomdev.scrollix.features.dialog.viewmodel.DialogScreenViewModel
import com.mrboomdev.scrollix.features.dialog.viewmodel.loadGapPages
import com.mrboomdev.scrollix.features.dialog.viewmodel.markSeenThrough
import com.mrboomdev.scrollix.features.dialog.viewmodel.messageLink
import com.mrboomdev.scrollix.features.dialog.viewmodel.openForwardPicker
import com.mrboomdev.scrollix.features.dialog.viewmodel.startEditing
import com.mrboomdev.scrollix.features.dialog.viewmodel.toggleTranslation
import com.mrboomdev.scrollix.features.home.key
import com.mrboomdev.scrollix.systemReduceMotion
import com.mrboomdev.scrollix.ui.components.EmptyState
import com.mrboomdev.scrollix.ui.components.MediaViewer
import com.mrboomdev.scrollix.ui.components.SkeletonList
import com.mrboomdev.scrollix.ui.icons.chat_bubble_icon

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.input.key.key
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.input.TextFieldState
import kotlinx.coroutines.CoroutineScope

@Composable
internal fun ColumnScope.DialogMessageArea(
    ui: DialogScreenViewModel,
    providerDialogId: String,
    onOpenUserProfile: (Long) -> Unit,
    onOpenHashtag: (String) -> Unit,
    /** Opens another chat of the same account, e.g. a forward's source. */
    onOpenDialog: (String) -> Unit,
    session: AccountSession?,
    history: MessageHistory,
    messages: List<ChatMessage>,
    dialog: Dialog?,
    settings: AppSettings,
    scope: CoroutineScope,
    searchQuery: TextFieldState,
    /** Height of the keyboard at the screen level, before imePadding(). */
    imeBottom: Int,
    composerInset: Dp,
    messageListState: DialogMessageListState,
    listState: LazyListState,
    threadRailItems: List<ChatMessage>,
    messagesById: Map<Long, ChatMessage>,
    gapRowId: String?,
    isMobileLayout: Boolean,
    doubleTapReaction: MessageReactionOption?,
    visibleMessages: List<ChatMessage>,
    /** Forums and channel direct messages show their topics in a rail. */
    showTopicRail: Boolean = false,
    onRequestDelete: (LongArray) -> Unit,
    onPinMessage: (ChatMessage, Boolean) -> Unit,
    onApplyReaction: (ChatMessage, MessageReactionOption) -> Unit,
    onCancelPendingMessage: (Long) -> Unit,
    /** Opens the full-screen context overlay at the bubble's window bounds. */
    onOpenActionMenu: (ChatMessage, Rect) -> Unit,
    composer: @Composable BoxScope.() -> Unit = {},
) = with(ui) {
    // The cached window stays readable without a connection; the banner
    // disappears on its own once the session reports it is back online.
    if (!isConnected && messages.isNotEmpty()) {
        OfflineMessagesBanner()
    }

    val clipboard = LocalClipboardManager.current

    // Reading progress follows the scroll: the last row on screen is the
    // furthest message the reader has actually seen. Search results are not
    // history, so they never advance the read position.
    val lastVisibleMessageId by remember(listState, visibleMessages) {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()
                ?: return@derivedStateOf null

            visibleMessages.getOrNull(last.index)?.messageId
        }
    }

    LaunchedEffect(lastVisibleMessageId, searchQuery.text.isBlank()) {
        val messageId = lastVisibleMessageId ?: return@LaunchedEffect
        if (searchQuery.text.isNotBlank()) return@LaunchedEffect

        markSeenThrough(messageId)
    }

    // Search results and the history share the bubbles; the query is only
    // marked while the search list is on screen.
    val highlightQuery = searchQuery.text.toString()
        .trim()
        .takeIf { query -> query.isNotEmpty() }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    // The gap fills itself before it becomes visible: within
                    // roughly one screen of the boundary the next pages load
                    // by themselves, so the user never taps a row or waits.
                    var gapError by remember(providerDialogId) {
                        mutableStateOf<String?>(null)
                    }

                    val requestGap: suspend () -> Unit = {
                        if (!isLoadingGap) {
                            isLoadingGap = true
                            gapError = null

                            try {
                                loadGapPages(providerDialogId)
                                    .exceptionOrNull()
                                    ?.let { error ->
                                        gapError = error.message ?: "Failed to load messages"
                                    }
                            } finally {
                                isLoadingGap = false
                            }
                        }
                    }

                    LaunchedEffect(
                        providerDialogId,
                        history.hasUnloadedGap,
                        visibleMessages.size,
                        messageListState.isReady,
                        gapRowId
                    ) {
                        val gapIndex = visibleMessages.lastIndex
                        if (
                            !history.hasUnloadedGap ||
                            !messageListState.isReady ||
                            gapIndex < 0 ||
                            // Search results are a different list; paging the
                            // history behind them would be wasted requests.
                            searchQuery.text.isNotBlank()
                        ) {
                            return@LaunchedEffect
                        }

                        snapshotFlow {
                            val lastVisible = listState.layoutInfo.visibleItemsInfo
                                .lastOrNull()
                                ?.index
                                ?: return@snapshotFlow false

                            DialogViewportRules.shouldPrefetchGap(lastVisible, gapIndex)
                        }
                            .distinctUntilChanged()
                            .collect { near ->
                                if (near) requestGap()
                            }
                    }

                    // The composer reports its height on its first layout, and
                    // that height is the list's bottom padding. Revealing the
                    // history before the inset is known lays it out against the
                    // window edge and then snaps every message up once the real
                    // padding arrives; the skeleton covers that one frame.
                    var isComposerMeasured by remember(providerDialogId) {
                        mutableStateOf(composerInset > 0.dp)
                    }

                    LaunchedEffect(composerInset) {
                        if (composerInset > 0.dp) isComposerMeasured = true
                    }

                    // The rows are revealed one frame after the list has landed
                    // on its restored row. Composing the list first, scrolling it
                    // on the next pass, and decoding its media afterwards is
                    // what showed messages flying across the screen for the
                    // first half second of a newly opened dialog.
                    var isListRevealed by remember(providerDialogId) {
                        mutableStateOf(false)
                    }

                    LaunchedEffect(
                        providerDialogId,
                        messageListState.isReady,
                        isComposerMeasured,
                        history.isLoadingInitial
                    ) {
                        if (!messageListState.isReady) return@LaunchedEffect
                        if (!isComposerMeasured || history.isLoadingInitial) {
                            return@LaunchedEffect
                        }

                        withFrameNanos { }
                        withFrameNanos { }
                        isListRevealed = true

                        // A restored bottom only carries an approximate offset:
                        // the list was created before its rows and the composer
                        // inset were measured, so it could sit a row height
                        // above the newest message. Pin it before tracking
                        // starts, otherwise that wrong anchor is saved back.
                        if (messageListState.startsAtBottom) {
                            messageListState.requestBottomPin()
                            withFrameNanos { }
                        }

                        // Only now is the anchor on screen for real. Every
                        // saved position before this frame was a guess of the
                        // landing, which reopened the chat elsewhere.
                        messageListState.enablePositionTracking()
                    }

                    // Rows that belong at the bottom are pinned there before
                    // layout, never after it. A scroll applied a frame later is
                    // what made a freshly opened chat jump, and an index-only
                    // scroll left the newest message alone at the top of the
                    // viewport after a jump to the newest one.
                    var handledPinRequest by remember(providerDialogId) { mutableStateOf(0) }

                    // Read in composition so a queued landing always triggers
                    // a pass, even when nothing else changed.
                    val pinRequest = messageListState.bottomPinRequest

                    // Read in composition for the same reason: a landing that
                    // waited for the finger to leave the list must be applied
                    // by the pass that follows the gesture.
                    val isScrolling = listState.isScrollInProgress

                    // The reader's own last position decides whether the
                    // keyboard may carry the list with it. Only a finished
                    // scroll updates it: collapsing the viewport flips
                    // canScrollForward too, and that must not be mistaken for
                    // the reader moving away from the newest message.
                    var followNewest by remember(providerDialogId) {
                        mutableStateOf(true)
                    }

                    LaunchedEffect(listState) {
                        snapshotFlow { listState.isScrollInProgress }
                            .collect { scrolling ->
                                if (!scrolling) {
                                    followNewest = !listState.canScrollForward
                                }
                            }
                    }

                    // The topic rail appears next to the list after the topics
                    // load. That narrows the bubbles and makes their text
                    // reflow, which pushes the newest row out of view even
                    // though the reader was resting on it. Re-pin the bottom
                    // when the width changes, but only for a reader who was
                    // already following the newest row.
                    LaunchedEffect(listState) {
                        var previousWidth = 0

                        snapshotFlow { listState.layoutInfo.viewportSize.width }
                            .distinctUntilChanged()
                            .collect { width ->
                                val changed = previousWidth != 0 && width != previousWidth
                                previousWidth = width

                                if (!changed || !followNewest) return@collect
                                if (listState.layoutInfo.visibleItemsInfo.isEmpty()) return@collect

                                messageListState.requestBottomPin()
                            }
                    }

                    var previousImeBottom by remember { mutableIntStateOf(0) }

                    LaunchedEffect(imeBottom) {
                        val opened = imeBottom > 0 && previousImeBottom == 0
                        val closed = imeBottom == 0 && previousImeBottom > 0
                        previousImeBottom = imeBottom

                        // Both edges pin a reader who follows the newest row.
                        // The growing viewport after the keyboard closes left
                        // the list at its old offset, so a strip of empty
                        // space appeared under the last message and the
                        // scroll-down button believed the chat was not at
                        // the bottom any more.
                        if ((opened || closed) && followNewest) {
                            messageListState.requestBottomPin()
                        }
                    }

                    // The keyboard (and the strip of its own actions) takes
                    // its room from the viewport, not from the scroll offset.
                    // A reader resting on the newest message has to stay on
                    // it; without this the last rows kept their coordinates
                    // and disappeared under the keys until a manual flick.
                    LaunchedEffect(listState) {
                        var previousHeight = 0

                        snapshotFlow { listState.layoutInfo.viewportSize.height }
                            .distinctUntilChanged()
                            .collect { height ->
                                val shrank = previousHeight != 0 && height < previousHeight

                                // [followNewest] tracks the reader's last settled
                                // position, not the viewport's. Reading it from
                                // layoutInfo here kept a stale "at bottom" from
                                // the opening frame: leaving a chat scrolled up
                                // then shrank the viewport and pinned the chat
                                // back to the newest message before the position
                                // was saved.
                                if (DialogViewportRules.shouldFollowViewportShrink(
                                        shrank = shrank,
                                        wasAtBottom = followNewest,
                                        scrolling = listState.isScrollInProgress
                                    )
                                ) {
                                    messageListState.requestBottomPin()
                                }

                                previousHeight = height
                            }
                    }

                    SideEffect {
                        // The search list is a different list with different
                        // rows; the history's bottom says nothing about it.
                        if (searchQuery.text.isNotBlank()) return@SideEffect

                        // While the list is still landing on its restored
                        // anchor, pinning it to the bottom would move the
                        // viewport and save that wrong anchor instead.
                        if (!messageListState.isReady || !isListRevealed) {
                            return@SideEffect
                        }

                        val lastRow = visibleMessages.lastOrNull()

                        // The landing goes to the last row, and only when the
                        // window really ends at the chat's newest message. A
                        // window that still ends with the gap loader, or one
                        // that continues below the loaded slice, has no newest
                        // row to land on yet; pinning it parked the chat in
                        // the middle of its history, above the rows that were
                        // still being fetched.
                        val hasNewestRow = messageListState.endsAtChatNewest &&
                            lastRow != null &&
                            lastRow.messageId != UndiscoveredMessagesMessageId

                        if (!DialogViewportRules.shouldPinNewest(
                                requested = pinRequest != handledPinRequest,
                                hasRows = visibleMessages.isNotEmpty(),
                                hasNewestRow = hasNewestRow,
                                scrolling = isScrolling,
                                landing = messageListState.isJumping
                            )
                        ) {
                            return@SideEffect
                        }

                        handledPinRequest = pinRequest

                        listState.requestScrollToItem(
                            visibleMessages.lastIndex,
                            Int.MAX_VALUE
                        )
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                    when {
                        // The list is revealed only after it has been scrolled
                        // to its restored anchor, so it never flashes the wrong
                        // part of the history while switching dialogs. An empty
                        // history must not announce "No messages yet" before
                        // the first page has even arrived.
                        history.isLoadingInitial ||
                            !messageListState.isReady ||
                            !isComposerMeasured ||
                            !isListRevealed -> SkeletonList(
                            modifier = Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                                .padding(top = 16.dp),
                            rows = 6
                        )

                        // A fresh bot chat explains what the bot does instead
                        // of claiming the chat has no messages yet.
                        messages.isEmpty() -> EmptyState(
                            modifier = Modifier.align(Alignment.Center),
                            title = if (botDescription.isNotBlank()) {
                                dialog?.title ?: "Bot"
                            } else {
                                "No messages yet"
                            },
                            message = botDescription.ifBlank {
                                "Send the first message to start this chat."
                            },
                            icon = chat_bubble_icon
                        )

                        else -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                state = listState,
                                contentPadding = PaddingValues(
                                    start = 8.dp,
                                    top = 8.dp,
                                    end = 8.dp,
                                    // A small gap after the newest message keeps
                                    // it from touching the floating composer.
                                    bottom = composerInset + 8.dp
                                ),
                                // A chat with one or two messages sits on the
                                // composer instead of hanging in the empty
                                // space above it, like every Telegram client.
                                // `spacedBy` carries the row spacing, which the
                                // list needs for the scroll math; a hand-rolled
                                // arrangement without it lost the gaps and made
                                // the list claim it could not scroll.
                                verticalArrangement = Arrangement.spacedBy(
                                    MessageRowSpacing,
                                    Alignment.Bottom
                                )
                            ) {
                                itemsIndexed(
                                    items = visibleMessages,
                                    key = { _, it -> it.rowId },
                                    // Rows of one kind reuse their composition
                                    // slots instead of being compared with the
                                    // other kinds when the window shifts.
                                    contentType = { _, message ->
                                        when {
                                            message.messageId == UndiscoveredMessagesMessageId -> "gap"
                                            message.media != null -> "media"
                                            else -> "text"
                                        }
                                    }
                                ) { index, message ->
                                    if (message.messageId == UndiscoveredMessagesMessageId) {
                                        GapLoadingRow(
                                            isLoading = isLoadingGap,
                                            error = gapError,
                                            onRetry = {
                                                scope.launch { requestGap() }
                                            }
                                        )
                                        return@itemsIndexed
                                    }

                                    if (unreadAnchorMessageId?.let { it in message.allMessageIds } == true) {
                                        UnreadMessagesHeader()
                                    }

                                    val previousMessage = if (index > 0) {
                                        visibleMessages[index - 1]
                                    } else {
                                        null
                                    }
                                    val nextMessage = if (index < visibleMessages.size - 1) {
                                        visibleMessages[index + 1]
                                    } else {
                                        null
                                    }
                                    val date = messageDate(message.timestamp)
                                    val previousDate = previousMessage?.let {
                                        messageDate(it.timestamp)
                                    }
                                    val nextDate = nextMessage?.let {
                                        messageDate(it.timestamp)
                                    }
                                    val shouldAnimate =
                                        !systemReduceMotion() &&
                                            message.messageId in locallySentMessageIds &&
                                            message.messageId == visibleMessages.lastOrNull()?.messageId &&
                                            message.messageId !in animatedMessageIds
                                    val mediaItems = message.allMedia
                                    val media = mediaItems.firstOrNull()
                                    val reply = replyFor(message, messagesById, loadedReplies)
                                    val replyThumbnail: (@Composable () -> Unit)? =
                                        reply?.media?.let { replyMedia ->
                                            { ReplyMediaThumbnail(replyMedia, session) }
                                        }

                                    val mediaContent = rememberMessageMediaContent(
                                        message = message,
                                        session = session,
                                        scope = scope,
                                        customEmojiData = customEmojiData,
                                        customEmojiAdaptive = customEmojiAdaptive,
                                        onOpenStickerSet = { setId -> openedStickerSetId = setId },
                                        onAddChecklistTasks = { target ->
                                            addChecklistTasksTarget = target
                                        },
                                        onError = { text -> error = text }
                                    )

                                    // Rows of the same sender within a day sit
                                    // flush against each other; the list adds
                                    // no extra gap between connected bubbles.
                                    val isConnectedToPrevious =
                                        previousDate == date &&
                                            previousMessage?.senderId == message.senderId

                                    // A jump to this row (a pinned message, a
                                    // reply) fades the whole row in and out
                                    // once, so the landing is visible.
                                    val isFlashed = flashedMessageId
                                        ?.let { id -> id in message.allMessageIds } == true
                                    val flash = remember(message.rowId) { Animatable(0f) }
                                    val flashColor = MaterialTheme.colorScheme.primary

                                    LaunchedEffect(isFlashed, flashToken) {
                                        if (!isFlashed) return@LaunchedEffect

                                        if (systemReduceMotion()) {
                                            flash.snapTo(1f)
                                            delay(1_400)
                                            flash.snapTo(0f)
                                            return@LaunchedEffect
                                        }

                                        // A bright, slow pulse: the previous
                                        // one was easy to miss on a dim chat
                                        // background and gone before the eye
                                        // found the row.
                                        flash.snapTo(0f)
                                        flash.animateTo(1f, tween(durationMillis = 160))
                                        flash.animateTo(
                                            targetValue = 0f,
                                            animationSpec = tween(
                                                durationMillis = 800,
                                                delayMillis = 1_200
                                            )
                                        )
                                    }

                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .drawBehind {
                                                val alpha = flash.value * MessageFlashAlpha

                                                if (alpha > 0f) {
                                                    drawRect(flashColor.copy(alpha = alpha))
                                                }
                                            }
                                            .padding(
                                                top = if (isConnectedToPrevious) 0.dp else 6.dp
                                            ),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        // Only a separator between two rows
                                        // that are actually loaded. The first
                                        // row of a page has older history
                                        // above it, so drawing its date there
                                        // removed the pill later and shifted
                                        // the whole page.
                                        val previousIsGap =
                                            previousMessage?.messageId == UndiscoveredMessagesMessageId
                                        val hasPreviousMessage =
                                            index > 0 || !history.hasMoreOlder

                                        if (DialogViewportRules.shouldShowDatePill(
                                                hasPreviousMessage = hasPreviousMessage,
                                                previousIsGap = previousIsGap,
                                                previousDate = previousDate,
                                                date = date
                                            )
                                        ) {
                                            MessageDatePill(date)
                                        }

                                        // The entrance is composed only for a
                                        // message this device just sent. Every
                                        // other row renders without transition
                                        // state, so scrolling and paging cannot
                                        // replay an old message's animation.
                                        val bubbleContent: @Composable () -> Unit = {
                                        MessageBubble(
                                            dialogKind = dialog?.kind ?: DialogKind.Direct,
                                            isSavedMessages = dialog?.isSavedMessages == true,
                                            message = message,
                                            mediaContent = mediaContent,
                                            richMedia = { richBlockMedia ->
                                                RichBlockMediaPreview(richBlockMedia, session)
                                            },
                                            customEmojiData = customEmojiData,
                                            customEmojiAdaptive = customEmojiAdaptive,
                                            session = session,
                                            reply = reply,
                                            replyThumbnail = replyThumbnail,
                                            isSelectionMode = selectedMessageIds.isNotEmpty(),
                                            isSelected = message.allMessageIds.any { id ->
                                                id in selectedMessageIds
                                            },
                                            isPinned = dialog?.pinnedMessageId?.let { id ->
                                                id in message.allMessageIds
                                            } == true,
                                            onOpenStickerSet = { setId ->
                                                openedStickerSetId = setId
                                            },
                                            onOpenWebApp = { button ->
                                                webAppButton = button
                                            },
                                            // Callback buttons ask the bot;
                                            // profile buttons open the user.
                                            onBotButton = { button ->
                                                val userId = button.userId

                                                if (userId != null) {
                                                    onOpenUserProfile(userId)
                                                } else {
                                                    pressBotButton(message, button)
                                                }
                                            },
                                            onOpenInvoice = {
                                                paymentMessage = message
                                            },
                                            openMenuOnSingleTap = isMobileLayout,
                                            onOpenActionMenu = onOpenActionMenu,
                                            onDoubleTap = if (
                                                doubleTapReaction != null
                                            ) {
                                                {
                                                    onApplyReaction(message, doubleTapReaction)
                                                }
                                            } else {
                                                null
                                            },
                                            onToggleSelection = {
                                                val ids = message.allMessageIds.toSet()
                                                selectedMessageIds =
                                                    if (ids.any { id -> id in selectedMessageIds }) {
                                                        selectedMessageIds - ids
                                                    } else {
                                                        selectedMessageIds + ids
                                                    }
                                            },
                                            onReply = if (dialog?.canSendMessages != false) {
                                                {
                                                    replyQuote = null
                                                    replyingTo = message
                                                }
                                            } else {
                                                null
                                            },
                                            onOpenThread = if (
                                                message.canOpenComments ||
                                                message.replyCount > 0
                                            ) {
                                                { threadRoot = message }
                                            } else {
                                                null
                                            },
                                            onForward = if (message.canBeForwarded) {
                                                {
                                                    ui.openForwardPicker(
                                                        message.allMessageIds.toLongArray()
                                                    )
                                                }
                                            } else {
                                                null
                                            },
                                            onDelete = if (
                                                message.messageId < 0 ||
                                                message.canBeDeleted ||
                                                dialog?.canDeleteMessages == true
                                            ) {
                                                {
                                                    if (message.messageId < 0) {
                                                        onCancelPendingMessage(message.messageId)
                                                    } else {
                                                        onRequestDelete(
                                                            message.allMessageIds.toLongArray()
                                                        )
                                                    }
                                                }
                                            } else {
                                                null
                                            },
                                            onPin = if (dialog?.canPinMessages != false) {
                                                {
                                                    onPinMessage(
                                                        message,
                                                        dialog?.pinnedMessageId?.let { id ->
                                                            id !in message.allMessageIds
                                                        } != false
                                                    )
                                                }
                                            } else {
                                                null
                                            },
                                            onSelect = {
                                                selectedMessageIds = message.allMessageIds.toSet()
                                            },
                                            onCancelSend = {
                                                if (message.messageId < 0) {
                                                    onCancelPendingMessage(message.messageId)
                                                } else {
                                                    onRequestDelete(
                                                        message.allMessageIds.toLongArray()
                                                    )
                                                }
                                            },
                                            onRetrySend = if (
                                                message.messageId < 0 &&
                                                message.sendState == MessageSendState.Failed
                                            ) {
                                                {
                                                    OutboxManager.retryByLocalMessageId(
                                                        message.messageId
                                                    )
                                                }
                                            } else {
                                                null
                                            },
                                            onOpenSender = if (
                                                !message.isOutgoing &&
                                                (
                                                    !(dialog?.kind ?: DialogKind.Direct).isPeer ||
                                                        dialog?.isSavedMessages == true
                                                    ) &&
                                                message.senderId > 0
                                            ) {
                                                { onOpenUserProfile(message.senderId) }
                                            } else {
                                                null
                                            },

                                            // Only a chat this account already
                                            // knows can be opened; an unknown
                                            // id would land on a blank screen.
                                            onOpenForwardedSource = message
                                                .forwardedFromDialogId
                                                ?.takeIf { id ->
                                                    id != providerDialogId &&
                                                        dialogs.any { entry ->
                                                            entry.providerDialogId == id
                                                        }
                                                }
                                                ?.let { id -> { onOpenDialog(id) } },

                                            onEdit = if (
                                                message.canBeEdited(
                                                    supportsCaptionEditing =
                                                        session?.supportsCaptionEditing == true
                                                )
                                            ) {
                                                { startEditing(message) }
                                            } else {
                                                null
                                            },

                                            onShowDetails = { detailsMessage = message },

                                            onShowReactions = { reaction ->
                                                reactionListMessage = message
                                                reactionListFocusKey =
                                                    MessageReactionOption(
                                                        emoji = reaction.emoji,
                                                        customEmojiId = reaction.customEmojiId
                                                    ).key
                                            },

                                            onCopyLink = if (
                                                session?.supportsMessageLinks == true
                                            ) {
                                                {
                                                    scope.launch {
                                                        val link = messageLink(message.messageId)

                                                        if (link != null) {
                                                            clipboard.setText(AnnotatedString(link))
                                                        } else {
                                                            error = "This message has no link"
                                                        }
                                                    }
                                                }
                                            } else {
                                                null
                                            },

                                            onReaction = { option ->
                                                applyMessageReaction(message, option)
                                            },

                                            onHashtagClick = onOpenHashtag,
                                            onMentionClick = { username ->
                                                scope.launch {
                                                    session?.resolveUsername(username)
                                                        ?.onSuccess { targetUserId ->
                                                            onOpenUserProfile(targetUserId)
                                                        }
                                                }
                                            },

                                            onReplyClick = { replyMessageId ->
                                                searchOpen = false
                                                searchQuery.clearText()
                                                scrollRequest =
                                                    ScrollRequest.Message(replyMessageId)
                                            },

                                            translatedText = translations[message.messageId],
                                            isTranslationHidden =
                                                message.messageId in hiddenTranslations,
                                            isTranslating =
                                                message.messageId in translatingMessageIds,
                                            onTranslate = if (
                                                session?.supportsTranslation == true &&
                                                message.text.isNotBlank() &&
                                                !message.isService
                                            ) {
                                                { toggleTranslation(message) }
                                            } else {
                                                null
                                            },

                                            highlightQuery = highlightQuery,

                                            connection = run {
                                                val previousSameSender =
                                                    previousDate == date &&
                                                        previousMessage.senderId == message.senderId
                                                val nextSameSender =
                                                    nextDate == date &&
                                                        nextMessage.senderId == message.senderId

                                                when {
                                                    previousSameSender && nextSameSender ->
                                                        MessageBubbleConnection.BOTH

                                                    previousSameSender ->
                                                        MessageBubbleConnection.BOTTOM

                                                    nextSameSender ->
                                                        MessageBubbleConnection.TOP

                                                    else -> MessageBubbleConnection.NONE
                                                }
                                            }
                                        )
                                        }

                                        if (message.isService) {
                                            ServiceMessagePill(
                                                text = message.text,
                                                serviceInfo = message.serviceInfo,
                                                onOpenUser = onOpenUserProfile
                                            )
                                        } else {
                                        if (shouldAnimate) {
                                            val appearanceState = remember(message.messageId) {
                                                MutableTransitionState(false)
                                                    .apply { targetState = true }
                                            }

                                            LaunchedEffect(message.messageId) {
                                                animatedMessageIds =
                                                    animatedMessageIds + message.messageId
                                            }

                                            AnimatedVisibility(
                                                visibleState = appearanceState,
                                                enter = slideInVertically(
                                                    initialOffsetY = { height -> height }
                                                ) + fadeIn()
                                            ) {
                                                bubbleContent()
                                            }
                                        } else {
                                            bubbleContent()
                                        }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // The date of the row under the top edge stays pinned, so
                    // a long scroll never loses which day it is looking at.
                    val stickyDate by remember(visibleMessages, listState) {
                        derivedStateOf {
                            val first = listState.layoutInfo.visibleItemsInfo
                                .firstOrNull { info ->
                                    info.index in visibleMessages.indices &&
                                        visibleMessages[info.index].messageId !=
                                            UndiscoveredMessagesMessageId
                                }
                                ?: return@derivedStateOf null

                            visibleMessages.getOrNull(first.index)
                                ?.let { message -> messageDate(message.timestamp) }
                        }
                    }

                    // The pill appears while the reader scrolls and fades a
                    // second after the list stops, so it never hides content
                    // at rest.
                    var stickyDateVisible by remember { mutableStateOf(false) }

                    LaunchedEffect(listState.isScrollInProgress) {
                        if (listState.isScrollInProgress) {
                            stickyDateVisible = true
                        } else {
                            delay(1_000)
                            stickyDateVisible = false
                        }
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 6.dp)
                    ) {
                        AnimatedVisibility(
                            visible = stickyDateVisible &&
                                stickyDate != null &&
                                searchQuery.text.isBlank() &&
                                isListRevealed,
                            enter = fadeIn(),
                            exit = fadeOut()
                        ) {
                            stickyDate?.let { date ->
                                StickyMessageDatePill(date = date)
                            }
                        }
                    }

                    val unreadAnchorId = unreadAnchorMessageId
                    val unreadRowId = unreadJumpRowId(visibleMessages, unreadAnchorId)
                    val isUnreadAnchorVisible by remember(listState, unreadRowId) {
                        derivedStateOf {
                            val rowId = unreadRowId ?: return@derivedStateOf false

                            listState.layoutInfo.visibleItemsInfo.any { info ->
                                info.key == rowId
                            }
                        }
                    }
                    // The chip counts what is still below the top edge: while
                    // the reader scrolls down through the unread tail the
                    // number shrinks instead of staying at the count the chat
                    // was opened with. Rows passed above the viewport are
                    // subtracted, and outgoing/service rows never count.
                    val unreadRemaining by remember(
                        listState,
                        visibleMessages,
                        unreadRowId,
                        unreadAtOpen
                    ) {
                        derivedStateOf {
                            val anchorIndex = unreadRowId?.let { anchor ->
                                visibleMessages.indexOfFirst { message ->
                                    message.rowId == anchor
                                }
                            } ?: -1

                            // Nothing is unread once the newest row is on
                            // screen: a stale provider count must not leave a
                            // "5 unread" chip at the end of the chat.
                            if (!listState.canScrollForward) {
                                0
                            } else {
                                unreadRemaining(
                                    messages = visibleMessages,
                                    anchorRowIndex = anchorIndex,
                                    firstVisibleIndex = listState.firstVisibleItemIndex,
                                    unreadAtOpen = unreadAtOpen ?: 0
                                )
                            }
                        }
                    }

                    // Once every unread row is above the viewport there is
                    // nothing left to jump to, so the chip goes away instead
                    // of staying with a zero count.
                    val showUnreadJump = unreadAnchorId != null &&
                        unreadRemaining > 0 &&
                        !unreadJumpDismissed &&
                        !messageListState.hasNewMessages &&
                        !isUnreadAnchorVisible

                    if (messageListState.isJumpingToFirst) {
                        FirstMessageJumpOverlay(
                            onCancel = { messageListState.cancelFirstMessageJump() }
                        )
                    } else if (isListRevealed && messageListState.isJumping) {
                        MessageJumpOverlay()
                    }

                    MessageListOverlays(
                        isLoadingMore = history.isLoadingOlder,
                        showNewMessages = messageListState.hasNewMessages,
                        showUnreadJump = showUnreadJump,
                        unreadCount = unreadRemaining,
                        isAtBottom = messageListState.isAtBottom,
                        isListReady = messageListState.isReady && isListRevealed,
                        bottomInset = composerInset,
                        onScrollToUnread = {
                            unreadJumpDismissed = true

                            if (unreadAnchorId != null) {
                                scrollRequest = ScrollRequest.Message(unreadAnchorId)
                            }
                        },
                        onScrollToLatest = { scrollRequest = ScrollRequest.Latest }
                    )

                    // The rail is for threaded conversations (forum topics),
                    // where several open threads sit side by side. A plain
                    // channel keeps its comments under each post instead, so
                    // a column of reply badges there only steals width.
                    if (searchQuery.text.isBlank() && showTopicRail) {
                        MessageThreadRail(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 4.dp, bottom = composerInset + 8.dp),
                            threads = threadRailItems,
                            selectedMessageId = threadRoot?.messageId,
                            onOpen = { root -> threadRoot = root }
                        )
                    }

                    composer()
                }
        }
}

/** Space between two message rows, including the date pills. */
private val MessageRowSpacing = 2.dp

/** Peak tint of a row the reader has just jumped to. */
private const val MessageFlashAlpha = 0.35f

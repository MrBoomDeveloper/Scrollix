package com.mrboomdev.scrollix.features.dialog

import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.MessageHistory
import com.mrboomdev.scrollix.data.storage.DialogScrollPosition

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/**
 * Owns everything that concerns scrolling inside a dialog:
 * the initial landing on the newest message, keeping the viewport anchored
 * when older pages are prepended, the "new messages" indicator and jumps
 * to messages that may still be outside the loaded window.
 */
@Stable
class DialogMessageListState internal constructor(
    val listState: LazyListState,
    startReady: Boolean,
    startNewestId: Long?,
    /** Whether the restored position is the bottom of the history. */
    val startsAtBottom: Boolean,
    private val history: () -> MessageHistory,
    /** Messages as rendered, with media albums merged into single rows. */
    private val displayMessages: () -> List<ChatMessage>,
    private val requestOlderPage: suspend () -> Result<Boolean>,
    /** Loads the true beginning and leaves the previous window as a gap. */
    private val requestBeginning: suspend () -> Result<Boolean>,
    private val requestMessage: suspend (Long) -> Result<Boolean>,
    private val requestAround: suspend (Long) -> Result<Boolean>,
    private val refreshNewest: suspend () -> Result<Unit>,
    /** Continues the window downwards, past a slice that ends early. */
    private val requestNewerPage: suspend () -> Result<Boolean>?,
    private val onError: (Throwable) -> Unit
) {
    var hasNewMessages by mutableStateOf(false)
        internal set

    var isAtBottom by mutableStateOf(startsAtBottom)
        internal set

    var isJumping by mutableStateOf(false)
        private set

    /**
     * True while the beginning of the chat is being found. The provider has to
     * probe anchors before it can return the first page, so the list is
     * replaced by a skeleton instead of looking like nothing happened.
     */
    var isJumpingToFirst by mutableStateOf(false)
        private set

    /**
     * Bumped whenever the list must land on the newest row. The screen applies
     * it before layout, with the index of the rows it actually renders.
     */
    var bottomPinRequest by mutableStateOf(0)
        private set

    /** Requests a landing on the newest row during the next measure pass. */
    fun requestBottomPin() {
        bottomPinRequest++
    }

    /**
     * True when the loaded window reaches the newest message of the chat.
     *
     * The screen lands on the last row only then. A window that still ends
     * with the gap loader, or continues below the visible slice, has no
     * newest row to land on: pinning its last row parked the chat in the
     * middle of its history, above the messages that were still loading.
     */
    val endsAtChatNewest: Boolean
        get() = history().let { current ->
            current.messages.isNotEmpty() &&
                !current.hasMoreNewer &&
                !current.hasUnloadedGap
        }

    /**
     * Stops waiting for the beginning of the chat. The screen keeps the
     * window it already has instead of sitting behind the loading dialog.
     */
    fun cancelFirstMessageJump() {
        firstJumpCancelled = true
        isJumpingToFirst = false
    }

    /** True once the list sits at its restored position; gates the first frame. */
    var isReady by mutableStateOf(startReady)
        internal set

    /**
     * True once the list is actually shown on its restored anchor. Only this
     * flag lets a settled position be persisted, so a landing frame that is
     * still being corrected cannot save a wrong anchor.
     */
    internal var tracksPosition = false

    /** Starts persisting the position; the screen calls it once revealed. */
    fun enablePositionTracking() {
        tracksPosition = true
    }

    internal var newestSeenId: Long? = startNewestId
    internal var isPaging = false

    /**
     * True when the window the last update left behind ended at the chat's
     * newest message. A window that is still filling towards the newest one
     * raises its newest id on every page; treating that as incoming messages
     * showed "New messages" in a chat that had none.
     */
    internal var windowWasAtChatEnd = false

    private var queuedJumpMessageId: Long? = null

    /** Set when the user dismisses the wait for the beginning. */
    private var firstJumpCancelled = false

    /**
     * Scrolls to [messageId]. A message outside the window is fetched with a
     * windowed load around the target, not by paging the whole chat.
     *
     * While a jump is running, a second request replaces the target instead
     * of being dropped: tapping a pinned message during a long jump used to
     * surface "Couldn't load the message".
     */
    suspend fun jumpToMessage(messageId: Long): Boolean {
        if (isJumping) {
            queuedJumpMessageId = messageId
            return true
        }

        isJumping = true
        hasNewMessages = false

        try {
            var target: Long? = messageId

            while (target != null) {
                if (!runJump(target)) return false
                target = queuedJumpMessageId.also { queuedJumpMessageId = null }
            }

            return true
        } finally {
            queuedJumpMessageId = null
            isJumping = false
        }
    }

    private suspend fun runJump(messageId: Long): Boolean {
        if (!history().contains(messageId)) {
            val around = requestAround(messageId)

            val loaded = if (around.isSuccess && around.getOrThrow()) {
                true
            } else {
                requestMessage(messageId).getOrElse { throwable ->
                    onError(throwable)
                    return false
                }
            }

            if (!loaded) return false
        }

        var index = displayMessages().indexOfFirst { message ->
            messageId in message.allMessageIds
        }

        // A cached window can report the target as present while the row it
        // would render is not in the display list yet. Fetch the message
        // itself once before giving up, instead of showing "Couldn't load".
        if (index < 0) {
            requestMessage(messageId).getOrElse { throwable ->
                onError(throwable)
                return false
            }

            index = displayMessages().indexOfFirst { message ->
                messageId in message.allMessageIds
            }
        }

        if (index < 0) return false

        // Animating across a long distance composes every intermediate row
        // and starts their media loads. An instant scroll is both faster and
        // less jarring for a jump.
        if (abs(index - listState.firstVisibleItemIndex) > 10) {
            listState.scrollToItem(index)
        } else {
            listState.animateScrollToItem(index)
        }

        return true
    }

    /**
     * Lands on the newest message. The newest page is refreshed first only so
     * messages that were never merged are included.
     *
     * The landing itself is a pin request instead of a scroll: the rows on
     * screen may still be the previous window when this returns, and scrolling
     * to an index of that window left the newest message alone at the top of
     * the viewport.
     */
    suspend fun jumpToLatest() {
        if (isJumping) return

        isJumping = true
        hasNewMessages = false
        isAtBottom = true

        try {
            // A fling keeps the list busy until it settles, and a pin request
            // used to wait for it. An explicit landing must win immediately:
            // requesting the current position cancels the fling without moving
            // the rows, unlike a jump that is deferred until the gesture ends.
            listState.requestScrollToItem(
                index = listState.firstVisibleItemIndex,
                scrollOffset = listState.firstVisibleItemScrollOffset
            )

            // Move to the bottom of the window that is already loaded before
            // the network request: the tap has to react now, not after the
            // refreshed page arrives.
            requestBottomPin()

            // Reaching the end must not walk through messages that were never
            // loaded: refresh the newest page, which also closes an
            // undiscovered gap and replaces a stale cached slice.
            refreshNewest().exceptionOrNull()?.let(onError)

            // The refreshed page may have changed the last row, so land once
            // more after it is composed.
            requestBottomPin()
            newestSeenId = history().newestMessageId
        } finally {
            isJumping = false
        }
    }

    /**
     * Jumps to the true first message. Only the first page is fetched; the
     * middle stays marked as undiscovered and is filled lazily when the
     * placeholder scrolls into view.
     */
    suspend fun jumpToFirstMessage() {
        if (isJumping) return

        isJumping = true
        isJumpingToFirst = true
        firstJumpCancelled = false

        try {
            val result = requestBeginning()

            // Finding the beginning has no deadline: the loading dialog lets
            // the user cancel it, so this answer may arrive late and is then
            // ignored instead of moving the viewport.
            if (firstJumpCancelled) return

            val throwable = result.exceptionOrNull()

            if (throwable != null) {
                onError(throwable)
                return
            }

            if (result.getOrNull() == true) {
                // Recorded while the skeleton still covers the list, so its
                // first frame is already the first page instead of the old
                // anchor. A plain index scroll here landed the first message
                // at the top of an empty viewport.
                listState.requestScrollToItem(0)
                isAtBottom = false
                // The jump owns the position now: the first-fill effect must
                // not land the freshly loaded beginning at the newest row.
                isReady = true
            }
        } finally {
            isJumpingToFirst = false
            isJumping = false
        }
    }
}

@Composable
fun rememberDialogMessageListState(
    providerDialogId: String,
    history: MessageHistory,
    displayMessages: List<ChatMessage>,
    initialMessageId: Long? = null,
    /**
     * First unread message the chat was opened with. The reader lands on the
     * boundary instead of below it: opening on the newest row scrolled every
     * message they had not seen yet off the top of the screen.
     */
    unreadAnchorMessageId: Long? = null,
    /** Unread count at open; null until the dialog reports it. */
    unreadAtOpen: Int? = null,
    savedPosition: DialogScrollPosition?,
    trackPosition: Boolean,
    loadOlder: suspend () -> Result<Boolean>,
    loadBeginning: suspend () -> Result<Boolean>,
    loadUntilLoaded: suspend (Long) -> Result<Boolean>,
    loadAround: suspend (Long) -> Result<Boolean> = loadUntilLoaded,
    loadLatest: suspend () -> Result<Unit>,
    /** Loads the next page towards the chat's end; null when unsupported. */
    loadNewer: suspend () -> Result<Boolean>? = { null },
    onPositionChanged: (DialogScrollPosition) -> Unit,
    onError: (Throwable) -> Unit
): DialogMessageListState {
    // The unread divider is parked around the middle of the viewport, so the
    // reader sees the last message they had read above it and the first unread
    // ones below. The exact list height is only known after layout, so this is
    // the window height shrunk by the header and the composer; a short unread
    // tail clamps itself, which is exactly where the divider should end up.
    val unreadLandingOffset = (LocalWindowInfo.current.containerSize.height * 0.42f)
        .toInt()
        .coerceAtLeast(0)

    val hasUnread = (unreadAtOpen ?: 0) > 0

    // A dialog that was opened before already has its window in memory, so the
    // LazyColumn can start exactly at the restored anchor instead of rendering
    // the newest message for one frame and then jumping there.
    val initialPosition = remember(providerDialogId) {
        val messages = displayMessages
        val saved = savedPosition
        val unreadIndex = unreadAnchorMessageId?.let { anchor ->
            messages.indexOfFirst { message -> anchor in message.allMessageIds }
        } ?: -1

        when {
            messages.isEmpty() || history.isLoadingInitial -> null

            // A post opened from global search wins over the saved anchor.
            initialMessageId != null -> {
                val index = messages.indexOfFirst { message ->
                    initialMessageId in message.allMessageIds
                }

                if (index >= 0) index to 0 else null
            }

            // A position the reader left in the middle wins over the unread
            // divider: reopening the chat restores what they were reading.
            // A saved bottom, on the other hand, is exactly the case where
            // the unread tail has to start the reader at the divider.
            saved != null && !saved.atBottom -> {
                val index = messages.indexOfFirst { message ->
                    saved.anchorMessageId in message.allMessageIds
                }

                if (index >= 0) index to saved.offset else null
            }

            unreadIndex >= 0 -> unreadIndex to unreadLandingOffset

            // The chat has unread messages but the boundary is not resolved
            // yet. The list stays hidden behind the skeleton until it is, so
            // no first frame lands below the divider anyway.
            hasUnread -> null

            else -> messages.lastIndex to Int.MAX_VALUE
        }
    }

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialPosition?.first ?: 0,
        initialFirstVisibleItemScrollOffset = initialPosition?.second ?: 0
    )

    // True when the first paint landed on the unread divider, so the divider
    // is centered once the row has been measured.
    var openedAtUnread by remember(providerDialogId) { mutableStateOf(false) }

    // The unread boundary can resolve after the cached history has already
    // landed at the bottom (the dialog list arrives a moment later). Without
    // this the chat stayed on the newest row and the last read message was
    // far above the viewport.
    var unreadLandingApplied by remember(providerDialogId) { mutableStateOf(false) }
    val latestHistory = rememberUpdatedState(history)
    val latestDisplayMessages = rememberUpdatedState(displayMessages)
    val latestInitialMessageId = rememberUpdatedState(initialMessageId)
    val latestSavedPosition = rememberUpdatedState(savedPosition)
    val latestLoadOlder = rememberUpdatedState(loadOlder)
    val latestLoadBeginning = rememberUpdatedState(loadBeginning)
    val latestLoadUntilLoaded = rememberUpdatedState(loadUntilLoaded)
    val latestLoadAround = rememberUpdatedState(loadAround)
    val latestLoadLatest = rememberUpdatedState(loadLatest)
    val latestLoadNewer = rememberUpdatedState(loadNewer)
    val latestUnreadAnchor = rememberUpdatedState(unreadAnchorMessageId)
    val latestUnreadAtOpen = rememberUpdatedState(unreadAtOpen)
    val latestOnPositionChanged = rememberUpdatedState(onPositionChanged)
    val latestOnError = rememberUpdatedState(onError)

    // Landing on the divider is not "at the bottom": following the newest
    // message from there would drag the reader past the unread ones again.
    val startAtBottom = initialPosition != null &&
        initialMessageId == null &&
        !hasUnread &&
        (savedPosition?.atBottom != false)

    val state = remember(providerDialogId) {
        DialogMessageListState(
            listState = listState,
            startReady = initialPosition != null,
            startNewestId = if (initialPosition != null) {
                history.newestMessageId
            } else {
                null
            },
            startsAtBottom = startAtBottom,
            history = { latestHistory.value },
            displayMessages = { latestDisplayMessages.value },
            requestOlderPage = { latestLoadOlder.value() },
            requestBeginning = { latestLoadBeginning.value() },
            requestMessage = { messageId -> latestLoadUntilLoaded.value(messageId) },
            requestAround = { messageId -> latestLoadAround.value(messageId) },
            refreshNewest = { latestLoadLatest.value() },
            requestNewerPage = { latestLoadNewer.value() },
            onError = { throwable -> latestOnError.value(throwable) }
        )
    }

    LaunchedEffect(providerDialogId) {
        state.newestSeenId = if (state.isReady) history.newestMessageId else null
        state.hasNewMessages = false
        state.isAtBottom = state.startsAtBottom
    }

    // Restore the saved anchor on the first paint, paging history back when
    // the anchor is older than the initially loaded page. Dialogs that were
    // left at the bottom keep landing on the newest message.
    LaunchedEffect(
        providerDialogId,
        history.isLoadingInitial,
        history.messages.isNotEmpty(),
        unreadAnchorMessageId
    ) {
        if (state.isReady) return@LaunchedEffect
        if (history.isLoadingInitial) return@LaunchedEffect

        // A failed initial load leaves the window empty forever unless the
        // gate is released; the screen shows its error state above the list.
        if (history.messages.isEmpty()) {
            state.isReady = true
            return@LaunchedEffect
        }

        val initialTarget = latestInitialMessageId.value

        if (initialTarget != null) {
            var index = latestDisplayMessages.value.indexOfFirst { message ->
                initialTarget in message.allMessageIds
            }

            if (index < 0) {
                latestLoadUntilLoaded.value(initialTarget)
                index = latestDisplayMessages.value.indexOfFirst { message ->
                    initialTarget in message.allMessageIds
                }
            }

            if (index < 0) {
                // The target was deleted: land on the nearest surviving
                // message instead of falling through to the newest one.
                index = latestDisplayMessages.value.indexOfFirst { message ->
                    message.messageId > initialTarget
                }

                if (index < 0) index = latestDisplayMessages.value.lastIndex
            }

            if (index >= 0) {
                // requestScrollToItem records the position without waiting for
                // layout. The list is still hidden behind the isReady gate at
                // this point, so scrollToItem here would suspend forever.
                listState.requestScrollToItem(index)
                state.newestSeenId = latestHistory.value.newestMessageId
                state.isReady = true
                return@LaunchedEffect
            }
        }

        val saved = latestSavedPosition.value

        if (saved != null && !saved.atBottom) {
            var index = latestDisplayMessages.value.indexOfFirst { message ->
                saved.anchorMessageId in message.allMessageIds
            }

            if (index < 0) {
                latestLoadUntilLoaded.value(saved.anchorMessageId)
                index = latestDisplayMessages.value.indexOfFirst { message ->
                    saved.anchorMessageId in message.allMessageIds
                }
            }

            if (index < 0) {
                index = latestDisplayMessages.value.indexOfFirst { message ->
                    message.messageId > saved.anchorMessageId
                }

                if (index < 0) index = latestDisplayMessages.value.lastIndex
            }

            if (index >= 0) {
                listState.requestScrollToItem(index, saved.offset)
                state.newestSeenId = latestHistory.value.newestMessageId
                state.isReady = true
                return@LaunchedEffect
            }
        }

        // Older positions come before unread: a chat that was left in its
        // middle and gained messages since then restores what the reader was
        // looking at, and the divider stays reachable with its jump button.
        if ((latestUnreadAtOpen.value ?: 0) > 0) {
            val anchor = latestUnreadAnchor.value ?: return@LaunchedEffect

            var index = latestDisplayMessages.value.indexOfFirst { message ->
                anchor in message.allMessageIds
            }

            if (index < 0) {
                latestLoadUntilLoaded.value(anchor)
                index = latestDisplayMessages.value.indexOfFirst { message ->
                    anchor in message.allMessageIds
                }
            }

            if (index >= 0) {
                openedAtUnread = true
                unreadLandingApplied = true
                listState.requestScrollToItem(index, unreadLandingOffset)
                state.newestSeenId = latestHistory.value.newestMessageId
                state.isReady = true
                return@LaunchedEffect
            }
        }

        val messages = latestDisplayMessages.value
        if (messages.isEmpty()) return@LaunchedEffect

        // The offset matters: without it the newest row is placed at the *top*
        // of the viewport and the chat is revealed with a single message on
        // screen, then corrected by a jump.
        listState.requestScrollToItem(messages.lastIndex, Int.MAX_VALUE)
        state.newestSeenId = latestHistory.value.newestMessageId
        state.isReady = true
    }

    // A boundary that resolved after the list was already revealed still gets
    // its landing, as long as the reader has not moved off the newest row yet.
    LaunchedEffect(
        providerDialogId,
        state.isReady,
        unreadAnchorMessageId,
        unreadAtOpen,
        state.isAtBottom
    ) {
        if (!state.isReady || unreadLandingApplied) return@LaunchedEffect
        if ((unreadAtOpen ?: 0) <= 0) return@LaunchedEffect
        if (!state.isAtBottom) return@LaunchedEffect

        val anchor = unreadAnchorMessageId ?: return@LaunchedEffect
        var index = latestDisplayMessages.value.indexOfFirst { message ->
            anchor in message.allMessageIds
        }

        if (index < 0) {
            latestLoadUntilLoaded.value(anchor)
            index = latestDisplayMessages.value.indexOfFirst { message ->
                anchor in message.allMessageIds
            }
        }

        if (index < 0) return@LaunchedEffect

        unreadLandingApplied = true
        openedAtUnread = true
        // requestScrollToItem is applied before the next layout, so the
        // reader never sees the list jump through the bottom rows first.
        listState.requestScrollToItem(index, unreadLandingOffset)
    }

    // The first unread row is parked in the middle of the viewport. The
    // initial offset can only approximate it because the row height is not
    // known before layout, so this one-shot correction runs once the row is
    // measured. It never fights a scroll the reader started later.
    LaunchedEffect(providerDialogId, state.isReady, unreadAnchorMessageId, openedAtUnread) {
        if (!state.isReady || !openedAtUnread) return@LaunchedEffect

        val anchor = latestUnreadAnchor.value ?: return@LaunchedEffect
        val index = latestDisplayMessages.value.indexOfFirst { message ->
            anchor in message.allMessageIds
        }

        if (index < 0) return@LaunchedEffect

        val info = withTimeoutOrNull(1_000) {
            snapshotFlow {
                listState.layoutInfo.visibleItemsInfo
                    .firstOrNull { item -> item.index == index }
            }
                .filterNotNull()
                .first()
        } ?: return@LaunchedEffect

        val viewport = listState.layoutInfo.viewportSize.height
        if (viewport <= 0) return@LaunchedEffect

        val targetTop = (viewport - info.size) / 2
        val delta = info.offset - targetTop

        if (abs(delta) > 2) {
            listState.scrollBy(delta.toFloat())
        }
    }

    // Follow live messages only while the user is already at the bottom.
    // Otherwise raise the indicator and leave the viewport alone.
    LaunchedEffect(providerDialogId, history.newestMessageId, state.isReady) {
        if (!state.isReady) return@LaunchedEffect

        val newest = history.newestMessageId ?: return@LaunchedEffect
        val previous = state.newestSeenId
        val windowWasAtEnd = state.windowWasAtChatEnd

        state.newestSeenId = newest
        state.windowWasAtChatEnd = state.endsAtChatNewest

        if (previous == null || previous == newest) return@LaunchedEffect

        // A jump replaces the whole window, so its last row can be older
        // than the one that was on screen. Only a message that is actually
        // newer may pull the viewport down; otherwise finding the
        // beginning bounced straight back to the newest message.
        if (newest < previous) return@LaunchedEffect

        // History that arrived below a window which did not reach the chat's
        // end is older than the reader has loaded, not newly written.
        if (!windowWasAtEnd) return@LaunchedEffect

        val index = latestDisplayMessages.value.lastIndex
        if (index < 0) return@LaunchedEffect

        // Never move the viewport while the user is touching the list: content
        // shifting under a finger is what makes the history look like it
        // jumped. A plain scroll also avoids an animation that the user could
        // fight with.
        val laidOut = listState.layoutInfo.visibleItemsInfo.isNotEmpty()

        if (DialogViewportRules.shouldFollowNewest(
                isAtBottom = state.isAtBottom,
                laidOut = laidOut,
                scrolling = listState.isScrollInProgress
            )
        ) {
            // Pinning, not an index scroll: the new row must end up at the
            // bottom, not at the top of the viewport.
            state.requestBottomPin()
        } else {
            state.hasNewMessages = true
        }
    }

    // A window that ends before the chat's end - a slice restored from the
    // cache, or a block loaded around a jump target - has no gap row to page
    // through. Reaching its bottom has to continue the chat downwards, which
    // is what made the newest messages look missing until the chat was
    // reopened.
    LaunchedEffect(providerDialogId, listState, state.isReady) {
        var pagesWhileAtEnd = 0

        snapshotFlow {
            val current = latestHistory.value
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: return@snapshotFlow -1

            val shouldPage = DialogViewportRules.shouldPageNewer(
                hasMoreNewer = current.hasMoreNewer,
                hasUnloadedGap = current.hasUnloadedGap,
                lastVisibleIndex = last,
                totalItems = info.totalItemsCount,
                canScrollForward = listState.canScrollForward
            )

            // The item count makes every appended page a new emission, so the
            // chat keeps filling while the user rests at the bottom instead of
            // dead-ending until the next gesture.
            if (shouldPage) info.totalItemsCount else -1
        }
            .distinctUntilChanged()
            .collect { count ->
                if (count < 0) {
                    // Leaving the end of the window restores the budget.
                    pagesWhileAtEnd = 0
                    return@collect
                }

                if (!state.isReady) return@collect
                if (state.isJumping || state.isPaging) return@collect
                if (pagesWhileAtEnd >= MaxNewerPagesAtBottom) return@collect

                state.isPaging = true
                pagesWhileAtEnd++

                try {
                    val result = latestLoadNewer.value() ?: return@collect
                    result.exceptionOrNull()?.let { throwable ->
                        // Stop for this visit; the next one may succeed.
                        pagesWhileAtEnd = MaxNewerPagesAtBottom
                        latestOnError.value(throwable)
                    }
                } finally {
                    state.isPaging = false
                }
            }
    }

    LaunchedEffect(providerDialogId, listState) {
        snapshotFlow {
            val info = listState.layoutInfo

            // Nothing is measured before the first layout. Reporting "not at
            // the bottom" then showed the down button for a frame in a chat
            // that opens right at its newest message.
            if (info.visibleItemsInfo.isEmpty()) return@snapshotFlow null

            // canScrollForward already accounts for the bottom content
            // padding, which is the measured composer height. Comparing the
            // last item to viewportEndOffset marked the list "at bottom" while
            // the newest message was still behind the floating composer.
            // A window that ends before the chat's end is not the bottom,
            // even when it fits the screen: the next pages are still below,
            // and following the newest from there dragged the reader down.
            !latestHistory.value.hasMoreNewer &&
                DialogViewportRules.isAtBottom(
                    hasRows = true,
                    canScrollForward = listState.canScrollForward
                )
        }
            .filterNotNull()
            .distinctUntilChanged()
            .collect { atBottom ->
                state.isAtBottom = atBottom

                if (atBottom) {
                    state.hasNewMessages = false
                }
            }
    }

    // The persisted anchor in one place: the settled-scroll flow below and the
    // dispose hook both write through it. Tracking is disabled while search
    // results are shown, so they cannot overwrite the real dialog position.
    fun saveSettledPosition() {
        if (!trackPosition || !state.isReady) return

        // Until the list shows its restored anchor every index is a guess of
        // the landing, and saving it reopened the chat somewhere else.
        if (!state.tracksPosition) return

        val current = latestHistory.value
        if (current.messages.isEmpty()) return

        val info = listState.layoutInfo
        val first = info.visibleItemsInfo.firstOrNull() ?: return
        val last = info.visibleItemsInfo.lastOrNull()
        val shown = latestDisplayMessages.value
        val anchor = shown.getOrNull(first.index) ?: return

        // "At the bottom" means the newest row of the whole chat is on
        // screen and nothing can scroll past it. A block loaded around a
        // jump target can fit the screen while the chat continues below it,
        // and that frame used to save atBottom=true over a position the
        // reader had scrolled up, so the next visit jumped to the newest.
        val atBottom = !listState.canScrollForward &&
            !latestHistory.value.hasMoreNewer &&
            last != null &&
            last.index >= shown.lastIndex

        val position = DialogScrollPosition(
            anchorMessageId = anchor.messageId,
            offset = listState.firstVisibleItemScrollOffset,
            atBottom = atBottom
        )

        latestOnPositionChanged.value(position)
    }


    LaunchedEffect(providerDialogId, listState, trackPosition) {
        if (!trackPosition) return@LaunchedEffect

        snapshotFlow {
            // A jump never toggles isScrollInProgress, and the first layout
            // does not scroll at all. Both still move the anchor, so the
            // settled index, the row count and the jump flags are part of the
            // key: saving only on a scroll-end lost the position after
            // "Scroll to first message" and reopening the chat went back to
            // the place left before the jump.
            Triple(
                listState.isScrollInProgress || state.isJumping || state.isJumpingToFirst,
                listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset,
                listState.layoutInfo.totalItemsCount
            )
        }
            .distinctUntilChanged()
            .collect { (busy, _, _) ->
                if (busy) return@collect

                // A navigation exit reflows the list one last time: the pane
                // shrinks and Compose reports a "new" anchor, often the
                // bottom. Saving it immediately overwrote the position the
                // reader had actually left. Waiting a moment lets the screen
                // dispose and cancel this save, while a normal stop still
                // persists a fraction of a second later.
                delay(PositionSaveSettleMillis)
                if (listState.isScrollInProgress || state.isJumping || state.isJumpingToFirst) {
                    return@collect
                }

                saveSettledPosition()
            }
    }

    // Reaching the very top asks for exactly one older page. Compose then
    // anchors on the previously visible message, so the window grows without
    // the content jumping under the user's finger.
    LaunchedEffect(providerDialogId, listState, state.isReady) {
        if (!state.isReady) return@LaunchedEffect

        snapshotFlow {
            val info = listState.layoutInfo
            val laidOut = info.totalItemsCount > 0 && info.visibleItemsInfo.isNotEmpty()

            laidOut to DialogViewportRules.isAtOldestLoadedRow(
                firstVisibleIndex = listState.firstVisibleItemIndex,
                firstVisibleOffset = listState.firstVisibleItemScrollOffset
            )
        }
            .distinctUntilChanged()
            .collect { (laidOut, atTop) ->
                // Waiting for a real layout keeps the restore scroll position
                // valid; paging before the list exists would shift its index.
                if (!state.isReady) return@collect

                val current = latestHistory.value
                if (!DialogViewportRules.shouldPageOlder(
                        atOldestLoadedRow = atTop,
                        hasMoreOlder = current.hasMoreOlder,
                        laidOut = laidOut,
                        hasRows = current.messages.isNotEmpty(),
                        busy = state.isJumping || state.isPaging
                    )
                ) {
                    return@collect
                }

                state.isPaging = true

                try {
                    // Keep requesting pages while the viewport is still not
                    // filled; this only happens for chats shorter than the
                    // screen, where the list cannot scroll away from the top.
                    while (true) {
                        val before = latestHistory.value

                        if (state.isJumping || before.messages.isEmpty() || !before.hasMoreOlder) {
                            break
                        }

                        val result = latestLoadOlder.value()
                        val throwable = result.exceptionOrNull()

                        if (throwable != null) {
                            latestOnError.value(throwable)
                            break
                        }

                        val after = latestHistory.value

                        if (after.messages.size == before.messages.size || !after.hasMoreOlder) {
                            break
                        }

                        withFrameNanos { }

                        if (listState.firstVisibleItemIndex != 0 ||
                            listState.firstVisibleItemScrollOffset != 0
                        ) {
                            break
                        }

                        val info = listState.layoutInfo
                        val viewportFilled = info.visibleItemsInfo.lastOrNull()?.let { item ->
                            item.offset + item.size >= info.viewportEndOffset
                        } ?: false

                        if (viewportFilled) break
                    }
                } finally {
                    state.isPaging = false
                }
            }
    }

    return state
}

private const val MaxFirstMessagePages = 200

/** Time a settled scroll must stay put before its anchor is persisted. */
private const val PositionSaveSettleMillis = 400L

/** Pages appended while the viewport rests at the end of a partial window. */
private const val MaxNewerPagesAtBottom = 5

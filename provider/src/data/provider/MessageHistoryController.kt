package com.mrboomdev.scrollix.data.provider

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.MessageHistory
import com.mrboomdev.scrollix.data.model.MessageSendState

/**
 * One page of provider history.
 *
 * TDLib's `getChatHistory(fromMessageId, offset = 0, limit)` returns the
 * message identified by [fromMessageId] **inclusively**, followed by older
 * messages. A page therefore contains `limit` messages only when the anchor
 * itself is counted; callers that want `n` new messages must ask for `n + 1`.
 */
data class MessagePage(
    val messages: List<ChatMessage>,
    /** `Messages.totalCount` when the provider exposes it, otherwise null. */
    val totalCount: Int? = null
)

/** Fetches one page of history; [fromMessageId] of 0 means the newest page. */
fun interface MessagePageLoader {
    suspend fun load(fromMessageId: Long, limit: Int): Result<MessagePage>

    /**
     * Loads a page with an optional TDLib offset. A negative offset returns
     * messages newer than the anchor, which is what fills an undiscovered
     * gap. Loaders that cannot express it keep the default behavior.
     */
    suspend fun load(
        fromMessageId: Long,
        limit: Int,
        offset: Int
    ): Result<MessagePage> = load(fromMessageId, limit)

    /**
     * Snaps a binary-search anchor to an id the provider accepts. Providers
     * whose message ids carry flags in their low bits (TDLib stores server
     * ids as `serverId shl 20`) reject an arithmetic midpoint, so the search
     * must ask before requesting. Returning a non-positive value means no
     * message can exist at or below that anchor.
     */
    fun alignAnchor(anchor: Long): Long = anchor

    /**
     * An id before the chat's first message, whose page the provider answers
     * with the oldest messages of the chat. Null when the provider has no such
     * shortcut and the start has to be searched for.
     */
    fun firstAnchor(): Long? = null
}

/**
 * Owns the message window of a single dialog.
 *
 * The window is a contiguous range `[oldest, newest]` per block. Pagination
 * never walks the whole chat: [loadAround] replaces the window with a block
 * around an arbitrary message, and [loadLatest] resets it to the newest page.
 * Pages of one direction run one at a time; the two directions and window
 * replacements never wait for each other. A page that started in a window
 * which was replaced meanwhile is dropped by [MessageHistory.windowId] instead
 * of being merged into the new range.
 */
class MessageHistoryController(
    private val pageLoader: MessagePageLoader,
    private val pageSize: Int = 50,
    private val maxRequestsPerPage: Int = 8,
    private val maxJumpPages: Int = 100,
    /** Messages restored from the local cache, shown before the first page arrives. */
    initialMessages: List<ChatMessage> = emptyList()
) {
    private val _state = MutableStateFlow(
        MessageHistory(
            messages = initialMessages.sortedBy { message -> message.messageId },
            hasMoreOlder = initialMessages.isNotEmpty(),
            isLoadingInitial = initialMessages.isEmpty()
        )
    )
    val state: StateFlow<MessageHistory> = _state.asStateFlow()

    /**
     * Number of collectors of [state]. A window nobody watches can be dropped
     * from the session's cache: only the screen that collects it can see its
     * updates, and a reopened chat gets a fresh window seeded from the cache.
     */
    val observerCount: Int get() = _state.subscriptionCount.value

    /**
     * Older pages run one at a time. A jump or a refresh does not take this
     * lock: it starts a new window instead, and the page it overtook is dropped
     * by the window id.
     */
    private val olderMutex = Mutex()

    /**
     * Pages towards the chat end (including the undiscovered range) run one at
     * a time, independently of older pages: after a jump both directions are
     * due, and serializing them made "page newer" wait for a slow "page
     * older".
     */
    private val newerMutex = Mutex()

    /** Monotonic id of the loaded window, published as [MessageHistory.windowId]. */
    private var windowSequence = 0L

    /** Only called under [previewLock], which serializes window replacement. */
    private fun nextWindowId(): Long {
        windowSequence += 1
        return windowSequence
    }

    /**
     * Guards [isPreviewWindow], [pendingLive] and the state transitions that
     * depend on them. Page requests of one direction are serialized by their
     * mutex; this lock additionally keeps live updates from landing in the
     * middle of a preview-to-network handoff.
     */
    private val previewLock = Any()

    /**
     * True while the window is only a local preview (the initial cache or a
     * seed) and no network page has landed yet. Live messages are buffered
     * instead of merged: the cache usually ends well below the newest
     * message, so appending live updates to it would leave a hole that
     * `loadLatest` can neither see nor fill.
     */
    private var isPreviewWindow = true

    /** Live messages received before the window can accept them, by id. */
    private val pendingLive = LinkedHashMap<Long, ChatMessage>()

    /** True when that tail was the newest block, so buffered live messages sit above it. */
    private var gapTailIsNewest = false

    /** [MessageHistory.hasMoreNewer] as it was when the gap was created. */
    private var gapTailHasMoreNewer = false

    /** First message id found by a previous jump in this window. */
    private var knownFirstId: Long? = null

    /**
     * Ids deleted while the dialog was open. A page that was already in
     * flight must not resurrect them.
     */
    private val deletedIds = LinkedHashSet<Long>()

    /**
     * Temporary id -> final id. A page fetched between `sendMessage` and
     * `UpdateMessageSendSucceeded` can otherwise show the same message twice.
     */
    private val aliases = LinkedHashMap<Long, Long>()

    /**
     * Loads (or refreshes) the newest page and merges it into the window.
     *
     * It never waits for a page in flight: a reconnect or a "jump to latest"
     * starts with this, and queueing it behind a slow older page made the jump
     * look broken. A page that lands from the previous window is dropped by the
     * window id instead.
     */
    suspend fun loadLatest(limit: Int = pageSize): Result<Unit> = loadLatestLocked(limit)

    private suspend fun loadLatestLocked(limit: Int): Result<Unit> {
        val hadMessages = synchronized(previewLock) { _state.value.messages.isNotEmpty() }
        val wasPreview = synchronized(previewLock) { isPreviewWindow }

        if (!hadMessages) {
            _state.update { it.copy(isLoadingInitial = true) }
        }

        return try {
            val page = pageLoader.load(fromMessageId = 0, limit = limit).getOrThrow()
            val fetched = page.messages
                .filterNot { message -> message.messageId in deletedIds }
                .filter { message -> message.sendState != MessageSendState.Failed }
                .sortedBy { message -> message.messageId }

            // The page was fetched outside the lock, so every decision below
            // must use the state as it is now, not the snapshot taken before
            // the request: live messages may have landed in between.
            synchronized(previewLock) {
                val current = _state.value
                val currentIds = current.messages.mapTo(HashSet()) { it.messageId }
                val currentNewest = current.newestMessageId

                // Message ids are not contiguous, so "adjacent" cannot be
                // inferred from id arithmetic: only an overlapping page may
                // be merged. A detached page would otherwise leave an
                // invisible hole that older paging can never fill.
                val pageIsDetached = current.messages.isNotEmpty() &&
                    fetched.isNotEmpty() &&
                    fetched.none { message -> message.messageId in currentIds } &&
                    currentNewest != null &&
                    fetched.last().messageId > currentNewest

                // An undiscovered gap means the window is a far-away block
                // that the newest page does not overlap: refreshing to the
                // end has to replace it. A cache preview is replaced as well:
                // the server page is authoritative for its range, so edited
                // rows are refreshed and rows deleted on the server disappear
                // instead of lingering from the cache.
                val replace = current.messages.isEmpty() ||
                    current.hasMoreNewer ||
                    current.hasUnloadedGap ||
                    wasPreview ||
                    pageIsDetached

                // A replacement starts a new window. Every page already in
                // flight belongs to the old one; merging it into the new block
                // would splice an unrelated range into it.
                val windowId = if (replace) nextWindowId() else current.windowId

                val fetchedNewest = fetched.lastOrNull()?.messageId
                val replayed = pendingLive.values
                    .filter { message ->
                        message.messageId !in deletedIds &&
                            message.messageId !in aliases &&
                            (fetchedNewest == null || message.messageId > fetchedNewest)
                    }
                    .sortedBy { message -> message.messageId }
                pendingLive.clear()

                isPreviewWindow = false
                gapTailIsNewest = false
                gapTailHasMoreNewer = false

                _state.update { state ->
                    val window = if (replace) {
                        fetched
                    } else {
                        mergeLists(state.messages, fetched)
                    }
                    val messages = if (replayed.isEmpty()) {
                        window
                    } else {
                        mergeLists(window, replayed)
                    }

                    state.copy(
                        messages = messages,
                        windowId = windowId,
                        isLoadingInitial = false,
                        isLoadingOlder = false,
                        hasMoreNewer = false,
                        totalCount = page.totalCount ?: state.totalCount,
                        newerMessages = emptyList(),
                        hasUnloadedGap = false,
                        // A refresh must not lower a flag that an older-page
                        // request already answered; the newest page is only a
                        // probe when the window was replaced. Replayed live
                        // messages keep the window non-empty even when the
                        // page came back empty.
                        hasMoreOlder = when {
                            replace -> fetched.isNotEmpty() || replayed.isNotEmpty()
                            else -> state.hasMoreOlder
                        }
                    )
                }
            }

            Result.success(Unit)
        } catch (exception: CancellationException) {
            // A cancelled first page must not leave the window claiming it is
            // still loading: every screen that waits for that flag would hang
            // on its skeleton forever.
            synchronized(previewLock) {
                _state.update { it.copy(isLoadingInitial = false) }
            }
            throw exception
        } catch (exception: Exception) {
            // Keep the preview (and its buffered live messages) so a retry
            // still shows the cached window.
            synchronized(previewLock) {
                _state.update { it.copy(isLoadingInitial = false) }
            }
            Result.failure(exception)
        }
    }

    /**
     * Prepends the page that precedes the oldest loaded message.
     *
     * @return whether there is still older history left after this page.
     */
    suspend fun loadOlder(limit: Int = pageSize): Result<Boolean> = olderMutex.withLock {
        val current = _state.value

        // The page must not merge into a window that replaced this one while
        // it was in flight (a jump, a jump to the beginning, a refresh that
        // left a different range).
        val generation = current.windowId

        if (current.messages.isEmpty()) {
            return@withLock loadLatestLocked(limit)
                .map { _state.value.hasMoreOlder }
        }

        if (!current.hasMoreOlder) {
            return@withLock Result.success(false)
        }

        val anchor = current.messages.first().messageId
        _state.update { it.copy(isLoadingOlder = true) }

        try {
            val collected = LinkedHashMap<Long, ChatMessage>()
            var cursor = anchor
            var requests = 0
            var reachedStart = false

            // TDLib may return fewer messages than requested even when older
            // messages exist. Keep advancing the cursor until the page is
            // full, the chat start is reached, or the request budget is spent.
            while (collected.size < limit && requests < maxRequestsPerPage) {
                val need = limit - collected.size
                // The anchor comes back in the page, so ask for one extra
                // message to fill `need` new entries. Asking for `need` alone
                // wastes the slot on the anchor and eventually requests a
                // one-message page that contains only the anchor, which used
                // to be mistaken for the beginning of the chat.
                val requestLimit = (need + 1).coerceAtMost(100)
                val page = pageLoader.load(fromMessageId = cursor, limit = requestLimit)
                    .getOrThrow()
                requests++

                if (page.messages.isEmpty()) {
                    reachedStart = true
                    break
                }

                val fresh = page.messages.filter { message ->
                    message.messageId < cursor && message.messageId !in deletedIds
                }

                if (fresh.isEmpty()) {
                    // The response cannot move the cursor. Treat it as the
                    // start only when the provider did not tell us that more
                    // messages exist; otherwise keep the flag so a later
                    // scroll can retry instead of ending the chat forever.
                    val knownMore = page.totalCount
                        ?.let { total -> total > _state.value.messages.size }
                        ?: false
                    reachedStart = !knownMore
                    break
                }

                fresh.forEach { message -> collected[message.messageId] = message }

                // The first message id marks the beginning of the chat. This
                // saves the extra one-message probe that would otherwise be
                // needed to discover it.
                if (fresh.any { message -> message.messageId <= 1 }) {
                    reachedStart = true
                    break
                }

                val nextCursor = fresh.minOf { message -> message.messageId }
                if (nextCursor >= cursor) {
                    reachedStart = true
                    break
                }

                cursor = nextCursor

                page.totalCount?.let { total ->
                    _state.update { state -> state.copy(totalCount = total) }
                }
            }

            val hasMore = !reachedStart

            val applied = synchronized(previewLock) {
                if (_state.value.windowId != generation) {
                    // The window was replaced while this page was in flight: it
                    // belongs to the old range and is dropped, not merged.
                    _state.update { it.copy(isLoadingOlder = false) }
                    false
                } else {
                    mergeMessages(collected.values.toList(), replace = false)
                    trimWindow(dropNewest = true)
                    _state.update { it.copy(hasMoreOlder = hasMore, isLoadingOlder = false) }
                    true
                }
            }

            // A stale page reports no progress: the caller must not page the
            // new window from an answer about the old one.
            Result.success(if (applied) hasMore else false)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            _state.update { it.copy(isLoadingOlder = false) }
            Result.failure(exception)
        }
    }

    /**
     * Replaces the window with a block around [messageId], so a pinned or
     * linked message can be opened without paging the whole chat.
     *
     * The block spans both sides of the target. A window that only reaches
     * down to the target leaves a restored scroll anchor with nothing below
     * it: the list clamps against its own end, so reopening the chat lands a
     * screen above the message the reader left and saves that wrong anchor,
     * which walked the position further up on every visit. Newer history is
     * requested in the same call, so [MessageHistory.hasMoreNewer] stays true
     * until a later page proves the chat ends.
     */
    suspend fun loadAround(messageId: Long, radius: Int = pageSize): Result<Boolean> =
        run {
            if (radius <= 0) {
                return@run Result.failure(
                    IllegalArgumentException("Radius must be positive")
                )
            }

            val requestLimit = (radius + 1).coerceAtMost(100)

            // Half of the block sits below the target: TDLib answers a
            // negative offset with additional newer messages, so one request
            // covers both directions and the anchor keeps a viewport of rows
            // underneath it.
            val newerShare = requestLimit / 2

            return@run try {
                val page = pageLoader.load(
                    fromMessageId = messageId,
                    limit = requestLimit,
                    offset = -newerShare
                ).getOrThrow()
                val block = page.messages
                    .filterNot { message -> message.messageId in deletedIds }
                    .filter { message -> message.sendState != MessageSendState.Failed }
                    .sortedBy { message -> message.messageId }

                if (block.isEmpty()) {
                    Result.success(false)
                } else {
                    synchronized(previewLock) {
                        isPreviewWindow = false
                        gapTailIsNewest = false
                        gapTailHasMoreNewer = false
                        _state.value = MessageHistory(
                            messages = block,
                            hasMoreOlder = block.first().messageId > 1,
                            isLoadingInitial = false,
                            isLoadingOlder = false,
                            hasMoreNewer = true,
                            totalCount = page.totalCount,
                            windowId = nextWindowId()
                        )
                    }

                    Result.success(block.any { message -> message.messageId == messageId })
                }
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                _state.update { it.copy(isLoadingOlder = false) }
                Result.failure(exception)
            }
        }

    /**
     * Jumps to the true beginning of the chat without paging the whole
     * history. The oldest message id is found with a binary search over
     * `getChatHistory` anchors, the first page is fetched directly, and the
     * previously loaded window is kept as the far-end preview with an
     * undiscovered gap in between.
     */
    suspend fun jumpToBeginning(limit: Int = pageSize): Result<Boolean> =
        run {
            val snapshot = synchronized(previewLock) { _state.value }
            val upper = snapshot.newestMessageId
                ?: return@run Result.success(false)

            // A window that already starts at the first message has nothing to
            // fetch: searching again would spend dozens of probes to find a
            // start the window is already sitting on.
            if (snapshot.messages.isNotEmpty() && !snapshot.hasMoreOlder) {
                return@run Result.success(true)
            }

            return@run try {
                val pageLimit = limit.coerceIn(2, 100)
                val page = loadHeadPage(pageLimit, upper).getOrThrow()

                val head = page.messages
                    .filterNot { message -> message.messageId in deletedIds }
                    .filter { message -> message.sendState != MessageSendState.Failed }
                    .sortedBy { message -> message.messageId }

                if (head.isEmpty()) {
                    return@run Result.success(false)
                }

                synchronized(previewLock) {
                    val current = _state.value
                    val headNewest = head.last().messageId
                    val tail = current.messages
                        .filter { message -> message.messageId > headNewest }
                        .takeLast(pageSize)
                    val hasGap = tail.isNotEmpty()

                    // Closing the gap can join buffered live messages above
                    // the retained tail, but only when it was the newest
                    // block: otherwise there is still unfetched history
                    // beyond it.
                    gapTailIsNewest = hasGap && !current.hasMoreNewer
                    gapTailHasMoreNewer = current.hasMoreNewer
                    isPreviewWindow = false

                    _state.value = MessageHistory(
                        messages = head,
                        hasMoreOlder = false,
                        isLoadingInitial = false,
                        isLoadingOlder = false,
                        hasMoreNewer = tail.isNotEmpty() || current.hasMoreNewer,
                        totalCount = page.totalCount ?: current.totalCount,
                        newerMessages = if (hasGap) tail else emptyList(),
                        hasUnloadedGap = hasGap,
                        windowId = nextWindowId()
                    )
                }

                Result.success(true)
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                _state.update { state -> state.copy(isLoadingOlder = false) }
                Result.failure(exception)
            }
        }

    /**
     * Loads the next page towards the end of the chat.
     *
     * With an undiscovered gap it fills the range between the head block and
     * the retained tail; scrolling calls it repeatedly until the two meet.
     * Without a gap it still continues downwards: a window restored from the
     * cache or loaded around a jump target ends before the chat's end, and
     * without this the list could not scroll past it at all.
     */
    suspend fun loadGap(limit: Int = pageSize): Result<Boolean> = newerMutex.withLock {
        val snapshot = synchronized(previewLock) { _state.value }

        // The page must not close a gap of a window that was replaced while it
        // was in flight.
        val generation = snapshot.windowId

        if (!snapshot.hasUnloadedGap || snapshot.newerMessages.isEmpty()) {
            return@withLock if (snapshot.hasMoreNewer && snapshot.messages.isNotEmpty()) {
                loadNewerPage(limit)
            } else {
                Result.success(false)
            }
        }

        val headNewest = snapshot.messages.lastOrNull()?.messageId
            ?: return@withLock Result.success(false)

        try {
            val pageLimit = limit.coerceIn(2, 100)
            val page = pageLoader.load(
                fromMessageId = headNewest,
                limit = pageLimit,
                offset = -(pageLimit - 1)
            ).getOrThrow()

            val fetched = page.messages
                .filterNot { message -> message.messageId in deletedIds }
                .filter { message -> message.sendState != MessageSendState.Failed }
                .filter { message -> message.messageId > headNewest }
                .sortedBy { message -> message.messageId }

            synchronized(previewLock) {
                val current = _state.value

                if (current.windowId != generation) {
                    // The window was replaced while this page was in flight.
                    Result.success(false)
                } else if (!current.hasUnloadedGap || current.newerMessages.isEmpty()) {
                    Result.success(false)
                } else {
                    val freshHeadNewest = current.messages.lastOrNull()?.messageId
                    val freshTailOldest = current.newerMessages.first().messageId

                    if (freshHeadNewest == null) {
                        Result.success(false)
                    } else {
                        val applicable = fetched.filter { message ->
                            message.messageId > freshHeadNewest
                        }
                        val reachesTail = applicable.any { message ->
                            message.messageId >= freshTailOldest
                        }
                        val inGap = applicable.filter { message ->
                            message.messageId < freshTailOldest
                        }

                        when {
                            !reachesTail && inGap.isEmpty() -> {
                                // An empty page is not proof that the gap is
                                // closed: keeping it lets a retry (or a later
                                // scroll) fill the range instead of silently
                                // dropping the retained tail.
                                Result.success(false)
                            }

                            reachesTail -> {
                                var joined = mergeLists(current.messages, inGap)
                                joined = mergeLists(joined, current.newerMessages)
                                var hasMoreNewer = current.hasMoreNewer

                                if (gapTailIsNewest) {
                                    val tailNewest = current.newerMessages.last().messageId
                                    val replayed = pendingLive.values
                                        .filter { message ->
                                            message.messageId > tailNewest &&
                                                message.messageId !in deletedIds &&
                                                message.messageId !in aliases
                                        }
                                        .sortedBy { message -> message.messageId }
                                    pendingLive.clear()
                                    joined = mergeLists(joined, replayed)
                                    hasMoreNewer = gapTailHasMoreNewer
                                }

                                gapTailIsNewest = false
                                gapTailHasMoreNewer = false

                                _state.value = current.copy(
                                    messages = joined,
                                    newerMessages = emptyList(),
                                    hasUnloadedGap = false,
                                    hasMoreNewer = hasMoreNewer
                                )
                                Result.success(true)
                            }

                            else -> {
                                _state.value = current.copy(
                                    messages = mergeLists(current.messages, inGap)
                                )
                                Result.success(true)
                            }
                        }
                    }
                }
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Result.failure(exception)
        }
    }

    /**
     * Appends the page that follows the newest loaded message, for a window
     * that is not the newest block and has no retained tail to join.
     */
    private suspend fun loadNewerPage(limit: Int): Result<Boolean> {
        val snapshot = synchronized(previewLock) { _state.value }
        val newest = snapshot.newestMessageId ?: return Result.success(false)

        // The page must not extend a window that was replaced meanwhile.
        val generation = snapshot.windowId
        val pageLimit = limit.coerceIn(2, 100)

        return try {
            val page = pageLoader.load(
                fromMessageId = newest,
                limit = pageLimit,
                // The anchor comes back in the page, so ask for the messages
                // after it in the same way the gap filler does.
                offset = -(pageLimit - 1)
            ).getOrThrow()

            val fetched = page.messages
                .filterNot { message -> message.messageId in deletedIds }
                .filter { message -> message.sendState != MessageSendState.Failed }
                .filter { message -> message.messageId > newest }
                .sortedBy { message -> message.messageId }

            synchronized(previewLock) {
                val current = _state.value
                val currentNewest = current.newestMessageId

                if (current.windowId != generation) {
                    // The window was replaced while this page was in flight.
                    Result.success(false)
                } else if (!current.hasMoreNewer || currentNewest == null) {
                    Result.success(false)
                } else {
                    val applicable = fetched.filter { message ->
                        message.messageId > currentNewest
                    }

                    // Only a page with nothing newer than the anchor proves
                    // the end. A short page is not proof: TDLib answers with
                    // fewer messages than asked while newer ones exist, and
                    // treating that as the end of the chat is what left the
                    // newest messages unreachable after a jump.
                    val reachedEnd = page.messages.none { message ->
                        message.messageId > newest
                    }

                    when {
                        applicable.isEmpty() && !reachedEnd -> {
                            // The page was not empty, but everything in it is
                            // already loaded: a live update advanced the
                            // window meanwhile. Keep the flag so the next
                            // request starts from the newer anchor instead of
                            // ending the chat forever.
                            Result.success(false)
                        }

                        applicable.isEmpty() -> {
                            // Nothing newer exists, so the window is the newest
                            // block again and the updates buffered while it was
                            // a slice can finally land above it.
                            val tailNewest = current.messages.lastOrNull()?.messageId
                            val replayed = pendingLive.values
                                .filter { message ->
                                    message.messageId !in deletedIds &&
                                        message.messageId !in aliases &&
                                        (
                                            tailNewest == null ||
                                                message.messageId > tailNewest
                                            )
                                }
                                .sortedBy { message -> message.messageId }
                            pendingLive.clear()

                            _state.value = current.copy(
                                messages = mergeLists(current.messages, replayed),
                                hasMoreNewer = false,
                                totalCount = page.totalCount ?: current.totalCount
                            )
                            Result.success(false)
                        }

                        else -> {
                            _state.value = current.copy(
                                messages = mergeLists(current.messages, applicable),
                                hasMoreNewer = !reachedEnd,
                                totalCount = page.totalCount ?: current.totalCount
                            )
                            trimWindow(dropNewest = false)
                            Result.success(true)
                        }
                    }
                }
            }
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Result.failure(exception)
        }
    }

    /**
     * The oldest page of the chat, in as few requests as the provider allows.
     *
     * Telegram answers a negative offset from the very first possible id with
     * the chat's first page, so the start arrives in one request; that answer
     * is used only once a probe proves nothing sits older than it. A provider
     * without the shortcut, and any answer that does not check out, falls back
     * to the binary search of [findFirstMessageId], which costs a logarithmic
     * number of tiny requests instead of the single one.
     */
    private suspend fun loadHeadPage(pageLimit: Int, upper: Long): Result<MessagePage> {
        // An earlier jump in this window already found the start.
        knownFirstId?.let { firstId ->
            return pageLoader.load(firstId, pageLimit, offset = -(pageLimit - 1))
        }

        pageLoader.firstAnchor()?.let { anchor ->
            val page = pageLoader.load(anchor, pageLimit, offset = -(pageLimit - 1)).getOrNull()

            if (page != null && page.messages.isNotEmpty() && isChatStart(page)) {
                knownFirstId = page.messages.minOf { message -> message.messageId }
                return Result.success(page)
            }
        }

        val firstId = findFirstMessageId(upper)
        knownFirstId = firstId

        // TDLib has no "oldest page" call; a negative offset asks for the
        // first message plus newer messages around it.
        return pageLoader.load(firstId, pageLimit, offset = -(pageLimit - 1))
    }

    /** True when no message exists older than the oldest one in [page]. */
    private suspend fun isChatStart(page: MessagePage): Boolean {
        val oldest = page.messages.minOf { message -> message.messageId }
        val probeAnchor = pageLoader.alignAnchor(oldest - 1)

        // No message can exist at or below that anchor, so the page is the
        // beginning without another request.
        if (probeAnchor <= 0) return true

        val probe = pageLoader.load(probeAnchor, limit = 1).getOrNull() ?: return false
        return probe.messages.none { message -> message.messageId < oldest }
    }

    /**
     * Binary-searches the first existing message id. `getChatHistory` returns
     * the anchor or the closest older message, so a midpoint without messages
     * proves the chat starts later. This costs a logarithmic number of tiny
     * requests and never walks the history.
     */
    private suspend fun findFirstMessageId(upper: Long): Long {
        var low = 1L
        var high = upper.coerceAtLeast(1L)
        var probes = 0

        while (low < high && probes < 64) {
            val mid = low + (high - low) / 2
            val probe = pageLoader.alignAnchor(mid)

            // The anchor has no valid id at or below it, so no page can hold
            // one either; asking would only fetch an unrelated block.
            if (probe <= 0) {
                low = mid + 1
                probes++
                continue
            }

            // A probe that never answers must not freeze the whole jump; its
            // failure is skipped instead and the final page load decides.
            val page = pageLoader.load(fromMessageId = probe, limit = 1).getOrNull()

            if (page == null) {
                low = mid + 1
                probes++
                continue
            }

            val closest = page.messages
                .mapNotNull { message -> message.messageId.takeIf { id -> id in 1..mid } }
                .maxOrNull()

            if (closest == null) {
                low = mid + 1
            } else {
                high = closest
            }

            probes++
        }

        return high
    }

    /**
     * Pages history backwards until [messageId] is part of the window.
     *
     * A target newer than a [loadAround] block is fetched by loading around
     * it instead; a target above a contiguous window that is not in it was
     * deleted (or is newer than the newest page), so paging would be wasted.
     */
    suspend fun loadUntilLoaded(messageId: Long, limit: Int = pageSize): Result<Boolean> {
        val initial = _state.value

        if (initial.contains(messageId)) return Result.success(true)

        val initialNewest = initial.newestMessageId
        if (initial.hasMoreNewer && initialNewest != null && messageId > initialNewest) {
            return loadAround(messageId, radius = limit)
        }

        val initialOldest = initial.oldestMessageId
        if (initialOldest != null && messageId > initialOldest) return Result.success(false)

        var pages = 0

        while (pages < maxJumpPages) {
            val result = loadOlder(limit)
            result.exceptionOrNull()?.let { return Result.failure(it) }

            val state = _state.value

            if (state.contains(messageId)) return Result.success(true)

            val oldest = state.oldestMessageId
            if (oldest != null && messageId > oldest) return Result.success(false)

            if (!state.hasMoreOlder || state.messages.isEmpty()) break

            pages++
        }

        return Result.success(_state.value.contains(messageId))
    }

    /**
     * Seeds the window with messages restored from the local cache, so a chat
     * can render its history before the first network page arrives.
     *
     * A seed is accepted only while the window is still an empty preview. A
     * cache read that resolves after the network already proved the chat
     * empty must not resurrect old messages.
     */
    fun seed(messages: List<ChatMessage>) {
        if (messages.isEmpty()) return

        val restorable = messages
            .filter { message -> message.sendState == MessageSendState.Sent }
            .sortedBy { message -> message.messageId }

        if (restorable.isEmpty()) return

        synchronized(previewLock) {
            val state = _state.value
            if (!isPreviewWindow || state.messages.isNotEmpty()) return

            _state.value = MessageHistory(
                messages = restorable,
                hasMoreOlder = true,
                isLoadingInitial = false,
                windowId = nextWindowId()
            )
        }
    }

    /** Merges messages coming from a live update. */
    fun merge(incoming: List<ChatMessage>) {
        if (incoming.isEmpty()) return

        val accepted = incoming.filter { message ->
            aliases[message.messageId] == null && message.messageId !in deletedIds
        }

        if (accepted.isEmpty()) return

        synchronized(previewLock) {
            if (isPreviewWindow) {
                // The preview has no network block around it yet. Buffering
                // keeps the cached window intact and lets loadLatest replay
                // only the messages that are newer than its page.
                accepted.forEach(::bufferLive)
                return
            }

            val current = _state.value
            val oldest = current.oldestMessageId
            val newest = current.newestMessageId

            if (current.hasMoreNewer && oldest != null && newest != null) {
                // While the window is an older block, everything above it is
                // outside the window. Merging it would create a hole that
                // older paging cannot fill, so it is buffered until a refresh
                // or a gap join lands. Ids below the block are already
                // outside the paging range and are dropped.
                val inWindow = ArrayList<ChatMessage>(accepted.size)

                accepted.forEach { message ->
                    when {
                        message.messageId > newest -> bufferLive(message)
                        message.messageId >= oldest -> inWindow += message
                    }
                }

                if (inWindow.isNotEmpty()) {
                    mergeMessages(inWindow, replace = false)
                }
            } else {
                // The window is the newest block: new ids extend it, and an
                // id below the oldest one is older than anything pagination
                // can prepend here.
                val inWindow = if (oldest == null) {
                    accepted
                } else {
                    accepted.filter { message -> message.messageId >= oldest }
                }

                if (inWindow.isNotEmpty()) {
                    mergeMessages(inWindow, replace = false)
                }
            }
        }
    }

    /**
     * Keeps one window bounded while it is paged in a single direction.
     *
     * The far end from the viewport is dropped and the pagination flag on that
     * side is turned back on: the window no longer reaches that end of the
     * chat, so scrolling back pages it again instead of believing it is
     * complete. Live messages above a window that no longer reaches the chat
     * end are buffered by [merge] and replayed once newer paging lands there,
     * so nothing is lost.
     */
    private fun trimWindow(dropNewest: Boolean, max: Int = MaxWindowMessages) {
        _state.update { state ->
            // The two-block gap keeps its own tail; trimming would split it.
            if (state.hasUnloadedGap) return@update state

            val excess = state.messages.size - max
            if (excess <= 0) return@update state

            state.copy(
                messages = if (dropNewest) {
                    state.messages.dropLast(excess)
                } else {
                    state.messages.drop(excess)
                },
                hasMoreNewer = state.hasMoreNewer || dropNewest,
                hasMoreOlder = state.hasMoreOlder || !dropNewest
            )
        }
    }

    /**
     * True when any message of the window — including the buffered live ones —
     * matches [predicate]. Lets an update pass skip a window it cannot affect
     * without walking and copying its messages.
     */
    fun anyMessage(predicate: (ChatMessage) -> Boolean): Boolean {
        synchronized(previewLock) {
            return _state.value.messages.any(predicate) ||
                _state.value.newerMessages.any(predicate) ||
                pendingLive.values.any(predicate)
        }
    }

    /** Applies a live update to every message of the window. */
    fun mutate(transform: (ChatMessage) -> ChatMessage) {
        synchronized(previewLock) {
            pendingLive.keys.toList().forEach { id ->
                pendingLive[id] = transform(pendingLive.getValue(id))
            }

            _state.update { state ->
                state.copy(
                    messages = state.messages.map(transform),
                    newerMessages = state.newerMessages.map(transform)
                )
            }
        }
    }

    fun remove(messageIds: Set<Long>) {
        if (messageIds.isEmpty()) return

        messageIds.forEach { id ->
            deletedIds += id
            aliases.remove(id)
        }

        // A page that was fetched before the delete may still be merged
        // later; the tombstone set is what keeps it out. Keep the set small.
        while (deletedIds.size > MaxDeletedIds) {
            deletedIds.remove(deletedIds.first())
        }

        synchronized(previewLock) {
            pendingLive.keys.removeAll { id -> id in messageIds }

            _state.update { state ->
                val head = state.messages.filterNot { it.messageId in messageIds }
                val tail = state.newerMessages.filterNot { it.messageId in messageIds }

                when {
                    // The head block is empty, so the retained tail becomes
                    // the only window. It stays a newer block (hasMoreNewer
                    // is already true) but is no longer separated from a head.
                    head.isEmpty() && tail.isNotEmpty() -> state.copy(
                        messages = tail,
                        newerMessages = emptyList(),
                        hasUnloadedGap = false
                    )

                    // The retained tail lost every message: drop the gap and
                    // let live updates extend the head block again.
                    tail.isEmpty() && state.newerMessages.isNotEmpty() -> {
                        gapTailIsNewest = false
                        gapTailHasMoreNewer = false
                        state.copy(
                            messages = head,
                            newerMessages = emptyList(),
                            hasUnloadedGap = false,
                            hasMoreNewer = false
                        )
                    }

                    else -> state.copy(messages = head, newerMessages = tail)
                }
            }
        }
    }

    /** Replaces a temporary/live message id with its final message. */
    fun replace(oldMessageId: Long, message: ChatMessage) {
        if (oldMessageId != message.messageId) {
            aliases[oldMessageId] = message.messageId
            while (aliases.size > MaxAliases) {
                aliases.remove(aliases.keys.first())
            }
        }

        synchronized(previewLock) {
            // A message sent while the preview is showing is still buffered;
            // rewrite its temporary id so replay never reintroduces it.
            if (pendingLive.remove(oldMessageId) != null) {
                pendingLive[message.messageId] = message
                trimPendingLive()
            }

            _state.update { state ->
                val inWindow = state.messages.any {
                    it.messageId == oldMessageId || it.messageId == message.messageId
                }
                val inTail = state.newerMessages.any {
                    it.messageId == oldMessageId || it.messageId == message.messageId
                }

                if (!inWindow && !inTail) {
                    state
                } else {
                    state.copy(
                        messages = if (inWindow) {
                            replaceIn(state.messages, oldMessageId, message)
                        } else {
                            state.messages
                        },
                        newerMessages = if (inTail) {
                            replaceIn(state.newerMessages, oldMessageId, message)
                        } else {
                            state.newerMessages
                        }
                    )
                }
            }
        }
    }

    private fun replaceIn(
        messages: List<ChatMessage>,
        oldId: Long,
        message: ChatMessage
    ): List<ChatMessage> {
        return (messages.filterNot {
            it.messageId == oldId || it.messageId == message.messageId
        } + message).sortedBy { it.messageId }
    }

    private fun bufferLive(message: ChatMessage) {
        pendingLive.remove(message.messageId)
        pendingLive[message.messageId] = message
        trimPendingLive()
    }

    private fun trimPendingLive() {
        while (pendingLive.size > MaxPendingLive) {
            pendingLive.remove(pendingLive.keys.first())
        }
    }

    private fun mergeMessages(incoming: List<ChatMessage>, replace: Boolean) {
        if (incoming.isEmpty() && !replace) return

        _state.update { state ->
            if (incoming.isEmpty() && !replace) {
                state
            } else {
                val current = if (replace) emptyList() else state.messages
                state.copy(messages = mergeLists(current, incoming))
            }
        }
    }

    /** Merges two id-keyed blocks, letting [incoming] win on duplicates. */
    private fun mergeLists(
        base: List<ChatMessage>,
        incoming: List<ChatMessage>
    ): List<ChatMessage> {
        if (incoming.isEmpty()) return base
        if (base.isEmpty()) return incoming.sortedBy { it.messageId }

        val byId = LinkedHashMap<Long, ChatMessage>(base.size + incoming.size)

        base.forEach { message -> byId[message.messageId] = message }
        incoming.forEach { message ->
            if (message.messageId !in deletedIds) {
                byId[message.messageId] = message
            }
        }

        return byId.values.sortedBy { it.messageId }
    }

    private companion object {
        /** Messages kept in one window; the far end is dropped beyond this. */
        const val MaxWindowMessages = 400

        const val MaxDeletedIds = 4_096
        const val MaxAliases = 1_024
        const val MaxPendingLive = 256
    }
}

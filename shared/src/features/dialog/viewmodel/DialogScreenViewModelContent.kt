package com.mrboomdev.scrollix.features.dialog.viewmodel

import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.MessageHistory
import com.mrboomdev.scrollix.data.model.MessageReactionOption
import com.mrboomdev.scrollix.data.model.MessageReply
import com.mrboomdev.scrollix.data.model.MessageSendState
import com.mrboomdev.scrollix.data.model.UndiscoveredMessagesMessageId
import com.mrboomdev.scrollix.data.model.UploadProgressStore
import com.mrboomdev.scrollix.data.model.groupMessageAlbums
import com.mrboomdev.scrollix.data.outbox.OutboxEntry
import com.mrboomdev.scrollix.data.outbox.OutboxEntryKind
import com.mrboomdev.scrollix.data.outbox.OutboxEntryState
import com.mrboomdev.scrollix.data.outbox.OutboxManager
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.DialogScrollPositionStore
import com.mrboomdev.scrollix.data.storage.currentTimeMillis
import com.mrboomdev.scrollix.features.dialog.ScrollRequest
import com.mrboomdev.scrollix.features.dialog.WallpaperImageCache
import com.mrboomdev.scrollix.features.dialog.bots.loadBotCommands
import com.mrboomdev.scrollix.features.dialog.search.SearchPageSize
import com.mrboomdev.scrollix.features.dialog.search.applySearchFilters
import com.mrboomdev.scrollix.features.dialog.translateNewMessages
import com.mrboomdev.scrollix.ui.components.decodeImageBitmap
import com.mrboomdev.scrollix.ui.notice.NoticeCenter

import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

/**
 * Data plumbing for the chat screen: collects the dialog, its history, the
 * outbox and settings, then keeps the rows the list renders in sync. Everything
 * here runs once per ViewModel, not per recomposition.
 */
internal fun DialogScreenViewModel.observe() {
    viewModelScope.launch {
        AppSettingsStore.state.collect { current ->
            settings = current
            refreshDoubleTapReaction()
            refreshWallpaper()
        }
    }

    viewModelScope.launch {
        ApiManager.sessions.collect { loaded -> allSessions = loaded }
    }

    viewModelScope.launch {
        val currentSession = session ?: return@launch

        currentSession.dialogs.collect { loaded ->
            dialogs = loaded
            reconcileRemoteDraft()
            captureUnreadBoundary()
            resolvePinnedMessage()
            refreshHeaderStatus()
            refreshWallpaper()
        }
    }

    viewModelScope.launch {
        val currentSession = session ?: return@launch

        currentSession.isConnected.collect { connected ->
            isConnected = connected
            refreshHeaderStatus()

            // TDLib rejects every call until it has its parameters. A chat
            // opened right after a restart used to ask for the pin too early,
            // the request failed with "Initialization parameters are
            // needed" and the banner stayed empty forever.
            if (connected) {
                viewModelScope.launch {
                    currentSession.loadPinnedMessageId(providerDialogId)
                    resolvePinnedMessage()
                }

                loadBotCommands()
                markNewestRead()
            }

            // A first page requested while the session was still connecting
            // can fail for good. The first successful connection is the
            // moment to ask again instead of leaving the chat empty.
            if (connected && initialLoadFailed) reloadInitialMessages()
        }
    }

    viewModelScope.launch {
        session?.messageHistory(providerDialogId, threadId)?.collect { loaded ->
            applyHistory(loaded)
        }
    }

    viewModelScope.launch {
        OutboxManager.entries.collect { entries ->
            pendingOutboxEntries = entries.filter { entry ->
                entry.accountId == accountId &&
                    entry.providerDialogId == providerDialogId &&
                    entry.threadId == threadId &&
                    // Scheduled sends wait in the server queue, so they must
                    // not appear as pending rows in the history.
                    entry.scheduling == null &&
                    (
                        entry.kind == OutboxEntryKind.Text ||
                            entry.kind == OutboxEntryKind.Files
                        )
            }

            refreshPendingMessages()
        }
    }

    viewModelScope.launch {
        // Upload fractions arrive while a file is still on its way; the row
        // only needs rebuilding when this chat actually has queued sends.
        UploadProgressStore.progress.collect {
            if (pendingOutboxEntries.isNotEmpty()) {
                refreshPendingMessages()
            }
        }
    }

    viewModelScope.launch {
        snapshotFlow { searchQuery.text.toString() }
            .distinctUntilChanged()
            .collect { query -> runSearch(query) }
    }
}

/** Loads the chat once the screen is on stage. */
internal fun DialogScreenViewModel.begin() {
    // The screen calls this on every entry: a return from a profile, a jump
    // back from search, a recomposition after an overlay. Reloading the
    // window each time replaced the pages that were already loaded around the
    // reader's position and looked like the dialog reset itself.
    if (hasBegun) return
    hasBegun = true

    val currentSession = session

    if (currentSession == null) {
        error = "Account session not found"
        history = history.copy(isLoadingInitial = false)
        draftRestored = true
        NoticeCenter.error("Account session not found")
        return
    }

    error = null

    reloadInitialMessages()

    // The pin is read once the session is connected; asking for it here
    // failed with "Initialization parameters are needed" after a restart.
    if (currentSession.isConnected.value) {
        viewModelScope.launch {
            currentSession.loadPinnedMessageId(providerDialogId)
        }
    }

    restoreDraft()
    resolvePinnedMessage()
}

/**
 * Loads the page the chat opens on: the saved anchor for a chat that was left
 * in the middle, the newest page otherwise. It also serves as the retry of a
 * failed first load, so a chat can never sit on a skeleton with no way to ask
 * again.
 */
internal fun DialogScreenViewModel.reloadInitialMessages() {
    val currentSession = session ?: return

    initialLoadJob?.cancel()

    // A chat that was left in the middle has to sync the same range: the
    // cached page is already on screen and the server replaces it in place.
    val savedPosition = DialogScrollPositionStore.get(accountId, scrollPositionKey)

    // A chat with unread messages opens at the first unread one, not at the
    // newest page. The boundary is the message after the last read incoming
    // message, so the initial window is loaded around that id.
    val knownDialog = dialog ?: ApiManager.dialogs.value.firstOrNull { entry ->
        entry.account.id == accountId && entry.dialog.providerDialogId == providerDialogId
    }?.dialog
    val unreadBoundaryId = knownDialog
        ?.takeIf { entry -> entry.unreadCount > 0 }
        ?.lastReadInboxMessageId
        ?.takeIf { id -> id > 0L }

    initialLoadJob = viewModelScope.launch {
        initialLoadFailed = false

        val result: Result<Boolean> = withTimeoutOrNull(InitialLoadTimeoutMillis) {
            when {
                savedPosition != null && !savedPosition.atBottom -> {
                    currentSession.loadMessagesAround(
                        providerDialogId,
                        savedPosition.anchorMessageId,
                        threadId = threadId
                    )
                }

                unreadBoundaryId != null -> {
                    currentSession.loadMessagesAround(
                        providerDialogId,
                        unreadBoundaryId,
                        threadId = threadId
                    )
                }

                else -> currentSession.loadMessages(
                    providerDialogId,
                    threadId = threadId
                ).map { true }
            }
        } ?: Result.failure(IllegalStateException("Loading messages took too long"))

        val failure = result.exceptionOrNull() ?: return@launch

        // A request that failed or never answered must not leave the screen
        // behind a skeleton forever, and the retry has to be one tap away.
        initialLoadFailed = true
        history = history.copy(isLoadingInitial = false)
        error = failure.message ?: "Failed to load messages"

        NoticeCenter.error(
            message = failure.message ?: "Failed to load messages",
            retry = { reloadInitialMessages() }
        )
    }
}

/** Surfaces a message-list failure to the user; it used to be swallowed. */
internal fun DialogScreenViewModel.reportError(throwable: Throwable) {
    val message = throwable.message ?: "Failed to load messages"
    error = message
    NoticeCenter.error(message)
}

internal fun DialogScreenViewModel.applyHistory(loaded: MessageHistory) {
    history = loaded
    messages = loaded.messages

    recomputeDerived()
    captureUnreadBoundary()
    resolvePinnedMessage()
    markNewestRead()
    translateNewMessages()
}

/**
 * Rebuilds every list the UI reads from the raw history, the outbox and the
 * search results. Called whenever one of those inputs changes.
 */
internal fun DialogScreenViewModel.recomputeDerived() {
    val currentHistory = history

    val gap = if (!currentHistory.hasUnloadedGap || currentHistory.newerMessages.isEmpty()) {
        null
    } else {
        val headNewest = currentHistory.messages.lastOrNull()
        val tailOldest = currentHistory.newerMessages.firstOrNull()

        ChatMessage(
            providerId = currentHistory.messages.firstOrNull()?.providerId ?: "",
            accountId = accountId,
            providerDialogId = providerDialogId,
            messageId = UndiscoveredMessagesMessageId,
            senderId = 0,
            text = "",
            timestamp = if (headNewest != null && tailOldest != null) {
                (headNewest.timestamp + tailOldest.timestamp) / 2
            } else 0L,
            isOutgoing = false,
            isService = true
        )
    }

    val head = currentHistory.messages.groupMessageAlbums()

    // While the middle is undiscovered the far end is not rendered at all, so a
    // scroll can never jump over the unloaded range into loaded messages.
    // Filling the gap lazily merges the tail back in order.
    // A page boundary or an optimistic send can contribute the same row twice;
    // LazyColumn rejects duplicate keys, so the displayed list is deduplicated
    // by its stable identity.
    displayMessages = if (gap != null) {
        (head + gap).distinctBy { message -> message.rowId }
    } else {
        (head + (currentHistory.newerMessages + pendingMessages).groupMessageAlbums())
            .distinctBy { message -> message.rowId }
    }

    threadRailItems = (currentHistory.messages + currentHistory.newerMessages)
        .filter { message -> message.replyCount > 0 }

    messagesById = (currentHistory.messages + currentHistory.newerMessages)
        .associateBy { message -> message.messageId }

    gapRowId = gap?.rowId

    visibleMessages = if (searchQuery.text.isBlank()) {
        displayMessages
    } else {
        searchResults.groupMessageAlbums().distinctBy { message -> message.rowId }
    }

    trackLocallySentMessages()
    ensureMessageEmojiLoaded()
    loadMissingReplies()
}

/** Rebuilds pending rows, folding in the current upload fractions. */
internal fun DialogScreenViewModel.refreshPendingMessages() {
    val uploadProgress = UploadProgressStore.progress.value

    pendingMessages = pendingOutboxEntries.map { entry ->
        entry.toPendingMessage(uploadProgress)
    }

    recomputeDerived()
}

private fun OutboxEntry.toPendingMessage(
    uploadProgress: Map<String, Float>
): ChatMessage {
    return ChatMessage(
        providerId = providerId,
        accountId = accountId,
        providerDialogId = providerDialogId,
        messageId = localMessageId,
        senderId = 0,
        text = pendingText,
        timestamp = createdAt,
        isOutgoing = true,
        customEmojis = customEmojis,
        formatting = formatting,
        replyTo = replyToMessageId?.let { messageId -> MessageReply(messageId = messageId) },
        sendState = if (state == OutboxEntryState.Failed) {
            MessageSendState.Failed
        } else {
            MessageSendState.Sending
        },
        // An album reports the furthest of its files; a text send has none.
        uploadProgress = attachments
            .mapNotNull { attachment -> uploadProgress[attachment.path] }
            .maxOrNull()
    )
}

/** Applies the configured double-tap reaction, falling back to the quick list. */
internal fun DialogScreenViewModel.refreshDoubleTapReaction() {
    val preferred = settings.doubleTapReaction

    doubleTapReaction = if (preferred != null) {
        MessageReactionOption(
            emoji = preferred.emoji,
            customEmojiId = preferred.customEmojiId
        )
    } else {
        settings.reactionBar.firstOrNull()?.let { preference ->
            MessageReactionOption(
                emoji = preference.emoji,
                customEmojiId = preference.customEmojiId
            )
        }
    }
}

/**
 * The unread boundary is captured once per opened dialog: marking the messages
 * read must not remove the header while the chat stays open.
 */
internal fun DialogScreenViewModel.captureUnreadBoundary() {
    // A topic's unread counter belongs to the topic, not to the dialog row;
    // the rail shows it and the bottom of the list marks it read.
    if (isTopic) return

    val currentDialog = dialog ?: return

    if (unreadAtOpen == null) {
        unreadAtOpen = currentDialog.unreadCount
    }

    if (unreadAnchorResolved) return

    val unread = unreadAtOpen ?: return
    if (messages.isEmpty()) return

    unreadAnchorResolved = true
    if (unread <= 0) return

    // The provider knows the last message this account read; the first
    // incoming message after it is the boundary. That is exact even when the
    // window holds only part of a thousand unread messages. Without the id the
    // count estimates the boundary inside the loaded page.
    val lastReadId = currentDialog.lastReadInboxMessageId
    val exactIndex = lastReadId
        .takeIf { id -> id > 0L }
        ?.let { id ->
            messages.indexOfFirst { message ->
                message.messageId > id && !message.isOutgoing
            }
        }
        ?.takeIf { index -> index >= 0 }

    // The unread tail starts this many messages before the newest one.
    val start = (messages.size - unread).coerceIn(0, messages.lastIndex)
    val anchorIndex = exactIndex ?: (start until messages.size).firstOrNull { index ->
        !messages[index].isOutgoing
    } ?: start

    // Keep the raw id: the album base can change when an earlier member loads,
    // but the raw id stays inside allMessageIds of the row.
    unreadAnchorMessageId = messages[anchorIndex].messageId
}

/** Loads the pinned message when it sits outside the loaded window. */
internal fun DialogScreenViewModel.resolvePinnedMessage() {
    // The chat-level pin is not a pin of the topic.
    if (isTopic) {
        loadedPinnedMessage = null
        attemptedPinnedMessageId = null
        return
    }

    val pinnedId = dialog?.pinnedMessageId

    if (pinnedId == null) {
        loadedPinnedMessage = null
        attemptedPinnedMessageId = null
        return
    }

    if (messages.any { message -> pinnedId in message.allMessageIds }) return
    if (loadedPinnedMessage?.messageId == pinnedId) return
    if (attemptedPinnedMessageId == pinnedId) return

    val currentSession = session ?: return

    attemptedPinnedMessageId = pinnedId

    viewModelScope.launch {
        loadedPinnedMessage = currentSession.loadMessage(providerDialogId, pinnedId)
            .getOrNull()
    }
}

internal fun DialogScreenViewModel.markNewestRead() {
    // A topic is read through the rows the reader reaches, not by opening it.
    if (isTopic) return
    if (messages.isEmpty()) return

    // A chat opened at its unread boundary has not seen the newer rows yet.
    // Marking the newest message read here cleared the whole counter in one
    // step before the reader had scrolled through the unread tail.
    if (!unreadCleared && (unreadAtOpen ?: 0) > 0) return

    // A chat seeded from the cache opens before TDLib has its parameters,
    // and the read request then failed with "Initialization parameters are
    // needed". It is sent once the session reports a connection instead.
    if (!isConnected) return

    val newest = messages.lastOrNull()?.messageId ?: return
    if (newest == lastMarkedReadId) return

    val currentSession = session ?: return
    lastMarkedReadId = newest

    viewModelScope.launch {
        currentSession.markMessagesRead(
            providerDialogId = providerDialogId,
            messageIds = messages
                .takeLast(50)
                .map { message -> message.messageId }
                .toLongArray(),
            threadId = threadId
        )
    }
}

/**
 * Marks the conversation read up to the row the reader actually reached.
 * Called while scrolling, so the unread counter falls as the unread rows are
 * seen instead of jumping to zero the moment the chat opens.
 */
internal fun DialogScreenViewModel.markSeenThrough(messageId: Long) {
    if (messageId <= 0) return

    val newest = messages.lastOrNull()?.messageId
    if (messageId >= (newest ?: return)) {
        // The newest row is on screen: the unread tail is gone and later
        // history updates may mark it read normally again.
        unreadCleared = true
    }

    if (lastMarkedReadId?.let { marked -> messageId <= marked } == true) return

    val currentSession = session ?: return
    lastMarkedReadId = messageId

    // A scroll crosses many rows in a moment; only the last one has to
    // reach the server in that burst.
    readMarkerJob?.cancel()
    readMarkerJob = viewModelScope.launch {
        delay(300)

        currentSession.markMessagesRead(
            providerDialogId = providerDialogId,
            messageIds = longArrayOf(messageId),
            threadId = threadId
        )
    }
}

/**
 * A pending outgoing message is by definition one this device sent; messages
 * from another device arrive already marked as sent.
 */
internal fun DialogScreenViewModel.trackLocallySentMessages() {
    val pending = messages
        .filter { message -> message.isOutgoing && message.sendState == MessageSendState.Sending }
        .flatMap { message -> message.allMessageIds }

    if (pending.isEmpty()) return

    locallySentMessageIds = (locallySentMessageIds + pending)
        .toList()
        .takeLast(200)
        .toSet()
}

/** Loads the custom emoji used by stickers, reactions and poll options. */
internal fun DialogScreenViewModel.ensureMessageEmojiLoaded() {
    val currentSession = session ?: return

    val missing = messages
        .flatMap { message ->
            message.customEmojis.map { span -> span.emojiId } +
                message.reactions.mapNotNull { reaction -> reaction.customEmojiId } +
                message.poll?.options.orEmpty().flatMap { option ->
                    option.customEmojis.map { span -> span.emojiId }
                }
        }
        .distinct()
        .filter { id -> id !in customEmojiData && inFlightEmojiIds.add(id) }

    if (missing.isEmpty()) return

    viewModelScope.launch {
        val loaded = withContext(Dispatchers.Default) {
            missing.mapNotNull { id ->
                currentSession.loadCustomEmoji(id)?.let { asset -> id to asset }
            }.toMap()
        }

        inFlightEmojiIds.removeAll(missing)

        if (loaded.isNotEmpty()) {
            customEmojiData = customEmojiData + loaded.mapValues { (_, asset) -> asset.data }
            customEmojiAdaptive = customEmojiAdaptive + loaded
                .filterValues { asset -> asset.needsRepainting }
                .keys
        }
    }
}

/** Fetches quoted messages that are outside the loaded window. */
internal fun DialogScreenViewModel.loadMissingReplies() {
    val currentSession = session ?: return

    val missing = visibleMessages
        .mapNotNull { message -> message.replyTo?.messageId }
        .filter { id ->
            messages.none { it.messageId == id } &&
                id !in loadedReplies &&
                id !in attemptedReplyIds
        }
        .distinct()

    if (missing.isEmpty()) return

    attemptedReplyIds = attemptedReplyIds + missing

    viewModelScope.launch {
        val loaded = missing.mapNotNull { id ->
            currentSession.loadMessage(providerDialogId, id).getOrNull()
                ?.let { message -> id to message }
        }.toMap()

        if (loaded.isNotEmpty()) {
            loadedReplies = loadedReplies + loaded
        }
    }
}

internal fun DialogScreenViewModel.runSearch(query: String) {
    val trimmed = query.trim()

    if (trimmed.isEmpty() || session == null) {
        rawSearchResults = emptyList()
        searchResults = emptyList()
        isSearchPending = false
        isLoadingMoreSearch = false
        searchReachedEnd = false
        recomputeDerived()
        return
    }

    isSearchPending = true
    searchReachedEnd = false

    viewModelScope.launch {
        delay(300.milliseconds)

        // A newer keystroke owns the results now; this page is stale.
        if (searchQuery.text.toString().trim() != trimmed) return@launch

        val page = session?.searchMessages(providerDialogId, trimmed, SearchPageSize)
            ?.getOrDefault(emptyList())
            ?: emptyList()

        if (searchQuery.text.toString().trim() != trimmed) return@launch

        rawSearchResults = page
        applySearchFilters()

        isSearchPending = false
    }
}

/** Decodes the app wallpaper and the chat's own one outside composition. */
internal fun DialogScreenViewModel.refreshWallpaper() {
    val currentSettings = settings
    val currentDialog = dialog
    val currentSession = session

    wallpaperJob?.cancel()

    wallpaperJob = viewModelScope.launch {
        appWallpaper = if (currentSettings.hasCustomWallpaper) {
            val bytes = withContext(Dispatchers.IO) {
                AppSettingsStore.readWallpaper()
            }

            bytes?.let { data ->
                withContext(Dispatchers.Default) { decodeImageBitmap(data) }
            }
        } else {
            null
        }

        val wallpaper = currentDialog?.wallpaper

        if (wallpaper == null) {
            wallpaperImage = null
            wallpaperPending = false
            return@launch
        }

        val cacheKey = buildString {
            append(currentDialog.providerDialogId)
            append(':')
            append(wallpaper.fileUniqueId ?: wallpaper.fileId)
            append(':')
            append(wallpaper.thumbnailUniqueId ?: wallpaper.thumbnailFileId)
        }

        WallpaperImageCache.exact(cacheKey)?.let { cached ->
            wallpaperImage = cached
            wallpaperPending = false
            return@launch
        }

        // From here the picture has to be decoded: keep the default wallpaper
        // off screen until it is ready.
        wallpaperPending = true

        var image: ImageBitmap? = null
        val thumbnailFileId = wallpaper.thumbnailFileId

        // Cached media is addressed by the durable remote unique id, so a custom
        // wallpaper is restored right away instead of waiting for TDLib to
        // replay the chat: file ids stored in a cached dialog are only valid
        // for the run that produced them.
        val thumbnailBytes = wallpaper.thumbnailUniqueId
            ?.let { uniqueId -> currentSession?.loadCachedMedia(uniqueId) }
            ?: thumbnailFileId?.let { fileId -> currentSession?.loadFile(fileId)?.getOrNull() }

        if (thumbnailBytes != null) {
            image = withContext(Dispatchers.Default) {
                decodeImageBitmap(thumbnailBytes)
            }
        }

        val fileId = wallpaper.fileId

        if (image == null && fileId != null && fileId != thumbnailFileId) {
            val bytes = wallpaper.fileUniqueId
                ?.let { uniqueId -> currentSession?.loadCachedMedia(uniqueId) }
                ?: currentSession?.loadFile(fileId)?.getOrNull()

            if (bytes != null) {
                // Animated wallpapers (video/TGS) can't be decoded as a bitmap;
                // the thumbnail stays as the wallpaper in that case.
                image = withContext(Dispatchers.Default) {
                    decodeImageBitmap(bytes)
                }
            }
        }

        image?.let { decoded ->
            WallpaperImageCache.put(cacheKey, decoded)
            wallpaperImage = decoded
        }

        wallpaperPending = false
    }
}

/** Message-list paging entry points, bound to this screen's session. */
internal suspend fun DialogScreenViewModel.loadOlderMessages(): Result<Boolean> {
    return session?.loadOlderMessages(providerDialogId, threadId = threadId)
        ?: Result.failure(IllegalStateException("Account session not found"))
}

internal suspend fun DialogScreenViewModel.loadBeginning(): Result<Boolean> {
    return session?.jumpToBeginning(providerDialogId, threadId = threadId)
        ?: Result.failure(IllegalStateException("Account session not found"))
}

internal suspend fun DialogScreenViewModel.loadUntilLoaded(messageId: Long): Result<Boolean> {
    return session?.loadMessagesUntil(providerDialogId, messageId, threadId)
        ?: Result.failure(IllegalStateException("Account session not found"))
}

internal suspend fun DialogScreenViewModel.loadAround(messageId: Long): Result<Boolean> {
    return session?.loadMessagesAround(providerDialogId, messageId, threadId = threadId)
        ?: Result.failure(IllegalStateException("Account session not found"))
}

internal suspend fun DialogScreenViewModel.loadLatest(): Result<Unit> {
    return session?.loadMessages(providerDialogId, threadId = threadId)
        ?: Result.failure(IllegalStateException("Account session not found"))
}

internal suspend fun DialogScreenViewModel.loadNewerMessages(): Result<Boolean>? {
    return session?.loadNewerMessages(providerDialogId, threadId = threadId)
}

/**
 * How long the first page may take. TDLib queues a request while it is still
 * connecting, so without a bound a chat can wait on a skeleton forever.
 */
private const val InitialLoadTimeoutMillis = 20_000L

/**
 * Fills the undiscovered range before the list reaches it. The loop stops as
 * soon as the gap closes, a page makes no progress or [maxPages] were fetched,
 * so a huge chat cannot turn one scroll into hundreds of requests.
 */
internal suspend fun DialogScreenViewModel.loadGapPages(
    providerDialogId: String,
    maxPages: Int = 5
): Result<Unit> {
    repeat(maxPages) {
        if (!history.hasUnloadedGap) return Result.success(Unit)

        val result = session?.loadNewerMessages(providerDialogId, threadId = threadId)
            ?: return Result.failure(IllegalStateException("Account session not found"))

        result.exceptionOrNull()?.let { throwable -> return Result.failure(throwable) }
        if (result.getOrNull() != true) return Result.success(Unit)
    }

    return Result.success(Unit)
}

/** Hands the queued scroll intent to the screen, which owns the list. */
internal fun DialogScreenViewModel.takeScrollRequest(): ScrollRequest? {
    val request = scrollRequest ?: return null
    scrollRequest = null
    return request
}

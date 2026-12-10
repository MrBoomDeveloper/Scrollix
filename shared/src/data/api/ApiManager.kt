package com.mrboomdev.scrollix.data.api

import com.mrboomdev.scrollix.data.diagnostics.AppLog
import com.mrboomdev.scrollix.data.diagnostics.DiagnosticsFileLog
import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.data.model.AccountDialogFolder
import com.mrboomdev.scrollix.data.model.AccountDownloadedFile
import com.mrboomdev.scrollix.data.model.AccountRecord
import com.mrboomdev.scrollix.data.model.AuthState
import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogFolder
import com.mrboomdev.scrollix.data.model.DownloadedFile
import com.mrboomdev.scrollix.data.model.PostSearchPage
import com.mrboomdev.scrollix.data.model.PostSearchQuota
import com.mrboomdev.scrollix.data.model.PublicChatSearchKind
import com.mrboomdev.scrollix.data.model.UserProfileDetails
import com.mrboomdev.scrollix.data.notifications.NotificationCoordinator
import com.mrboomdev.scrollix.data.outbox.OutboxManager
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.data.provider.DialogAggregator
import com.mrboomdev.scrollix.data.provider.MessengerProvider
import com.mrboomdev.scrollix.data.provider.ProviderRegistry
import com.mrboomdev.scrollix.data.storage.AccountStore
import com.mrboomdev.scrollix.data.storage.AccountStoreState
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.CacheStore
import com.mrboomdev.scrollix.data.storage.DataUsageStore
import com.mrboomdev.scrollix.data.storage.PlatformStorage
import com.mrboomdev.scrollix.data.storage.StickerCacheStore
import com.mrboomdev.scrollix.data.storage.createPlatformStorage
import com.mrboomdev.scrollix.data.storage.currentTimeMillis
import com.mrboomdev.scrollix.data.storage.randomId
import com.mrboomdev.scrollix.data.workspaces.removeAccountWorkspaces
import com.mrboomdev.scrollix.ui.notice.NoticeCenter

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

object ApiManager {
    private val _accountState = MutableStateFlow(AccountStoreState())
    val accountState: StateFlow<AccountStoreState> = _accountState.asStateFlow()

    private val _dialogs = MutableStateFlow<List<AccountDialogEntry>>(emptyList())
    val dialogs: StateFlow<List<AccountDialogEntry>> = _dialogs.asStateFlow()

    /**
     * Chats hidden during the undo window of a delete. They are filtered out
     * of [dialogs] without telling the provider, so tapping Undo only has to
     * drop the key and the row comes back from the session's own list.
     */
    private val hiddenDialogKeys = MutableStateFlow<Set<String>>(emptySet())

    /**
     * Total unread across every account. OS surfaces such as the desktop tray
     * only need the number and must not depend on provider dialog models.
     */
    val unreadCount: Flow<Int> = dialogs.map { entries ->
        entries.sumOf { entry -> entry.dialog.unreadCount }
    }

    /**
     * Keeps the chat list's draft in sync with a draft that was just saved.
     * Without it the draft center would only learn about a draft on the next
     * full dialog refresh, which the local save does not trigger.
     */
    fun setDraftText(accountId: String, providerDialogId: String, text: String) {
        _dialogs.update { entries ->
            entries.map { entry ->
                if (
                    entry.account.id == accountId &&
                    entry.dialog.providerDialogId == providerDialogId
                ) {
                    entry.copy(dialog = entry.dialog.copy(draftText = text))
                } else {
                    entry
                }
            }
        }
    }


    private val _folders = MutableStateFlow<List<AccountDialogFolder>>(emptyList())
    val folders: StateFlow<List<AccountDialogFolder>> = _folders.asStateFlow()

    private val _sessionStates = MutableStateFlow<Map<String, AuthState>>(emptyMap())
    val sessionStates: StateFlow<Map<String, AuthState>> = _sessionStates.asStateFlow()

    private val _dialogsLoading = MutableStateFlow<Set<String>>(emptySet())
    val dialogsLoading: StateFlow<Set<String>> = _dialogsLoading.asStateFlow()

    private val _initialDialogsReady = MutableStateFlow(false)

    /**
     * True once the cached dialog list has been restored, or turned out to be
     * absent. The Android splash screen waits for this instead of the network,
     * so a cold start never flashes an empty chat list.
     */
    val initialDialogsReady: StateFlow<Boolean> = _initialDialogsReady.asStateFlow()

    private val _downloads = MutableStateFlow<List<AccountDownloadedFile>>(emptyList())
    val downloads: StateFlow<List<AccountDownloadedFile>> = _downloads.asStateFlow()

    private val _sessions = MutableStateFlow<Map<String, AccountSession>>(emptyMap())

    /** Every live account session, used by the cross-provider sticker picker. */
    val sessions: StateFlow<Map<String, AccountSession>> = _sessions.asStateFlow()

    /**
     * Live connection flag per account with a running session. Accounts that
     * are not in the map are still signing in, so an absent entry is not
     * "offline". Used by the offline banner.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val connectionStates: Flow<Map<String, Boolean>> = sessions.flatMapLatest { live ->
        if (live.isEmpty()) {
            flowOf(emptyMap())
        } else {
            combine(live.map { (accountId, session) ->
                session.isConnected.map { connected -> accountId to connected }
            }) { pairs -> pairs.toMap() }
        }
    }
    /**
     * Each account's dialog list as the chat list sees it. Sessions re-emit
     * their whole list on every chat update, so the list is merged with the
     * cached snapshot until the session's first full load finishes instead of
     * replacing it and letting the home screen shrink.
     */
    private val _dialogStates = MutableStateFlow<Map<String, AccountDialogs>>(emptyMap())

    /** Last logged shape of each account's list, to keep the log readable. */
    private val dialogLogSignatures = MutableStateFlow<Map<String, String>>(emptyMap())
    private val _foldersByAccount = MutableStateFlow<Map<String, List<DialogFolder>>>(emptyMap())
    private val _downloadsByAccount = MutableStateFlow<Map<String, List<DownloadedFile>>>(emptyMap())

    internal var appScope = newScope()
    private var platformStorage: PlatformStorage? = null
    private var accountStore: AccountStore? = null
    private var initialized = false

    val providers: List<MessengerProvider>
        get() = ProviderRegistry.all()

    fun init() {
        if (initialized) return

        if (appScope.coroutineContext[Job]?.isActive != true) {
            appScope = newScope()
        }

        val storage = runCatching { createPlatformStorage() }.getOrElse { exception ->
            AppLog.error("storage", "Failed to create app storage", exception)
            println("Failed to create app storage: ${exception.message}")
            return
        }

        val store = AccountStore(storage)
        platformStorage = storage
        accountStore = store
        initialized = true

        // Persist diagnostics from this point on. It is a rotating local file;
        // the diagnostics screen exposes copy and clear actions.
        DiagnosticsFileLog.install(storage)
        AppLog.protocolDumpsEnabled = AppSettingsStore.state.value.protocolDumpsEnabled

        // Resume text messages queued before the last shutdown, and retry
        // messages queued while offline.
        OutboxManager.start()

        // Notifications must not depend on Compose being mounted: the
        // Android foreground service and the desktop tray process both keep
        // this scope alive while the window is gone.
        NotificationCoordinator.start(appScope)

        // While an account stays disconnected, retry its queue every ten
        // seconds instead of waiting out the outbox backoff.
        ConnectionRetry.start(appScope)

        // Files cached by older builds were keyed by TDLib file ids, which are
        // not stable across restarts and could surface another file's bytes.
        // Only those legacy entries are pruned; the current media cache, keyed
        // by remote unique ids, is kept. A storage failure here must not abort
        // the rest of [init]: the sessions below are the only thing that
        // delivers messages in a headless process.
        runCatching { CacheStore.pruneLegacyMedia() }
            .onFailure { error ->
                AppLog.warning(
                    "cache",
                    "Could not prune legacy media: ${error.message}",
                    error
                )
            }

        // Keep the media cache within its budget after a restart, in case the
        // limit was lowered while the app was closed. Scanning the cache tree
        // must not delay the first frame.
        appScope.launch(Dispatchers.IO) {
            // Kept chats must be known before the first eviction, otherwise
            // their media could be deleted before the toggle is re-read.
            CacheStore.refreshMediaProtection()
            CacheStore.enforceMediaLimit(AppSettingsStore.state.value.mediaCacheLimitBytes)
        }
        _accountState.value = store.state.value

        // A queued message of an account that is no longer on this device can
        // never be delivered. Only prune once the account list is known to be
        // non-empty, so an unreadable account file cannot wipe the queue.
        val knownAccounts = store.state.value.accounts.map { account -> account.id }.toSet()
        if (knownAccounts.isNotEmpty()) {
            appScope.launch { OutboxManager.pruneUnknownAccounts(knownAccounts) }
        }

        appScope.launch {
            store.state.collect { state ->
                _accountState.value = state
                recomputeDialogs()
                recomputeFolders()
            }
        }

        // The cached list is seeded before any session starts, so the home
        // screen has every dialog (avatar, title, last message, unread count)
        // on the first frame instead of an empty list plus a spinner.
        appScope.launch {
            // An unreadable cache must not keep the sessions from starting.
            // This coroutine is the only place that starts them on a
            // headless launch (the Android notification service), so a failed
            // restore used to leave the service running with no session at
            // all: the process looked alive, but no message could arrive.
            runCatching { restoreCachedDialogs() }
                .onFailure { error ->
                    AppLog.error(
                        "dialogs",
                        "Failed to restore the cached dialog list",
                        error
                    )
                }

            _initialDialogsReady.value = true
            startAccounts()
        }
    }

    /** Restores the persisted dialog list of every account. */
    private suspend fun restoreCachedDialogs() {
        val accounts = accountStore?.state?.value?.accounts ?: return

        val restored = accounts.associate { account ->
            account.id to CacheStore.loadDialogs(account.id)
        }.filterValues { dialogs -> dialogs.isNotEmpty() }

        if (restored.isEmpty()) return

        _dialogStates.update { current ->
            current.toMutableMap().apply {
                restored.forEach { (accountId, dialogs) ->
                    val state = this[accountId] ?: AccountDialogs()
                    this[accountId] = state.copy(cached = dialogs)
                }
            }
        }

        recomputeDialogs()
    }

    fun session(accountId: String): AccountSession? {
        _sessions.value[accountId]?.let { return it }

        if (!initialized) {
            init()
        }

        val account = accountStore?.account(accountId) ?: return null
        val session = createSession(account) ?: return null
        appScope.launch { session.start() }
        return session
    }

    suspend fun addAccount(providerId: String): String {
        if (!initialized) init()

        val store = accountStore ?: error("Account storage is not initialized")
        val provider = ProviderRegistry.get(providerId)
            ?: error("Unknown messenger provider: $providerId")

        val now = currentTimeMillis()
        val account = AccountRecord(
            id = randomId(),
            providerId = providerId,
            displayName = provider.displayName,
            isPending = true,
            addedAt = now,
            lastUsedAt = now
        )

        store.add(account)

        val session = createSession(account)
            ?: run {
                store.remove(account.id)
                error("Failed to create a session for $providerId")
            }

        appScope.launch {
            session.start()
        }

        return account.id
    }

    suspend fun removeAccount(accountId: String) {
        val session = _sessions.value[accountId]

        if (session != null) {
            val loggedOut = withTimeoutOrNull(10_000.milliseconds) {
                runCatching { session.logout() }.isSuccess
            }

            if (loggedOut != true) {
                runCatching { session.close() }
            }
        }

        hiddenDialogKeys.update { keys ->
            keys.filterNot { key -> key.startsWith("$accountId:") }.toSet()
        }

        AppSettingsStore.update { settings ->
            settings.removeAccountWorkspaces(accountId)
        }

        _sessions.update { it - accountId }
        _sessionStates.update { it - accountId }
        NotificationCoordinator.forgetAccount(accountId)
        _dialogsLoading.update { it - accountId }
        _dialogStates.update { it - accountId }
        dialogLogSignatures.update { it - accountId }
        _foldersByAccount.update { it - accountId }
        _downloadsByAccount.update { it - accountId }
        platformStorage?.delete("accounts/$accountId")
        CacheStore.clearAccount(accountId)
        StickerCacheStore.clearAccount(accountId)
        OutboxManager.removeAccount(accountId)
        accountStore?.remove(accountId)
        recomputeDialogs()
        recomputeFolders()
        recomputeDownloads()
    }

    suspend fun cancelPendingAccount(accountId: String) {
        val account = accountStore?.account(accountId) ?: return
        if (account.isPending) {
            removeAccount(accountId)
        }
    }

    suspend fun setDialogPinned(
        accountId: String,
        providerDialogId: String,
        isPinned: Boolean,
        folderId: Int? = null
    ): Result<Unit> {
        val session = session(accountId)
            ?: return Result.failure(IllegalStateException("Account session not found"))

        return session.setDialogPinned(providerDialogId, isPinned, folderId)
    }

    suspend fun deleteDialog(
        accountId: String,
        providerDialogId: String,
        revoke: Boolean = true
    ): Result<Unit> {
        val session = session(accountId)
            ?: return Result.failure(IllegalStateException("Account session not found"))

        val result = session.deleteDialog(providerDialogId, revoke)

        if (result.isSuccess) {
            forgetDialog(accountId, providerDialogId)
        }

        return result
    }

    /**
     * Forgets a chat this device left or deleted for everyone. Without it the
     * cached snapshot that protects the list until the next full sync would
     * bring the row back the moment the provider stops mentioning it.
     */
    fun forgetDialog(accountId: String, providerDialogId: String) {
        _dialogStates.update { states ->
            val state = states[accountId] ?: return@update states

            states + (accountId to state.copy(
                cached = state.cached.withoutDialog(providerDialogId),
                live = state.live.withoutDialog(providerDialogId),
                kinds = state.kinds - providerDialogId
            ))
        }
        dialogLogSignatures.update { it - accountId }
        recomputeDialogs()
    }

    suspend fun setUserBlocked(
        accountId: String,
        userId: Long,
        blocked: Boolean
    ): Result<Unit> {
        val session = session(accountId)
            ?: return Result.failure(IllegalStateException("Account session not found"))

        return session.setUserBlocked(userId, blocked)
    }

    suspend fun loadUserProfile(
        accountId: String,
        providerDialogId: String,
        userId: Long? = null
    ): Result<UserProfileDetails> {
        val session = session(accountId)
            ?: return Result.failure(IllegalStateException("Account session not found"))

        return session.loadUserProfile(providerDialogId, userId)
    }

    suspend fun setChatSubscribed(
        accountId: String,
        providerDialogId: String,
        subscribed: Boolean
    ): Result<Unit> {
        val session = session(accountId)
            ?: return Result.failure(IllegalStateException("Account session not found"))

        return session.setChatSubscribed(providerDialogId, subscribed)
    }

    suspend fun votePoll(
        accountId: String,
        providerDialogId: String,
        messageId: Long,
        optionIds: List<String>
    ): Result<Unit> {
        val session = session(accountId)
            ?: return Result.failure(IllegalStateException("Account session not found"))

        return session.votePoll(providerDialogId, messageId, optionIds)
    }

    /**
     * Marks every unread chat of every account as read. Accounts whose provider
     * cannot do it in bulk are skipped, and a failure on one account does not
     * stop the others.
     */
    suspend fun markAllChatsRead(): Result<Unit> {
        var failure: Throwable? = null

        _sessions.value.values.toList().forEach { session ->
            if (!session.supportsMarkAllRead) return@forEach

            session.markAllChatsRead().onFailure { cause ->
                if (failure == null) failure = cause
            }
        }

        return failure?.let { cause -> Result.failure(cause) } ?: Result.success(Unit)
    }

    /**
     * Message search across every signed in account, or only [accountIds] when
     * the caller narrowed it. Results are newest first and cut to [limit], so a
     * chatty account cannot push the others out of the page.
     */
    suspend fun searchGlobalMessages(
        query: String,
        limit: Int = 50,
        accountIds: Set<String>? = null,
        minTimestamp: Long = 0L,
        maxTimestamp: Long = 0L
    ): Result<List<ChatMessage>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return Result.success(emptyList())

        val sessions = _sessions.value
            .filterKeys { accountId -> accountIds == null || accountId in accountIds }
            .values
            .toList()

        if (sessions.isEmpty()) return Result.success(emptyList())

        val results = sessions.flatMap { session ->
            session.searchGlobalMessages(
                query = trimmed,
                limit = limit,
                minTimestamp = minTimestamp,
                maxTimestamp = maxTimestamp
            ).getOrDefault(emptyList())
        }

        return Result.success(
            results
                // Only providers with server-side date filters honour the
                // bounds themselves; the filter keeps the merged page correct.
                .filter { message ->
                    (minTimestamp <= 0L || message.timestamp >= minTimestamp) &&
                        (maxTimestamp <= 0L || message.timestamp <= maxTimestamp)
                }
                .sortedByDescending { message -> message.timestamp }
                .take(limit)
        )
    }

    /**
     * Chat search across every signed in account: first the chats already on
     * the account, then public chats the account has not joined yet. Public
     * results come from one account because they are the same for every
     * account, while private chats stay account specific.
     */
    suspend fun searchChats(
        query: String,
        limit: Int = 50,
        publicKind: PublicChatSearchKind = PublicChatSearchKind.Any
    ): List<AccountDialogEntry> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val accounts = accountStore?.state?.value?.accounts ?: _accountState.value.accounts

        val ownEntries = _sessions.value.entries.flatMap { (accountId, session) ->
            val account = accounts.firstOrNull { it.id == accountId }
                ?: return@flatMap emptyList()

            session.searchChats(trimmed, limit)
                .getOrDefault(emptyList())
                .map { dialog ->
                    AccountDialogEntry(account = account, dialog = dialog)
                }
        }

        val publicEntries = searchPublicChatsOnce(trimmed, limit, publicKind)

        return (ownEntries + publicEntries).distinctBy { entry ->
            "${entry.account.id}:${entry.dialog.providerDialogId}"
        }
    }

    private suspend fun searchPublicChatsOnce(
        query: String,
        limit: Int,
        kind: PublicChatSearchKind
    ): List<AccountDialogEntry> {
        for ((account, session) in orderedSessions()) {
            val dialogs = session.searchPublicChats(query, limit, kind)
                .getOrDefault(emptyList())

            if (dialogs.isNotEmpty()) {
                return dialogs.map { dialog ->
                    AccountDialogEntry(account = account, dialog = dialog)
                }
            }
        }

        return emptyList()
    }

    /**
     * One page of the provider's global public post search. The page is fetched
     * with a single account, so the free search quota shown by the UI always
     * belongs to the same account that spends it.
     */
    suspend fun searchPublicPosts(
        query: String,
        offset: String = "",
        limit: Int = 30
    ): Result<PostSearchPage> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return Result.success(PostSearchPage())

        var unsupported: Throwable? = null

        for ((_, session) in orderedSessions()) {
            val result = session.searchPublicPosts(
                query = trimmed,
                offset = offset,
                limit = limit
            )

            if (result.isSuccess) return result

            val error = result.exceptionOrNull()
            if (error !is UnsupportedOperationException) {
                return Result.failure(error ?: IllegalStateException("Post search failed"))
            }

            unsupported = error
        }

        return Result.failure(
            unsupported ?: UnsupportedOperationException("Post search is not supported")
        )
    }

    suspend fun loadPublicPostSearchQuota(query: String): Result<PostSearchQuota> {
        var unsupported: Throwable? = null

        for ((_, session) in orderedSessions()) {
            val result = session.loadPublicPostSearchQuota(query)
            if (result.isSuccess) return result

            val error = result.exceptionOrNull()
            if (error !is UnsupportedOperationException) {
                return Result.failure(error ?: IllegalStateException("Quota is unavailable"))
            }

            unsupported = error
        }

        return Result.failure(
            unsupported ?: UnsupportedOperationException("Quota is unavailable")
        )
    }

    /** The active account comes first because it owns the search quota. */
    private fun orderedSessions(): List<Pair<AccountRecord, AccountSession>> {
        val accounts = accountStore?.state?.value?.accounts ?: _accountState.value.accounts
        val activeId = accountStore?.state?.value?.activeAccountId
            ?: _accountState.value.activeAccountId

        val sessions = _sessions.value
        val orderedIds = listOfNotNull(activeId) +
            sessions.keys.filterNot { id -> id == activeId }

        return orderedIds.mapNotNull { accountId ->
            val account = accounts.firstOrNull { it.id == accountId }
                ?: return@mapNotNull null
            val session = sessions[accountId] ?: return@mapNotNull null
            account to session
        }
    }

    suspend fun setActiveAccount(accountId: String) {
        val store = accountStore ?: return
        store.updateAccount(accountId) {
            it.copy(lastUsedAt = currentTimeMillis())
        }
        store.setActive(accountId)
    }

    suspend fun shutdown() {
        NotificationCoordinator.stop()
        OutboxManager.stop()

        val sessions = _sessions.value.values.toList()

        for (session in sessions) {
            withTimeoutOrNull(5_000.milliseconds) {
                session.close()
            }
        }

        _sessions.value = emptyMap()
        _sessionStates.value = emptyMap()
        _dialogsLoading.value = emptySet()
        _dialogStates.value = emptyMap()
        dialogLogSignatures.value = emptyMap()
        _foldersByAccount.value = emptyMap()
        _downloadsByAccount.value = emptyMap()
        _dialogs.value = emptyList()
        _folders.value = emptyList()
        _downloads.value = emptyList()
        appScope.cancel()
        initialized = false
    }

    private suspend fun startAccounts() {
        val store = accountStore ?: return
        val state = store.state.value
        val activeAccountId = state.activeAccountId

        val accounts = state.accounts.sortedByDescending {
            if (it.id == activeAccountId) 1 else 0
        }

        for ((index, account) in accounts.withIndex()) {
            if (!initialized) return
            if (index > 0) delay(250.milliseconds)

            val session = createSession(account) ?: continue
            runCatching { session.start() }.onFailure { exception ->
                AppLog.error(
                    "session",
                    "Failed to start the ${account.providerId} session for ${account.displayName}",
                    exception
                )

                _sessionStates.update {
                    it + (account.id to AuthState.Error(
                        exception.message ?: "Failed to start account session"
                    ))
                }
            }
        }
    }

    private fun createSession(account: AccountRecord): AccountSession? {
        _sessions.value[account.id]?.let { return it }

        val store = accountStore ?: return null
        if (store.account(account.id) == null) return null

        val storage = platformStorage ?: return null
        val provider = ProviderRegistry.get(account.providerId) ?: run {
            AppLog.error(
                "session",
                "No provider is registered for ${account.providerId}"
            )
            return null
        }

        val session = provider.createSession(
            account = account,
            storage = storage,
            scope = appScope
        )

        _sessions.update { it + (account.id to session) }
        _sessionStates.update { it + (account.id to session.authState.value) }
        observeSession(account.id, session)
        return session
    }

    private fun observeSession(accountId: String, session: AccountSession) {
        // A reopened session starts its first full load from scratch. The list
        // shown before the reconnect becomes the protected snapshot, so a
        // partial first emission cannot hide rows that were already visible.
        _dialogStates.update { states ->
            val state = states[accountId] ?: return@update states

            // Only rows the list is showing become the snapshot: a chat the
            // previous session already dropped must not come back here.
            states + (accountId to state.copy(
                cached = state.visible,
                live = emptyList(),
                synced = false
            ))
        }
        recomputeDialogs()

        appScope.launch {
            session.authState.collect { state ->
                if (_sessions.value[accountId] !== session) return@collect
                _sessionStates.update { it + (accountId to state) }

                val store = accountStore ?: return@collect
                val account = store.account(accountId) ?: return@collect

                when (state) {
                    is AuthState.Ready -> {
                        if (account.isPending) {
                            store.updateAccount(accountId) {
                                it.copy(
                                    isPending = false,
                                    lastUsedAt = currentTimeMillis()
                                )
                            }
                        }

                        if (store.state.value.activeAccountId == null) {
                            store.setActive(accountId)
                        }
                    }

                    // Pending means "added but never authenticated". It is
                    // set when the account is added and cleared on Ready.
                    // Re-marking an established account as pending here made
                    // a later Login Back call cancelPendingAccount() delete
                    // the account and its stored session just because it
                    // failed to load or was temporarily disconnected.
                    is AuthState.Challenge,
                    is AuthState.Error,
                    is AuthState.Closed -> Unit

                    is AuthState.Initializing -> Unit
                }
            }
        }

        appScope.launch {
            session.profile.collect { profile ->
                if (_sessions.value[accountId] !== session) return@collect
                if (profile == null) return@collect

                accountStore?.updateAccount(accountId) {
                    it.copy(
                        displayName = profile.displayName,
                        nickname = profile.nickname,
                        avatar = profile.avatar
                    )
                }
            }
        }

        appScope.launch {
            session.dialogs.collect { dialogs ->
                if (_sessions.value[accountId] !== session) return@collect

                updateAccountDialogs(accountId) { state ->
                    // Providers re-emit their whole list on every chat update.
                    // An unchanged list must not re-aggregate and re-sort the
                    // chats of every account.
                    if (state.live == dialogs) state else state.copy(live = dialogs)
                }
            }
        }

        appScope.launch {
            session.dialogsSynced.collect { synced ->
                if (!synced) return@collect
                if (_sessions.value[accountId] !== session) return@collect

                updateAccountDialogs(accountId) { state ->
                    if (state.synced) state else state.copy(synced = true)
                }
            }
        }

        appScope.launch {
            session.folders.collect { folders ->
                if (_sessions.value[accountId] !== session) return@collect
                _foldersByAccount.update { it + (accountId to folders) }
                recomputeFolders()
            }
        }

        appScope.launch {
            session.isLoadingDialogs.collect { loading ->
                if (_sessions.value[accountId] !== session) return@collect
                _dialogsLoading.update { active ->
                    if (loading) active + accountId else active - accountId
                }
            }
        }

        appScope.launch {
            session.downloads.collect { downloads ->
                if (_sessions.value[accountId] !== session) return@collect
                _downloadsByAccount.update { it + (accountId to downloads) }
                recomputeDownloads()
            }
        }
    }

    private fun recomputeDialogs() {
        val accounts = accountStore?.state?.value?.accounts ?: _accountState.value.accounts
        val hidden = hiddenDialogKeys.value

        val aggregated = DialogAggregator.aggregate(
            accounts = accounts,
            dialogsByAccount = _dialogStates.value.mapValues { (_, state) ->
                state.visible
            }
        )

        _dialogs.value = if (hidden.isEmpty()) {
            aggregated
        } else {
            aggregated.filterNot { entry ->
                "${entry.account.id}:${entry.dialog.providerDialogId}" in hidden
            }
        }
    }

    /** Hides a chat while its delete waits out the undo window. */
    fun hideDialog(accountId: String, providerDialogId: String) {
        hiddenDialogKeys.update { current ->
            current + "$accountId:$providerDialogId"
        }

        recomputeDialogs()
    }

    /** Brings a hidden chat back after the user tapped Undo. */
    fun restoreHiddenDialog(accountId: String, providerDialogId: String) {
        hiddenDialogKeys.update { current ->
            current - "$accountId:$providerDialogId"
        }

        recomputeDialogs()
    }

    /**
     * Commits a delete the user already confirmed. It runs on the app scope so
     * the call survives the chat row leaving the composition when it is hidden.
     */
    fun deleteHiddenDialog(accountId: String, providerDialogId: String, revoke: Boolean = true) {
        if (!initialized) init()

        appScope.launch {
            val result = deleteDialog(
                accountId = accountId,
                providerDialogId = providerDialogId,
                revoke = revoke
            )

            hiddenDialogKeys.update { current ->
                current - "$accountId:$providerDialogId"
            }

            if (result.isFailure) {
                AppLog.error(
                    "dialogs",
                    "Failed to delete a chat after the undo window",
                    result.exceptionOrNull()
                )

                NoticeCenter.error(
                    message = result.exceptionOrNull()?.message
                        ?: "Could not delete the chat"
                )

                recomputeDialogs()
            }
        }
    }

    private fun recomputeDownloads() {
        val accounts = accountStore?.state?.value?.accounts ?: _accountState.value.accounts
        val downloadsByAccount = _downloadsByAccount.value

        _downloads.value = accounts
            .flatMap { account ->
                downloadsByAccount[account.id].orEmpty().map { file ->
                    AccountDownloadedFile(account = account, file = file)
                }
            }
            .sortedByDescending { entry -> entry.file.downloadedAt }
    }

    private fun recomputeFolders() {
        val accounts = accountStore?.state?.value?.accounts ?: _accountState.value.accounts
        val foldersByAccount = _foldersByAccount.value

        _folders.value = accounts.flatMap { account ->
            foldersByAccount[account.id].orEmpty().map { folder ->
                AccountDialogFolder(
                    account = account,
                    folder = folder
                )
            }
        }
    }

    /**
     * Applies a change to one account's dialog state. The merge and the stable
     * row kinds are computed inside the atomic update, so concurrent sessions
     * cannot interleave and log a change that never reached the state.
     */
    private fun updateAccountDialogs(
        accountId: String,
        transform: (AccountDialogs) -> AccountDialogs
    ) {
        var changed = false

        _dialogStates.update { current ->
            val previous = current[accountId] ?: AccountDialogs()
            val transformed = transform(previous)

            // An unchanged emission is the common case (typing, read marks and
            // reactions that do not touch this account), so it must not pay
            // for a merge and a full re-aggregation.
            if (transformed === previous) return@update current

            val next = transformed.withVisible()

            if (next == previous) {
                current
            } else {
                changed = true
                current + (accountId to next)
            }
        }

        if (!changed) return

        logDialogList(accountId)
        recomputeDialogs()
    }

    /**
     * Records how a cold start converges: how many chats the live list holds,
     * how many cached rows are still being protected, and when the first full
     * sync lets the provider remove rows.
     */
    private fun logDialogList(accountId: String) {
        val state = _dialogStates.value[accountId] ?: return
        val kept = if (state.synced) 0 else state.cached.count { cached ->
            state.live.none { live -> live.providerDialogId == cached.providerDialogId }
        }

        if (!state.synced && kept == 0) return

        val signature = if (state.synced) {
            "synced:${state.live.size}"
        } else {
            "unsynced:${state.live.size}:$kept"
        }

        if (dialogLogSignatures.value[accountId] == signature) return
        dialogLogSignatures.update { it + (accountId to signature) }

        if (state.synced) {
            AppLog.info(
                "dialogs",
                "$accountId: first full sync finished, ${state.live.size} chats"
            )
        } else {
            AppLog.info(
                "dialogs",
                "$accountId: ${state.live.size} live chats, $kept cached chats kept " +
                    "until the first full sync"
            )
        }
    }

    private fun newScope(): CoroutineScope {
        return CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}

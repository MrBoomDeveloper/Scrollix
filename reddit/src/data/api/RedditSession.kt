package com.mrboomdev.scrollix.data.reddit

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import com.mrboomdev.scrollix.data.model.AccountProfile
import com.mrboomdev.scrollix.data.model.AccountRecord
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.AuthAction
import com.mrboomdev.scrollix.data.model.AuthChallenge
import com.mrboomdev.scrollix.data.model.AuthField
import com.mrboomdev.scrollix.data.model.AuthFieldType
import com.mrboomdev.scrollix.data.model.AuthState
import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.CustomEmojiAsset
import com.mrboomdev.scrollix.data.model.CustomEmojiSpan
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogFolder
import com.mrboomdev.scrollix.data.model.DownloadedFile
import com.mrboomdev.scrollix.data.model.FeedCommentThread
import com.mrboomdev.scrollix.data.model.FeedKind
import com.mrboomdev.scrollix.data.model.FeedVote
import com.mrboomdev.scrollix.data.model.FeedPage
import com.mrboomdev.scrollix.data.model.FeedSort
import com.mrboomdev.scrollix.data.model.FeedTarget
import com.mrboomdev.scrollix.data.model.MessageHistory
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageReactionOption
import com.mrboomdev.scrollix.data.model.MessageScheduling
import com.mrboomdev.scrollix.data.model.MessageStickerFormat
import com.mrboomdev.scrollix.data.model.MessageTextFormat
import com.mrboomdev.scrollix.data.model.OutgoingAttachment
import com.mrboomdev.scrollix.data.model.SessionErrorCode
import com.mrboomdev.scrollix.data.model.SessionException
import com.mrboomdev.scrollix.data.model.StickerPack
import com.mrboomdev.scrollix.data.model.StickerPackKind
import com.mrboomdev.scrollix.data.model.StickerSetInfo
import com.mrboomdev.scrollix.data.model.UserProfileDetails
import com.mrboomdev.scrollix.data.model.asSessionException
import com.mrboomdev.scrollix.data.provider.AccountChoice
import com.mrboomdev.scrollix.data.provider.AccountPreferencesSession
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.data.provider.AccountToggle
import com.mrboomdev.scrollix.data.provider.FeedSession
import com.mrboomdev.scrollix.data.provider.MessageHistoryController
import com.mrboomdev.scrollix.data.provider.MessagePage
import com.mrboomdev.scrollix.data.provider.MessagePageLoader
import com.mrboomdev.scrollix.data.provider.recordHistoryUse
import com.mrboomdev.scrollix.data.reddit.network.RedditApi
import com.mrboomdev.scrollix.data.reddit.network.RedditListing
import com.mrboomdev.scrollix.data.reddit.network.RedditSessionCookieName
import com.mrboomdev.scrollix.data.reddit.network.obj
import com.mrboomdev.scrollix.data.reddit.network.string
import com.mrboomdev.scrollix.data.storage.CacheStore
import com.mrboomdev.scrollix.data.storage.PlatformStorage

/** How many default communities a fresh anonymous reader loads. */

private const val RedditLoginChallengeId = "reddit-login"
private const val RedditBrowserChallengeId = "reddit-browser"

/**
 * Reddit's own sign-in page. It runs the reCAPTCHA its web client uses, which
 * a third-party API call cannot satisfy, and leaves the `reddit_session`
 * cookie the token exchange needs.
 */
private const val RedditWebLoginUrl =
    "https://www.reddit.com/login/?dest=https%3A%2F%2Fwww.reddit.com%2F"

/**
 * Reddit provider session.
 *
 * The session is read-only. A signed-in reader uses their own subscriptions;
 * without an account an installed-client OAuth token grants anonymous access
 * to search and to the For you feed, but there are no subscriptions, so the
 * channel list and the Following feed stay empty.
 */
class RedditSession(
    private val account: AccountRecord,
    internal val storage: PlatformStorage,
    parentScope: CoroutineScope
) : AccountSession, FeedSession, AccountPreferencesSession {
    override val accountId: String = account.id
    override val providerId: String = RedditProviderId
    override val feedProviderId: String = RedditProviderId

    override val supportedFeeds: Set<FeedKind> = setOf(
        FeedKind.ForYou,
        FeedKind.Following
    )

    private val _authState = MutableStateFlow<AuthState>(AuthState.Initializing)
    override val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val _profile = MutableStateFlow<AccountProfile?>(null)
    override val profile: StateFlow<AccountProfile?> = _profile.asStateFlow()

    private val _dialogs = MutableStateFlow<List<Dialog>>(emptyList())
    override val dialogs: StateFlow<List<Dialog>> = _dialogs.asStateFlow()

    private val _folders = MutableStateFlow<List<DialogFolder>>(emptyList())
    override val folders: StateFlow<List<DialogFolder>> = _folders.asStateFlow()

    private val _isLoadingDialogs = MutableStateFlow(false)
    override val isLoadingDialogs: StateFlow<Boolean> = _isLoadingDialogs.asStateFlow()

    /** True once the subscriptions (or the anonymous empty list) loaded. */
    private val _dialogsSynced = MutableStateFlow(false)
    override val dialogsSynced: StateFlow<Boolean> = _dialogsSynced.asStateFlow()

    private val _downloads = MutableStateFlow<List<DownloadedFile>>(emptyList())
    override val downloads: StateFlow<List<DownloadedFile>> = _downloads.asStateFlow()

    internal val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    internal val scope = CoroutineScope(
        parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext[Job])
    )

    internal val api = RedditApi(
        json = json,
        storage = storage,
        accountId = accountId
    )

    /**
     * Runtime file id -> image URL. Reddit's listing gives URLs, while the
     * shared media surfaces address bytes by an int id.
     */
    internal val mediaUrls = mutableMapOf<Int, String>()

    /** Name of the signed-in reader; private messages need it to tell sides. */
    internal var ownUsername: String = ""
        private set

    /** Subject of each private message thread, reused when replying. */
    private val directMessageSubjects = mutableMapOf<String, String>()

    /**
     * Reddit Chat: the Matrix homeserver the mobile app talks to. It signs in
     * with this reader's Reddit token, so legacy private messages and chat
     * rooms share one account.
     */
    internal val matrix = com.mrboomdev.scrollix.data.reddit.network.RedditMatrix(
        json = json,
        storage = storage,
        accountId = accountId,
        redditToken = { api.bearerToken() }
    )

    /** Display names per Matrix room, loaded with the room state. */
    internal val matrixMembers = mutableMapOf<String, Map<String, String>>()

    /** Redgifs files, resolved per clip and cached for the session. */
    internal val redgifs = RedgifsResolver()

    /** Avatars of comment writers, which a listing does not carry. */
    internal val commentAvatars = mutableMapOf<String, String?>()

    /** Next page token per Matrix room; Matrix pages backwards from it. */
    internal val matrixPageTokens = mutableMapOf<String, String?>()

    /** Matrix event id of every loaded message, needed for replies and receipts. */
    internal val matrixEventIds = mutableMapOf<String, MutableMap<Long, String>>()

    /** Newest Matrix event id per room, which marks the whole room read. */
    internal val matrixLatestEvents = mutableMapOf<String, String>()

    internal val histories = MutableStateFlow<Map<String, MessageHistoryController>>(
        emptyMap()
    )

    /**
     * Next `hot` page token per community. Reddit's cursor belongs to the
     * ranking, not to a message id, so the anchor has to be carried from the
     * previous page instead of being rebuilt from its last post.
     */
    private val historyCursors = mutableMapOf<String, String?>()

    private val dialogsMutex = Mutex()

    /** The browser reports its cookies on every page; one gets exchanged. */
    private var browserSignInAttempted = false
    private var started = false
    internal var closed = false
        private set

    override fun messageHistory(providerDialogId: String, threadId: Long): StateFlow<MessageHistory> {
        return historyFor(providerDialogId).state
    }

    // ---------------------------------------------------------------- auth --

    override suspend fun start() {
        if (started || closed) return
        started = true
        _authState.value = AuthState.Initializing

        runCatching { CacheStore.loadDialogs(accountId) }
            .getOrNull()
            ?.takeIf { cached -> cached.isNotEmpty() && _dialogs.value.isEmpty() }
            ?.let { cached -> _dialogs.value = cached }

        when {
            api.hasUserToken -> loadSignedIn()
            !hasChosenAnonymous() -> _authState.value = AuthState.Challenge(loginChallenge())
            else -> loadAnonymous()
        }
    }

    /**
     * A reader who explicitly continued without an account should not be
     * asked again on every launch. The marker is cleared by signing in or out.
     */
    private fun hasChosenAnonymous(): Boolean = runCatching {
        storage.readText(anonymousMarkerPath) != null
    }.getOrDefault(false)

    private fun rememberAnonymousChoice() {
        runCatching { storage.writeText(anonymousMarkerPath, "1") }
    }

    private fun clearAnonymousChoice() {
        runCatching { storage.delete(anonymousMarkerPath) }
    }

    private val anonymousMarkerPath: String
        get() = "reddit/$accountId/anonymous"

    /**
     * A fresh Reddit account can either be signed in or continue without one.
     * The primary sign-in uses Reddit's own password endpoint, the same one
     * the Android application calls; the browser OAuth flow stays available
     * as a fallback when the session exchange is blocked.
     *
     * Reddit's password endpoint also demands a reCAPTCHA token signed by the
     * official application, which a third-party client cannot produce, so the
     * browser flow is the only sign-in that survives on every account.
     */
    private fun loginChallenge(
        error: String? = null,
        identifier: String = "",
        isSubmitting: Boolean = false
    ): AuthChallenge = AuthChallenge(
        id = RedditLoginChallengeId,
        title = "Sign in to Reddit",
        description = "Sign in with your Reddit username and password to load " +
            "your own subscriptions into the Following feed. Scrollix only reads " +
            "your profile and the communities you follow. Reddit may refuse the " +
            "password step with a captcha its own app solves; use browser sign-in " +
            "in that case. You can also continue without an account.",
        fields = listOf(
            AuthField(
                id = "identifier",
                label = "Reddit username or email",
                type = AuthFieldType.Text,
                placeholder = "username",
                value = identifier.ifBlank { null }
            ),
            AuthField(
                id = "password",
                label = "Password",
                type = AuthFieldType.Password
            ),
            AuthField(
                id = "otp",
                label = "Two-factor code (optional)",
                type = AuthFieldType.Code,
                required = false
            )
        ),
        actions = listOf(AuthAction.UseBrowser, AuthAction.ContinueAnonymously),
        error = error,
        isSubmitting = isSubmitting
    )

    override suspend fun submitAuth(values: Map<String, String>) {
        val current = (_authState.value as? AuthState.Challenge)?.challenge ?: return
        if (current.id != RedditLoginChallengeId || current.isSubmitting) return

        val identifier = values["identifier"]?.trim().orEmpty()
        val password = values["password"].orEmpty()
        val otp = values["otp"]?.trim()?.takeIf { code -> code.isNotBlank() }

        if (identifier.isBlank() || password.isBlank()) {
            _authState.value = AuthState.Challenge(
                loginChallenge(
                    error = "Enter your Reddit username and password",
                    identifier = identifier
                )
            )
            return
        }

        _authState.value = AuthState.Challenge(
            loginChallenge(identifier = identifier, isSubmitting = true)
        )

        try {
            api.loginWithPassword(identifier, password, otp)
            loadSignedIn()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            _authState.value = AuthState.Challenge(
                loginChallenge(
                    error = exception.message ?: "Could not sign in to Reddit",
                    identifier = identifier
                )
            )
        }
    }

    override suspend fun performAuthAction(action: AuthAction) {
        when (action) {
            AuthAction.ContinueAnonymously -> loadAnonymous()
            AuthAction.UseBrowser -> beginBrowserSignIn()
            else -> Unit
        }
    }

    /**
     * Opens Reddit's own sign-in page in the embedded browser. Reddit stopped
     * issuing OAuth client ids, and the password endpoint only accepts a
     * reCAPTCHA token signed by the official application, so the browser is
     * the only way in: it leaves the `reddit_session` cookie behind and
     * [handleAuthCookies] trades that cookie for an API token.
     */
    private fun beginBrowserSignIn(error: String? = null) {
        browserSignInAttempted = false

        _authState.value = AuthState.Challenge(
            AuthChallenge(
                id = RedditBrowserChallengeId,
                title = "Sign in to Reddit",
                description = "Sign in on Reddit's page below. Scrollix takes the " +
                    "session Reddit sets there and asks its API for a token; your " +
                    "password never reaches the app.",
                oauthUrl = RedditWebLoginUrl,
                actions = listOf(AuthAction.ContinueAnonymously),
                error = error
            )
        )
    }

    override suspend fun handleAuthCookies(cookies: Map<String, String>): Boolean {
        val current = (_authState.value as? AuthState.Challenge)?.challenge
        if (current?.id != RedditBrowserChallengeId) return false

        val cookie = cookies[RedditSessionCookieName]
            ?.takeIf { value -> value.isNotBlank() }
            ?: return false

        // The browser hands its cookies over after every page, so only the
        // first one that carries a session is exchanged.
        if (browserSignInAttempted) return false
        browserSignInAttempted = true

        return try {
            api.signInWithSessionCookie(cookie)
            loadSignedIn()
            true
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            beginBrowserSignIn(
                exception.message ?: "Reddit did not accept the browser session"
            )
            true
        }
    }

    private suspend fun loadAnonymous() {
        browserSignInAttempted = false
        rememberAnonymousChoice()
        _authState.value = AuthState.Initializing

        try {
            _profile.value = AccountProfile(
                displayName = "Reddit",
                nickname = "Anonymous"
            )

            dialogsMutex.withLock { loadDialogs() }
            _authState.value = AuthState.Ready
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            // A cached community list still lets the reader open a channel
            // while Reddit is unreachable.
            _authState.value = if (_dialogs.value.isNotEmpty()) {
                AuthState.Ready
            } else {
                AuthState.Error(exception.message ?: "Could not connect to Reddit")
            }
        }
    }

    private suspend fun loadSignedIn() {
        clearAnonymousChoice()
        _authState.value = AuthState.Initializing

        try {
            // Without raw_json Reddit answers with HTML-escaped URLs, and an
            // avatar link containing `&amp;` never loads.
            val me = api.getObject("api/v1/me", mapOf("raw_json" to "1"))
            val name = me.string("name").orEmpty().ifBlank { "reddit" }
            ownUsername = name
            val icon = me.string("icon_img")?.takeIf { it.isNotBlank() }
                ?: me.string("snoovatar_img")?.takeIf { it.isNotBlank() }

            _profile.value = AccountProfile(
                displayName = name,
                nickname = "u/$name",
                avatar = icon?.let { url ->
                    Avatar.fromName(name).copy(url = redditUnescapeHtml(url))
                }
            )

            dialogsMutex.withLock { loadSubscribedDialogs() }
            _authState.value = AuthState.Ready
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            _authState.value = AuthState.Challenge(
                loginChallenge(exception.message ?: "The Reddit session has expired")
            )
        }
    }

    /** The communities the signed-in reader follows, newest list from Reddit. */
    private suspend fun loadSubscribedDialogs() {
        _isLoadingDialogs.value = true

        try {
            val listing = api.listing(
                path = "subreddits/mine/subscriber",
                query = mapOf(
                    "limit" to "100",
                    "raw_json" to "1"
                )
            )

            val dialogs = listing.children.mapNotNull { child ->
                mapRedditSubreddit(accountId, child.obj("data") ?: child)
            }

            // Private message threads share the dialog list with communities.
            // They need the reader's own token, so an anonymous session has
            // none and a failure must not hide the communities.
            val direct = runCatching { loadDirectMessageDialogs() }
                .getOrDefault(emptyList())

            // Reddit Chat is the messenger the mobile app shows. Its rooms are
            // Matrix rooms, so a failed sign-in must not hide communities or
            // legacy private messages.
            val chats = runCatching { loadMatrixDialogs() }
                .getOrDefault(emptyList())

            val all = chats + direct + dialogs

            _dialogs.value = all
            _dialogsSynced.value = true
            runCatching { CacheStore.saveDialogs(accountId, all) }
        } finally {
            _isLoadingDialogs.value = false
        }
    }

    override suspend fun confirmQrCodeAuthentication(link: String): Result<Unit> =
        unsupported("QR code authentication")

    // ------------------------------------------------------------- dialogs --

    /**
     * Loads the reader's communities. The channel list holds only the
     * communities this account subscribed to, never Reddit's defaults, so an
     * anonymous reader has an empty list.
     */
    internal suspend fun loadDialogs() {
        if (api.hasUserToken) {
            loadSubscribedDialogs()
            return
        }

        // An anonymous account cannot be subscribed to anything. A cache from
        // an older build could still hold its defaults, so drop that list.
        if (_dialogs.value.isNotEmpty()) {
            _dialogs.value = emptyList()
            runCatching { CacheStore.saveDialogs(accountId, emptyList()) }
        }

        // An anonymous reader cannot be subscribed to anything, so an empty
        // list is the complete answer rather than a failed load.
        _dialogsSynced.value = true
    }

    /** Loads the community list once before a page needs it. */
    internal suspend fun ensureDialogs() {
        if (_dialogs.value.isNotEmpty()) return

        dialogsMutex.withLock {
            if (_dialogs.value.isEmpty()) loadDialogs()
        }
    }

    /**
     * A community opened from search is not part of the default list, so the
     * dialog screen would have no header and no read-only composer. Load its
     * `about` and add it before its first page.
     */
    internal suspend fun ensureDialog(providerDialogId: String) {
        // A private message thread is not a community and has no `about`.
        if (isRedditDirectMessage(providerDialogId)) return

        // A Reddit Chat room comes from the Matrix sync and has no `about`.
        if (isRedditMatrixRoom(providerDialogId)) return
        if (_dialogs.value.any { dialog -> dialog.providerDialogId == providerDialogId }) return

        dialogsMutex.withLock {
            if (_dialogs.value.any { dialog -> dialog.providerDialogId == providerDialogId }) return

            val root = runCatching {
                api.getObject(
                    path = "r/${com.mrboomdev.scrollix.data.reddit.network.redditUrlEncode(providerDialogId)}/about",
                    query = mapOf("raw_json" to "1")
                )
            }.getOrNull() ?: return

            val dialog = mapRedditSubreddit(accountId, root.obj("data") ?: return) ?: return
            _dialogs.update { existing -> existing + dialog }
            runCatching { CacheStore.saveDialogs(accountId, _dialogs.value) }
        }
    }

    /** First loaded Matrix event id of the given messages. */
    private fun LongArray.firstNotNullOfLoadedEvent(
        providerDialogId: String
    ): String? {
        for (id in this) {
            val eventId = matrixEventIds[providerDialogId]?.get(id)
            if (eventId != null) return eventId
        }

        return null
    }

    /** Clears the badge of a chat that was just marked read on the server. */
    internal fun clearDialogBadge(providerDialogId: String) {
        _dialogs.update { dialogs ->
            dialogs.map { dialog ->
                if (dialog.providerDialogId == providerDialogId) {
                    dialog.copy(unreadCount = 0, lastMessageIsRead = true)
                } else {
                    dialog
                }
            }
        }
    }

    /** The community names the Following feed is built from. */
    internal suspend fun followingSubreddits(): List<String> {
        ensureDialogs()

        return _dialogs.value
            .filter { dialog -> dialog.kind == com.mrboomdev.scrollix.data.model.DialogKind.Channel }
            .mapNotNull { dialog -> dialog.username }
            .distinct()
            .take(25)
    }

    override suspend fun searchChats(query: String, limit: Int): Result<List<Dialog>> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return Result.success(emptyList())

        return runCatching {
            searchSubreddits(trimmed, limit)
        }.fold(
            onSuccess = { Result.success(it) },
            onFailure = { cause -> Result.failure(cause.asSessionException()) }
        )
    }

    override suspend fun searchPublicChats(
        query: String,
        limit: Int,
        kind: com.mrboomdev.scrollix.data.model.PublicChatSearchKind
    ): Result<List<Dialog>> {
        if (kind == com.mrboomdev.scrollix.data.model.PublicChatSearchKind.Bots) {
            return Result.success(emptyList())
        }

        return searchChats(query, limit)
    }

    /**
     * Post search is closed to app-only tokens (Reddit answers 403), so the
     * tabs that need it report it as unsupported instead of presenting an
     * empty result as a successful search.
     */
    override suspend fun searchMessages(
        providerDialogId: String,
        query: String,
        limit: Int,
        fromMessageId: Long?
    ): Result<List<ChatMessage>> = unsupported("Post search")

    override suspend fun searchGlobalMessages(
        query: String,
        limit: Int,
        minTimestamp: Long,
        maxTimestamp: Long
    ): Result<List<ChatMessage>> = unsupported("Global post search")

    internal suspend fun searchSubreddits(query: String, limit: Int): List<Dialog> {
        val listing = api.listing(
            path = "subreddits/search",
            query = mapOf(
                "q" to query,
                "limit" to limit.coerceIn(1, 100).toString(),
                "include_over_18" to "on",
                "raw_json" to "1"
            )
        )

        return listing.children.mapNotNull { child ->
            mapRedditSubreddit(accountId, child.obj("data") ?: child)
        }
    }


    // ------------------------------------------------------------- history --

    override suspend fun loadMessages(providerDialogId: String, limit: Int, threadId: Long): Result<Unit> {
        ensureDialog(providerDialogId)
        return historyFor(providerDialogId).loadLatest(limit)
    }

    override suspend fun loadOlderMessages(
        providerDialogId: String,
        limit: Int,
        threadId: Long
    ): Result<Boolean> = historyFor(providerDialogId).loadOlder(limit)

    override suspend fun loadMessagesUntil(
        providerDialogId: String,
        messageId: Long,
        threadId: Long
    ): Result<Boolean> = historyFor(providerDialogId).loadUntilLoaded(messageId)

    internal fun historyFor(providerDialogId: String): MessageHistoryController {
        histories.value[providerDialogId]?.let { existing ->
            histories.recordHistoryUse(providerDialogId)
            return existing
        }

        val created = MessageHistoryController(
            pageLoader = object : MessagePageLoader {
                override suspend fun load(
                    fromMessageId: Long,
                    limit: Int
                ): Result<MessagePage> = try {
                    Result.success(fetchHistory(providerDialogId, fromMessageId, limit))
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Result.failure(exception.asSessionException())
                }
            }
        )

        histories.update { existing ->
            existing + (providerDialogId to (existing[providerDialogId] ?: created))
        }

        histories.recordHistoryUse(providerDialogId)
        return histories.value[providerDialogId] ?: created
    }

    /**
     * One page of a community's posts, oldest first. The `hot` listing is the
     * one app-only tokens may read; its cursor belongs to the ranking, so it is
     * carried between pages in [historyCursors].
     */
    internal suspend fun fetchHistory(
        providerDialogId: String,
        fromMessageId: Long,
        limit: Int
    ): MessagePage {
        if (isRedditDirectMessage(providerDialogId)) {
            return fetchDirectMessageHistory(providerDialogId, limit)
        }

        if (isRedditMatrixRoom(providerDialogId)) {
            return fetchMatrixHistory(providerDialogId, fromMessageId, limit)
        }

        val cursor = if (fromMessageId <= 0) {
            null
        } else {
            historyCursors[providerDialogId] ?: "t3_${redditLongToId36(fromMessageId)}"
        }

        val listing = communityListing(
            subreddit = providerDialogId,
            // `new` and post-search listings are closed to app-only tokens,
            // while the community's `hot` listing is public.
            sort = "hot",
            after = cursor,
            limit = limit
        )

        historyCursors[providerDialogId] = listing.after

        val messages = listing.children.mapNotNull { child ->
            mapListingPost(providerDialogId, child)
        }

        return MessagePage(
            messages = messages.sortedBy { message -> message.messageId }
        )
    }

    internal suspend fun communityListing(
        subreddit: String,
        sort: String,
        after: String?,
        limit: Int
    ): RedditListing {
        val query = buildMap {
            put("limit", limit.coerceIn(1, 100).toString())
            put("raw_json", "1")
            after?.takeIf { it.isNotBlank() }?.let { cursor -> put("after", cursor) }
        }

        return api.listing(
            path = "r/${com.mrboomdev.scrollix.data.reddit.network.redditUrlEncode(subreddit)}/$sort",
            query = query
        )
    }

    internal fun mapListingPost(
        providerDialogId: String,
        child: kotlinx.serialization.json.JsonObject
    ): ChatMessage? {
        val data = child.obj("data") ?: child
        val message = mapRedditPost(accountId, providerDialogId, data) ?: return null
        val media = message.media

        if (media != null) {
            media.fileUniqueId?.let { url ->
                mediaUrls[media.fileId ?: redditMediaIdOf(url)] = url
            }
        }

        return message
    }

    // --------------------------------------------------------------- feed --

    override suspend fun loadFeed(
        kind: FeedKind,
        cursor: String?,
        limit: Int
    ): Result<FeedPage> = try {
        Result.success(loadRedditFeed(kind, cursor, limit))
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception.asSessionException())
    }

    override val supportedSorts: Set<FeedSort> = setOf(
        FeedSort.Hot,
        FeedSort.New,
        FeedSort.Top
    )

    override suspend fun loadTargetFeed(
        target: FeedTarget,
        id: String,
        sort: FeedSort,
        cursor: String?,
        limit: Int
    ): Result<FeedPage> = try {
        Result.success(loadRedditTargetFeed(target, id, sort, cursor, limit))
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception.asSessionException())
    }

    override suspend fun loadComments(
        postId: String,
        limit: Int
    ): Result<FeedCommentThread> = try {
        Result.success(loadRedditComments(postId, limit))
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception.asSessionException())
    }

    override suspend fun loadMoreComments(
        postId: String,
        commentIds: List<String>
    ): Result<com.mrboomdev.scrollix.data.model.FeedCommentPage> = try {
        Result.success(loadRedditMoreComments(postId, commentIds))
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception.asSessionException())
    }

    override fun sharePostLink(postId: String): String =
        "https://www.reddit.com/comments/${postId.removePrefix("t3_")}"

    override suspend fun votePost(postId: String, vote: FeedVote): Result<Unit> =
        feedPostAction(
            path = "api/vote",
            form = mapOf(
                "id" to redditFullname(postId),
                "dir" to vote.direction.toString()
            )
        )

    override suspend fun setPostSaved(postId: String, saved: Boolean): Result<Unit> =
        feedPostAction(
            path = if (saved) "api/save" else "api/unsave",
            form = mapOf("id" to redditFullname(postId))
        )

    override suspend fun voteComment(
        postId: String,
        commentId: String,
        vote: FeedVote
    ): Result<Unit> = feedPostAction(
        path = "api/vote",
        form = mapOf(
            "id" to redditCommentFullname(commentId),
            "dir" to vote.direction.toString()
        )
    )

    override suspend fun setCommentSaved(
        postId: String,
        commentId: String,
        saved: Boolean
    ): Result<Unit> = feedPostAction(
        path = if (saved) "api/save" else "api/unsave",
        form = mapOf("id" to redditCommentFullname(commentId))
    )

    /** Voting and saving are tied to a reader, not to the anonymous token. */
    private suspend fun feedPostAction(
        path: String,
        form: Map<String, String>
    ): Result<Unit> = try {
        if (!api.hasUserToken) throw SessionException(
            SessionErrorCode.Unauthorized,
            "Sign in to Reddit to vote or save posts"
        )

        api.postAction(path, form)
        Result.success(Unit)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception.asSessionException())
    }

    // --------------------------------------------------------------- media --

    override suspend fun loadFile(fileId: Int): Result<ByteArray> {
        val url = mediaUrls[fileId]
            ?: return Result.failure(
                SessionException(
                    SessionErrorCode.NotFound,
                    "Reddit media $fileId is no longer known"
                )
            )

        return api.readBytes(url)?.let { bytes -> Result.success(bytes) }
            ?: Result.failure(
                SessionException(SessionErrorCode.Network, "Could not load Reddit media")
            )
    }

    override suspend fun loadFileIfUnique(fileId: Int, uniqueId: String): Result<ByteArray> {
        if (uniqueId.startsWith("http")) {
            return api.readBytes(uniqueId)?.let { bytes -> Result.success(bytes) }
                ?: Result.failure(
                    SessionException(
                        SessionErrorCode.Network,
                        "Could not load Reddit media"
                    )
                )
        }

        return loadFile(fileId)
    }

    // ------------------------------------------------------------- profile --

    override suspend fun loadUserProfile(
        providerDialogId: String,
        userId: Long?
    ): Result<UserProfileDetails> = try {
        Result.success(loadRedditProfile(providerDialogId))
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception.asSessionException())
    }

    override suspend fun loadOwnProfile(): Result<UserProfileDetails> {
        val profile = _profile.value
        val signedIn = api.hasUserToken

        return Result.success(
            UserProfileDetails(
                displayName = profile?.displayName ?: "Reddit",
                username = profile?.nickname?.removePrefix("u/") ?: "anonymous",
                avatar = profile?.avatar,
                description = if (signedIn) {
                    "Signed in to Reddit"
                } else {
                    "Anonymous Reddit reader"
                },
                kind = com.mrboomdev.scrollix.data.model.DialogKind.Channel,
                canBlock = false
            )
        )
    }

    // ------------------------------------------------------------ sticker --

    override suspend fun loadStickerSet(setId: Long): Result<StickerSetInfo> =
        unsupported("Stickers")

    override suspend fun setStickerSetInstalled(
        setId: Long,
        installed: Boolean
    ): Result<Unit> = unsupported("Stickers")

    override suspend fun loadStickerPacks(
        kind: StickerPackKind
    ): Result<List<StickerPack>> = Result.success(emptyList())

    override suspend fun loadRecentStickers(
        kind: StickerPackKind
    ): Result<List<MessageMedia>> = Result.success(emptyList())

    override suspend fun removeRecentSticker(sticker: MessageMedia): Result<Unit> =
        Result.success(Unit)

    override suspend fun clearRecentStickers(): Result<Unit> = Result.success(Unit)

    override suspend fun loadSavedAnimations(): Result<List<MessageMedia>> =
        Result.success(emptyList())

    override suspend fun removeSavedAnimation(animation: MessageMedia): Result<Unit> =
        Result.success(Unit)

    override suspend fun clearSavedAnimations(): Result<Unit> = Result.success(Unit)

    // ------------------------------------------------------------- sending --

    override suspend fun sendMessage(
        providerDialogId: String,
        text: String,
        replyToMessageId: Long?,
        customEmojis: List<CustomEmojiSpan>,
        formatting: List<MessageTextFormat>,
        scheduling: MessageScheduling?,
        sendSilently: Boolean,
        replyQuote: com.mrboomdev.scrollix.data.model.MessageReplyQuote?,
        threadId: Long
    ): Result<Unit> {
        if (isRedditDirectMessage(providerDialogId)) {
            return sendDirectMessage(providerDialogId, text)
        }

        if (isRedditMatrixRoom(providerDialogId)) {
            return sendMatrixMessage(providerDialogId, text, replyToMessageId)
        }

        return unsupported("Sending messages")
    }

    /** Remembers the subject a private message thread replies under. */
    internal fun rememberDirectMessageSubject(providerDialogId: String, subject: String) {
        directMessageSubjects[providerDialogId] = subject
    }

    /** The subject a reply to [providerDialogId] is sent with. */
    internal fun directMessageSubject(providerDialogId: String): String {
        val subject = directMessageSubjects[providerDialogId]
            ?.trim()
            ?.takeIf { value -> value.isNotBlank() }
            ?: "Reddit message"

        return if (subject.startsWith("re:", ignoreCase = true)) {
            subject
        } else {
            "re: $subject"
        }
    }

    override suspend fun sendFile(
        providerDialogId: String,
        path: String,
        asPhoto: Boolean
    ): Result<Unit> {
        if (isRedditMatrixRoom(providerDialogId)) {
            return sendMatrixFile(providerDialogId, path, asPhoto)
        }

        return unsupported("Sending files")
    }

    override suspend fun sendFiles(
        providerDialogId: String,
        attachments: List<OutgoingAttachment>,
        caption: String,
        replyToMessageId: Long?,
        customEmojis: List<CustomEmojiSpan>,
        formatting: List<MessageTextFormat>,
        scheduling: MessageScheduling?,
        sendSilently: Boolean,
        threadId: Long
    ): Result<Unit> {
        if (isRedditMatrixRoom(providerDialogId)) {
            return sendMatrixFiles(providerDialogId, attachments, caption)
        }

        return unsupported("Sending files")
    }

    override suspend fun markMessagesRead(providerDialogId: String, messageIds: LongArray, threadId: Long) {
        if (messageIds.isEmpty()) return

        // A Reddit Chat room is read up to its newest event, which both clears
        // the badge here and on every other client of the same account.
        if (isRedditMatrixRoom(providerDialogId)) {
            val eventId = matrixLatestEvents[providerDialogId]
                ?: messageIds.firstNotNullOfLoadedEvent(providerDialogId)
                ?: return

            runCatching { matrix.markRead(providerDialogId, eventId) }
                .onSuccess { clearDialogBadge(providerDialogId) }
            return
        }

        if (!isRedditDirectMessage(providerDialogId)) return

        // Reading a private message is a server-side action; a failure just
        // leaves the thread unread on the next refresh.
        runCatching {
            api.postForm(
                path = "api/read_message",
                form = mapOf(
                    "id" to messageIds.joinToString(",") { id ->
                        "t4_${redditLongToId36(id)}"
                    }
                )
            )
        }
    }

    override suspend fun setDialogPinned(
        providerDialogId: String,
        isPinned: Boolean,
        folderId: Int?
    ): Result<Unit> = unsupported("Pinning communities")

    override suspend fun setChatSubscribed(
        providerDialogId: String,
        subscribed: Boolean
    ): Result<Unit> = unsupported("Subscribing to communities")

    override suspend fun votePoll(
        providerDialogId: String,
        messageId: Long,
        optionIds: List<String>
    ): Result<Unit> = unsupported("Polls")

    override suspend fun editMessage(
        providerDialogId: String,
        messageId: Long,
        text: String,
        customEmojis: List<CustomEmojiSpan>,
        formatting: List<MessageTextFormat>
    ): Result<Unit> = unsupported("Editing posts")

    override suspend fun forwardMessages(
        providerDialogId: String,
        messageIds: LongArray,
        targetDialogId: String,
        hideSender: Boolean,
        removeCaption: Boolean,
        targetTopicId: Long?
    ): Result<Unit> = unsupported("Forwarding posts")

    override suspend fun deleteMessages(
        providerDialogId: String,
        messageIds: LongArray,
        forEveryone: Boolean
    ): Result<Unit> = unsupported("Deleting posts")

    override suspend fun setMessagePinned(
        providerDialogId: String,
        messageId: Long,
        isPinned: Boolean
    ): Result<Unit> = unsupported("Pinning posts")

    override suspend fun addMessageReaction(
        providerDialogId: String,
        messageId: Long,
        emoji: String,
        customEmojiId: Long?
    ): Result<Unit> = unsupported("Reactions")

    override suspend fun removeMessageReaction(
        providerDialogId: String,
        messageId: Long,
        emoji: String,
        customEmojiId: Long?
    ): Result<Unit> = unsupported("Reactions")

    override suspend fun loadAvailableReactions(
        providerDialogId: String,
        messageId: Long
    ): Result<List<MessageReactionOption>> = Result.success(emptyList())

    override suspend fun loadPinnedMessageId(
        providerDialogId: String
    ): Result<Long?> = Result.success(null)

    override suspend fun sendSticker(
        providerDialogId: String,
        sticker: MessageMedia,
        threadId: Long
    ): Result<Unit> = unsupported("Sending stickers")

    override suspend fun sendStickerBytes(
        providerDialogId: String,
        bytes: ByteArray,
        format: MessageStickerFormat,
        width: Int,
        height: Int
    ): Result<Unit> = unsupported("Sending stickers")

    override suspend fun sendAnimation(
        providerDialogId: String,
        animation: MessageMedia,
        threadId: Long
    ): Result<Unit> = unsupported("Sending animations")

    override suspend fun sendAnimationBytes(
        providerDialogId: String,
        bytes: ByteArray,
        mimeType: String?,
        width: Int,
        height: Int,
        durationSeconds: Int
    ): Result<Unit> = unsupported("Sending animations")

    override suspend fun loadMessage(
        providerDialogId: String,
        messageId: Long
    ): Result<ChatMessage?> = Result.success(null)

    override suspend fun loadMessageReadDate(
        providerDialogId: String,
        messageId: Long
    ): Result<Long?> = Result.success(null)

    // -------------------------------------------------------- preferences --

    /** Reddit keeps these on its servers, so they are edited per account. */
    override val supportsAccountPreferences: Boolean get() = true

    override suspend fun loadAccountPreferences(): Result<List<AccountToggle>> = try {
        Result.success(loadRedditPreferences())
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception.asSessionException())
    }

    override suspend fun setAccountPreference(id: String, enabled: Boolean): Result<Unit> = try {
        saveRedditPreference(id, booleanPreference(enabled))
        Result.success(Unit)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception.asSessionException())
    }

    override suspend fun loadAccountChoices(): Result<List<AccountChoice>> = try {
        Result.success(loadRedditPreferenceChoices())
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception.asSessionException())
    }

    override suspend fun setAccountChoice(id: String, optionId: String): Result<Unit> = try {
        saveRedditPreference(id, stringPreference(optionId))
        Result.success(Unit)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception.asSessionException())
    }

    override suspend fun loadCustomEmoji(emojiId: Long): CustomEmojiAsset? = null

    override suspend fun resolveUsername(username: String): Result<Long> =
        unsupported("Usernames")

    // ------------------------------------------------------------ lifecycle --

    override suspend fun logout() {
        api.clearSession()
        clearAnonymousChoice()
        _profile.value = null
        _dialogs.value = emptyList()
        _downloads.value = emptyList()
        _folders.value = emptyList()
        _authState.value = AuthState.Closed
        shutdown()
    }

    override suspend fun close() {
        if (!closed) _authState.value = AuthState.Closed
        shutdown()
    }

    private fun shutdown() {
        if (closed) return
        closed = true
        scope.cancel()
    }

    // -------------------------------------------------------------- helpers --

    internal fun <T> unsupported(action: String): Result<T> = Result.failure(
        SessionException(
            SessionErrorCode.Unsupported,
            "$action are not supported by Reddit"
        )
    )

    private companion object {
        fun redditMediaIdOf(url: String): Int =
            com.mrboomdev.scrollix.data.reddit.network.redditMediaId(url)
    }
}

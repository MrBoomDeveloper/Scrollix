package com.mrboomdev.scrollix.data.vk

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.put
import kotlin.random.Random
import com.mrboomdev.scrollix.data.diagnostics.AppLog
import com.mrboomdev.scrollix.data.model.AccountProfile
import com.mrboomdev.scrollix.data.model.AccountRecord
import com.mrboomdev.scrollix.data.model.AuthAction
import com.mrboomdev.scrollix.data.model.AuthCaptchaValueId
import com.mrboomdev.scrollix.data.vk.network.vkHttpBytes
import com.mrboomdev.scrollix.data.model.AuthChallenge
import com.mrboomdev.scrollix.data.model.AuthField
import com.mrboomdev.scrollix.data.model.AuthFieldType
import com.mrboomdev.scrollix.data.model.AuthState
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.CustomEmojiAsset
import com.mrboomdev.scrollix.data.model.CustomEmojiSpan
import com.mrboomdev.scrollix.data.model.MessageScheduling
import com.mrboomdev.scrollix.data.model.MessageTextFormat
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogFolder
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.model.DownloadedFile
import com.mrboomdev.scrollix.data.model.MessageHistory
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageReactionInfo
import com.mrboomdev.scrollix.data.model.MessageReactionOption
import com.mrboomdev.scrollix.data.model.OutgoingAttachment
import com.mrboomdev.scrollix.data.model.SharedMediaKind
import com.mrboomdev.scrollix.data.model.StickerPack
import com.mrboomdev.scrollix.data.model.StickerPackKind
import com.mrboomdev.scrollix.data.model.StickerSetInfo
import com.mrboomdev.scrollix.data.model.UserProfileDetails
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.data.provider.MessageHistoryController
import com.mrboomdev.scrollix.data.provider.recordHistoryUse
import com.mrboomdev.scrollix.data.provider.MessagePage
import com.mrboomdev.scrollix.data.provider.MessagePageLoader
import com.mrboomdev.scrollix.data.provider.providerLinkHandle
import com.mrboomdev.scrollix.data.storage.CacheStore
import com.mrboomdev.scrollix.data.storage.PlatformStorage
import com.mrboomdev.scrollix.data.vk.network.VkApi
import com.mrboomdev.scrollix.data.model.SessionErrorCode
import com.mrboomdev.scrollix.data.model.SessionException
import com.mrboomdev.scrollix.data.model.asSessionException
import com.mrboomdev.scrollix.data.vk.network.VkApiException
import com.mrboomdev.scrollix.data.vk.network.vkUnsupported
import com.mrboomdev.scrollix.data.vk.network.array
import com.mrboomdev.scrollix.data.vk.network.int
import com.mrboomdev.scrollix.data.vk.network.long
import com.mrboomdev.scrollix.data.vk.network.obj
import com.mrboomdev.scrollix.data.vk.network.objects
import com.mrboomdev.scrollix.data.vk.network.parsePeerId
import com.mrboomdev.scrollix.data.vk.network.peerGroupId
import com.mrboomdev.scrollix.data.vk.network.peerUserId
import com.mrboomdev.scrollix.data.vk.network.string
import com.mrboomdev.scrollix.fetchUrlBytes

private const val TokenChallengeId = "vk-token"
private const val PasswordChallengeId = "vk-password"
private const val CodeChallengeId = "vk-code"
private const val CaptchaChallengeId = "vk-captcha"
private const val DialogsPageSize = 200

/** A burst of messages must not start a fetch per message. */
private const val DialogsRefreshDebounceMillis = 250L

/** Rewriting the dialog cache on every update is wasted disk work. */
private const val DialogsSaveDebounceMillis = 1_500L

internal const val LongPollWaitSeconds = 25

/** Credentials kept only while VK asks for a 2FA code or a captcha. */
private data class PendingSignIn(
    val login: String,
    val password: String,
    val validationSid: String = "",
    val captchaSid: String = ""
)

/**
 * VK provider session.
 *
 * Authentication is token based: VK only issues user access tokens to a
 * registered application through its OAuth flow, and the provider does not
 * embed anyone's application credentials. [start] therefore restores a stored
 * token or asks for one, and the token is validated with `users.get` before it
 * is persisted.
 */
class VkSession(
    private val account: AccountRecord,
    internal val storage: PlatformStorage,
    parentScope: CoroutineScope
) : AccountSession {
    override val accountId: String = account.id
    override val providerId: String = VkProviderId

    internal val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    internal val scope = CoroutineScope(
        parentScope.coroutineContext + SupervisorJob(parentScope.coroutineContext[Job])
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

    /** The first successful conversation page of this run. */
    private val _dialogsSynced = MutableStateFlow(false)
    override val dialogsSynced: StateFlow<Boolean> = _dialogsSynced.asStateFlow()

    private val _downloads = MutableStateFlow<List<DownloadedFile>>(emptyList())
    override val downloads: StateFlow<List<DownloadedFile>> = _downloads.asStateFlow()

    internal val histories = MutableStateFlow<Map<String, MessageHistoryController>>(emptyMap())
    private val emptyHistory = MutableStateFlow(
        MessageHistory(hasMoreOlder = false, isLoadingInitial = false)
    ).asStateFlow()

    internal val users = linkedMapOf<Long, VkUser>()
    internal val groups = linkedMapOf<Long, VkGroup>()

    /** Synthetic file id -> remote URL for the media the session handed out. */
    internal val mediaUrls = mutableMapOf<Int, String>()

    /** Poll id -> the owner the vote call needs (`polls.addVote`). */
    internal val pollOwners = mutableMapOf<Long, Long>()

    /**
     * (peer id, global message id) -> conversation message id (`cmid`).
     * `messages.pin`, `messages.unpin` and `messages.delete` address a
     * message by its cmid, while history pages expose the global id.
     */
    internal val conversationMessageIds = mutableMapOf<Pair<Long, Long>, Long>()

    /** VK sticker id per synthetic file id, so a mapped sticker can be sent back. */
    internal val stickerIds = mutableMapOf<Int, Long>()

    /** Sticker sets loaded from the keyboard or by their id. */
    internal var vkStickerSets: List<StickerSetInfo> = emptyList()

    /**
     * Dialogs this account pinned. VK's client has a pinned-conversation list,
     * but the public API does not return it: `messages.getConversations` has
     * no `is_pinned`, so the set is restored from the cached dialog list and
     * re-applied after every refresh.
     */
    internal val pinnedDialogIds = mutableSetOf<Long>()

    /** Peers muted on the server, refreshed from each conversation's push settings. */
    internal val mutedDialogIds = mutableSetOf<Long>()

    internal var api: VkApi? = null
    private var token: String? = null
    private var meId: Long = 0
    private var meName: String = account.displayName

    /**
     * The phone and password are kept in memory only between the password
     * grant and its 2FA or captcha step; they are never persisted.
     */
    private var pendingSignIn: PendingSignIn? = null

    private var started = false
    internal var closed = false
    internal var longPollJob: Job? = null
    private var refreshJob: Job? = null
    private var dialogsSaveJob: Job? = null
    private val refreshMutex = Mutex()
    private var dialogsLoaded = false

    internal val sessionPath: String
        get() = "vk/$accountId/session.json"

    override fun messageHistory(providerDialogId: String, threadId: Long): StateFlow<MessageHistory> {
        return historyFor(providerDialogId)?.state ?: emptyHistory
    }

    // ---------------------------------------------------------------- auth --

    override suspend fun start() {
        if (started) return
        started = true
        _authState.value = AuthState.Initializing

        val stored = readStoredSession()

        runCatching { CacheStore.loadDialogs(accountId) }
            .getOrNull()
            ?.takeIf { cached -> cached.isNotEmpty() && _dialogs.value.isEmpty() }
            ?.let { cached ->
                _dialogs.value = cached
                cached.filter { dialog -> dialog.isPinned }.forEach { dialog ->
                    parsePeerId(dialog.providerDialogId)?.let(pinnedDialogIds::add)
                }
            }

        if (stored == null) {
            _authState.value = AuthState.Challenge(passwordChallenge())
            return
        }

        try {
            val client = VkApi(stored.token, json)
            val user = loadUser(client, stored.userId)
                ?: throw VkApiException(5, "VK rejected the stored access token")

            token = stored.token
            api = client
            meId = user.id
            meName = user.name
            users[user.id] = user
            _profile.value = AccountProfile(displayName = user.name, avatar = user.avatar())

            _authState.value = AuthState.Ready
            refreshDialogs()
            startLongPoll()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: VkApiException) {
            if (exception.isAuthError) {
                clearStoredSession()
                _authState.value = AuthState.Challenge(
                    passwordChallenge(error = "The saved VK session expired. Sign in again.")
                )
            } else {
                AppLog.warning(
                    "vk",
                    "Sign-in failed: ${exception.reason}",
                    exception
                )
                _authState.value = AuthState.Error(
                    "VK sign-in failed: ${exception.reason}"
                )
            }
        } catch (exception: Exception) {
            AppLog.error("vk", "Could not sign in to VK", exception)
            _authState.value = AuthState.Error(
                exception.message ?: "VK sign-in failed"
            )
        }
    }

    override suspend fun submitAuth(values: Map<String, String>) {
        val challenge = (authState.value as? AuthState.Challenge)?.challenge ?: return

        when (challenge.id) {
            TokenChallengeId -> submitToken(values["token"]?.trim().orEmpty())

            PasswordChallengeId -> {
                val login = values["login"]?.trim().orEmpty()
                val password = values["password"].orEmpty()

                if (login.isEmpty() || password.isEmpty()) {
                    _authState.value = AuthState.Challenge(
                        passwordChallenge(
                            error = "Enter the phone number (or email) and the password"
                        )
                    )
                } else {
                    attemptPasswordSignIn(login = login, password = password)
                }
            }

            CodeChallengeId -> {
                val pending = pendingSignIn ?: return resetToPassword()
                val code = values["code"]?.trim().orEmpty()

                if (code.isEmpty()) {
                    _authState.value = AuthState.Challenge(
                        codeChallenge(pending = pending, error = "Enter the confirmation code")
                    )
                } else {
                    attemptPasswordSignIn(
                        login = pending.login,
                        password = pending.password,
                        code = code
                    )
                }
            }

            CaptchaChallengeId -> {
                val pending = pendingSignIn ?: return resetToPassword()
                val captcha = values[AuthCaptchaValueId]?.trim().orEmpty()

                if (captcha.isEmpty()) {
                    _authState.value = AuthState.Challenge(
                        captchaChallenge(
                            pending = pending,
                            error = "Enter the code from the picture"
                        )
                    )
                } else {
                    attemptPasswordSignIn(
                        login = pending.login,
                        password = pending.password,
                        captchaSid = pending.captchaSid,
                        captchaKey = captcha
                    )
                }
            }
        }
    }

    private fun resetToPassword() {
        pendingSignIn = null
        _authState.value = AuthState.Challenge(passwordChallenge(error = "Sign in again"))
    }

    /** Validates a pasted token and finishes the sign-in with it. */
    private suspend fun submitToken(candidate: String) {
        if (candidate.isEmpty()) {
            _authState.value = AuthState.Challenge(
                tokenChallenge(error = "Paste an access token to sign in")
            )
            return
        }

        completeSignIn(candidate)
    }

    /**
     * Runs the password grant and follows its answer: a token finishes the
     * sign-in, `need_validation` asks for the 2FA code, `need_captcha` asks for
     * the picture code, and `invalid_client` falls back to a pasted token.
     */
    private suspend fun attemptPasswordSignIn(
        login: String,
        password: String,
        code: String? = null,
        captchaSid: String? = null,
        captchaKey: String? = null
    ) {
        when (
            val outcome = requestVkToken(
                json = json,
                login = login,
                password = password,
                code = code,
                captchaSid = captchaSid,
                captchaKey = captchaKey
            )
        ) {
            is VkSignInOutcome.SignedIn -> {
                pendingSignIn = null
                completeSignIn(outcome.token)
            }

            is VkSignInOutcome.CodeRequired -> {
                pendingSignIn = PendingSignIn(
                    login = login,
                    password = password,
                    validationSid = outcome.validationSid
                )
                _authState.value = AuthState.Challenge(codeChallenge(required = outcome))
            }

            is VkSignInOutcome.CaptchaRequired -> {
                pendingSignIn = PendingSignIn(
                    login = login,
                    password = password,
                    captchaSid = outcome.sid
                )
                _authState.value = AuthState.Challenge(
                    pictureCaptchaChallenge(required = outcome)
                )
            }

            is VkSignInOutcome.Failed -> {
                val pending = pendingSignIn

                when {
                    outcome.unsupportedClient -> {
                        pendingSignIn = null
                        _authState.value = AuthState.Challenge(
                            tokenChallenge(
                                error = "${outcome.message}. Paste an access token instead."
                            )
                        )
                    }

                    // The password grant itself is closed for a while, so
                    // retrying the form would only be refused again; the
                    // token is the way in that VK still accepts.
                    outcome.floodControlled -> {
                        pendingSignIn = null
                        _authState.value = AuthState.Challenge(
                            tokenChallenge(error = outcome.message)
                        )
                    }

                    // A rejected code or captcha keeps the step open with the
                    // same credentials, so the user only retypes the answer.
                    code != null && pending != null -> {
                        _authState.value = AuthState.Challenge(
                            codeChallenge(pending = pending, error = outcome.message)
                        )
                    }

                    captchaSid != null && pending != null -> {
                        _authState.value = AuthState.Challenge(
                            captchaChallenge(pending = pending, error = outcome.message)
                        )
                    }

                    else -> {
                        pendingSignIn = null
                        _authState.value = AuthState.Challenge(
                            passwordChallenge(error = outcome.message)
                        )
                    }
                }
            }
        }
    }

    /** Validates [candidate] with `users.get` and makes it the session token. */
    private suspend fun completeSignIn(candidate: String) {
        try {
            val client = VkApi(candidate, json)
            val user = loadUser(client, 0)
                ?: throw VkApiException(5, "The token does not belong to a VK user")

            token = candidate
            api = client
            meId = user.id
            meName = user.name
            users[user.id] = user
            _profile.value = AccountProfile(displayName = user.name, avatar = user.avatar())
            persistSession(candidate, user.id)

            _authState.value = AuthState.Ready
            refreshDialogs()
            startLongPoll()
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: VkApiException) {
            AppLog.warning("vk", "Sign-in failed: ${exception.reason}", exception)
            _authState.value = AuthState.Challenge(
                when {
                    exception.isFlood -> passwordChallenge(
                        error = "VK is limiting requests. Wait and try again."
                    )

                    exception.isAuthError -> passwordChallenge(
                        error = "VK rejected this token. Check it and retry."
                    )

                    else -> passwordChallenge(error = "VK: ${exception.reason}")
                }
            )
        } catch (exception: Exception) {
            AppLog.error("vk", "Could not sign in to VK", exception)
            _authState.value = AuthState.Error(exception.message ?: "VK sign-in failed")
        }
    }

    override suspend fun performAuthAction(action: AuthAction) {
        val pending = pendingSignIn

        when (action) {
            // VK sends the code when the grant answers `need_validation`;
            // repeating the grant is the only way to ask for another one.
            is AuthAction.ResendCode -> if (pending != null) {
                attemptPasswordSignIn(login = pending.login, password = pending.password)
            }

            is AuthAction.RefreshCaptcha -> if (pending != null) {
                attemptPasswordSignIn(login = pending.login, password = pending.password)
            }

            // The code and the captcha steps both continue the same grant, so
            // going back only forgets what they held and reopens the form.
            is AuthAction.Back -> if (pending != null) {
                resetToPassword()
            }

            else -> Unit
        }
    }

    override suspend fun confirmQrCodeAuthentication(link: String): Result<Unit> =
        Result.failure(SessionException(SessionErrorCode.Unsupported, "VK has no QR sign-in here"))

    /**
     * Web sign-in through VK's implicit OAuth flow. Scrollix uses the public
     * client id of the official Android app, because VK no longer issues new
     * client ids for third-party clients.
     */
    override suspend fun handleAuthRedirect(url: String): Boolean {
        // Implicit OAuth returns everything after `#`; some VK ID pages put
        // the answer in the query string instead. Accept both, with the
        // fragment winning because that is where the token is.
        val fragment = url.substringAfter('#', missingDelimiterValue = "")
        val query = url.substringAfter('?', missingDelimiterValue = "")
            .substringBefore('#')
        val raw = fragment.ifBlank { query }

        if (raw.isBlank()) return false

        val params = raw.split('&').mapNotNull { part ->
            val separator = part.indexOf('=')
            if (separator <= 0) return@mapNotNull null

            part.substring(0, separator) to
                java.net.URLDecoder.decode(part.substring(separator + 1), "UTF-8")
        }.toMap()

        AppLog.protocol(
            "vk",
            "oauth redirect host=${url.substringAfter("://").substringBefore('/')}",
            "keys=${params.keys.joinToString(",")}"
        )

        // VK reports a denied authorization in the same fragment. Without this
        // branch the page closed and the screen simply stayed as it was.
        params["error"]?.let { error ->
            _authState.value = AuthState.Challenge(
                passwordChallenge(
                    error = params["error_description"]?.replace('+', ' ')
                        ?: "VK refused the sign-in: $error"
                )
            )
            return true
        }

        val token = params["access_token"]?.takeIf { it.isNotBlank() }

        if (token == null) {
            AppLog.warning(
                "vk",
                "The VK redirect carried no access token (keys=${params.keys})"
            )
            return false
        }

        submitToken(token)
        return true
    }

    /**
     * VK signs in only through its own page. The password form was removed:
     * VK refuses the password grant for third-party clients, so the fields
     * could only ever produce "incorrect app". The embedded browser keeps the
     * password on VK's side and returns an access token in the redirect.
     */
    private fun passwordChallenge(error: String? = null): AuthChallenge = AuthChallenge(
        id = PasswordChallengeId,
        title = "Sign in to VK",
        description = "Sign in on VK's own page. Scrollix never sees your " +
            "phone number or password.",
        oauthUrl = VkOAuthUrl,
        oauthRedirectUri = VkOAuthRedirectUri,
        oauthRedirectAlternatives = listOf(VkOAuthRedirectUriRu),
        fields = emptyList(),
        actions = emptyList(),
        error = error
    )

    private fun tokenChallenge(error: String? = null): AuthChallenge = AuthChallenge(
        id = TokenChallengeId,
        title = "Sign in with an access token",
        description = "Create an application at dev.vk.com, authorize it with the messages " +
            "scope, and paste the access_token value from the redirect URL.",
        fields = listOf(
            AuthField(
                id = "token",
                label = "Access token",
                type = AuthFieldType.Password,
                placeholder = "vk1.a.…"
            )
        ),
        actions = listOf(AuthAction.Submit),
        error = error
    )

    private fun codeChallenge(
        required: VkSignInOutcome.CodeRequired,
        error: String? = null
    ): AuthChallenge = AuthChallenge(
        id = CodeChallengeId,
        title = "Two-factor confirmation",
        description = buildString {
            append("VK asks for a confirmation code")
            required.phoneMask?.let { mask -> append(" for $mask") }
            append(".")

            when (required.validationType) {
                "2fa_app" -> append(" Open the VK app and read the code from it.")
                "2fa_callreset" -> append(" Answer the call and enter its last four digits.")
                "2fa_sms" -> append(" Check the SMS VK sent.")
            }
        },
        fields = listOf(
            AuthField(
                id = "code",
                label = "Confirmation code",
                type = AuthFieldType.Code
            )
        ),
        actions = listOf(AuthAction.Submit, AuthAction.ResendCode),
        error = error
    )

    private fun codeChallenge(
        pending: PendingSignIn,
        error: String? = null
    ): AuthChallenge = AuthChallenge(
        id = CodeChallengeId,
        title = "Two-factor confirmation",
        description = "Enter the confirmation code VK sent for this account.",
        fields = listOf(
            AuthField(
                id = "code",
                label = "Confirmation code",
                type = AuthFieldType.Code
            )
        ),
        actions = listOf(AuthAction.Submit, AuthAction.ResendCode),
        error = error
    )

    /**
     * The picture captcha of the password grant.
     *
     * The picture is fetched here instead of being linked: VK serves it only to
     * the sign-in session that asked for it, so opening the address anywhere
     * else answers "the picture is not supported". [AuthAction.RefreshCaptcha]
     * asks for a new one, because the code in this picture is single use.
     */
    private suspend fun pictureCaptchaChallenge(
        required: VkSignInOutcome.CaptchaRequired,
        error: String? = null
    ): AuthChallenge = AuthChallenge(
        id = CaptchaChallengeId,
        title = "Confirm you are not a bot",
        description = "VK wants the code from the picture.",
        fields = listOf(
            AuthField(
                id = AuthCaptchaValueId,
                label = "Code from the picture",
                type = AuthFieldType.Text
            )
        ),
        actions = listOf(AuthAction.Submit, AuthAction.RefreshCaptcha),
        captchaImage = loadCaptchaImage(required.imageUrl),
        error = error
    )

    /** Downloads a captcha picture so the screen can draw it inline. */
    private suspend fun loadCaptchaImage(url: String?): ByteArray? {
        if (url.isNullOrBlank()) return null

        return vkHttpBytes(url)
    }

    private fun captchaChallenge(
        pending: PendingSignIn,
        error: String? = null
    ): AuthChallenge = AuthChallenge(
        id = CaptchaChallengeId,
        title = "Confirm you are not a bot",
        description = "Enter the code from the picture VK asked for.",
        fields = listOf(
            AuthField(
                id = AuthCaptchaValueId,
                label = "Code from the picture",
                type = AuthFieldType.Text
            )
        ),
        actions = listOf(AuthAction.Submit),
        error = error
    )

    // ------------------------------------------------------------- dialogs --

    internal suspend fun refreshDialogs() {
        if (closed) return

        refreshJob?.takeIf { job -> job.isActive }?.cancel()

        refreshJob = scope.launch {
            // A busy chat emits an update per message; the delay collapses a
            // burst into one fetch instead of one request per message.
            delay(DialogsRefreshDebounceMillis)

            refreshMutex.withLock {
                if (!dialogsLoaded) _isLoadingDialogs.value = true

                try {
                    val client = api ?: return@withLock
                    val response = client.callObject(
                        "messages.getConversations",
                        mapOf(
                            "count" to "$DialogsPageSize",
                            "extended" to "1",
                            "fields" to "photo_100,photo_200,online,last_seen,status",
                            "filter" to "all"
                        )
                    )

                    indexExtended(response)

                    val mapped = response.array("items").objects().mapNotNull { item ->
                        mapDialog(item)?.let { dialog ->
                            val pinned = parsePeerId(dialog.providerDialogId)
                                ?.let(pinnedDialogIds::contains) == true

                            if (pinned) dialog.copy(isPinned = true) else dialog
                        }
                    }.sortedWith(
                        compareByDescending<Dialog> { dialog -> dialog.isPinned }
                            .thenByDescending { dialog -> dialog.timestamp }
                    )

                    // The first response of a run may still be partial or miss
                    // a chat the cached list already had, so it is merged over
                    // the previous list. Once the load has completed a later
                    // response is the server's truth and may remove rows.
                    val merged = if (dialogsLoaded) {
                        mapped
                    } else {
                        val mentioned = mapped.mapTo(HashSet()) { dialog ->
                            dialog.providerDialogId
                        }

                        mapped + _dialogs.value.filterNot { dialog ->
                            dialog.providerDialogId in mentioned
                        }
                    }

                    _dialogs.value = merged.sortedWith(
                        compareByDescending<Dialog> { dialog -> dialog.isPinned }
                            .thenByDescending { dialog -> dialog.timestamp }
                    )
                    dialogsLoaded = true
                    _dialogsSynced.value = true

                    saveDialogsSoon()
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    if (!dialogsLoaded) {
                        _authState.value = AuthState.Error(
                            "Could not load VK chats: ${exception.message ?: "unknown error"}"
                        )
                    }
                } finally {
                    _isLoadingDialogs.value = false
                }
            }
        }
    }

    override suspend fun loadMessages(providerDialogId: String, limit: Int, threadId: Long): Result<Unit> {
        val history = historyFor(providerDialogId)
            ?: return Result.failure(SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id"))

        return history.loadLatest(limit)
    }

    override suspend fun loadOlderMessages(providerDialogId: String, limit: Int, threadId: Long): Result<Boolean> {
        val history = historyFor(providerDialogId)
            ?: return Result.failure(SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id"))

        return history.loadOlder(limit)
    }

    override suspend fun loadMessagesUntil(
        providerDialogId: String,
        messageId: Long,
        threadId: Long
    ): Result<Boolean> {
        val history = historyFor(providerDialogId)
            ?: return Result.failure(SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id"))

        return history.loadUntilLoaded(messageId)
    }

    override suspend fun loadMessagesAround(
        providerDialogId: String,
        messageId: Long,
        radius: Int,
        threadId: Long
    ): Result<Boolean> {
        val history = historyFor(providerDialogId)
            ?: return Result.failure(SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id"))

        return history.loadAround(messageId, radius)
    }

    private fun historyFor(providerDialogId: String): MessageHistoryController? {
        val peerId = parsePeerId(providerDialogId) ?: return null

        histories.value[providerDialogId]?.let { existing ->
            // The access order decides which window is dropped below.
            histories.recordHistoryUse(providerDialogId)
            return existing
        }

        val created = MessageHistoryController(
            pageLoader = object : MessagePageLoader {
                override suspend fun load(
                    fromMessageId: Long,
                    limit: Int
                ): Result<MessagePage> = try {
                    Result.success(fetchHistory(peerId, fromMessageId, limit))
                } catch (exception: CancellationException) {
                    throw exception
                } catch (exception: Exception) {
                    Result.failure(exception)
                }
            }
        )

        histories.update { existing ->
            existing + (providerDialogId to (existing[providerDialogId] ?: created))
        }

        // Bounds the number of live windows; only windows nobody collects drop.
        histories.recordHistoryUse(providerDialogId)

        return histories.value[providerDialogId]
    }

    internal suspend fun fetchHistory(
        peerId: Long,
        fromMessageId: Long,
        limit: Int
    ): MessagePage {
        val client = api ?: throw SessionException(SessionErrorCode.Network, "VK is not connected")

        val params = buildMap {
            put("peer_id", peerId.toString())
            put("count", limit.coerceIn(1, 200).toString())
            // VK rejects `rev` together with `start_message_id`. Without the
            // anchor the default order is newest-first; with it VK returns the
            // anchor and older messages, which the mapper sorts below.
            if (fromMessageId > 0) {
                put("start_message_id", fromMessageId.toString())
            } else {
                put("rev", "1")
            }
            put("extended", "1")
            put("fields", "photo_100,photo_200,online,last_seen,status")
            peerGroupId(peerId)?.let { groupId -> put("group_id", groupId.toString()) }
        }

        val response = client.callObject("messages.getHistory", params)
        indexExtended(response)

        val items = response.array("items").objects()
        val messages = items
            .mapNotNull { item -> mapMessage(peerId, item) }
            .filter { message -> fromMessageId == 0L || message.messageId <= fromMessageId }
            .sortedBy { message -> message.messageId }

        return MessagePage(
            messages = messages,
            totalCount = response.int("count")
        )
    }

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
    ): Result<Unit> = runCatchingApi {
        val peerId = parsePeerId(providerDialogId)
            ?: throw SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id")
        val client = api ?: throw SessionException(SessionErrorCode.Network, "VK is not connected")

        client.call(
            "messages.send",
            buildMap {
                put("peer_id", peerId.toString())
                put("random_id", Random.nextInt(1, Int.MAX_VALUE).toString())
                put("message", text)
                // VK replies with `reply_to`, the message id from
                // messages.getHistory (not the conversation message id).
                replyToMessageId?.let { id -> put("reply_to", id.toString()) }
            }
        )

        refreshDialogs()
    }

    override suspend fun sendFile(
        providerDialogId: String,
        path: String,
        asPhoto: Boolean
    ): Result<Unit> = sendFiles(
        providerDialogId = providerDialogId,
        attachments = listOf(OutgoingAttachment(path = path, asPhoto = asPhoto))
    )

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
    ): Result<Unit> = runCatchingApi {
        if (attachments.isEmpty()) return@runCatchingApi

        val peerId = parsePeerId(providerDialogId)
            ?: throw SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id")
        val client = api ?: throw SessionException(SessionErrorCode.Network, "VK is not connected")

        val uploaded = attachments.mapNotNull { attachment ->
            uploadAttachment(client, attachment)
        }

        if (uploaded.isEmpty()) {
            throw SessionException(SessionErrorCode.InvalidRequest, "VK did not accept the attachment")
        }

        client.call(
            "messages.send",
            buildMap {
                put("peer_id", peerId.toString())
                put("random_id", Random.nextInt(1, Int.MAX_VALUE).toString())
                put("message", caption)
                put("attachment", uploaded.joinToString(","))
                replyToMessageId?.let { id -> put("reply_to", id.toString()) }
            }
        )

        refreshDialogs()
    }

    /**
     * VK marks messages read either up to a conversation message id or, with
     * `mark_conversation_as_read`, whole. The flag is what actually clears the
     * unread counter of a conversation; a bare `peer_id` leaves it untouched
     * on the server even when the request succeeds.
     */
    override suspend fun markMessagesRead(providerDialogId: String, messageIds: LongArray, threadId: Long) {
        val peerId = parsePeerId(providerDialogId) ?: return
        if (messageIds.isEmpty()) return

        val newestId = histories.value[peerId.toString()]
            ?.state?.value?.messages?.lastOrNull()?.messageId
        val reachedNewest = newestId != null && messageIds.maxOrNull() == newestId

        val cmid = resolveConversationMessageIds(peerId, messageIds)?.maxOrNull()

        // A missing cmid means the whole conversation is being read: there is
        // no message to stop at. Reaching the newest row reads it as well.
        val fullRead = reachedNewest || cmid == null

        suspend fun mark(useFullReadFlag: Boolean): Boolean = runCatching {
            api?.call(
                "messages.markAsRead",
                buildMap {
                    put("peer_id", peerId.toString())
                    peerGroupId(peerId)?.let { group -> put("group_id", group.toString()) }

                    if (fullRead && useFullReadFlag) {
                        put("mark_conversation_as_read", "1")
                    } else {
                        cmid?.let { value -> put("up_to_cmid", value.toString()) }
                    }
                }
            )
        }.isSuccess

        // Older VK API versions rejected the flag; the cmid/peer-only call is
        // the fallback, so a read receipt never gets lost because of it.
        val marked = mark(useFullReadFlag = true) || mark(useFullReadFlag = false)
        if (!marked) return

        if (cmid == null || fullRead) {
            // The whole conversation was read, so the chat list can drop the
            // badge immediately instead of waiting for the long-poll refresh.
            _dialogs.update { dialogs ->
                dialogs.map { dialog ->
                    if (dialog.providerDialogId != providerDialogId) {
                        dialog
                    } else {
                        dialog.copy(unreadCount = 0, isMarkedAsUnread = false)
                    }
                }
            }

            saveDialogsSoon()
        }

        // 6/7 long-poll events are not guaranteed for every peer, so the
        // counter is re-read once the read receipt reached the newest row.
        // Older rows are marked while scrolling and must not re-fetch the
        // whole chat list on every step.
        if (cmid == null || newestId == null || fullRead) {
            refreshDialogs()
        }
    }

    /**
     * VK stores a media caption in the message text, so `messages.edit` is the
     * caption call as well. An empty caption clears it.
     */
    override val supportsCaptionEditing: Boolean get() = true

    override suspend fun editMessageCaption(
        providerDialogId: String,
        messageId: Long,
        caption: String,
        customEmojis: List<CustomEmojiSpan>,
        formatting: List<MessageTextFormat>
    ): Result<Unit> = editMessage(
        providerDialogId = providerDialogId,
        messageId = messageId,
        text = caption,
        customEmojis = customEmojis,
        formatting = formatting
    )

    override suspend fun editMessage(
        providerDialogId: String,
        messageId: Long,
        text: String,
        customEmojis: List<CustomEmojiSpan>,
        formatting: List<MessageTextFormat>
    ): Result<Unit> = runCatchingApi {
        val peerId = parsePeerId(providerDialogId)
            ?: throw SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id")

        api?.call(
            "messages.edit",
            mapOf(
                "peer_id" to peerId.toString(),
                "message_id" to messageId.toString(),
                "message" to text
            )
        )

        Unit
    }

    /**
     * VK has no `messages.forward`: forwarding is one `messages.send` with a
     * `forward_messages` list, and the server keeps the original author and
     * media. [hideSender] and [removeCaption] need a copy, which VK cannot do
     * in one call, so both are ignored (the capability stays false).
     */
    override suspend fun forwardMessages(
        providerDialogId: String,
        messageIds: LongArray,
        targetDialogId: String,
        hideSender: Boolean,
        removeCaption: Boolean,
        targetTopicId: Long?
    ): Result<Unit> = runCatchingApi {
        if (messageIds.isEmpty()) return@runCatchingApi Unit

        val target = parsePeerId(targetDialogId)
            ?: throw SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id")

        val ids = messageIds.joinToString(",")

        api?.call(
            "messages.send",
            mapOf(
                "peer_id" to target.toString(),
                "random_id" to Random.nextInt(1, Int.MAX_VALUE).toString(),
                "forward_messages" to ids
            )
        )

        refreshDialogs()
    }

    override suspend fun deleteMessages(
        providerDialogId: String,
        messageIds: LongArray,
        forEveryone: Boolean
    ): Result<Unit> = runCatchingApi {
        val peerId = parsePeerId(providerDialogId)
            ?: throw SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id")

        // The VK client deletes by cmid; message_ids is only the fallback when
        // the conversation id is unknown (for example a database-only row).
        val cmids = resolveConversationMessageIds(peerId, messageIds)

        api?.call(
            "messages.delete",
            buildMap {
                put("peer_id", peerId.toString())
                put("delete_for_all", if (forEveryone) "1" else "0")
                put("spam", "0")
                // Community messages are moderated through the group id.
                peerGroupId(peerId)?.let { group -> put("group_id", group.toString()) }

                if (cmids != null) {
                    put("cmids", cmids.joinToString(","))
                } else {
                    put("message_ids", messageIds.joinToString(","))
                }
            }
        )

        Unit
    }

    override suspend fun setMessagePinned(
        providerDialogId: String,
        messageId: Long,
        isPinned: Boolean
    ): Result<Unit> = runCatchingApi {
        val peerId = parsePeerId(providerDialogId)
            ?: throw SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id")

        // messages.pin takes the conversation message id; messages.unpin
        // unpins whatever is pinned and takes no message id at all.
        val cmid = if (isPinned) {
            resolveConversationMessageIds(peerId, longArrayOf(messageId))?.firstOrNull()
                ?: throw SessionException(
                    SessionErrorCode.InvalidRequest,
                    "VK did not return the conversation message id"
                )
        } else null

        api?.call(
            if (isPinned) "messages.pin" else "messages.unpin",
            buildMap {
                put("peer_id", peerId.toString())
                cmid?.let { put("cmid", it.toString()) }
                peerGroupId(peerId)?.let { group -> put("group_id", group.toString()) }
            }
        )

        Unit
    }

    /**
     * VK stores reactions as numeric ids: `messages.sendReaction` takes the
     * conversation message id and the id of one fixed reaction. Only ids this
     * client knows an emoji for are sent, so the wrong emoji is never posted.
     */
    override suspend fun addMessageReaction(
        providerDialogId: String,
        messageId: Long,
        emoji: String,
        customEmojiId: Long?
    ): Result<Unit> = runCatchingApi {
        val peerId = parsePeerId(providerDialogId)
            ?: throw SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id")
        val reactionId = vkReactionId(emoji)
            ?: throw SessionException(
                SessionErrorCode.Unsupported,
                "VK has no \"$emoji\" reaction"
            )
        val cmid = resolveConversationMessageIds(peerId, longArrayOf(messageId))
            ?.firstOrNull()
            ?: throw SessionException(
                SessionErrorCode.NotFound,
                "VK did not return the conversation message id"
            )

        api?.call(
            "messages.sendReaction",
            mapOf(
                "peer_id" to peerId.toString(),
                "cmid" to cmid.toString(),
                "reaction_id" to reactionId.toString()
            )
        )

        applyLocalReaction(providerDialogId, messageId, emoji)
    }

    /**
     * A VK account has at most one reaction per message, so
     * `messages.deleteReaction` needs only the peer and the message.
     */
    override suspend fun removeMessageReaction(
        providerDialogId: String,
        messageId: Long,
        emoji: String,
        customEmojiId: Long?
    ): Result<Unit> = runCatchingApi {
        val peerId = parsePeerId(providerDialogId)
            ?: throw SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id")
        val cmid = resolveConversationMessageIds(peerId, longArrayOf(messageId))
            ?.firstOrNull()
            ?: throw SessionException(
                SessionErrorCode.NotFound,
                "VK did not return the conversation message id"
            )

        api?.call(
            "messages.deleteReaction",
            mapOf(
                "peer_id" to peerId.toString(),
                "cmid" to cmid.toString()
            )
        )

        applyLocalReaction(providerDialogId, messageId, null)
    }

    override suspend fun loadAvailableReactions(
        providerDialogId: String,
        messageId: Long
    ): Result<List<MessageReactionOption>> = runCatchingApi {
        // The assets call is limited to standalone applications, so its order
        // is a bonus only: the known set is offered when it refuses.
        val assetOrder = runCatching {
            api?.callObject("messages.getReactionsAssets")
                ?.array("reaction_ids")
                ?.mapNotNull { element -> element.toString().trim('"').toIntOrNull() }
                .orEmpty()
        }.getOrDefault(emptyList())

        vkReactionOptions(assetOrder)
    }

    /** Applies a reaction to the open window without waiting for Long Poll. */
    private fun applyLocalReaction(
        providerDialogId: String,
        messageId: Long,
        emoji: String?
    ) {
        val history = histories.value[providerDialogId] ?: return
        val message = history.state.value.messages
            .firstOrNull { entry -> entry.messageId == messageId } ?: return

        val reactions = message.reactions.toMutableList()
        val chosen = reactions.indexOfFirst { reaction -> reaction.isChosen }

        if (chosen >= 0) {
            val own = reactions[chosen]

            if (own.count <= 1) {
                reactions.removeAt(chosen)
            } else {
                reactions[chosen] = own.copy(count = own.count - 1, isChosen = false)
            }
        }

        if (emoji != null) {
            val existing = reactions.indexOfFirst { reaction -> reaction.emoji == emoji }

            if (existing >= 0) {
                val reaction = reactions[existing]
                reactions[existing] = reaction.copy(
                    count = reaction.count + 1,
                    isChosen = true
                )
            } else {
                reactions += MessageReactionInfo(emoji = emoji, count = 1, isChosen = true)
            }
        }

        history.merge(listOf(message.copy(reactions = reactions)))
    }

    override suspend fun loadPinnedMessageId(providerDialogId: String): Result<Long?> {
        val peerId = parsePeerId(providerDialogId)
            ?: return Result.failure(SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id"))

        return try {
            val response = api?.callObject(
                "messages.getConversationsById",
                mapOf("peer_ids" to peerId.toString(), "extended" to "0")
            )

            Result.success(
                response?.array("items").objects().firstOrNull()
                    ?.obj("chat_settings")
                    ?.obj("pinned_message")
                    ?.long("id")
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Result.failure(exception)
        }
    }

    override suspend fun loadMessage(
        providerDialogId: String,
        messageId: Long
    ): Result<ChatMessage?> {
        val peerId = parsePeerId(providerDialogId)
            ?: return Result.failure(SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id"))

        return try {
            val response = api?.callObject(
                "messages.getById",
                buildMap {
                    put("message_ids", messageId.toString())
                    put("extended", "1")
                    put("fields", "photo_100,photo_200,status")
                    peerGroupId(peerId)?.let { groupId -> put("group_id", groupId.toString()) }
                }
            )

            indexExtended(response ?: JsonObject(emptyMap()))

            Result.success(
                response?.array("items").objects().firstOrNull()
                    ?.let { item -> mapMessage(peerId, item) }
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Result.failure(exception)
        }
    }

    override suspend fun loadMessageReadDate(
        providerDialogId: String,
        messageId: Long
    ): Result<Long?> = Result.success(null)

    override suspend fun loadSharedMedia(
        providerDialogId: String,
        kind: SharedMediaKind,
        fromMessageId: Long,
        limit: Int
    ): Result<List<ChatMessage>> = runCatchingApi {
        loadVkSharedMedia(
            providerDialogId = providerDialogId,
            kind = kind,
            fromMessageId = fromMessageId,
            limit = limit
        )
    }

    override suspend fun loadFile(fileId: Int): Result<ByteArray> {
        val url = mediaUrls[fileId]
            ?: return Result.failure(SessionException(SessionErrorCode.InvalidRequest, "Unknown VK file id"))

        return runCatchingApi {
            fetchUrlBytes(url) ?: throw SessionException(SessionErrorCode.Network, "VK media download failed")
        }
    }

    /**
     * A VK file has no durable id: its unique id is the URL itself, which the
     * cached message keeps. After a restart [mediaUrls] is empty, so the URL
     * from the unique id is downloaded directly. When the runtime id still
     * points at a different URL it is rejected, never used.
     */
    override suspend fun loadFileIfUnique(fileId: Int, uniqueId: String): Result<ByteArray> {
        if (!uniqueId.startsWith("http")) return loadFile(fileId)

        val known = mediaUrls[fileId]
        if (known != null && known != uniqueId) {
            return Result.failure(
                SessionException(
                    SessionErrorCode.InvalidRequest,
                    "The VK file id belongs to another file"
                )
            )
        }

        return runCatchingApi {
            fetchUrlBytes(uniqueId)
                ?: throw SessionException(SessionErrorCode.Network, "VK media download failed")
        }
    }

    // -------------------------------------------------------------- profiles --

    override suspend fun loadUserProfile(
        providerDialogId: String,
        userId: Long?
    ): Result<UserProfileDetails> {
        val peerId = parsePeerId(providerDialogId)
            ?: return Result.failure(SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id"))

        return runCatchingApi {
            val targetUser = userId ?: peerUserId(peerId)
            val groupId = peerGroupId(peerId)

            when {
                targetUser != null -> resolveUserProfile(targetUser)
                groupId != null -> resolveGroupProfile(groupId)
                // A multi-user chat has no groups.getById entry. Its title
                // and photo are already known from the chat list, so use
                // those instead of asking for group 0.
                else -> chatProfile(peerId)
            }
        }
    }

    override suspend fun loadOwnProfile(): Result<UserProfileDetails> = runCatchingApi {
        resolveUserProfile(meId)
    }

    /** VK exposes both the name/bio editor and the profile photo endpoints. */
    override val supportsProfileEditing: Boolean get() = true

    override suspend fun saveOwnProfile(
        firstName: String,
        lastName: String,
        bio: String
    ): Result<Unit> = runCatchingApi {
        api?.call(
            "account.saveProfileInfo",
            mapOf(
                "first_name" to firstName.trim(),
                "last_name" to lastName.trim(),
                "about" to bio.trim()
            )
        )

        // The account row reads the cached user, so refresh it right away
        // instead of waiting for the next dialog refresh.
        resolveUserProfile(meId)
        Unit
    }

    override suspend fun setOwnProfilePhoto(path: String): Result<Unit> = runCatchingApi {
        val client = api ?: throw SessionException(
            SessionErrorCode.Unauthorized,
            "VK is not signed in"
        )

        val bytes = com.mrboomdev.scrollix.data.vk.network.vkReadFileBytes(path)
            ?: throw SessionException(
            SessionErrorCode.NotFound,
            "Could not read the selected photo"
        )

        // `photos.getOwnerPhotoUploadServer` returns a one-shot URL; the
        // uploaded result is only attached by `photos.saveOwnerPhoto`.
        val server = client.callObject(
            "photos.getOwnerPhotoUploadServer",
            mapOf("owner_id" to "0")
        )
        val uploadUrl = server.string("upload_url") ?: throw SessionException(
            SessionErrorCode.Unknown,
            "VK did not return a photo upload URL"
        )

        val uploaded = client.upload(
            uploadUrl = uploadUrl,
            fieldName = "photo",
            fileName = "avatar.jpg",
            bytes = bytes,
            contentType = "image/jpeg"
        ) ?: throw SessionException(
            SessionErrorCode.Network,
            "Could not upload the profile photo"
        )

        val serverId = uploaded.string("server") ?: throw SessionException(
            SessionErrorCode.Unknown,
            "VK rejected the uploaded photo"
        )
        val photo = uploaded.string("photo") ?: throw SessionException(
            SessionErrorCode.Unknown,
            "VK rejected the uploaded photo"
        )
        val hash = uploaded.string("hash") ?: throw SessionException(
            SessionErrorCode.Unknown,
            "VK rejected the uploaded photo"
        )

        client.call(
            "photos.saveOwnerPhoto",
            mapOf("server" to serverId, "photo" to photo, "hash" to hash)
        )

        resolveUserProfile(meId)
        Unit
    }

    /** Profile of a multi-user chat built from the cached chat list entry. */
    private fun chatProfile(peerId: Long): UserProfileDetails {
        val dialog = _dialogs.value.firstOrNull { entry ->
            entry.providerDialogId == peerId.toString()
        }

        return UserProfileDetails(
            displayName = dialog?.title ?: "VK chat",
            avatar = dialog?.avatar,
            memberCount = dialog?.memberCount,
            kind = DialogKind.Group,
            canBlock = false
        )
    }

    override suspend fun setChatSubscribed(
        providerDialogId: String,
        subscribed: Boolean
    ): Result<Unit> = runCatchingApi {
        val peerId = parsePeerId(providerDialogId)
            ?: throw SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id")
        val groupId = peerGroupId(peerId)
            ?: throw SessionException(SessionErrorCode.Unsupported, "Only communities can be joined")

        api?.call(
            if (subscribed) "groups.join" else "groups.leave",
            mapOf("group_id" to groupId.toString())
        )

        refreshDialogs()
    }

    /**
     * Votes through `polls.addVote`, which needs the poll id and its owner.
     * The poll attachment carries both; a message that was never mapped in
     * this run (for example a cached one) is re-read from `messages.getById`.
     */
    override suspend fun votePoll(
        providerDialogId: String,
        messageId: Long,
        optionIds: List<String>
    ): Result<Unit> = runCatchingApi {
        val peerId = parsePeerId(providerDialogId)
            ?: throw SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id")
        val answers = optionIds.mapNotNull(String::toLongOrNull)

        if (answers.isEmpty()) {
            throw SessionException(SessionErrorCode.InvalidRequest, "No poll answers selected")
        }

        val poll = findPoll(peerId, messageId)
            ?: throw SessionException(SessionErrorCode.NotFound, "VK poll is not available")

        api?.call(
            "polls.addVote",
            mapOf(
                "owner_id" to poll.second.toString(),
                "poll_id" to poll.first.toString(),
                "answer_ids" to answers.joinToString(",")
            )
        )

        // Refresh the counters of the already open window.
        runCatching {
            val fresh = api?.callObject(
                "messages.getById",
                mapOf(
                    "message_ids" to messageId.toString(),
                    "extended" to "1",
                    "fields" to "photo_100"
                )
            ) ?: return@runCatching

            indexExtended(fresh)
            fresh.array("items").objects()
                .mapNotNull { item -> mapMessage(peerId, item) }
                .forEach { message ->
                    histories.value[providerDialogId]?.merge(listOf(message))
                }
        }

        Unit
    }

    /** Poll id and owner id of [messageId], read from the window or the server. */
    private suspend fun findPoll(peerId: Long, messageId: Long): Pair<Long, Long>? {
        val cached = histories.value[peerId.toString()]
            ?.state
            ?.value
            ?.messages
            ?.firstOrNull { message -> message.messageId == messageId }
            ?.poll

        if (cached != null) {
            val owner = pollOwners[cached.id]
            if (owner != null) return cached.id to owner
        }

        val response = api?.callObject(
            "messages.getById",
            mapOf(
                "message_ids" to messageId.toString(),
                "extended" to "1",
                "fields" to "photo_100"
            )
        ) ?: return null

        indexExtended(response)
        response.array("items").objects().firstOrNull { item ->
            item.long("id") == messageId
        }?.let { item -> mapMessage(peerId, item) }

        val poll = response.array("items").objects()
            .firstOrNull { item -> item.long("id") == messageId }
            ?.array("attachments")
            ?.objects()
            ?.firstNotNullOfOrNull { attachment -> attachment.obj("poll") }
            ?: return null

        val pollId = poll.long("id") ?: return null
        val owner = poll.long("owner_id") ?: pollOwners[pollId] ?: return null
        pollOwners[pollId] = owner

        return pollId to owner
    }

    override suspend fun searchMessages(
        providerDialogId: String,
        query: String,
        limit: Int,
        fromMessageId: Long?
    ): Result<List<ChatMessage>> {
        val peerId = parsePeerId(providerDialogId)
            ?: return Result.failure(SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id"))

        return runCatchingApi {
            val response = api?.callObject(
                "messages.search",
                mapOf(
                    "peer_id" to peerId.toString(),
                    "q" to query,
                    "count" to limit.coerceIn(1, 100).toString(),
                    "extended" to "1",
                    "fields" to "photo_100"
                )
            )

            indexExtended(response ?: JsonObject(emptyMap()))

            response?.array("items").objects()
                .mapNotNull { item -> mapMessage(peerId, item) }
                .sortedBy { message -> message.messageId }
                .orEmpty()
        }
    }

    override suspend fun searchGlobalMessages(
        query: String,
        limit: Int,
        minTimestamp: Long,
        maxTimestamp: Long
    ): Result<List<ChatMessage>> = runCatchingApi {
        val response = api?.callObject(
            "messages.search",
            mapOf(
                "q" to query,
                "count" to limit.coerceIn(1, 100).toString(),
                "extended" to "1",
                "fields" to "photo_100"
            )
        )

        indexExtended(response ?: JsonObject(emptyMap()))

        response?.array("items").objects()
            .mapNotNull { item ->
                val peerId = item.long("peer_id") ?: meId
                mapMessage(peerId, item)
            }
            .sortedByDescending { message -> message.timestamp }
            .orEmpty()
    }

    override suspend fun searchChats(
        query: String,
        limit: Int
    ): Result<List<Dialog>> = runCatchingApi {
        val response = api?.callObject(
            "messages.searchConversations",
            mapOf(
                "q" to query,
                "count" to limit.coerceIn(1, 100).toString(),
                "extended" to "1",
                "fields" to "photo_100,photo_200"
            )
        )

        indexExtended(response ?: JsonObject(emptyMap()))

        response?.array("items").objects()
            .mapNotNull { item -> mapDialog(item) }
            .orEmpty()
    }

    override suspend fun resolveUsername(username: String): Result<Long> = runCatchingApi {
        val response = api?.callObject(
            "utils.resolveScreenName",
            mapOf("screen_name" to username.removePrefix("@"))
        )

        val type = response?.string("type")
        val objectId = response?.long("object_id")
            ?: throw SessionException(SessionErrorCode.NotFound, "VK could not resolve @$username")

        when (type) {
            "user" -> objectId
            "group", "page" -> -objectId
            else -> objectId
        }
    }

    override suspend fun resolveProviderLink(url: String): Result<String> {
        val handle = providerLinkHandle(url, VkLinkHosts)
            ?: return Result.failure(
                SessionException(SessionErrorCode.InvalidRequest, "Not a VK profile link")
            )

        // `vk.com/id123` already carries the numeric id; a screen name needs
        // the API lookup, which also turns communities into a negative id.
        val numericId = handle.removePrefix("id")
            .takeIf { id -> handle.startsWith("id") && id.isNotEmpty() && id.all(Char::isDigit) }

        if (numericId != null) return Result.success(numericId)

        return resolveUsername(handle).map { userId -> userId.toString() }
    }

    override suspend fun loadCustomEmoji(emojiId: Long): CustomEmojiAsset? = null

    // ------------------------------------------------------------- stickers --

    override suspend fun loadStickerSet(setId: Long): Result<StickerSetInfo> =
        runCatchingApi { loadVkStickerSet(setId) }

    override suspend fun setStickerSetInstalled(
        setId: Long,
        installed: Boolean
    ): Result<Unit> = unsupported("Installing VK sticker sets")

    override suspend fun loadStickerPacks(kind: StickerPackKind): Result<List<StickerPack>> =
        runCatchingApi { loadVkStickerPacks(kind) }

    override suspend fun loadRecentStickers(kind: StickerPackKind): Result<List<MessageMedia>> =
        runCatchingApi { loadVkRecentStickers(kind) }

    override suspend fun removeRecentSticker(sticker: MessageMedia): Result<Unit> =
        unsupported("Removing recent VK stickers")

    override suspend fun clearRecentStickers(): Result<Unit> =
        unsupported("Clearing recent VK stickers")

    override suspend fun loadSavedAnimations(): Result<List<MessageMedia>> =
        Result.success(emptyList())

    override suspend fun removeSavedAnimation(animation: MessageMedia): Result<Unit> =
        Result.success(Unit)

    override suspend fun clearSavedAnimations(): Result<Unit> = Result.success(Unit)

    override suspend fun sendChatActivity(
        providerDialogId: String,
        activity: com.mrboomdev.scrollix.data.model.ChatActivity
    ): Result<Unit> = sendChatActivityImpl(providerDialogId, activity)

    override suspend fun sendSticker(
        providerDialogId: String,
        sticker: MessageMedia,
        threadId: Long
    ): Result<Unit> = sendVkSticker(providerDialogId, sticker)

    override suspend fun sendAnimation(
        providerDialogId: String,
        animation: MessageMedia,
        threadId: Long
    ): Result<Unit> = unsupported("Animations")

    /**
     * Pins a conversation through `messages.pinConversation`, not
     * `messages.pin`: the latter pins one message inside the chat.
     */
    override suspend fun setDialogPinned(
        providerDialogId: String,
        isPinned: Boolean,
        folderId: Int?
    ): Result<Unit> = runCatchingApi {
        val peerId = parsePeerId(providerDialogId)
            ?: throw SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id")

        if (isPinned) pinnedDialogIds += peerId else pinnedDialogIds -= peerId

        // The official client changes the server list, but this API version
        // does not return it in `messages.getConversations`, so the call is
        // best-effort and the local set is what the list is built from.
        runCatching {
            api?.call(
                if (isPinned) "messages.pinConversation" else "messages.unpinConversation",
                buildMap {
                    put("peer_id", peerId.toString())
                    peerGroupId(peerId)?.let { group -> put("group_id", group.toString()) }
                }
            )
        }

        _dialogs.update { dialogs ->
            dialogs.map { dialog ->
                if (dialog.providerDialogId == providerDialogId) {
                    dialog.copy(isPinned = isPinned)
                } else {
                    dialog
                }
            }.sortedWith(
                compareByDescending<Dialog> { dialog -> dialog.isPinned }
                    .thenByDescending { dialog -> dialog.timestamp }
            )
        }

        // The cached list restores the pin after a restart, since
        // `messages.getConversations` does not report it back.
        saveDialogsSoon()

        Unit
    }

    override suspend fun isDialogMuted(providerDialogId: String): Boolean? {
        val peerId = parsePeerId(providerDialogId) ?: return null
        return peerId in mutedDialogIds
    }

    /** `time = -1` mutes forever, `0` restores notifications. */
    override suspend fun setDialogMuted(
        providerDialogId: String,
        muted: Boolean
    ): Result<Unit> = runCatchingApi {
        val peerId = parsePeerId(providerDialogId)
            ?: throw SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id")

        api?.call(
            "account.setSilenceMode",
            mapOf(
                "peer_id" to peerId.toString(),
                "time" to if (muted) "-1" else "0",
                "sound" to if (muted) "0" else "1"
            )
        ) ?: throw SessionException(SessionErrorCode.Network, "VK is not connected")

        if (muted) mutedDialogIds.add(peerId) else mutedDialogIds.remove(peerId)
        Unit
    }

    /**
     * Persists the dialog list after a short pause. A burst of messages would
     * otherwise rewrite the whole list on disk for every single update.
     */
    private fun saveDialogsSoon() {
        dialogsSaveJob?.cancel()
        dialogsSaveJob = scope.launch {
            delay(DialogsSaveDebounceMillis)
            runCatching { CacheStore.saveDialogs(accountId, _dialogs.value) }
        }
    }

    override val supportsMarkAsUnread: Boolean get() = true

    override suspend fun setDialogUnread(
        providerDialogId: String,
        unread: Boolean
    ): Result<Unit> = runCatchingApi {
        val peerId = parsePeerId(providerDialogId)
            ?: throw SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id")

        if (!unread) {
            api?.call("messages.markAsRead", mapOf("peer_id" to peerId.toString()))
            return@runCatchingApi Unit
        }

        api?.call(
            "messages.markAsUnreadConversation",
            buildMap {
                put("peer_id", peerId.toString())
                peerGroupId(peerId)?.let { group -> put("group_id", group.toString()) }
            }
        )

        Unit
    }

    override val supportsMarkAllRead: Boolean get() = true

    override suspend fun markAllChatsRead(): Result<Unit> = runCatchingApi {
        api?.call("messages.markConversationsAsRead")
        refreshDialogs()
    }

    /**
     * Deletes the conversation for this account. A community is left instead
     * of deleted, because a user cannot remove a community for everyone.
     */
    override suspend fun deleteDialog(
        providerDialogId: String,
        revoke: Boolean
    ): Result<Unit> = runCatchingApi {
        val peerId = parsePeerId(providerDialogId)
            ?: throw SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id")
        val groupId = peerGroupId(peerId)

        if (groupId != null) {
            api?.call("groups.leave", mapOf("group_id" to groupId.toString()))
        } else {
            api?.call(
                "messages.deleteConversation",
                buildMap {
                    put("peer_id", peerId.toString())
                    // A multi-user chat is also left, otherwise it reappears
                    // on the next dialog refresh.
                    put("leave_chat", if (peerId > 2_000_000_000L) "1" else "0")
                }
            )
        }

        _dialogs.update { dialogs ->
            dialogs.filterNot { dialog -> dialog.providerDialogId == providerDialogId }
        }

        Unit
    }

    // ------------------------------------------------------------- long poll --

    override suspend fun logout() {
        clearStoredSession()
        api = null
        token = null
        close()
    }

    override suspend fun close() {
        if (closed) return
        closed = true
        longPollJob?.cancel()
        longPollJob = null
        refreshJob?.cancel()
        refreshJob = null

        // A debounced write may still be waiting; flushing it keeps the last
        // pin and unread counters in the restored list.
        dialogsSaveJob?.cancel()
        dialogsSaveJob = null
        if (_dialogs.value.isNotEmpty()) {
            runCatching { CacheStore.saveDialogs(accountId, _dialogs.value) }
        }

        scope.cancel()
        _authState.value = AuthState.Closed
    }

    // -------------------------------------------------------------- helpers --

    private inline fun <T> runCatchingApi(block: () -> T?): Result<T> {
        return try {
            val value = block()
                ?: return Result.failure(
                    SessionException(SessionErrorCode.Unknown, "VK did not return a result")
                )
            Result.success(value)
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            Result.failure(exception.asSessionException())
        }
    }

    private fun <T> unsupported(feature: String): Result<T> =
        Result.failure(vkUnsupported(feature))
}

/** Hosts a VK profile link can arrive on. */
private val VkLinkHosts = setOf(
    "vk.com",
    "www.vk.com",
    "m.vk.com",
    "vk.ru",
    "www.vk.ru",
    "vk.me",
    "www.vk.me"
)

internal data class StoredVkSession(
    val token: String,
    val userId: Long
)

internal data class VkUser(
    val id: Long,
    val name: String,
    val photoUrl: String?,
    val status: String? = null
) {
    fun avatar(): Avatar = Avatar(
        initials = name.split(' ')
            .filter(String::isNotBlank)
            .take(2)
            .joinToString("") { part -> part.take(1) }
            .ifBlank { "?" },
        colorSeed = name.hashCode(),
        url = photoUrl
    )
}

internal data class VkGroup(
    val id: Long,
    val name: String,
    val photoUrl: String?,
    val membersCount: Int? = null
) {
    fun avatar(): Avatar = Avatar(
        initials = name.take(1),
        colorSeed = name.hashCode(),
        url = photoUrl
    )
}

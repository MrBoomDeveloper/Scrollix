package com.mrboomdev.scrollix.data.reddit.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import com.mrboomdev.scrollix.data.diagnostics.AppLog
import com.mrboomdev.scrollix.data.model.SessionErrorCode
import com.mrboomdev.scrollix.data.model.SessionException
import com.mrboomdev.scrollix.data.model.asSessionException
import com.mrboomdev.scrollix.data.storage.EncryptedTextStore
import com.mrboomdev.scrollix.data.storage.PlatformStorage
import com.mrboomdev.scrollix.data.storage.currentTimeMillis

/**
 * Client id of the official Reddit for Android application, taken from the
 * APK's `oauth_client_id` resource. Reddit only issues an app-only token to a
 * registered client id, and the installed-client grant needs no secret.
 */
internal const val RedditClientId = "ohXpoqrZYub1kg"

/**
 * Reddit rejects generic user agents outright (an HTML 403 instead of JSON),
 * so the client identifies exactly like the application the API expects.
 */
internal const val RedditUserAgent =
    "Reddit/Version 2026.49.0/Build 2649001/Android 14"

private const val RedditApiBase = "https://oauth.reddit.com/"
private const val RedditTokenUrl = "https://www.reddit.com/api/v1/access_token"
private const val RedditAuthorizeUrl =
    "https://www.reddit.com/api/v1/authorize.compact"
private const val RedditInstalledClientGrant =
    "https://oauth.reddit.com/grants/installed_client"
private const val RedditLoginUrl =
    "https://www.reddit.com/auth/v2/login/password"
private const val RedditSessionTokenUrl =
    "https://www.reddit.com/auth/v2/oauth/access-token/session"

/** Cookie the password sign-in returns and the session exchange consumes. */
private const val RedditSessionCookie = "reddit_session="

/** Scopes needed to identify the reader and read the communities they follow. */
internal const val RedditUserScopes = "identity read mysubreddits privatemessages"

/** Reddit's documented value for clients that do not track a device. */
private const val RedditDoNotTrackDeviceId = "DO_NOT_TRACK_THIS_DEVICE"

/** Renew a little early so a request cannot race the expiry. */
private const val TokenExpiryMarginMillis = 60_000L

/** One page of a Reddit listing together with its next-page token. */
internal data class RedditListing(
    val children: List<JsonObject>,
    val after: String?
)

/**
 * Thin client over Reddit's OAuth JSON API.
 *
 * The app runs without a Reddit login: an installed-client token grants
 * read-only access to public posts and communities. The token is cached in the
 * account's encrypted session file and renewed on expiry or a 401 answer.
 */
internal class RedditApi(
    private val json: Json,
    private val storage: PlatformStorage,
    private val accountId: String
) {
    private val tokenMutex = Mutex()

    private var accessToken: String? = null
    private var refreshToken: String? = null
    private var expiresAt: Long = 0
    private var userToken: Boolean = false
    private var oauthClientId: String = RedditClientId
    private var sessionCookie: String? = null
    private var loid: String? = null

    /** True when the stored token belongs to a signed-in Reddit account. */
    val hasUserToken: Boolean
        get() = userToken && accessToken != null

    /**
     * The bearer Reddit granted this session. Reddit Chat logs in to its
     * Matrix homeserver by presenting exactly this token.
     */
    suspend fun bearerToken(): String = ensureToken()

    val hasRefreshToken: Boolean
        get() = refreshToken != null

    private val tokenPath: String
        get() = "reddit/$accountId/session.json"

    init {
        restoreToken()
    }

    suspend fun listing(
        path: String,
        query: Map<String, String> = emptyMap()
    ): RedditListing {
        val root = getObject(path, query)
        val data = root.obj("data")
            ?: throw SessionException(
                SessionErrorCode.InvalidRequest,
                "Reddit returned no listing data"
            )

        return RedditListing(
            children = data.array("children").objects(),
            after = data.string("after")
        )
    }

    suspend fun getObject(
        path: String,
        query: Map<String, String> = emptyMap()
    ): JsonObject = getElement(path, query).jsonObject

    /**
     * Reads a path that answers with several listing objects, like
     * `comments/<id>`, whose first page is the post and whose second is the
     * discussion.
     */
    suspend fun listings(
        path: String,
        query: Map<String, String> = emptyMap()
    ): List<RedditListing> {
        val root = getElement(path, query) as? JsonArray
            ?: throw SessionException(
                SessionErrorCode.InvalidRequest,
                "Reddit returned no listing pages"
            )

        return root.objects().map { page ->
            val data = page.obj("data")

            RedditListing(
                children = data.array("children").objects(),
                after = data.string("after")
            )
        }
    }

    /**
     * Runs one of Reddit's internal GraphQL operations. The personalized home
     * feeds only exist behind a signed-in session; an app-only token is
     * answered with `NOT_AUTHENTICATED`.
     */
    suspend fun graphQl(
        operationName: String,
        query: String,
        variables: JsonObject
    ): JsonObject {
        val body = buildJsonObject {
            put("operationName", operationName)
            put("query", query)
            put("variables", variables)
        }.toString().encodeToByteArray()

        var token = ensureToken()
        var response = graphQlRequest(operationName, body, token)

        if (response?.status == 401) {
            invalidateToken()
            token = ensureToken()
            response = graphQlRequest(operationName, body, token)
        }

        val answer = response
            ?: throw SessionException(SessionErrorCode.Network, "Reddit did not answer")

        if (answer.status !in 200..299) throw httpFailure(answer)

        val root = runCatching { json.parseToJsonElement(answer.body).jsonObject }
            .getOrElse { cause ->
                throw SessionException(
                    SessionErrorCode.Unknown,
                    "Reddit returned an unreadable response",
                    cause = cause
                )
            }

        root.array("errors")?.objects()?.firstOrNull()?.let { error ->
            throw SessionException(
                SessionErrorCode.InvalidRequest,
                error.string("message") ?: "Reddit refused the request"
            )
        }

        return root.obj("data")
            ?: throw SessionException(
                SessionErrorCode.InvalidRequest,
                "Reddit returned no feed data"
            )
    }

    private suspend fun graphQlRequest(
        operationName: String,
        body: ByteArray,
        token: String
    ): RedditHttpResponse? = try {
        redditHttpRequest(
            url = RedditGraphQlUrl,
            method = "POST",
            headers = mapOf(
                "User-Agent" to RedditUserAgent,
                "Authorization" to "Bearer $token",
                "Accept" to "application/json",
                "X-Apollo-Operation-Name" to operationName,
                "X-Reddit-Direction" to "graphql-go"
            ),
            body = body,
            contentType = "application/json"
        )
    } catch (exception: CancellationException) {
        throw exception
    }

    private suspend fun getElement(
        path: String,
        query: Map<String, String>
    ): JsonElement {
        val url = buildUrl(path, query)

        var token = ensureToken()
        var response = request(url, token)

        if (response == null) {
            throw SessionException(SessionErrorCode.Network, "Reddit did not answer")
        }

        if (response.status == 401) {
            // The cached token may have been revoked before its expiry.
            invalidateToken()
            token = ensureToken()
            response = request(url, token)
                ?: throw SessionException(SessionErrorCode.Network, "Reddit did not answer")
        }

        if (response.status !in 200..299) throw httpFailure(response)

        return runCatching { json.parseToJsonElement(response.body) }
            .getOrElse { cause ->
                throw SessionException(
                    code = if (response.body.trimStart().startsWith("<")) {
                        SessionErrorCode.Unauthorized
                    } else {
                        SessionErrorCode.Unknown
                    },
                    message = "Reddit returned an unreadable response",
                    cause = cause
                )
            }
    }

    /** Reads post media. Public images need no bearer token, only the agent. */
    suspend fun readBytes(url: String): ByteArray? {
        if (!url.startsWith("http")) return null

        return try {
            redditHttpBytes(
                url = url,
                headers = mapOf(
                    "User-Agent" to RedditUserAgent,
                    "Accept" to "image/*,video/*,*/*"
                )
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            null
        }
    }

    fun clearSession() {
        accessToken = null
        refreshToken = null
        expiresAt = 0
        userToken = false
        oauthClientId = RedditClientId
        sessionCookie = null
        loid = null
        runCatching { EncryptedTextStore.delete(storage, tokenPath) }
    }

    /**
     * Signs in through Reddit's own Android login endpoint. It returns the
     * `reddit_session` cookie, which is then exchanged for an access token
     * tied to that session.
     */
    suspend fun loginWithPassword(
        identifier: String,
        password: String,
        otp: String? = null
    ) {
        val body = buildJsonObject {
            put("identifier", identifier)
            put("password", password)
            put("recaptcha_token", "")
            put("recaptcha_action", JsonNull)
            put("app_name", "android")
            if (!otp.isNullOrBlank()) put("otp", otp)
        }.toString().encodeToByteArray()

        val response = try {
            redditHttpRequest(
                url = RedditLoginUrl,
                method = "POST",
                headers = buildMap {
                    put("User-Agent", RedditUserAgent)
                    put("Accept", "application/json")
                    loid?.takeIf { it.isNotBlank() }?.let { value ->
                        put("x-reddit-loid", value)
                    }
                },
                body = body,
                contentType = "application/json"
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            throw exception.asSessionException()
        } ?: throw SessionException(
            SessionErrorCode.Network,
            "Reddit did not answer the sign-in request"
        )

        response.header("x-reddit-loid")
            ?.takeIf { value -> value.isNotBlank() }
            ?.let { value -> loid = value }

        if (response.status !in 200..299) throw loginFailure(response)

        val cookie = response.headerValues("set-cookie")
            .firstOrNull { value -> value.startsWith(RedditSessionCookie, ignoreCase = true) }
            ?.substringBefore(';')
            ?.trim()
            ?.takeIf { value -> value.length > RedditSessionCookie.length }
            ?: throw SessionException(
                SessionErrorCode.Unauthorized,
                "Reddit accepted the password but returned no session"
            )

        exchangeSessionForToken(cookie, loid)
    }

    private suspend fun exchangeSessionForToken(
        cookie: String,
        loid: String?
    ): String = tokenMutex.withLock {
        exchangeSessionForTokenLocked(cookie, loid)
    }

    private suspend fun exchangeSessionForTokenLocked(
        cookie: String,
        loid: String?
    ): String {
        val body = buildJsonObject {
            put(
                "scopes",
                JsonArray(
                    listOf("*", "email", "pii", "adsread", "adsedit")
                        .map(::JsonPrimitive)
                )
            )
        }.toString().encodeToByteArray()

        val response = try {
            redditHttpRequest(
                url = RedditSessionTokenUrl,
                method = "POST",
                headers = buildMap {
                    put("User-Agent", RedditUserAgent)
                    put("Accept", "application/json")
                    put("Authorization", redditBasicAuth(RedditClientId, ""))
                    put("Cookie", cookie)
                    loid?.takeIf { it.isNotBlank() }?.let { value ->
                        put("x-reddit-loid", value)
                    }
                },
                body = body,
                contentType = "application/json"
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            throw exception.asSessionException()
        } ?: throw SessionException(
            SessionErrorCode.Network,
            "Reddit did not answer the token request"
        )

        response.header("x-reddit-loid")
            ?.takeIf { value -> value.isNotBlank() }
            ?.let { value -> this.loid = value }

        val root = runCatching {
            json.parseToJsonElement(response.body).jsonObject
        }.getOrNull()

        val token = root?.string("access_token")
        if (response.status !in 200..299 || token == null) throw tokenFailure(response)

        val renewedCookie = response.headerValues("set-cookie")
            .firstOrNull { value -> value.startsWith(RedditSessionCookie, ignoreCase = true) }
            ?.substringBefore(';')
            ?.trim()
            ?.takeIf { value -> value.length > RedditSessionCookie.length }

        val lifetimeMillis = root.long("expires_in")?.times(1_000L)
            ?: root.long("expiry_ts")?.times(1_000L)?.minus(currentTimeMillis())
            ?: 86_400_000L

        accessToken = token
        refreshToken = null
        userToken = true
        sessionCookie = renewedCookie ?: cookie
        expiresAt = currentTimeMillis() + lifetimeMillis
        persistToken()

        return token
    }

    private fun loginFailure(response: RedditHttpResponse): SessionException {
        val root = runCatching {
            json.parseToJsonElement(response.body).jsonObject
        }.getOrNull()
        val code = root?.obj("error")
            ?.obj("params")
            ?.values
            ?.firstNotNullOfOrNull { element -> element.asStringOrNull() }
        val blocked = response.body.trimStart().startsWith("<")

        val message = when (code) {
            "USERNAME_DOES_NOT_EXIST" -> "That Reddit account does not exist"
            "BAD_PASSWORD",
            "BAD_PASSWORD_MATCH",
            "INCORRECT_USERNAME_OR_PASSWORD" -> "Incorrect Reddit password"
            "TWO_FA_REQUIRED",
            "TWO_FA_REQUIRED_ALT" -> "Enter the two-factor code and try again"
            "OTP_INVALID",
            "WRONG_OTP" -> "The two-factor code is incorrect"
            "RATELIMIT",
            "RATELIMIT_INITIAL" -> "Reddit is limiting sign-in attempts, try again later"
            "RECAPTCHA_TOKEN_INVALID",
            "INVALID" -> "Reddit requires a captcha. Use browser sign-in instead"
            else -> when {
                blocked -> "Reddit blocked the password sign-in (HTTP ${response.status}). " +
                    "Use browser sign-in instead."
                response.status == 401 -> "Reddit refused the username or password"
                response.status == 429 -> "Reddit is limiting sign-in attempts, try again later"
                else -> "Reddit refused the sign-in (HTTP ${response.status})"
            }
        }

        return SessionException(
            code = when {
                response.status == 429 -> SessionErrorCode.FloodWait
                response.status in 500..599 -> SessionErrorCode.Network
                else -> SessionErrorCode.Unauthorized
            },
            message = message,
            retryable = response.status == 429 || response.status in 500..599
        )
    }

    private fun tokenFailure(response: RedditHttpResponse): SessionException {
        val blocked = response.body.trimStart().startsWith("<")

        // A JSON 401/403 means the session itself is gone, not that Reddit
        // blocked the network; keeping the cookie would retry it forever.
        if (!blocked && (response.status == 401 || response.status == 403)) {
            sessionCookie = null
            runCatching { EncryptedTextStore.delete(storage, tokenPath) }
        }

        return SessionException(
            code = when {
                response.status == 429 -> SessionErrorCode.FloodWait
                response.status in 500..599 -> SessionErrorCode.Network
                else -> SessionErrorCode.Unauthorized
            },
            message = when {
                blocked -> "Reddit blocked the session exchange. Use browser sign-in instead."
                response.status == 401 || response.status == 403 ->
                    "Reddit rejected the session. Sign in again."
                response.status == 429 -> "Reddit is limiting requests, try again later"
                else -> "Reddit could not issue an access token (HTTP ${response.status})"
            },
            retryable = response.status == 429 || response.status in 500..599
        )
    }

    /**
     * Builds the page the embedded browser opens. [state] is returned to the
     * redirect URL unchanged and must be checked before the code is used.
     */
    fun authorizationUrl(clientId: String, redirectUri: String, state: String): String {
        val query = listOf(
            "client_id" to clientId,
            "response_type" to "code",
            "state" to state,
            "redirect_uri" to redirectUri,
            "duration" to "permanent",
            "scope" to RedditUserScopes
        ).joinToString("&") { (key, value) ->
            "${redditUrlEncode(key)}=${redditUrlEncode(value)}"
        }

        return "$RedditAuthorizeUrl?$query"
    }

    /** Exchanges the authorization code for a user token and a refresh token. */
    suspend fun exchangeAuthorizationCode(
        code: String,
        clientId: String,
        redirectUri: String
    ) {
        oauthClientId = clientId

        requestToken(
            form = listOf(
                "grant_type" to "authorization_code",
                "code" to code,
                "redirect_uri" to redirectUri
            ),
            clientId = clientId,
            userToken = true
        )
    }

    private suspend fun request(url: String, token: String): RedditHttpResponse? {
        AppLog.protocol("reddit", "out ${url.substringBefore('?')}", "")

        val response = try {
            redditHttpRequest(
                url = url,
                headers = mapOf(
                    "User-Agent" to RedditUserAgent,
                    "Authorization" to "Bearer $token",
                    "Accept" to "application/json"
                )
            )
        } catch (exception: CancellationException) {
            throw exception
        }

        AppLog.protocol(
            "reddit",
            "in ${url.substringBefore('?')}",
            response?.status?.toString() ?: "no response"
        )

        return response
    }

    private suspend fun ensureToken(): String {
        if (userToken) {
            accessToken?.takeIf { expiresAt > currentTimeMillis() + TokenExpiryMarginMillis }
                ?.let { token -> return token }

            return renewUserToken()
        }

        accessToken?.takeIf { expiresAt > currentTimeMillis() + TokenExpiryMarginMillis }
            ?.let { token -> return token }

        return tokenMutex.withLock {
            accessToken?.takeIf { expiresAt > currentTimeMillis() + TokenExpiryMarginMillis }
                ?.let { token -> return@withLock token }

            requestToken(
                form = listOf(
                    "grant_type" to RedditInstalledClientGrant,
                    "device_id" to RedditDoNotTrackDeviceId
                ),
                clientId = RedditClientId,
                userToken = false
            )
        }
    }

    /**
     * Renews a signed-in token. OAuth sessions use their refresh token, while
     * a password session is exchanged again with the stored cookie.
     */
    private suspend fun renewUserToken(): String = tokenMutex.withLock {
        accessToken?.takeIf { expiresAt > currentTimeMillis() + TokenExpiryMarginMillis }
            ?.let { token -> return@withLock token }

        refreshToken?.takeIf { it.isNotBlank() }?.let { token ->
            return@withLock requestToken(
                form = listOf(
                    "grant_type" to "refresh_token",
                    "refresh_token" to token
                ),
                clientId = oauthClientId,
                userToken = true
            )
        }

        val cookie = sessionCookie ?: throw SessionException(
            SessionErrorCode.Unauthorized,
            "The Reddit session has expired. Sign in again."
        )

        exchangeSessionForTokenLocked(cookie, loid)
    }

    private suspend fun requestToken(
        form: List<Pair<String, String>>,
        clientId: String,
        userToken: Boolean
    ): String {
        val body = form.joinToString("&") { (key, value) ->
            "${redditUrlEncode(key)}=${redditUrlEncode(value)}"
        }.encodeToByteArray()

        val response = try {
            redditHttpRequest(
                url = RedditTokenUrl,
                method = "POST",
                headers = mapOf(
                    "User-Agent" to RedditUserAgent,
                    "Authorization" to redditBasicAuth(clientId, ""),
                    "Accept" to "application/json"
                ),
                body = body,
                contentType = "application/x-www-form-urlencoded"
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            throw exception.asSessionException()
        } ?: throw SessionException(
            SessionErrorCode.Network,
            "Reddit did not answer the token request"
        )

        val root = runCatching {
            json.parseToJsonElement(response.body).jsonObject
        }.getOrNull()

        val token = root?.string("access_token")

        if (response.status !in 200..299 || token == null) {
            val description = root?.string("error_description")
                ?: root?.string("error")
                ?: "Reddit refused the session (HTTP ${response.status})"

            throw SessionException(
                code = when (response.status) {
                    429 -> SessionErrorCode.FloodWait
                    in 400..499 -> SessionErrorCode.Unauthorized
                    else -> SessionErrorCode.Network
                },
                message = description
            )
        }

        val lifetimeSeconds = root.long("expires_in") ?: 86_400L
        accessToken = token
        refreshToken = root.string("refresh_token") ?: refreshToken
        expiresAt = currentTimeMillis() + (lifetimeSeconds * 1_000L)
        this.userToken = userToken
        persistToken()

        return token
    }

    private fun httpFailure(response: RedditHttpResponse): SessionException {
        val blocked = response.body.trimStart().startsWith("<")

        return SessionException(
            code = when {
                blocked -> SessionErrorCode.Unauthorized
                response.status == 403 -> SessionErrorCode.Unauthorized
                response.status == 404 -> SessionErrorCode.NotFound
                response.status == 429 -> SessionErrorCode.FloodWait
                response.status in 500..599 -> SessionErrorCode.Network
                else -> SessionErrorCode.InvalidRequest
            },
            message = when {
                blocked -> "Reddit blocked the request (HTTP ${response.status})"
                response.status == 403 -> "Reddit refused this request"
                response.status == 404 -> "Reddit did not find that community"
                response.status == 429 -> "Reddit is limiting requests, try again later"
                else -> "Reddit returned HTTP ${response.status}"
            },
            retryable = response.status == 429 || response.status in 500..599
        )
    }

    /**
     * Submits a form-encoded POST, which is what Reddit's message endpoints
     * expect. Returns the parsed answer even when it reports field errors.
     */
    suspend fun postForm(path: String, form: Map<String, String>): JsonObject {
        val body = form.entries.joinToString("&") { (key, value) ->
            "${redditUrlEncode(key)}=${redditUrlEncode(value)}"
        }.encodeToByteArray()

        val url = buildUrl(path, emptyMap())
        var token = ensureToken()
        var response = postRequest(url, body, token)

        if (response?.status == 401) {
            invalidateToken()
            token = ensureToken()
            response = postRequest(url, body, token)
        }

        val answer = response
            ?: throw SessionException(SessionErrorCode.Network, "Reddit did not answer")

        if (answer.status !in 200..299) throw httpFailure(answer)

        return runCatching { json.parseToJsonElement(answer.body).jsonObject }
            .getOrElse { cause ->
                throw SessionException(
                    SessionErrorCode.Unknown,
                    "Reddit returned an unreadable response",
                    cause = cause
                )
            }
    }

    private suspend fun postRequest(
        url: String,
        body: ByteArray,
        token: String
    ): RedditHttpResponse? = try {
        redditHttpRequest(
            url = url,
            method = "POST",
            headers = mapOf(
                "User-Agent" to RedditUserAgent,
                "Authorization" to "Bearer $token",
                "Accept" to "application/json"
            ),
            body = body,
            contentType = "application/x-www-form-urlencoded"
        )
    } catch (exception: CancellationException) {
        throw exception
    }

    private fun buildUrl(path: String, query: Map<String, String>): String {
        val queryString = query.entries
            .filter { (_, value) -> value.isNotEmpty() }
            .joinToString("&") { (key, value) ->
                "${redditUrlEncode(key)}=${redditUrlEncode(value)}"
            }

        return "$RedditApiBase$path" + if (queryString.isEmpty()) "" else "?$queryString"
    }

    private fun invalidateToken() {
        accessToken = null
        expiresAt = 0

        // A signed-in account keeps its refresh token or session cookie, so
        // the next request can renew the access token instead of dropping the
        // reader to anonymous.
        if (!userToken || (refreshToken == null && sessionCookie == null)) {
            runCatching { EncryptedTextStore.delete(storage, tokenPath) }
        }
    }

    private fun restoreToken() {
        val text = runCatching { EncryptedTextStore.read(storage, tokenPath) }
            .getOrNull() ?: return

        val root = runCatching { json.parseToJsonElement(text).jsonObject }
            .getOrNull() ?: return

        val token = root.string("accessToken") ?: return
        val expiry = root.long("expiresAt") ?: 0L
        val isUser = root.bool("userToken") ?: false
        val refresh = root.string("refreshToken")
        val clientId = root.string("clientId")
        val cookie = root.string("sessionCookie")
        val storedLoid = root.string("loid")

        // A user token may expire but still be refreshable; an anonymous
        // token without a refresh token is simply requested again.
        if (expiry <= currentTimeMillis() + TokenExpiryMarginMillis) {
            if (!isUser || (refresh.isNullOrBlank() && cookie.isNullOrBlank())) return
        }

        accessToken = token
        expiresAt = expiry
        refreshToken = refresh
        userToken = isUser
        oauthClientId = clientId ?: RedditClientId
        sessionCookie = cookie
        loid = storedLoid
    }

    private fun persistToken() {
        val token = accessToken ?: return

        runCatching {
            EncryptedTextStore.write(
                storage = storage,
                path = tokenPath,
                text = JsonObject(
                    buildMap {
                        put("accessToken", kotlinx.serialization.json.JsonPrimitive(token))
                        put("expiresAt", kotlinx.serialization.json.JsonPrimitive(expiresAt))
                        put("userToken", kotlinx.serialization.json.JsonPrimitive(userToken))
                        put(
                            "clientId",
                            kotlinx.serialization.json.JsonPrimitive(oauthClientId)
                        )
                        refreshToken?.let { value ->
                            put("refreshToken", kotlinx.serialization.json.JsonPrimitive(value))
                        }
                        sessionCookie?.let { value ->
                            put("sessionCookie", kotlinx.serialization.json.JsonPrimitive(value))
                        }
                        loid?.let { value ->
                            put("loid", kotlinx.serialization.json.JsonPrimitive(value))
                        }
                    }
                ).toString()
            )
        }
    }
}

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
 * Cookie Reddit's own sign-in leaves behind. It is what the token endpoint
 * reads, so the browser hands it over instead of the password.
 */
internal const val RedditSessionCookieName = "reddit_session"

/**
 * Reddit rejects generic user agents outright (an HTML 403 instead of JSON),
 * so the client identifies exactly like the application the API expects.
 */
internal const val RedditUserAgent =
    "Reddit/Version 2026.49.0/Build 2649001/Android 14"

private const val RedditApiBase = "https://oauth.reddit.com/"

/** Host of the web JSON routes, which answer a plain reader without a token. */
private const val RedditWebBase = "https://www.reddit.com/"
private const val RedditTokenUrl = "https://www.reddit.com/api/v1/access_token"
private const val RedditInstalledClientGrant =
    "https://oauth.reddit.com/grants/installed_client"
private const val RedditLoginUrl =
    "https://www.reddit.com/auth/v2/login/password"
private const val RedditSessionTokenUrl =
    "https://www.reddit.com/auth/v2/oauth/access-token/session"

/** Cookie the password sign-in returns and the session exchange consumes. */
private const val RedditSessionCookie = RedditSessionCookieName + "="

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

    /** Set once `gql-fed` refuses a bearer this client can mint. */
    private var graphQlRefused = false

    /** True when the stored token belongs to a signed-in Reddit account. */
    val hasUserToken: Boolean
        get() = userToken && accessToken != null

    /** True when a signed-in Reddit session can sign web reads. */
    val hasSessionCookie: Boolean
        get() = !sessionCookie.isNullOrBlank()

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
     * Runs one of Reddit's internal GraphQL operations.
     *
     * `gql-fed.reddit.com` accepts only the device token the official app
     * mints; every bearer this client can obtain is answered with
     * `NOT_AUTHENTICATED`. That 401 says nothing about the OAuth session, so it
     * must not invalidate it, and the refusal is remembered: retrying it on
     * every feed page costs a request and looks like a client hammering the
     * endpoint.
     */
    suspend fun graphQl(
        operationName: String,
        query: String,
        variables: JsonObject
    ): JsonObject {
        if (graphQlRefused) throw SessionException(
            SessionErrorCode.Unauthorized,
            "Reddit's GraphQL service does not accept this session"
        )

        val body = buildJsonObject {
            put("operationName", operationName)
            put("query", query)
            put("variables", variables)
        }.toString().encodeToByteArray()

        val token = ensureToken()
        val response = graphQlRequest(operationName, body, token)

        val answer = response
            ?: throw SessionException(SessionErrorCode.Network, "Reddit did not answer")

        if (answer.status == 401) graphQlRefused = true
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
        // The token endpoints of this family take the client in the body next
        // to the scopes; an empty `client` is answered with INVALID.
        val body = buildJsonObject {
            put("client", RedditClientId)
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

    /**
     * Explains why the password sign-in was refused. Reddit reports one entry
     * per field under `params`, and `recaptcha_token` is always among them
     * because a third-party client cannot produce the token its own app
     * mints, so each field is read separately instead of taking the first
     * value — which reported every rejection as a captcha.
     */
    internal fun loginFailure(response: RedditHttpResponse): SessionException {
        val blocked = response.body.trimStart().startsWith("<")
        val params = runCatching {
            json.parseToJsonElement(response.body).jsonObject
        }.getOrNull()
            ?.obj("error")
            ?.obj("params")

        val problems = buildList {
            params?.string("identifier")?.let { code ->
                add(
                    when (code.uppercase()) {
                        "USERNAME_DOES_NOT_EXIST" -> "That Reddit account does not exist"
                        "INVALID", "REQUIRED", "MISSING" ->
                            "Reddit did not accept that username or email"
                        else -> "Reddit did not accept the username or email ($code)"
                    }
                )
            }

            params?.string("password")?.let { code ->
                add(
                    when (code.uppercase()) {
                        "BAD_PASSWORD", "BAD_PASSWORD_MATCH", "INCORRECT_USERNAME_OR_PASSWORD" ->
                            "Incorrect Reddit password"
                        "INVALID", "REQUIRED", "MISSING" ->
                            "Reddit did not accept that password"
                        else -> "Reddit did not accept the password ($code)"
                    }
                )
            }

            params?.string("otp")?.let { code ->
                add(
                    when (code.uppercase()) {
                        "WRONG_OTP", "OTP_INVALID", "INVALID" ->
                            "The two-factor code is incorrect"
                        "TWO_FA_REQUIRED", "TWO_FA_REQUIRED_ALT" ->
                            "Enter the two-factor code and try again"
                        else -> "Reddit did not accept the two-factor code ($code)"
                    }
                )
            }

            // This one is not a captcha the reader can solve: Reddit wants a
            // reCAPTCHA Enterprise token signed by the official application.
            params?.string("recaptcha_token")
                ?.takeIf { code -> code.equals("INVALID", ignoreCase = true) }
                ?.let {
                    add(
                        "Reddit requires a reCAPTCHA token that only its own app can " +
                            "produce, so sign in through the browser instead"
                    )
                }
        }

        val message = problems.takeIf { list -> list.isNotEmpty() }
            ?.joinToString(". ")
            ?: when {
                blocked -> "Reddit blocked the password sign-in (HTTP ${response.status}). " +
                    "Use browser sign-in instead."
                response.status == 429 -> "Reddit is limiting sign-in attempts, try again later"
                response.status in 500..599 -> "Reddit is having trouble, try again later"
                response.status == 401 -> "Reddit refused the username or password"
                else -> "Reddit refused the sign-in (HTTP ${response.status})"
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
     * Signs in with the `reddit_session` cookie Reddit's own web page set. The
     * token endpoint reads exactly that cookie, so the browser's sign-in
     * becomes an API token without the password reaching the app. Reddit also
     * no longer issues OAuth client ids, which leaves this the only way in for
     * a third-party client.
     */
    internal suspend fun signInWithSessionCookie(cookie: String) {
        val value = cookie.trim()
        if (value.isBlank()) throw SessionException(
            SessionErrorCode.Unauthorized,
            "Reddit returned an empty session"
        )

        val session = if (value.startsWith(RedditSessionCookie, ignoreCase = true)) {
            value
        } else {
            RedditSessionCookie + value
        }

        exchangeSessionForToken(session, loid)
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

    /**
     * Patches a JSON resource, which is how the preferences endpoint is
     * written. The answer is the updated resource or an empty object.
     */
    suspend fun patchJson(path: String, body: JsonObject): JsonObject {
        val url = buildUrl(path, emptyMap())

        var token = ensureToken()
        var response = patchRequest(url, body.toString().encodeToByteArray(), token)

        if (response?.status == 401) {
            invalidateToken()
            token = ensureToken()
            response = patchRequest(url, body.toString().encodeToByteArray(), token)
        }

        val answer = response
            ?: throw SessionException(SessionErrorCode.Network, "Reddit did not answer")

        if (answer.status !in 200..299) throw httpFailure(answer)

        return runCatching { json.parseToJsonElement(answer.body).jsonObject }
            .getOrDefault(JsonObject(emptyMap()))
    }

    private suspend fun patchRequest(
        url: String,
        body: ByteArray,
        token: String
    ): RedditHttpResponse? = try {
        redditHttpRequest(
            url = url,
            method = "PATCH",
            headers = mapOf(
                "User-Agent" to RedditUserAgent,
                "Authorization" to "Bearer $token",
                "Accept" to "application/json"
            ),
            body = body,
            contentType = "application/json"
        )
    } catch (exception: CancellationException) {
        throw exception
    }

    /**
     * Runs a POST whose answer is Reddit's `json`/`jquery` status envelope
     * rather than the resource. Voting and saving report a refusal inside a 200
     * answer, so the envelope is what tells success from "please log in".
     */
    suspend fun postAction(path: String, form: Map<String, String>) {
        val root = postForm(path, form)
        val text = root.toString()

        // A logged-out vote is answered with a 200 and a `jquery` alert that
        // says "Please log in", so the envelope decides, not the status.
        val loggedOut = "USER_REQUIRED" in text || "Please log in" in text
        val errors = root.obj("json")?.array("errors")?.objects().orEmpty()

        if (loggedOut || errors.isNotEmpty()) {
            throw SessionException(
                code = if (loggedOut) {
                    SessionErrorCode.Unauthorized
                } else {
                    SessionErrorCode.InvalidRequest
                },
                message = if (loggedOut) {
                    "Sign in to Reddit to vote or save posts"
                } else {
                    "Reddit did not accept that change"
                }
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

    private fun buildUrl(
        path: String,
        query: Map<String, String>,
        base: String = RedditApiBase
    ): String {
        val queryString = query.entries
            .filter { (_, value) -> value.isNotEmpty() }
            .joinToString("&") { (key, value) ->
                "${redditUrlEncode(key)}=${redditUrlEncode(value)}"
            }

        return "$base$path" + if (queryString.isEmpty()) "" else "?$queryString"
    }

    /**
     * Reads a route of the public web JSON, like `comments/<id>.json`.
     *
     * The internal GraphQL endpoint answers 401 to a token it does not
     * recognize, and this client cannot mint the device token the official app
     * presents. The web route serves the same thread only to a request that
     * carries the sign-in cookie; without one Reddit answers the whole route
     * with a 403 block page, which is why a signed-in session is required.
     */
    suspend fun publicListings(
        path: String,
        query: Map<String, String> = emptyMap()
    ): List<RedditListing> {
        val url = buildUrl(path, query, base = RedditWebBase)

        val response = try {
            redditHttpRequest(
                url = url,
                headers = buildMap {
                    put("User-Agent", RedditUserAgent)
                    put("Accept", "application/json")

                    sessionCookie?.takeIf { value -> value.isNotBlank() }?.let { value ->
                        put("Cookie", value)
                    }

                    loid?.takeIf { value -> value.isNotBlank() }?.let { value ->
                        put("x-reddit-loid", value)
                    }
                }
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (exception: Exception) {
            null
        } ?: throw SessionException(SessionErrorCode.Network, "Reddit did not answer")

        // The web routes answer anonymous traffic with a 403 block page. Say
        // what is missing instead of reporting a refusal the reader cannot
        // act on.
        if (response.status == 403 && sessionCookie.isNullOrBlank()) {
            throw SessionException(
                SessionErrorCode.Unauthorized,
                "Sign in to Reddit to read this page"
            )
        }

        if (response.status !in 200..299) throw httpFailure(response)

        val root = runCatching { json.parseToJsonElement(response.body) }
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
            } as? JsonArray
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

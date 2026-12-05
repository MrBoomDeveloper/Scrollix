package com.mrboomdev.scrollix.data.reddit.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import com.mrboomdev.scrollix.data.model.SessionErrorCode
import com.mrboomdev.scrollix.data.model.SessionException
import com.mrboomdev.scrollix.data.model.asSessionException
import com.mrboomdev.scrollix.data.storage.EncryptedTextStore
import com.mrboomdev.scrollix.data.storage.PlatformStorage
import com.mrboomdev.scrollix.data.storage.currentTimeMillis
import kotlin.random.Random

/**
 * Reddit Chat is a Matrix homeserver at `www.reddit.com/chat`. The official
 * client signs in with a Reddit-specific login type that carries the reader's
 * own Reddit access token; no separate chat password exists.
 */
internal const val RedditMatrixBase = "https://www.reddit.com/chat/"

private const val RedditMatrixLoginType = "com.reddit.token"
private const val RedditMatrixLoginPath = "_matrix/client/r0/login"

/** Trim the sync answer so a room list does not download whole timelines. */
private const val RedditMatrixSyncFilter =
    """{"room":{"timeline":{"limit":20},"state":{"lazy_load_members":true}}}"""

internal data class RedditMatrixSession(
    val userId: String,
    val deviceId: String,
    val accessToken: String
)

/**
 * Minimal Matrix client for Reddit Chat.
 *
 * Only what the messenger surface needs is implemented: login, one-shot sync,
 * room state, the newest message page and sending a text event. Reddit tokens
 * expire, so a rejected request logs the chat session in again once.
 */
internal class RedditMatrix(
    private val json: Json,
    private val storage: PlatformStorage,
    private val accountId: String,
    private val redditToken: suspend () -> String
) {
    private val mutex = Mutex()
    private var session: RedditMatrixSession? = null
    private var deviceId: String = ""

    private val sessionPath: String
        get() = "reddit/$accountId/matrix.json"

    /** The signed-in Matrix user, once [sync] has logged in. */
    val currentUserId: String?
        get() = session?.userId

    init {
        restore()
    }

    /** One sync without a long poll: rooms, their state and recent timeline. */
    suspend fun sync(): JsonObject = request(
        "_matrix/client/r0/sync?timeout=0&filter=${redditUrlEncode(RedditMatrixSyncFilter)}"
    )

    /** All room state; used to resolve member display names. */
    suspend fun roomState(roomId: String): List<JsonObject> {
        val element = element("_matrix/client/r0/rooms/${redditUrlEncode(roomId)}/state")
        return (element as? JsonArray)?.objects().orEmpty()
    }

    /** One page of room messages, newest first when [from] is the prev batch. */
    suspend fun messages(roomId: String, from: String?, limit: Int): JsonObject {
        val query = buildString {
            append("dir=b&limit=").append(limit.coerceIn(1, 100))

            from?.takeIf { it.isNotBlank() }?.let { token ->
                append("&from=").append(redditUrlEncode(token))
            }
        }

        return request("_matrix/client/r0/rooms/${redditUrlEncode(roomId)}/messages?$query")
    }

    suspend fun sendText(
        roomId: String,
        text: String,
        replyEventId: String? = null
    ): JsonObject {
        val txnId = "scrollix-${currentTimeMillis()}-${Random.nextInt(Int.MAX_VALUE)}"
        val body = buildJsonObject {
            put("msgtype", "m.text")
            put("body", text)

            replyEventId?.let { id ->
                put("m.relates_to", buildJsonObject {
                    put("m.in_reply_to", buildJsonObject {
                        put("event_id", id)
                    })
                })
            }
        }.toString()

        return request(
            path = "_matrix/client/r0/rooms/${redditUrlEncode(roomId)}/send/m.room.message/$txnId",
            method = "PUT",
            body = body
        )
    }

    /** Reads every event up to [eventId], which clears the unread badge. */
    suspend fun markRead(roomId: String, eventId: String) {
        request(
            path = "_matrix/client/r0/rooms/${redditUrlEncode(roomId)}/receipt/m.read/${redditUrlEncode(eventId)}",
            method = "PUT",
            body = "{}"
        )
    }

    /** Uploads bytes to the homeserver and returns their `mxc://` uri. */
    suspend fun upload(fileName: String, contentType: String, bytes: ByteArray): String {
        var current = ensureSession()
        var response = uploadBytes(fileName, contentType, bytes, current.accessToken)

        if (response?.status == 401) {
            clearSession()
            current = ensureSession()
            response = uploadBytes(fileName, contentType, bytes, current.accessToken)
        }

        val answer = response ?: throw SessionException(
            SessionErrorCode.Network,
            "Reddit Chat did not answer the upload"
        )

        if (answer.status !in 200..299) throw matrixFailure(answer)

        return runCatching {
            json.parseToJsonElement(answer.body).jsonObject.string("content_uri")
        }.getOrNull()?.takeIf { uri -> uri.isNotBlank() }
            ?: throw SessionException(
                SessionErrorCode.Unknown,
                "Reddit Chat did not return the uploaded file"
            )
    }

    /** Sends one media event that references an uploaded `mxc://` uri. */
    suspend fun sendMedia(
        roomId: String,
        msgType: String,
        body: String,
        mxcUrl: String,
        mimeType: String,
        sizeBytes: Long
    ): JsonObject {
        val txnId = "scrollix-${currentTimeMillis()}-${Random.nextInt(Int.MAX_VALUE)}"
        val payload = buildJsonObject {
            put("msgtype", msgType)
            put("body", body)
            put("url", mxcUrl)
            put("info", buildJsonObject {
                put("mimetype", mimeType)
                put("size", sizeBytes)
            })
        }.toString()

        return request(
            path = "_matrix/client/r0/rooms/${redditUrlEncode(roomId)}/send/m.room.message/$txnId",
            method = "PUT",
            body = payload
        )
    }

    private suspend fun uploadBytes(
        fileName: String,
        contentType: String,
        bytes: ByteArray,
        accessToken: String
    ): RedditHttpResponse? = try {
        redditHttpRequest(
            url = RedditMatrixBase +
                "_matrix/media/r0/upload?filename=${redditUrlEncode(fileName)}",
            method = "POST",
            headers = buildMap {
                put("User-Agent", RedditUserAgent)
                put("Accept", "application/json")
                put("Authorization", "Bearer $accessToken")
            },
            body = bytes,
            contentType = contentType,
            timeoutSeconds = 120
        )
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        throw exception.asSessionException()
    }

    private suspend fun request(
        path: String,
        method: String = "GET",
        body: String? = null
    ): JsonObject = element(path, method, body).jsonObject

    private suspend fun element(
        path: String,
        method: String = "GET",
        body: String? = null
    ): JsonElement {
        var current = ensureSession()
        var response = execute(path, method, body, current.accessToken)

        if (response?.status == 401) {
            clearSession()
            current = ensureSession()
            response = execute(path, method, body, current.accessToken)
        }

        val answer = response ?: throw SessionException(
            SessionErrorCode.Network,
            "Reddit Chat did not answer"
        )

        if (answer.status !in 200..299) throw matrixFailure(answer)

        return runCatching { json.parseToJsonElement(answer.body) }
            .getOrElse { cause ->
                throw SessionException(
                    SessionErrorCode.Unknown,
                    "Reddit Chat returned an unreadable response",
                    cause = cause
                )
            }
    }

    private suspend fun execute(
        path: String,
        method: String,
        body: String?,
        accessToken: String?
    ): RedditHttpResponse? = try {
        redditHttpRequest(
            url = RedditMatrixBase + path,
            method = method,
            headers = buildMap {
                put("User-Agent", RedditUserAgent)
                put("Accept", "application/json")
                accessToken?.let { token -> put("Authorization", "Bearer $token") }
            },
            body = body?.encodeToByteArray(),
            contentType = body?.let { "application/json" }
        )
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        throw exception.asSessionException()
    }

    private suspend fun ensureSession(): RedditMatrixSession = mutex.withLock {
        session?.let { existing -> return@withLock existing }

        val device = deviceId.ifBlank {
            "scrollix-${Random.nextLong().toULong().toString(16)}".also { created ->
                deviceId = created
            }
        }

        val body = buildJsonObject {
            put("type", RedditMatrixLoginType)
            put("token", redditToken())
            put("device_id", device)
            put("initial_device_display_name", "Scrollix")
        }.toString()

        val response = execute(
            path = RedditMatrixLoginPath,
            method = "POST",
            body = body,
            accessToken = null
        ) ?: throw SessionException(
            SessionErrorCode.Network,
            "Reddit Chat did not answer the sign-in request"
        )

        if (response.status !in 200..299) throw matrixFailure(response)

        val root = runCatching { json.parseToJsonElement(response.body).jsonObject }
            .getOrElse { cause ->
                throw SessionException(
                    SessionErrorCode.Unknown,
                    "Reddit Chat returned an unreadable session",
                    cause = cause
                )
            }

        val created = RedditMatrixSession(
            userId = root.string("user_id")
                ?: throw SessionException(
                    SessionErrorCode.Unauthorized,
                    "Reddit Chat did not return a user"
                ),
            deviceId = root.string("device_id") ?: device,
            accessToken = root.string("access_token")
                ?: throw SessionException(
                    SessionErrorCode.Unauthorized,
                    "Reddit Chat did not return a token"
                )
        )

        session = created
        persist(created)
        created
    }

    private fun restore() {
        val text = runCatching { EncryptedTextStore.read(storage, sessionPath) }
            .getOrNull() ?: return

        val root = runCatching { json.parseToJsonElement(text).jsonObject }
            .getOrNull() ?: return

        val userId = root.string("userId") ?: return
        val accessToken = root.string("accessToken") ?: return
        val device = root.string("deviceId").orEmpty()

        session = RedditMatrixSession(
            userId = userId,
            deviceId = device,
            accessToken = accessToken
        )
        deviceId = device
    }

    private fun persist(session: RedditMatrixSession) {
        runCatching {
            EncryptedTextStore.write(
                storage = storage,
                path = sessionPath,
                text = JsonObject(
                    buildMap {
                        put("userId", JsonPrimitive(session.userId))
                        put("deviceId", JsonPrimitive(session.deviceId))
                        put("accessToken", JsonPrimitive(session.accessToken))
                    }
                ).toString()
            )
        }
    }

    private fun clearSession() {
        session = null
        runCatching { EncryptedTextStore.delete(storage, sessionPath) }
    }

    private fun matrixFailure(response: RedditHttpResponse): SessionException {
        val root = runCatching { json.parseToJsonElement(response.body).jsonObject }
            .getOrNull()
        val message = root?.string("error")
            ?: "Reddit Chat returned HTTP ${response.status}"

        return SessionException(
            code = when {
                response.status == 429 -> SessionErrorCode.FloodWait
                response.status in 500..599 -> SessionErrorCode.Network
                response.status == 401 || response.status == 403 -> SessionErrorCode.Unauthorized
                else -> SessionErrorCode.InvalidRequest
            },
            message = message,
            retryable = response.status == 429 || response.status in 500..599
        )
    }
}

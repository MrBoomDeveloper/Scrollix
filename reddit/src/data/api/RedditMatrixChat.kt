package com.mrboomdev.scrollix.data.reddit

import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogIdentity
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.model.SessionErrorCode
import com.mrboomdev.scrollix.data.model.SessionException
import com.mrboomdev.scrollix.data.model.asSessionException
import com.mrboomdev.scrollix.data.provider.MessagePage
import com.mrboomdev.scrollix.data.reddit.network.RedditMatrixBase
import com.mrboomdev.scrollix.data.reddit.network.array
import com.mrboomdev.scrollix.data.reddit.network.int
import com.mrboomdev.scrollix.data.reddit.network.long
import com.mrboomdev.scrollix.data.reddit.network.obj
import com.mrboomdev.scrollix.data.reddit.network.objects
import com.mrboomdev.scrollix.data.reddit.network.redditMediaId
import com.mrboomdev.scrollix.data.reddit.network.redditUrlEncode
import com.mrboomdev.scrollix.data.reddit.network.string
import com.mrboomdev.scrollix.data.storage.readFileBytes
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject

/** Reddit Chat rooms are Matrix room ids, which always start with `!`. */
internal fun isRedditMatrixRoom(providerDialogId: String): Boolean =
    providerDialogId.startsWith("!")

private const val MatrixPreviewLimit = 160
private const val MatrixAvatarSize = 96

/** One joined Reddit Chat room, as far as the dialog list needs it. */
internal data class RedditMatrixRoom(
    val id: String,
    val title: String,
    val avatarUrl: String?,
    val members: Map<String, String>,
    val memberCount: Int,
    val lastMessage: String?,
    val lastMessageIsOutgoing: Boolean,
    val lastTimestamp: Long,
    val unreadCount: Int
) {
    val isDirect: Boolean
        get() = memberCount <= 2
}

/**
 * Reads `rooms.join` of a Matrix sync. Reddit Chat mixes direct messages and
 * group rooms on the same homeserver, so a room with two members is a direct
 * chat and anything larger is a group.
 */
internal fun parseRedditMatrixRooms(
    root: JsonObject,
    ownUserId: String
): List<RedditMatrixRoom> {
    val join = root.obj("rooms")?.obj("join") ?: return emptyList()

    return join.keys.mapNotNull { roomId ->
        join.obj(roomId)?.let { room -> parseRedditMatrixRoom(roomId, room, ownUserId) }
    }
}

private fun parseRedditMatrixRoom(
    roomId: String,
    room: JsonObject,
    ownUserId: String
): RedditMatrixRoom {
    val state = room.obj("state")?.array("events").objects()
    val timeline = room.obj("timeline")?.array("events").objects()

    val members = linkedMapOf<String, String>()
    state.forEach { event ->
        if (event.string("type") != "m.room.member") return@forEach

        val userId = event.string("state_key") ?: return@forEach
        val content = event.obj("content")
        if (content?.string("membership") != "join") return@forEach

        members[userId] = content.string("displayname")
            ?.takeIf { name -> name.isNotBlank() }
            ?: matrixDisplayName(userId)
    }

    val namedTitle = state.firstOrNull { event -> event.string("type") == "m.room.name" }
        ?.obj("content")
        ?.string("name")
        ?.takeIf { name -> name.isNotBlank() }

    val title = namedTitle
        ?: members.entries.firstOrNull { (id, _) -> id != ownUserId }?.value
        ?: "Reddit chat"

    val avatarMxc = state.firstOrNull { event -> event.string("type") == "m.room.avatar" }
        ?.obj("content")
        ?.string("url")

    val lastText = timeline.lastOrNull { event ->
        event.string("type") == "m.room.message" &&
            event.obj("content")?.string("body")?.isNotBlank() == true
    }

    val lastTimestamp = timeline.lastOrNull()?.long("origin_server_ts")
        ?: lastText?.long("origin_server_ts")
        ?: 0L

    // With lazy member loading only senders are present; the summary keeps
    // the real size of the room.
    val memberCount = room.obj("summary")?.int("m.joined_member_count")
        ?: members.size

    return RedditMatrixRoom(
        id = roomId,
        title = title,
        avatarUrl = avatarMxc?.let { mxc -> redditMatrixMediaUrl(mxc, MatrixAvatarSize) },
        members = members,
        memberCount = memberCount,
        lastMessage = lastText?.obj("content")?.string("body")
            ?.replace('\n', ' ')
            ?.trim()
            ?.take(MatrixPreviewLimit)
            ?.ifBlank { null },
        lastMessageIsOutgoing = lastText?.string("sender") == ownUserId,
        lastTimestamp = lastTimestamp,
        unreadCount = room.obj("unread_notifications")?.int("notification_count") ?: 0
    )
}

/**
 * Display name of a Matrix member from its id (`@name:reddit.com`). Used when
 * the room state carries no explicit display name.
 */
internal fun matrixDisplayName(userId: String): String {
    val local = userId.removePrefix("@").substringBefore(':').trim()
    return local.ifBlank { userId }.let { name -> if (name.startsWith("u/")) name else "u/$name" }
}

/** Reads the joined members of a `/_matrix/client/r0/rooms/{id}/state` answer. */
internal fun parseRedditMatrixMembers(state: List<JsonObject>): Map<String, String> {
    val members = linkedMapOf<String, String>()

    state.forEach { event ->
        if (event.string("type") != "m.room.member") return@forEach

        val userId = event.string("state_key") ?: return@forEach
        val content = event.obj("content")
        if (content?.string("membership") != "join") return@forEach

        members[userId] = content.string("displayname")
            ?.takeIf { name -> name.isNotBlank() }
            ?: matrixDisplayName(userId)
    }

    return members
}

/** Turns an `mxc://` content uri into a homeserver thumbnail url. */
internal fun redditMatrixMediaUrl(mxc: String, width: Int): String? {
    val (server, mediaId) = redditMatrixMediaParts(mxc) ?: return null

    return RedditMatrixBase +
        "_matrix/media/r0/thumbnail/$server/$mediaId?width=$width&height=$width&method=crop"
}

/** Turns an `mxc://` content uri into a url that returns the whole file. */
internal fun redditMatrixMediaDownloadUrl(mxc: String): String? {
    val (server, mediaId) = redditMatrixMediaParts(mxc) ?: return null

    return RedditMatrixBase + "_matrix/media/r0/download/$server/$mediaId"
}

private fun redditMatrixMediaParts(mxc: String): Pair<String, String>? {
    if (!mxc.startsWith("mxc://")) return null

    val rest = mxc.removePrefix("mxc://")
    val server = rest.substringBefore('/', missingDelimiterValue = "")
    val mediaId = rest.substringAfter('/', missingDelimiterValue = "")
    if (server.isBlank() || mediaId.isBlank()) return null

    return server to mediaId
}

/**
 * Matrix event ids are strings, while [ChatMessage.messageId] is a number.
 * A 64-bit FNV-1a hash keeps the same event stable across pages and accounts.
 */
internal fun redditMatrixMessageId(eventId: String): Long {
    var hash = -3750763034362895579L

    for (byte in eventId.encodeToByteArray()) {
        hash = hash xor (byte.toLong() and 0xFF)
        hash *= 0x100000001b3L
    }

    return hash and Long.MAX_VALUE
}

/** Joined Reddit Chat rooms as the dialog list presents them. */
internal suspend fun RedditSession.loadMatrixDialogs(): List<Dialog> {
    val root = matrix.sync()
    val ownUserId = matrix.currentUserId ?: return emptyList()

    return parseRedditMatrixRooms(root, ownUserId)
        .onEach { room -> matrixMembers[room.id] = room.members }
        .map { room -> room.toDialog(accountId) }
        .sortedByDescending { dialog -> dialog.timestamp }
}

private fun RedditMatrixRoom.toDialog(accountId: String): Dialog = Dialog(
    providerId = RedditProviderId,
    accountId = accountId,
    providerDialogId = id,
    identity = DialogIdentity(RedditProviderId, id),
    kind = if (isDirect) DialogKind.Direct else DialogKind.Group,
    title = title,
    statusText = null,
    preview = lastMessage ?: "Reddit chat",
    timestamp = lastTimestamp,
    unreadCount = unreadCount,
    username = null,
    lastMessageIsOutgoing = lastMessageIsOutgoing,
    lastMessageIsRead = unreadCount == 0,
    canSendMessages = true,
    canPinMessages = false,
    canDeleteMessages = false,
    canBeDeletedForAllUsers = false,
    avatar = Avatar.fromName(title).copy(url = avatarUrl)
)

/**
 * One page of a Reddit Chat room, oldest first. Matrix pages backwards, so the
 * page token (the next `end`) is kept per room and reused for older pages.
 */
internal suspend fun RedditSession.fetchMatrixHistory(
    providerDialogId: String,
    fromMessageId: Long,
    limit: Int
): MessagePage {
    val from = if (fromMessageId <= 0) null else matrixPageTokens[providerDialogId]
    val page = matrix.messages(providerDialogId, from, limit)
    matrixPageTokens[providerDialogId] = page.string("end")

    val events = page.array("chunk").objects()
    val eventIds = matrixEventIds.getOrPut(providerDialogId) { mutableMapOf() }

    events.forEach { event ->
        val eventId = event.string("event_id") ?: return@forEach
        eventIds[redditMatrixMessageId(eventId)] = eventId
    }

    (events.maxByOrNull { event -> event.long("origin_server_ts") ?: 0L })
        ?.string("event_id")
        ?.let { latest -> matrixLatestEvents[providerDialogId] = latest }

    val members = matrixMembers[providerDialogId]
        ?: runCatching { matrix.roomState(providerDialogId) }
            .getOrNull()
            ?.let(::parseRedditMatrixMembers)
            .orEmpty()
            .also { loaded -> matrixMembers[providerDialogId] = loaded }

    val messages = mapRedditMatrixMessages(
        accountId = accountId,
        providerDialogId = providerDialogId,
        ownUserId = matrix.currentUserId.orEmpty(),
        members = members,
        chunk = events
    )

    // Full-size media is downloaded by url, like the post images of a feed.
    messages.forEach { message ->
        val media = message.media ?: return@forEach
        val id = media.fileId ?: return@forEach
        media.fileUniqueId?.takeIf { url -> url.isNotBlank() }?.let { url ->
            mediaUrls[id] = url
        }
    }

    return MessagePage(messages = messages)
}

/** Maps a room timeline page; encrypted or non-message events are skipped. */
internal fun mapRedditMatrixMessages(
    accountId: String,
    providerDialogId: String,
    ownUserId: String,
    members: Map<String, String>,
    chunk: List<JsonObject>
): List<ChatMessage> = chunk
    .mapNotNull { event -> mapRedditMatrixMessage(accountId, providerDialogId, ownUserId, members, event) }
    .distinctBy { message -> message.messageId }
    .sortedBy { message -> message.timestamp }

private fun mapRedditMatrixMessage(
    accountId: String,
    providerDialogId: String,
    ownUserId: String,
    members: Map<String, String>,
    event: JsonObject
): ChatMessage? {
    if (event.string("type") != "m.room.message") return null

    val content = event.obj("content") ?: return null
    val type = content.string("msgtype")
    val body = content.string("body").orEmpty()
    val eventId = event.string("event_id") ?: return null
    val sender = event.string("sender").orEmpty()

    val media = when (type) {
        "m.image", "m.video", "m.file", "m.audio" ->
            redditMatrixMedia(content, type, body)
        else -> null
    }

    val text = when {
        type == "m.text" || type == "m.emote" || type == "m.notice" ->
            body.takeIf { value -> value.isNotBlank() }
        media != null -> content.string("filename")?.takeIf { value -> value.isNotBlank() }
            ?: when (media.kind) {
                MessageMediaKind.Photo -> "Photo"
                MessageMediaKind.Video -> "Video"
                MessageMediaKind.Audio -> "Voice message"
                else -> "File"
            }
        else -> null
    } ?: return null

    val senderName = members[sender] ?: matrixDisplayName(sender)

    return ChatMessage(
        providerId = RedditProviderId,
        accountId = accountId,
        providerDialogId = providerDialogId,
        messageId = redditMatrixMessageId(eventId),
        senderName = senderName,
        senderAvatar = Avatar.fromName(senderName),
        senderId = sender.hashCode().toLong(),
        text = text,
        timestamp = event.long("origin_server_ts") ?: 0L,
        isOutgoing = sender == ownUserId,
        media = media,
        isRead = true,
        canBeDeleted = false,
        canBeDeletedForEveryone = false,
        canBeForwarded = false,
        isService = false
    )
}

/**
 * Maps an image, video, file or voice message. The `body` of a Matrix media
 * event is the file name unless `filename` carries a caption.
 */
private fun redditMatrixMedia(
    content: JsonObject,
    msgType: String,
    body: String
): MessageMedia? {
    val url = content.string("url")
        ?.let(::redditMatrixMediaDownloadUrl)
        ?: return null
    val info = content.obj("info")
    val id = redditMediaId(url)

    return MessageMedia(
        kind = when (msgType) {
            "m.image" -> MessageMediaKind.Photo
            "m.video" -> MessageMediaKind.Video
            "m.audio" -> MessageMediaKind.Audio
            else -> MessageMediaKind.File
        },
        previewFileId = id,
        previewUniqueId = url,
        fileId = id,
        fileUniqueId = url,
        fileName = body.takeIf { value -> value.isNotBlank() },
        mimeType = info?.string("mimetype") ?: content.string("mimetype"),
        size = info?.long("size") ?: 0L,
        width = info?.int("w") ?: 0,
        height = info?.int("h") ?: 0,
        durationSeconds = ((info?.long("duration") ?: 0L) / 1_000L).toInt()
    )
}

/** Sends a plain text event into a Reddit Chat room. */
internal suspend fun RedditSession.sendMatrixMessage(
    providerDialogId: String,
    text: String,
    replyToMessageId: Long? = null
): Result<Unit> = try {
    val replyEventId = replyToMessageId
        ?.takeIf { id -> id > 0 }
        ?.let { id -> matrixEventIds[providerDialogId]?.get(id) }

    matrix.sendText(providerDialogId, text, replyEventId)
    Result.success(Unit)
} catch (exception: CancellationException) {
    throw exception
} catch (exception: Exception) {
    Result.failure(exception.asSessionException())
}

/**
 * Sends one attachment: the bytes are uploaded to the homeserver first, then a
 * media event pointing at the `mxc://` uri is sent into the room.
 */
internal suspend fun RedditSession.sendMatrixFile(
    providerDialogId: String,
    path: String,
    asPhoto: Boolean
): Result<Unit> = try {
    if (path.isBlank()) throw SessionException(
        SessionErrorCode.InvalidRequest,
        "The attachment has no path"
    )

    val bytes = storage.readBytes(path)
        ?: readFileBytes(path)
        ?: throw SessionException(
            SessionErrorCode.NotFound,
            "Could not read the attachment"
        )

    val name = path.substringAfterLast('/').ifBlank { "file" }
    val mimeType = matrixContentType(name, asPhoto)
    val uploaded = matrix.upload(name, mimeType, bytes)
    val msgType = when {
        mimeType.startsWith("image/") -> "m.image"
        mimeType.startsWith("video/") -> "m.video"
        mimeType.startsWith("audio/") -> "m.audio"
        else -> "m.file"
    }

    matrix.sendMedia(
        roomId = providerDialogId,
        msgType = msgType,
        body = name,
        mxcUrl = uploaded,
        mimeType = mimeType,
        sizeBytes = bytes.size.toLong()
    )

    Result.success(Unit)
} catch (exception: CancellationException) {
    throw exception
} catch (exception: Exception) {
    Result.failure(exception.asSessionException())
}

/** Sends the caption, then every picked attachment one after another. */
internal suspend fun RedditSession.sendMatrixFiles(
    providerDialogId: String,
    attachments: List<com.mrboomdev.scrollix.data.model.OutgoingAttachment>,
    caption: String
): Result<Unit> {
    if (caption.isNotBlank()) {
        sendMatrixMessage(providerDialogId, caption).exceptionOrNull()
            ?.let { cause -> return Result.failure(cause) }
    }

    attachments.forEach { attachment ->
        sendMatrixFile(providerDialogId, attachment.path, attachment.asPhoto)
            .exceptionOrNull()
            ?.let { cause -> return Result.failure(cause) }
    }

    return Result.success(Unit)
}

/** Content type of an attachment, guessed from its file extension. */
internal fun matrixContentType(name: String, asPhoto: Boolean): String {
    val extension = name.substringAfterLast('.', missingDelimiterValue = "").lowercase()

    return when (extension) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "heic" -> "image/heic"
        "mp4" -> "video/mp4"
        "webm" -> "video/webm"
        "mov" -> "video/quicktime"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "ogg", "opus" -> "audio/ogg"
        "pdf" -> "application/pdf"
        else -> if (extension.isBlank() && asPhoto) {
            "image/jpeg"
        } else {
            "application/octet-stream"
        }
    }
}

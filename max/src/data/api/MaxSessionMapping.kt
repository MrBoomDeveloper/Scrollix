package com.mrboomdev.scrollix.data.api

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.mrboomdev.scrollix.data.max.network.maxInvalidChatId
import com.mrboomdev.scrollix.data.max.network.maxNotConnected
import com.mrboomdev.scrollix.data.max.network.array
import com.mrboomdev.scrollix.data.max.network.asLongOrNull
import com.mrboomdev.scrollix.data.max.network.bool
import com.mrboomdev.scrollix.data.max.network.int
import com.mrboomdev.scrollix.data.max.network.long
import com.mrboomdev.scrollix.data.max.network.double
import com.mrboomdev.scrollix.data.max.network.obj
import com.mrboomdev.scrollix.data.max.network.objects
import com.mrboomdev.scrollix.data.max.network.string
import com.mrboomdev.scrollix.data.model.asSessionException
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.ChatMemberInfo
import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogIdentity
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.model.MessageReactionInfo
import com.mrboomdev.scrollix.data.model.MessageReply
import com.mrboomdev.scrollix.data.model.MessageStickerFormat
import com.mrboomdev.scrollix.data.model.SharedMediaKind
import com.mrboomdev.scrollix.data.model.UserProfileDetails
import com.mrboomdev.scrollix.data.storage.CacheStore
import com.mrboomdev.scrollix.fetchUrlBytes

internal fun MaxSession.parseChat(objectValue: JsonObject): MaxChat {
    val id = objectValue.long("id") ?: 0
    val type = objectValue.string("type") ?: "DIALOG"
    val participantsObject = objectValue.obj("participants")
    val participants = participantsObject?.keys
        ?.mapNotNull { key -> key.toLongOrNull() }
        .orEmpty()

    val lastMessageObject = objectValue.obj("lastMessage")
    val options = objectValue.obj("options")

    // Some responses carry the chat settings inside the chat itself; LOGIN
    // and GET_CHATS also ship them as a separate `settings.chats` map, which
    // indexChatSettings reads.
    objectValue.long("dontDisturbUntil")?.let { until ->
        if (id != 0L) {
            if (until != 0L) mutedChats += id else mutedChats -= id
        }
    }

    return MaxChat(
        id = id,
        type = type,
        title = objectValue.string("title"),
        description = objectValue.string("description"),
        status = objectValue.string("status"),
        ownerId = objectValue.long("owner") ?: 0,
        adminIds = objectValue.array("admins")
            ?.mapNotNull { it.asLongOrNull() }
            ?.toSet()
            .orEmpty(),
        participantIds = participants,
        participantsCount = objectValue.int("participantsCount"),
        pictureUrl = objectValue.obj("picture")?.string("url")
            ?: objectValue.string("baseIconUrl")
            ?: objectValue.string("baseRawIconUrl"),
        lastMessage = lastMessageObject?.let { parseMessage(id, it) },
        unread = objectValue.int("newMessages") ?: 0,
        lastEventTime = objectValue.long("lastEventTime")
            ?: objectValue.long("modified")
            ?: objectValue.long("createdTime")
            ?: 0,
        pinnedMessageId = objectValue.obj("pinnedMessage")?.long("id"),
        isVerified = maxVerifiedFlag(objectValue),
        canCopyMessages = options?.bool("MESSAGE_COPY_NOT_ALLOWED") != true,
        allCanPinMessages = options?.bool("ALL_CAN_PIN_MESSAGE") == true
    )
}

/**
 * The profile was built before its avatar bytes were prefetched, so the
 * Accounts list kept showing initials for the signed-in user.
 */
internal fun MaxSession.refreshOwnProfileAvatar() {
    val me = users[meId] ?: return
    val current = _profile.value ?: return

    _profile.value = current.copy(avatar = avatarFor(me.name, me.pictureUrl))
}

/** Reads the `settings.chats` map of LOGIN and GET_CHATS. */
internal fun MaxSession.indexChatSettings(settings: JsonObject?) {
    val chats = settings?.obj("chats") ?: return

    chats.keys.forEach { key ->
        val chatId = key.toLongOrNull() ?: return@forEach
        val until = chats.obj(key)?.long("dontDisturbUntil") ?: return@forEach

        if (until != 0L) mutedChats += chatId else mutedChats -= chatId
    }
}

internal fun MaxSession.emitDialogs() {
    val typingState = typing.value

    val sortedChats = chats.values
        .filter { chat -> chat.status != "REMOVED" }
        .sortedByDescending { chat -> chat.lastMessage?.time ?: chat.lastEventTime }

    // A chat list restored from the cache already knows names and avatars.
    // The first network pass may still be missing a contact, so a placeholder
    // ("MAX chat 42", initials) must not replace the cached real values: that
    // is what made the list look nameless on every launch.
    val previous = _dialogs.value.associateBy { dialog -> dialog.providerDialogId }

    val shown = sortedChats.map { chat ->
        val fresh = toDialog(chat, typingState[chat.id])
        val cached = previous[fresh.providerDialogId] ?: return@map fresh
        val placeholderTitle = fresh.title.startsWith("MAX chat ")
        val cachedTitle = cached.title.takeIf { title ->
            title.isNotBlank() && !title.startsWith("MAX chat ")
        }

        fresh.copy(
            title = if (placeholderTitle) cachedTitle ?: fresh.title else fresh.title,
            avatar = fresh.avatar
                ?.takeIf { avatar -> avatar.image != null || !avatar.url.isNullOrBlank() }
                ?: cached.avatar,
            preview = fresh.preview.ifBlank { cached.preview }
        )
    }

    // GET_CHATS fills the chat map page by page, and every update re-emits the
    // list from it. Before the first full load, rows the map does not know yet
    // come from the previous (cached) list, so the screen never loses a chat it
    // already showed. A chat the server reported as removed is always dropped.
    _dialogs.value = if (dialogsLoaded) {
        shown
    } else {
        val removed = chats.values
            .filter { chat -> chat.status == "REMOVED" }
            .mapTo(HashSet()) { chat -> chat.id.toString() }
        val mentioned = shown.mapTo(HashSet()) { dialog -> dialog.providerDialogId }

        shown + previous.values.filterNot { dialog ->
            dialog.providerDialogId in mentioned || dialog.providerDialogId in removed
        }
    }

    // The full list (avatar, title, last message, time, unread count) is
    // persisted after a short pause so bursts of updates write once.
    dialogsSaveJob?.cancel()
    dialogsSaveJob = scope.launch {
        delay(1_500)

        val dialogs = _dialogs.value
        if (dialogs.isNotEmpty()) {
            CacheStore.saveDialogs(accountId, dialogs)
        }
    }
}

internal fun MaxSession.toDialog(chat: MaxChat, typingText: String?): Dialog {
    val title = if (chat.id == 0L) {
        "Saved Messages"
    } else {
        chat.title
            ?: chat.peerUser()?.name
            ?: "MAX chat ${chat.id}"
    }

    val lastMessage = chat.lastMessage
    val media = lastMessage?.attaches?.firstOrNull()?.let { attach ->
        toMedia(attach, chat.id, lastMessage.id)
    }
    val peer = chat.peerUser()

    return Dialog(
        providerId = MaxProvider.id,
        accountId = accountId,
        providerDialogId = chat.id.toString(),
        identity = DialogIdentity(MaxProvider.id, chat.id.toString()),
        kind = chat.kind(),
        title = title,
        statusText = chat.participantsCount?.takeIf { chat.type != "DIALOG" }
            ?.let { count -> "$count members" },
        // A direct chat can offer the call action when MAX exposes the
        // peer's phone number.
        phoneNumber = peer?.phone,
        typingText = typingText,
        preview = lastMessage?.let(::previewText).orEmpty(),
        lastMessageMedia = media,
        lastMessageIsOutgoing = lastMessage?.senderId != null && lastMessage.senderId == meId,
        lastMessageIsRead = true,
        timestamp = lastMessage?.time ?: chat.lastEventTime,
        unreadCount = chat.unread,
        unreadReplyCount = unreadReplyCounts[chat.id]?.takeIf { chat.unread > 0 } ?: 0,
        memberCount = chat.participantsCount,
        pinnedMessageId = chat.pinnedMessageId,
        // MAX does not expose posting rights for channels; the composer
        // stays available for every chat the account still belongs to and
        // the server reports a failure if posting is not allowed.
        canSendMessages = chat.status != "REMOVED",
        canPinMessages = meId != 0L && (
            meId == chat.ownerId ||
                meId in chat.adminIds ||
                chat.allCanPinMessages
        ),
        canDeleteMessages = chat.type != "DIALOG" && meId != 0L && (
            meId == chat.ownerId || meId in chat.adminIds
        ),
        isPinned = chat.id in pinnedChats,
        isSavedMessages = chat.id == 0L,
        isVerified = chat.isVerified || peer?.isVerified == true,
        order = lastMessage?.time ?: chat.lastEventTime,
        avatar = avatarFor(title, chat.pictureUrl ?: peer?.pictureUrl)
    )
}

internal fun MaxSession.previewText(message: MaxMessage): String {
    if (message.text.isNotBlank()) return message.text

    return message.attaches.firstOrNull()?.previewLabel.orEmpty()
}

internal suspend fun MaxSession.prefetchAvatars() {
    val urls = buildSet {
        chats.values.forEach { chat -> chat.pictureUrl?.let(::add) }
        users.values.forEach { user -> user.pictureUrl?.let(::add) }
    }
        .filterNot { url -> avatarBytes.containsKey(url) }
        .take(64)

    urls.chunked(6).forEach { chunk ->
        coroutineScope {
            chunk.map { url ->
                async {
                    url to runCatching { fetchUrlBytes(url) }.getOrNull()
                }
            }.awaitAll()
        }.forEach { (url, bytes) ->
            if (bytes != null && bytes.isNotEmpty()) {
                avatarBytes[url] = bytes
            }
        }
    }
}

internal fun MaxSession.avatarFor(name: String, url: String?): Avatar {
    val base = Avatar.fromName(name)

    if (url == null) return base

    return Avatar(
        initials = base.initials,
        colorSeed = base.colorSeed,
        image = avatarBytes[url],
        url = url
    )
}

// -------------------------------------------------------------- mapping --

internal fun MaxSession.parseUser(objectValue: JsonObject): MaxUser? = parseMaxUser(objectValue)

internal fun MaxSession.parseMessage(chatId: Long, objectValue: JsonObject): MaxMessage {
    val rawLink = objectValue.obj("link")
    // The bot API writes `forward`/`reply` in lower case while the internal
    // protocol uses `FORWARD`/`REPLY`. Comparing exactly made every forward
    // from a bot-style response lose its header and look like a plain message.
    val link = rawLink?.takeIf { value -> value.string("type").equals("FORWARD", true) }
    val forwardedMessage = link?.obj("message")
    // A channel forward carries the chat name; a user-to-user forward only
    // names the original sender by id, which is looked up in the session's
    // user map. Without a name the bubble drew no forward header at all.
    val forwardedSenderId = forwardedMessage?.long("sender")
    val forwards = link?.string("chatName")
        ?: forwardedSenderId?.let { id -> users[id]?.name }
        ?: forwardedMessage?.obj("sender")?.let { sender ->
            sender.string("name")
                ?: listOfNotNull(sender.string("firstName"), sender.string("lastName"))
                    .joinToString(" ")
                    .takeIf { it.isNotBlank() }
        }
        ?: link?.obj("sender")?.string("name")
        ?: link?.let { "MAX user" }
    val forwardedAvatarUrl = link?.string("chatIconUrl")
        ?.takeIf { it.startsWith("http") }
        ?: link?.string("iconUrl")?.takeIf { it.startsWith("http") }
    // Replies are a link of type REPLY carrying the original message id.
    val reply = rawLink?.takeIf { value ->
        value.string("type").equals("REPLY", true)
    }?.let { value ->
        // The MAX SDK writes the reply target as `messageId`; older
        // builds used `mid`, so both are accepted.
        val replyId = value.long("messageId")
            ?: value.long("mid")
            ?: value.obj("message")?.long("id")
            ?: return@let null
        val replyMessage = value.obj("message")
        val replyAttaches = replyMessage?.array("attaches").objects().map(::parseAttach)

        MessageReply(
            messageId = replyId,
            senderName = replyMessage?.long("sender")?.let { id -> users[id]?.name },
            // Keeping the author lets the session spot a reply to its own
            // message without loading the quoted one.
            senderId = replyMessage?.long("sender"),
            text = replyMessage?.string("text").orEmpty().ifBlank {
                replyAttaches.firstOrNull()?.previewLabel.orEmpty()
            },
            // The quote shows the media of the message it points at instead
            // of a blank line, exactly like Telegram's reply preview.
            media = replyAttaches.firstOrNull()?.let { attach ->
                toMedia(attach, chatId, replyId)
            }
        )
    }

    val rawText = objectValue.string("text").orEmpty().ifBlank {
        link?.obj("message")?.string("text").orEmpty()
    }
    val isWelcome = rawText.trim() == SavedDialogWelcomeKey
    val text = if (isWelcome) {
        "Welcome to Saved Messages. Messages you send here are visible only to you."
    } else {
        rawText
    }

    // A forwarded message keeps its content inside `link.message`: reading
    // only the top-level array drew every forwarded photo, album and video as
    // an empty bubble.
    val attaches = objectValue.array("attaches").objects().ifEmpty {
        forwardedMessage?.array("attaches").objects()
    }.map(::parseAttach)

    return MaxMessage(
        id = objectValue.long("id") ?: 0,
        senderId = objectValue.long("sender"),
        text = text,
        time = objectValue.long("time") ?: 0,
        attaches = attaches,
        reactions = mapReactions(objectValue.obj("reactionInfo")),
        views = objectValue.obj("stats")?.int("views") ?: 0,
        forwardedFromName = forwards,
        forwardedFromAvatarUrl = forwardedAvatarUrl,
        replyTo = reply,
        albumId = objectValue.long("albumId")
            ?: objectValue.long("groupedId")
            ?: objectValue.long("groupId"),
        isService = isWelcome || attaches.any { it.type.equals("CONTROL", true) }
    )
}

internal fun MaxSession.parseAttach(objectValue: JsonObject): MaxAttach {
    val type = objectValue.string("_type") ?: objectValue.string("type") ?: "UNKNOWN"
    val nestedPhoto = objectValue.obj("photo")
    val nestedSticker = objectValue.obj("sticker")
    val nestedVideo = objectValue.obj("video")
    // A GIF/file attach keeps its poster and dimensions inside `preview`, not
    // on the attach itself.
    val nestedPreview = objectValue.obj("preview")
    // An album keeps its photos in the same `attaches` shape as a single
    // photo, but some deployments wrap the address into `photo`/`image`
    // instead of the attach itself. Reading only the top-level key left those
    // items without a file id, and the whole album drew as an empty bubble.
    val url = listOf("url", "fileUrl", "photoUrl", "baseUrl", "thumbnailUrl", "previewUrl")
        .firstNotNullOfOrNull { key ->
            objectValue.string(key)?.takeIf { it.startsWith("http") }
        }
        ?: nestedPhoto?.string("url")?.takeIf { it.startsWith("http") }
        ?: objectValue.obj("image")?.string("url")?.takeIf { it.startsWith("http") }
        ?: objectValue.obj("preview")?.string("url")?.takeIf { it.startsWith("http") }
        ?: nestedSticker?.string("url")?.takeIf { it.startsWith("http") }
        ?: nestedVideo?.string("url")?.takeIf { it.startsWith("http") }

    val latitude = objectValue.double("latitude")
        ?: objectValue.obj("location")?.double("latitude")
    val longitude = objectValue.double("longitude")
        ?: objectValue.obj("location")?.double("longitude")
    val livePeriod = objectValue.long("livePeriod")
        ?: objectValue.obj("location")?.long("livePeriod")
        ?: 0
    val photo = nestedPhoto
    val sticker = nestedSticker
    val video = nestedVideo
    // Video and GIF attachments in history only carry a server id and a
    // token. Their bytes are resolved lazily through GET_VIDEO_URL; the
    // static thumbnail is the only immediately downloadable URL.
    val thumbnailUrl = objectValue.string("thumbnail")
        ?.takeIf { it.startsWith("http") }
        ?: objectValue.obj("thumbnail")?.string("url")?.takeIf { it.startsWith("http") }
        ?: photo?.string("thumbnail")?.takeIf { it.startsWith("http") }
        ?: photo?.obj("thumbnail")?.string("url")?.takeIf { it.startsWith("http") }
        ?: video?.string("thumbnail")?.takeIf { it.startsWith("http") }
        ?: nestedPreview?.string("thumbnail")?.takeIf { it.startsWith("http") }

    return MaxAttach(
        type = type,
        url = url,
        remoteId = objectValue.string("fileId")
            ?: objectValue.string("photoId")
            ?: objectValue.string("videoId")
            ?: objectValue.string("token"),
        fileName = objectValue.string("name") ?: objectValue.string("fileName"),
        mimeType = objectValue.string("mimeType") ?: objectValue.string("mime"),
        size = objectValue.long("size") ?: objectValue.long("fileSize") ?: 0,
        width = objectValue.int("width") ?: photo?.int("width")
            ?: video?.int("width") ?: nestedPreview?.int("width") ?: 0,
        height = objectValue.int("height") ?: photo?.int("height")
            ?: video?.int("height") ?: nestedPreview?.int("height") ?: 0,
        thumbnailUrl = thumbnailUrl,
        videoId = objectValue.long("videoId")
            ?: objectValue.long("video_id")
            ?: video?.long("videoId")
            ?: objectValue.long("gifId"),
        videoToken = objectValue.string("token") ?: video?.string("token"),
        previewBytes = (objectValue.string("previewData") ?: nestedPreview?.string("previewData"))
            ?.let(::decodePreviewBytes),
        durationSeconds = ((objectValue.long("duration")
            ?: nestedPreview?.long("duration") ?: 0) / 1000).toInt(),
        // MAX models an animated image as a photo with the `isGif` flag,
        // but some clients only send the file as `FILE`/`PHOTO` with a
        // GIF mime type or `.gif` name. Both shapes must stay animated.
        isGif = objectValue.bool("isGif") == true ||
            objectValue.bool("gif") == true ||
            photo?.bool("isGif") == true ||
            type.equals("GIF", ignoreCase = true) ||
            (objectValue.string("mimeType") ?: objectValue.string("mime"))
                ?.startsWith("image/gif", ignoreCase = true) == true ||
            (objectValue.string("name") ?: objectValue.string("fileName"))
                ?.endsWith(".gif", ignoreCase = true) == true ||
            url?.substringBefore('?')?.endsWith(".gif", ignoreCase = true) == true,
        stickerId = objectValue.long("stickerId") ?: sticker?.long("id"),
        setId = objectValue.long("setId") ?: sticker?.long("setId"),
        // MAX ships most stickers as Lottie animations; the static `url`
        // only carries the first frame. Deployments disagree on where the
        // document lives, so every known nesting is read.
        lottieUrl = objectValue.string("lottiePlayUrl")
            ?: objectValue.string("lottieUrl")
            ?: objectValue.obj("lottie")?.string("url")
            ?: objectValue.obj("animation")?.string("url")
            ?: sticker?.string("lottiePlayUrl")
            ?: sticker?.string("lottieUrl")
            ?: sticker?.obj("lottie")?.string("url")
            ?: sticker?.string("animationUrl"),
        latitude = latitude,
        longitude = longitude,
        // MAX sends the live period in milliseconds; small values are
        // treated as seconds for responses from older clients.
        livePeriodSeconds = when {
            livePeriod <= 0 -> 0
            livePeriod >= 1000 -> (livePeriod / 1000).toInt()
            else -> livePeriod.toInt()
        },
        poll = if (type.equals("POLL", true)) parsePoll(objectValue) else null
    )
}

internal fun MaxSession.parsePoll(objectValue: JsonObject): MaxPoll? {
    val source = objectValue.obj("poll") ?: objectValue
    val title = source.string("title") ?: return null
    val settings = source.int("settings") ?: 0
    val state = source.obj("state")
    val results = state?.array("result").objects()
    val answers = source.array("answers").objects()

    val options = answers.mapIndexed { index, answer ->
        val answerId = answer.long("answerId")
            ?: answer.long("id")
            ?: (index + 1).toLong()
        val result = results.firstOrNull { it.long("answerId") == answerId }

        MaxPollOption(
            id = answerId.toString(),
            text = answer.string("text").orEmpty(),
            votes = result?.int("voteCount") ?: answer.int("voteCount") ?: 0,
            // MAX marks the option the current account voted for in the
            // first bit of PollResult.options.
            isChosen = ((result?.int("options") ?: 0) and 1) != 0
        )
    }

    return MaxPoll(
        id = source.long("pollId") ?: objectValue.long("pollId") ?: 0,
        question = title,
        options = options,
        totalVoterCount = state?.int("total") ?: options.sumOf { it.votes },
        isAnonymous = (settings and 1) != 0,
        allowsMultipleAnswers = (settings and 2) != 0,
        isClosed = (settings and 8) != 0
    )
}

internal fun MaxSession.toChatMessage(chatId: Long, message: MaxMessage): ChatMessage {
    val user = message.senderId?.let(users::get)
    val chat = chats[chatId]
    val chatTitle = chat?.title ?: chat?.peerUser()?.name
    val isOwn = message.senderId != null && message.senderId == meId
    // MAX has no per-message rights: the author may delete a message and a
    // chat owner or admin moderates the rest. Channels expose no admin
    // list, so only authored posts are deletable there.
    val canModerate = chat != null && meId != 0L && (
        meId == chat.ownerId || meId in chat.adminIds
    )
    val canDelete = isOwn || canModerate

    return ChatMessage(
        providerId = MaxProvider.id,
        accountId = accountId,
        providerDialogId = chatId.toString(),
        messageId = message.id,
        senderName = user?.name ?: chatTitle,
        senderAvatar = user?.let { avatarFor(it.name, it.pictureUrl) }
            ?: chat?.let { avatarFor(chatTitle ?: "MAX chat", it.pictureUrl) },
        senderId = message.senderId ?: 0,
        forwardedFromName = message.forwardedFromName,
        forwardedFromAvatar = message.forwardedFromName?.let { name ->
            avatarFor(name, message.forwardedFromAvatarUrl)
        },
        replyTo = message.replyTo,
        text = message.text,
        timestamp = message.time,
        isOutgoing = isOwn,
        isService = message.isService,
        canBeDeleted = canDelete,
        canBeDeletedForEveryone = canDelete,
        canBeForwarded = chat?.canCopyMessages != false,
        media = message.attaches.firstOrNull()?.let { attach ->
            toMedia(attach, chatId, message.id)
        },
        // MAX delivers every attachment of one message in the same
        // `attaches` array. Mapping only the first one turned media
        // galleries into single images; the full list drives the album
        // grid and the fullscreen viewer.
        mediaItems = message.attaches.mapNotNull { attach ->
            toMedia(attach, chatId, message.id)
        },
        mediaAlbumId = message.albumId
            ?: message.id.takeIf { message.attaches.size > 1 },
        poll = message.attaches.firstNotNullOfOrNull { attach -> attach.toPollInfo() },
        location = message.attaches.firstNotNullOfOrNull { attach -> attach.toLocationInfo() },
        reactions = message.reactions,
        viewCount = message.views,
        isRead = true
    )
}

internal fun MaxSession.toMedia(
    attach: MaxAttach,
    chatId: Long,
    messageId: Long
): MessageMedia? {
    val isGif = attach.isGif ||
        attach.mimeType?.startsWith("image/gif", ignoreCase = true) == true ||
        attach.fileName?.endsWith(".gif", ignoreCase = true) == true ||
        attach.url?.substringBefore('?')?.endsWith(".gif", ignoreCase = true) == true

    val kind = when (attach.type.uppercase()) {
        // A GIF that MAX stores as a photo still has to animate in chat.
        "PHOTO" -> if (isGif) MessageMediaKind.Animation else MessageMediaKind.Photo
        "VIDEO" -> if (isGif) {
            MessageMediaKind.Animation
        } else {
            MessageMediaKind.Video
        }
        "AUDIO", "UNSUPPORTED" -> MessageMediaKind.VoiceNote
        // MAX usually wraps GIFs in a FILE attachment (sometimes naming
        // it `sticker.gif`), which used to render as a downloadable
        // binary instead of an autoplaying animation.
        "FILE" -> if (isGif) MessageMediaKind.Animation else MessageMediaKind.File
        "STICKER" -> MessageMediaKind.Sticker
        "GIF" -> MessageMediaKind.Animation
        else -> return null
    }

    val url = attach.url
    var fileId = url?.let(::mediaIdForUrl)

    // A video/GIF attachment usually has no direct URL. Give it a stable
    // synthetic media id and remember how to resolve its real link later.
    if (fileId == null && attach.videoId != null &&
        (kind == MessageMediaKind.Video || kind == MessageMediaKind.Animation)
    ) {
        val key = "max-video:$chatId:$messageId:${attach.videoId}"
        fileId = mediaIdForUrl(key)
        videoRefsById[fileId] = MaxVideoRef(
            chatId = chatId,
            messageId = messageId,
            videoId = attach.videoId,
            token = attach.videoToken
        )
    }

    // MAX wraps a GIF in a FILE attach: no URL, only its file id and the id of
    // the message. Without this ref the animation had nothing to load and the
    // bubble stayed empty.
    if (fileId == null && attach.videoId == null && attach.remoteId != null &&
        (kind == MessageMediaKind.File || kind == MessageMediaKind.Animation)
    ) {
        attach.remoteId.toLongOrNull()?.let { rawId ->
            val key = "max-file:$chatId:$messageId:$rawId"
            fileId = mediaIdForUrl(key)
            fileRefsById[fileId] = MaxFileRef(
                chatId = chatId,
                messageId = messageId,
                fileId = rawId
            )
        }
    }

    // The preview is the static thumbnail when MAX provided one; the
    // animated attachment itself is not a preview image.
    val previewUrl = attach.thumbnailUrl
        ?: url?.takeIf { kind == MessageMediaKind.Photo || kind == MessageMediaKind.Sticker }
        ?: attach.url?.takeIf { kind == MessageMediaKind.Animation }
    val previewFileId = previewUrl?.let(::mediaIdForUrl)

    val stickerFormat = when {
        attach.mimeType == "application/x-tgsticker" || url?.endsWith(".tgs") == true ->
            MessageStickerFormat.Tgs

        // A MAX video sticker is a WebM clip, and some deployments serve it
        // as MP4 behind the same ".webm" pipeline. Both are decoded as
        // animated stickers instead of a still picture.
        attach.mimeType == "video/webm" || url?.endsWith(".webm") == true ||
            attach.mimeType == "video/mp4" && kind == MessageMediaKind.Sticker ->
            MessageStickerFormat.Webm

        else -> MessageStickerFormat.Webp
    }

    return MessageMedia(
        kind = kind,
        previewFileId = previewFileId ?: fileId,
        previewUniqueId = previewUrl ?: url,
        fileId = fileId,
        fileUniqueId = url ?: attach.remoteId,
        stickerFileId = fileId.takeIf { kind == MessageMediaKind.Sticker },
        stickerUniqueId = url.takeIf { kind == MessageMediaKind.Sticker },
        stickerFormat = stickerFormat,
        // Keeping the pack and sticker ids is what lets a sticker received in
        // a chat be sent again as a native MAX sticker instead of an upload.
        stickerSetId = attach.setId.takeIf { kind == MessageMediaKind.Sticker },
        stickerId = attach.stickerId.takeIf { kind == MessageMediaKind.Sticker },
        lottieUrl = attach.lottieUrl,
        fileName = attach.fileName,
        mimeType = attach.mimeType,
        size = attach.size,
        width = attach.width,
        height = attach.height,
        durationSeconds = attach.durationSeconds,
        minithumbnail = attach.previewBytes
    )
}

internal fun MaxSession.mapReactions(objectValue: JsonObject?): List<MessageReactionInfo> {
    val counters = objectValue?.array("counters") ?: objectValue?.array("reactions")
    val chosen = objectValue?.string("yourReaction")
        ?: objectValue?.string("your_reaction")

    return counters.objects().mapNotNull { counter ->
        // Depending on the deployment a counter carries the emoji as a
        // plain string or as a `{reactionType, id}` object.
        val reaction = counter.obj("reaction")
        val emoji = counter.string("reaction")
            ?: reaction?.string("emoji")
            ?: reaction?.string("id")
            ?: counter.string("emoji")
            ?: return@mapNotNull null

        MessageReactionInfo(
            emoji = emoji,
            count = counter.int("count") ?: reaction?.int("count") ?: 0,
            isChosen = emoji == chosen
        )
    }
}

internal fun MaxSession.mediaIdForUrl(url: String): Int {
    mediaIdsByUrl[url]?.let { return it }

    var candidate = url.hashCode()

    while (true) {
        val existing = mediaUrlsById[candidate]

        if (existing == null || existing == url) break

        candidate++
    }

    mediaIdsByUrl[url] = candidate
    mediaUrlsById[candidate] = url

    return candidate
}

internal fun MaxSession.mediaCachePath(url: String): String {
    return "max/$accountId/media/${url.hashCode()}-${url.length}.bin"
}

/**
 * MAX sends a small inline poster as a base64 data URI. Decoding it here
 * gives photos and GIFs something to show before the real bytes arrive.
 */
/**
 * Inline posters arrive either as a base64 data URI or as a bare hex dump
 * (MAX's own field is hex). Both become the same minithumbnail.
 */
internal fun MaxSession.decodePreviewBytes(value: String): ByteArray? {
    decodeDataUri(value)?.let { return it }

    val clean = value.takeIf { text ->
        text.length >= 8 &&
            text.length % 2 == 0 &&
            text.all { character ->
                character.isDigit() || character in 'a'..'f' || character in 'A'..'F'
            }
    } ?: return null

    return runCatching {
        ByteArray(clean.length / 2) { index ->
            clean.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }.getOrNull()?.takeIf { bytes -> bytes.isNotEmpty() }
}

internal fun MaxSession.decodeDataUri(value: String): ByteArray? {
    val comma = value.indexOf(',')
    if (!value.startsWith("data:") || comma < 0) return null

    val header = value.substring(0, comma)
    if (!header.contains("base64", ignoreCase = true)) return null

    return runCatching {
        java.util.Base64.getDecoder().decode(value.substring(comma + 1))
    }.getOrNull()?.takeIf { it.isNotEmpty() }
}

// -------------------------------------------------------------- storage --

internal suspend fun MaxSession.loadUserProfileImpl(providerDialogId: String, userId: Long?): Result<UserProfileDetails> {
    val chat = providerDialogId.toLongOrNull()?.let(chats::get)
    val resolvedUserId = userId ?: chat?.peerUserId()

    if (resolvedUserId != null) {
        val user = users[resolvedUserId]
        val name = user?.name ?: chat?.title ?: "User $resolvedUserId"

        return Result.success(
            UserProfileDetails(
                userId = resolvedUserId,
                displayName = name,
                avatar = user?.let { avatarFor(it.name, it.pictureUrl) }
                    ?: chat?.let { avatarFor(name, it.pictureUrl) }
                    ?: Avatar.fromName(name),
                username = user?.username,
                phoneNumber = user?.phone,
                bio = user?.description,
                isVerified = user?.isVerified == true,
                kind = DialogKind.Direct,
                // MAX service accounts are the app's own notices and cannot
                // be blocked from a third-party client.
                canBlock = resolvedUserId != meId && user?.isServiceAccount != true,
                isBlocked = resolvedUserId in blockedUserIds,
                // MAX keeps an address book, so a person can be added,
                // renamed and removed from their profile.
                isContact = resolvedUserId in contactIds,
                canManageContacts = resolvedUserId != meId && user?.isServiceAccount != true
            )
        )
    }

    if (chat == null) {
        return Result.failure(maxInvalidChatId())
    }

    val title = chat.title ?: "MAX chat"
    val members = chat.participantIds.take(50).map { participantId ->
        val member = users[participantId]
        val name = member?.name ?: "User $participantId"

        ChatMemberInfo(
            userId = participantId,
            name = name,
            username = member?.username,
            avatar = member?.let { avatarFor(it.name, it.pictureUrl) }
        )
    }

    return Result.success(
        UserProfileDetails(
            displayName = title,
            avatar = avatarFor(title, chat.pictureUrl),
            kind = chat.kind(),
            isVerified = chat.isVerified,
            memberCount = chat.participantsCount,
            description = chat.description,
            members = members
        )
    )
}

internal suspend fun MaxSession.loadSharedMediaImpl(providerDialogId: String, kind: SharedMediaKind, fromMessageId: Long, limit: Int): Result<List<ChatMessage>> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(maxInvalidChatId())
    val active = rpc ?: return Result.failure(maxNotConnected())

    // CHAT_MEDIA (51) takes an `attachTypes` array, an optional `messageId`
    // anchor and the `backward` page size (see the MAX SDK's
    // `ChatMediaRequest`). `type`/`count` are not fields of this request.
    val attachType = when (kind) {
        SharedMediaKind.Photo -> "PHOTO"
        SharedMediaKind.Video -> "VIDEO"
        SharedMediaKind.Animation -> "VIDEO"
        SharedMediaKind.Voice -> "AUDIO"
        SharedMediaKind.Link -> "SHARE"
        SharedMediaKind.File -> "FILE"
    }

    // CHAT_MEDIA expects an anchor to walk backwards from. The profile asks
    // for the first page with 0, so use the dialog's newest message instead;
    // an absent anchor makes the server return an empty page.
    val anchor = fromMessageId.takeIf { it != 0L }
        ?: chats[chatId]?.lastMessage?.id?.takeIf { it != 0L }

    return try {
        val payload = buildJsonObject {
            put("chatId", chatId)
            // `attachTypes` is the real filter (`PHOTO`, `VIDEO`, …). The
            // simplified `type`/`count` shape returns no photos for this
            // endpoint. `messageId` is omitted, not null, when the dialog
            // has no known newest message: a null anchor makes MAX answer
            // "validation error".
            anchor?.let { put("messageId", it) }
            put("attachTypes", buildJsonArray { add(JsonPrimitive(attachType)) })
            put("forward", 0)
            put("backward", limit.coerceIn(1, 100))
        }

        val response = active.request(opcode = 51, payload = payload)

        val messages = response?.array("messages").objects()
            .map { parseMessage(chatId, it) }
            .filter { it.id != 0L }
            .sortedByDescending { it.time }
            .map { toChatMessage(chatId, it) }

        Result.success(messages)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception.asSessionException())
    }
}

// --------------------------------------------------------- dialog state --

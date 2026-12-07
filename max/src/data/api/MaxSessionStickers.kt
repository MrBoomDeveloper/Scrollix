package com.mrboomdev.scrollix.data.api

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import com.mrboomdev.scrollix.data.max.network.maxFailure
import com.mrboomdev.scrollix.data.max.network.maxInvalidChatId
import com.mrboomdev.scrollix.data.max.network.array
import com.mrboomdev.scrollix.data.max.network.int
import com.mrboomdev.scrollix.data.max.network.long
import com.mrboomdev.scrollix.data.max.network.obj
import com.mrboomdev.scrollix.data.max.network.objects
import com.mrboomdev.scrollix.data.max.network.string
import com.mrboomdev.scrollix.data.model.SessionErrorCode
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.model.MessageStickerFormat
import com.mrboomdev.scrollix.data.model.StickerSetInfo
import com.mrboomdev.scrollix.media.renderLottieJsonGif
import com.mrboomdev.scrollix.media.renderStickerAnimationGif
import com.mrboomdev.scrollix.fetchUrlBytes

internal suspend fun MaxSession.loadMaxStickerSets(force: Boolean = false): Map<Long, StickerSetInfo> {
    if (!force && maxStickerPacks.isNotEmpty()) return maxStickerPacks

    return try {
        val media = mutableMapOf<Long, MutableList<MessageMedia>>()
        val titles = mutableMapOf<Long, String>()

        // MAX uses both singular and plural asset type names depending on
        // the deployment; request both so a pack list is never empty just
        // because of the label. The two answers are independent, so they are
        // requested together instead of one full round-trip after another.
        coroutineScope {
            listOf("STICKER", "STICKERS").map { assetType ->
                async {
                    requestOnLiveConnection(
                        opcode = 27,
                        payload = buildJsonObject {
                            put("type", assetType)
                            put("sync", 0)
                        }
                    )
                }
            }.awaitAll().forEach { root ->
                root?.let { answer -> collectStickerSets(answer, media, titles) }
            }
        }

        // The catalogue is published across several sections. They do not
        // depend on each other either, so every section is walked in its own
        // coroutine: the tab opens after the slowest section, not the sum of
        // all of them.
        coroutineScope {
            listOf(
                "NEW_STICKER_SETS",
                "STICKER_SETS",
                "MY_STICKER_SETS",
                "FAVORITE_STICKER_SETS"
            ).map { section ->
                async {
                    var from = 0

                    repeat(4) {
                        val page = requestOnLiveConnection(
                            opcode = 26,
                            payload = buildJsonObject {
                                put("sectionId", section)
                                put("from", from)
                                put("count", 100)
                            }
                        )

                        page?.let { root -> collectStickerSets(root, media, titles) }

                        val marker = page?.long("marker") ?: 0
                        if (marker <= 0 || marker.toInt() == from) return@repeat
                        from = marker.toInt()
                    }
                }
            }.awaitAll()
        }

        maxStickerPacks.clear()

        media.forEach { (setId, rawStickers) ->
            val stickers = rawStickers
                .filter { sticker -> sticker.stickerId != null }
                .distinctBy { sticker -> sticker.stickerId }

            if (stickers.isNotEmpty()) {
                maxStickerPacks[setId] = StickerSetInfo(
                    id = setId,
                    title = titles[setId] ?: "$SyntheticStickerPackTitle #$setId",
                    name = "max-$setId",
                    isInstalled = true,
                    stickers = stickers
                )
            }
        }

        maxStickerPacks
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        maxStickerPacks
    }
}

/** Walks a sticker-catalogue response and keeps every set that has images. */
internal fun MaxSession.collectStickerSets(
    element: JsonElement?,
    media: MutableMap<Long, MutableList<MessageMedia>>,
    titles: MutableMap<Long, String>
) {
    when (element) {
        is JsonArray -> element.forEach { item ->
            collectStickerSets(item, media, titles)
        }

        is JsonObject -> {
            // Some MAX responses put the set metadata in `set` and the
            // sticker list in `stickers`; both are accepted here.
            val setObject = element.obj("set")
            val rawStickers = element.array("stickers")?.objects()
                ?: setObject?.array("stickers")?.objects()

            if (rawStickers != null) {
                val setId = rawStickers.firstNotNullOfOrNull { sticker -> sticker.long("setId") }
                    ?: setObject?.long("id")
                    ?: element.long("setId")
                    ?: element.long("id")

                if (setId != null) {
                    titles.putIfAbsent(
                        setId,
                        element.string("title") ?: element.string("name")
                            ?: "$SyntheticStickerPackTitle #$setId"
                    )

                    val stickers = media.getOrPut(setId) { mutableListOf() }
                    rawStickers.forEach { sticker ->
                        parseStickerMedia(sticker, setId)?.let(stickers::add)
                    }
                }
            }

            element.values.forEach { value ->
                collectStickerSets(value, media, titles)
            }
        }

        else -> Unit
    }
}

internal fun MaxSession.parseStickerMedia(objectValue: JsonObject, setId: Long): MessageMedia? {
    val stickerId = objectValue.long("id") ?: return null
    // Packs mix still images, Lottie animations and video stickers. Reading
    // only the still-image keys made every video sticker disappear from its
    // pack, which is why a collection looked like it had a single entry.
    val url = listOf(
        "url",
        "iconUrl",
        "imageUrl",
        "baseUrl",
        "webpUrl",
        "videoUrl",
        "mp4Url",
        "animationUrl",
        "stickerUrl"
    ).firstNotNullOfOrNull { key ->
        objectValue.string(key)?.takeIf { it.startsWith("http") }
    }
        ?: objectValue.obj("photo")?.string("url")?.takeIf { it.startsWith("http") }
        ?: objectValue.obj("sticker")?.string("url")?.takeIf { it.startsWith("http") }
        ?: objectValue.obj("video")?.string("url")?.takeIf { it.startsWith("http") }
        ?: objectValue.obj("video")?.string("mp4Url")?.takeIf { it.startsWith("http") }
    val lottieUrl = objectValue.string("lottiePlayUrl")
        ?: objectValue.string("lottieUrl")
        ?: objectValue.obj("sticker")?.string("lottieUrl")
        ?: objectValue.obj("lottie")?.string("url")

    if (url == null && lottieUrl == null) return null

    val mimeType = objectValue.string("mimeType")
        ?: objectValue.obj("video")?.string("mimeType")
        ?: objectValue.obj("sticker")?.string("mimeType")
    val stickerFormat = when {
        mimeType == "application/x-tgsticker" || url?.endsWith(".tgs") == true ->
            MessageStickerFormat.Tgs

        mimeType == "video/webm" || url?.endsWith(".webm") == true ->
            MessageStickerFormat.Webm

        else -> MessageStickerFormat.Webp
    }

    val fileId = url?.let(::mediaIdForUrl)
    val emoji = (objectValue.array("tags")?.firstOrNull() as? JsonPrimitive)?.content

    return MessageMedia(
        kind = MessageMediaKind.Sticker,
        previewFileId = fileId,
        previewUniqueId = url,
        fileId = fileId,
        fileUniqueId = url,
        stickerFileId = fileId,
        stickerUniqueId = url,
        mimeType = mimeType,
        stickerFormat = stickerFormat,
        // Packs may nest the set id inside the sticker entry.
        stickerSetId = objectValue.long("setId") ?: setId,
        stickerId = stickerId,
        stickerEmoji = emoji,
        lottieUrl = lottieUrl,
        width = objectValue.int("width") ?: objectValue.obj("photo")?.int("width") ?: 0,
        height = objectValue.int("height") ?: objectValue.obj("photo")?.int("height") ?: 0
    )
}

internal fun MaxSession.collectedStickerMedia(): List<MessageMedia> {
    return histories.value.values
        .flatMap { controller -> controller.state.value.messages }
        .asSequence()
        .flatMap { message -> message.allMedia.asSequence() }
        .filter { media -> media.kind == MessageMediaKind.Sticker }
        .filter { media -> media.fileId != null || media.fileUniqueId != null }
        .distinctBy { media -> media.stickerUniqueId ?: media.fileUniqueId ?: media.fileId }
        .toList()
}

internal suspend fun MaxSession.sendStickerImpl(providerDialogId: String, sticker: MessageMedia): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(maxInvalidChatId())
    val stickerId = sticker.stickerId

    // A sticker from a MAX pack goes out natively: MAX only needs its own
    // sticker id, so the animation and attribution stay intact.
    if (stickerId != null) {
        val native = sendAttachments(
            chatId = chatId,
            text = "",
            attaches = buildJsonArray {
                add(
                    buildJsonObject {
                        put("_type", "STICKER")
                        put("stickerId", stickerId)
                    }
                )
            }
        )

        // A server id the pack no longer accepts falls back to uploading
        // the sticker image, so the sticker still reaches the chat.
        if (native.isSuccess) return native.map { }
    }

    val fileId = sticker.stickerFileId ?: sticker.fileId
    val bytes = if (fileId != null) {
        loadMediaBytes(
            fileId = fileId,
            uniqueId = sticker.stickerUniqueId ?: sticker.fileUniqueId
        )
    } else {
        null
    }

    if (bytes != null) {
        return sendStickerBytes(
            providerDialogId = providerDialogId,
            bytes = bytes,
            format = sticker.stickerFormat,
            width = sticker.width,
            height = sticker.height
        )
    }

    // Some packs publish only a Lottie document and no still image. Sending
    // it as a copy of the first frame keeps the sticker usable instead of
    // failing with "Could not load the sticker".
    val lottieUrl = sticker.lottieUrl
        ?: return Result.failure(maxFailure("Could not load the sticker", SessionErrorCode.NotFound))
    val json = fetchUrlBytes(lottieUrl)?.decodeToString()
        ?: return Result.failure(maxFailure("Could not load the sticker", SessionErrorCode.NotFound))
    val gif = renderLottieJsonGif(json, sticker.width, sticker.height)
        ?: return Result.failure(
            UnsupportedOperationException("This sticker could not be converted for MAX")
        )

    // The rasterizer already produced an animated GIF, which MAX accepts
    // through its animation pipeline.
    return sendAnimationBytesImpl(
        providerDialogId = providerDialogId,
        bytes = gif,
        mimeType = "image/gif",
        width = sticker.width,
        height = sticker.height,
        durationSeconds = 0
    )
}

internal suspend fun MaxSession.sendStickerBytesImpl(providerDialogId: String, bytes: ByteArray, format: MessageStickerFormat, width: Int, height: Int): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(maxInvalidChatId())

    if (bytes.isEmpty()) {
        return Result.failure(maxFailure("Sticker is empty"))
    }

    val image = sniffImage(bytes)

    val upload = if (image != null) {
        bytes to image
    } else {
        // TGS (gzip) and WebM are not images, so they have to be
        // rasterized before MAX can display them.
        val gif = renderStickerAnimationGif(
            bytes = bytes,
            format = format,
            width = width,
            height = height
        ) ?: return Result.failure(
            UnsupportedOperationException(
                "This sticker could not be converted for MAX"
            )
        )

        gif to MaxImageUpload("gif", "image/gif")
    }

    val fileName = "sticker.${upload.second.extension}"
    val photo = sendPhotoBytes(
        chatId = chatId,
        bytes = upload.first,
        fileName = fileName,
        image = upload.second,
        isGif = upload.second.extension == "gif"
    )

    if (photo.isSuccess) return photo

    // MAX does not take every sticker image through the photo pipeline, so
    // fall back to the documented file attachment instead of dropping it.
    return sendFileAttach(
        chatId = chatId,
        bytes = upload.first,
        fileName = fileName,
        extension = upload.second.extension,
        contentType = upload.second.contentType
    )
}

internal suspend fun MaxSession.sendAnimationBytesImpl(providerDialogId: String, bytes: ByteArray, mimeType: String?, width: Int, height: Int, durationSeconds: Int): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(maxInvalidChatId())

    if (bytes.isEmpty()) {
        return Result.failure(maxFailure("Animation is empty"))
    }

    val image = sniffImage(bytes)
    val extension = image?.extension ?: "gif"
    val fileName = "animation.$extension"

    if (image != null) {
        // `isGif` is what makes MAX render the photo as an animation
        // instead of a still picture.
        val photo = sendPhotoBytes(chatId, bytes, fileName, image, isGif = true)

        if (photo.isSuccess) return photo
    }

    if (mimeType?.startsWith("video/") == true || looksLikeMp4(bytes)) {
        val video = sendVideoBytes(
            chatId = chatId,
            bytes = bytes,
            width = width,
            height = height,
            durationSeconds = durationSeconds,
            asGif = true
        )

        if (video.isSuccess) return video
    }

    // A GIF MAX refuses as a photo or video still goes out as a file.
    return sendFileAttach(
        chatId = chatId,
        bytes = bytes,
        fileName = fileName,
        extension = extension,
        contentType = image?.contentType ?: mimeType ?: "image/gif"
    )
}

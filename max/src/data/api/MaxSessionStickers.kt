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

/**
 * Loads the packs this account keeps in its favourites and the stickers those
 * packs hold.
 *
 * MAX splits this across three requests: ASSETS_UPDATE (27) names the ids of
 * the favourite sets, ASSETS_GET_BY_IDS (28) turns those ids into set objects
 * carrying their sticker ids, and the same opcode with `STICKER` returns the
 * sticker objects themselves. The store section (`NEW_STICKER_SETS`) is not
 * used: the picker shows what the account pinned, not the whole catalogue.
 */
internal suspend fun MaxSession.loadMaxStickerSets(force: Boolean = false): Map<Long, StickerSetInfo> {
    if (!force && maxStickerPacks.isNotEmpty()) return maxStickerPacks

    return try {
        val setIds = linkedSetOf<Long>()
        val favouriteStickerIds = mutableListOf<Long>()

        // Favourites live in their own ASSETS_UPDATE subtype; `STICKER` only
        // carries the recent list and the store.
        val favourites = requestOnLiveConnection(
            opcode = 27,
            payload = buildJsonObject {
                put("type", "FAVORITE_STICKER")
                put("sync", 0)
            }
        )

        favourites?.array("sections").objects().forEach { section ->
            section.array("stickerSets")?.forEach { value ->
                (value as? JsonPrimitive)?.content?.toLongOrNull()?.let(setIds::add)
            }

            // Single stickers can be favourited without their pack.
            section.array("stickers")?.forEach { value ->
                (value as? JsonPrimitive)?.content?.toLongOrNull()
                    ?.let(favouriteStickerIds::add)
            }
        }

        // The catalogue payload also knows the favourite set ids through its
        // update dictionary and carries the recents list.
        val catalogue = requestOnLiveConnection(
            opcode = 27,
            payload = buildJsonObject {
                put("type", "STICKER")
                put("sync", 0)
            }
        )

        catalogue?.obj("stickerSetsUpdates")?.keys?.forEach { key ->
            key.toLongOrNull()?.let(setIds::add)
        }

        val recentIds = (catalogue?.array("sections").objects()
            // The section id is "RECENT" while its type is "RECENTS".
            .firstOrNull { section ->
                section.string("type") == "RECENTS" ||
                    section.string("id")?.startsWith("RECENT") == true
            }
            ?.array("recentsList")
            ?.objects()
            .orEmpty()
            .mapNotNull { entry -> entry.long("stickerId") ?: entry.long("id") } +
            favouriteStickerIds)
            .distinct()

        val sets = fetchStickerAssets("STICKER_SET", setIds.toList())
        val stickers = fetchStickerAssets(
            "STICKER",
            sets.flatMap { set ->
                set.array("stickers").orEmpty().mapNotNull { value ->
                    (value as? JsonPrimitive)?.content?.toLongOrNull()
                }
            }.distinct()
        )

        val mediaBySet = stickers
            .mapNotNull { sticker -> parseStickerMedia(sticker, sticker.long("setId") ?: 0) }
            .filter { media -> media.stickerId != null }
            .groupBy { media -> media.stickerSetId ?: 0 }

        maxStickerPacks.clear()

        sets.forEach { set ->
            val setId = set.long("id") ?: return@forEach
            val packStickers = mediaBySet[setId].orEmpty()

            if (packStickers.isNotEmpty()) {
                maxStickerPacks[setId] = StickerSetInfo(
                    id = setId,
                    title = set.string("name") ?: "MAX pack #$setId",
                    name = "max-$setId",
                    isInstalled = true,
                    stickers = packStickers
                )
            }
        }

        // The recent list is small and comes with the catalogue, so it is
        // resolved here instead of on every picker open.
        maxRecentStickers = fetchStickerAssets("STICKER", recentIds)
            .mapNotNull { sticker -> parseStickerMedia(sticker, sticker.long("setId") ?: 0) }

        maxStickerPacks
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        maxStickerPacks
    }
}

/** Resolves the given asset ids through ASSETS_GET_BY_IDS (28). */
private suspend fun MaxSession.fetchStickerAssets(
    type: String,
    ids: List<Long>
): List<JsonObject> {
    if (ids.isEmpty()) return emptyList()

    val result = mutableListOf<JsonObject>()

    ids.chunked(StickerAssetChunk).forEach { chunk ->
        val answer = runCatching {
            requestOnLiveConnection(
                opcode = 28,
                payload = buildJsonObject {
                    put("type", type)
                    put(
                        "ids",
                        buildJsonArray {
                            chunk.forEach { id -> add(JsonPrimitive(id)) }
                        }
                    )
                }
            )
        }.getOrNull() ?: return@forEach

        result += if (type == "STICKER_SET") {
            answer.array("stickerSets").objects()
        } else {
            answer.array("stickers").objects()
        }
    }

    return result
}

/** Ids requested per ASSETS_GET_BY_IDS call; 40 answered in under a second. */
private const val StickerAssetChunk = 40

internal fun MaxSession.parseStickerMedia(objectValue: JsonObject, setId: Long): MessageMedia? {
    val stickerId = objectValue.long("id") ?: return null
    // Packs mix still images, Lottie animations and video stickers. Reading
    // only the still-image keys made every video sticker disappear from its
    // pack, which is why a collection looked like it had a single entry.
    val url = listOf(
        "url",
        "iconUrl",
        "imageUrl",
        "previewUrl",
        "thumbUrl",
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
        ?: objectValue.obj("image")?.string("url")?.takeIf { it.startsWith("http") }
        ?: objectValue.obj("preview")?.string("url")?.takeIf { it.startsWith("http") }
        ?: objectValue.obj("thumb")?.string("url")?.takeIf { it.startsWith("http") }
        ?: objectValue.obj("sticker")?.string("url")?.takeIf { it.startsWith("http") }
        ?: objectValue.obj("video")?.string("url")?.takeIf { it.startsWith("http") }
        ?: objectValue.obj("video")?.string("mp4Url")?.takeIf { it.startsWith("http") }
    // Packs disagree on where the animation lives, and a sticker that has
    // only a still image must still animate when a document is present.
    val lottieUrl = objectValue.string("lottiePlayUrl")
        ?: objectValue.string("lottieUrl")
        ?: objectValue.obj("lottie")?.string("url")
        ?: objectValue.obj("animation")?.string("url")
        ?: objectValue.obj("sticker")?.string("lottiePlayUrl")
        ?: objectValue.obj("sticker")?.string("lottieUrl")
        ?: objectValue.obj("sticker")?.obj("lottie")?.string("url")
        ?: objectValue.obj("sticker")?.obj("animation")?.string("url")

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
                        // The pack id keeps the sticker attributed to its
                        // pack and is what the server expects next to the
                        // sticker id.
                        sticker.stickerSetId?.let { setId -> put("setId", setId) }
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

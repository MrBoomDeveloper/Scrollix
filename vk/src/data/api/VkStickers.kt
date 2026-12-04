package com.mrboomdev.scrollix.data.vk

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlin.random.Random
import com.mrboomdev.scrollix.data.diagnostics.AppLog
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.model.MessageStickerFormat
import com.mrboomdev.scrollix.data.model.SessionErrorCode
import com.mrboomdev.scrollix.data.model.SessionException
import com.mrboomdev.scrollix.data.model.asSessionException
import com.mrboomdev.scrollix.data.model.StickerPack
import com.mrboomdev.scrollix.data.model.StickerPackKind
import com.mrboomdev.scrollix.data.model.StickerSetInfo
import com.mrboomdev.scrollix.data.vk.network.array
import com.mrboomdev.scrollix.data.vk.network.bool
import com.mrboomdev.scrollix.data.vk.network.int
import com.mrboomdev.scrollix.data.vk.network.long
import com.mrboomdev.scrollix.data.vk.network.objects
import com.mrboomdev.scrollix.data.vk.network.parsePeerId
import com.mrboomdev.scrollix.data.vk.network.string

/** How many store packs the picker lists at once. */
private const val MaxStickerPacks = 30

/**
 * Maps one `sticker` object of VK.
 *
 * A VK sticker carries `sticker_id` (the value `messages.send` takes),
 * `product_id` (its pack) and the image list; the largest image becomes the
 * one this client renders. The id is remembered per file id so the sticker can
 * be sent back without the original JSON.
 */
internal fun VkSession.mapSticker(sticker: JsonObject): MessageMedia? {
    val stickerId = sticker.long("sticker_id") ?: sticker.long("id") ?: return null

    val images = sticker.array("images_with_background").objects()
        .ifEmpty { sticker.array("images").objects() }
    val image = images.maxByOrNull { item -> item.int("width") ?: 0 } ?: return null
    val url = image.string("url") ?: return null

    val fileId = registerMedia(url)
    stickerIds[fileId] = stickerId

    return MessageMedia(
        kind = MessageMediaKind.Sticker,
        previewFileId = fileId,
        previewUniqueId = url,
        fileId = fileId,
        fileUniqueId = url,
        width = image.int("width") ?: 0,
        height = image.int("height") ?: 0,
        stickerFormat = MessageStickerFormat.Webp,
        stickerFileId = fileId,
        stickerSetId = sticker.long("product_id"),
        stickerId = stickerId,
        stickerEmoji = sticker.string("emoji")
    )
}

/**
 * Sticker packs are store products of type `stickers`: `store.getProducts`
 * returns them with `id`, `title`, `purchased` and the full `stickers` array,
 * which is everything the picker needs. The list is capped because the store
 * returns the whole catalogue.
 */
internal suspend fun VkSession.loadVkStickerPacks(kind: StickerPackKind): List<StickerPack> {
    if (kind != StickerPackKind.Sticker) return emptyList()

    // The store list does not change during a session; reading it again on
    // every picker open only added a network round trip.
    if (vkStickerSets.isNotEmpty()) return vkStickerSets.map { set -> set.toStickerPack() }

    val client = api ?: throw SessionException(
        SessionErrorCode.Network,
        "VK is not connected"
    )

    val response = try {
        client.callObject(
            "store.getProducts",
            mapOf(
                "type" to "stickers",
                "extended" to "1"
            )
        )
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        // The store is not part of every access token's scope; the picker then
        // offers recent stickers only.
        AppLog.warning("vk", "Could not load VK sticker packs", exception)
        return emptyList()
    }

    val sets = response.array("items").objects()
        .mapNotNull(::mapStickerProduct)
        .take(MaxStickerPacks)

    vkStickerSets = sets

    return sets.map { set -> set.toStickerPack() }
}

private fun StickerSetInfo.toStickerPack(): StickerPack {
    return StickerPack(
        id = id,
        title = title,
        isInstalled = isInstalled,
        thumbnailFileId = stickers.firstOrNull()?.previewFileId
    )
}

/**
 * A set the picker already loaded is served from the cache; otherwise
 * `store.getProducts` returns the pack with its stickers by id.
 */
internal suspend fun VkSession.loadVkStickerSet(setId: Long): StickerSetInfo {
    vkStickerSets.firstOrNull { set -> set.id == setId }?.let { cached -> return cached }

    val client = api ?: throw SessionException(
        SessionErrorCode.Network,
        "VK is not connected"
    )

    val response = client.callObject(
        "store.getProducts",
        mapOf(
            "type" to "stickers",
            "product_ids" to setId.toString(),
            "extended" to "1"
        )
    )

    val item = response.array("items").objects().firstOrNull()
        ?.let(::mapStickerProduct)
        ?: throw SessionException(
            SessionErrorCode.NotFound,
            "VK did not return the sticker set"
        )

    vkStickerSets = vkStickerSets + item
    return item
}

/** One sticker pack of `store.getProducts`. */
private fun VkSession.mapStickerProduct(product: JsonObject): StickerSetInfo? {
    val id = product.long("id") ?: return null

    return StickerSetInfo(
        id = id,
        title = product.string("title") ?: "VK stickers",
        isInstalled = product.bool("purchased") == true,
        stickers = product.array("stickers").objects().mapNotNull(::mapSticker)
    )
}

/** `messages.getRecentStickers` returns the stickers the account used last. */
internal suspend fun VkSession.loadVkRecentStickers(kind: StickerPackKind): List<MessageMedia> {
    if (kind != StickerPackKind.Sticker) return emptyList()

    val client = api ?: throw SessionException(
        SessionErrorCode.Network,
        "VK is not connected"
    )

    val response = try {
        client.callObject("messages.getRecentStickers")
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        AppLog.warning("vk", "Could not load recent VK stickers", exception)
        return emptyList()
    }

    return response.array("items").objects().mapNotNull(::mapSticker)
}

/**
 * Sends a sticker through `messages.send` with `sticker_id`. VK only accepts
 * its own sticker ids, so a sticker from another provider is refused instead
 * of posting a wrong id.
 */
internal suspend fun VkSession.sendVkSticker(
    providerDialogId: String,
    sticker: MessageMedia
): Result<Unit> {
    val peerId = parsePeerId(providerDialogId)
        ?: return Result.failure(
            SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id")
        )

    val stickerId = sticker.stickerFileId?.let { fileId -> stickerIds[fileId] }
        ?: sticker.stickerId?.takeIf { id ->
            stickerIds.containsValue(id) || isVkMediaUrl(sticker.previewUniqueId)
        }
        ?: return Result.failure(
            SessionException(
                SessionErrorCode.Unsupported,
                "Only VK stickers can be sent"
            )
        )

    return try {
        api?.call(
            "messages.send",
            mapOf(
                "peer_id" to peerId.toString(),
                "random_id" to Random.nextInt(1, Int.MAX_VALUE).toString(),
                "sticker_id" to stickerId.toString()
            )
        )

        refreshDialogs()
        Result.success(Unit)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception.asSessionException())
    }
}

/** VK sticker images come from its own CDN; other hosts mean another provider. */
internal fun isVkMediaUrl(url: String?): Boolean {
    if (url == null) return false

    return url.contains("vk.com") ||
        url.contains("vk.me") ||
        url.contains("userapi.com") ||
        url.contains("mycdn.me")
}

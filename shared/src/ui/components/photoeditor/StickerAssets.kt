package com.mrboomdev.scrollix.ui.components.photoeditor

import com.mrboomdev.scrollix.data.media.decodeWebmAnimation
import com.mrboomdev.scrollix.data.media.gunzip
import com.mrboomdev.scrollix.data.model.MessageStickerFormat
import com.mrboomdev.scrollix.media.renderLottieFrames
import com.mrboomdev.scrollix.ui.components.decodeImageBitmap

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.max
import kotlin.math.roundToInt

/** Largest side a sticker frame is rasterized at; bigger only wastes memory. */
private const val StickerFrameMaxEdge = 512
private const val MaxCachedStickerFrames = 8

private val stickerFrameCache = mutableMapOf<StickerAsset, PixelImage>()
private val stickerFrameMutex = Mutex()

internal fun MessageStickerFormat.toStickerAssetKind() = when (this) {
    MessageStickerFormat.Tgs -> StickerAssetKind.Tgs
    MessageStickerFormat.Webm -> StickerAssetKind.Webm
    MessageStickerFormat.Webp -> StickerAssetKind.Static
}

/**
 * The first visible frame of [asset] as ARGB pixels. The preview re-renders on
 * every edit, so the decoded frame is cached by the asset instance instead of
 * decoding the Lottie/WebM animation on each pass.
 */
internal suspend fun StickerAsset.firstFrame(): PixelImage? {
    stickerFrameMutex.withLock { stickerFrameCache[this] }?.let { return it }

    val frame = decodeFirstFrame() ?: return null

    stickerFrameMutex.withLock {
        if (stickerFrameCache.size >= MaxCachedStickerFrames) {
            stickerFrameCache.keys.firstOrNull()?.let(stickerFrameCache::remove)
        }

        stickerFrameCache[this] = frame
    }

    return frame
}

private suspend fun StickerAsset.decodeFirstFrame(): PixelImage? {
    if (bytes.isEmpty()) return null

    val (frameWidth, frameHeight) = frameSize(width, height)

    val bitmap = when (kind) {
        StickerAssetKind.Static -> decodeImageBitmap(bytes)

        StickerAssetKind.Tgs -> {
            val json = gunzip(bytes)?.decodeToString() ?: return null
            renderLottieFrames(json, frameWidth, frameHeight, 1)
                ?.frames
                ?.firstOrNull()
        }

        StickerAssetKind.Webm -> decodeWebmAnimation(bytes, frameWidth, frameHeight)
            ?.frames
            ?.firstOrNull()
    } ?: return null

    return bitmap.toPixelImage()
}

/** Keeps the provider's aspect ratio while bounding the decoded frame. */
private fun frameSize(width: Int, height: Int): Pair<Int, Int> {
    val safeWidth = width.takeIf { it > 0 } ?: StickerFrameMaxEdge
    val safeHeight = height.takeIf { it > 0 } ?: StickerFrameMaxEdge
    val largest = max(safeWidth, safeHeight)

    if (largest <= StickerFrameMaxEdge) return safeWidth to safeHeight

    val scale = StickerFrameMaxEdge.toFloat() / largest

    return (safeWidth * scale).roundToInt().coerceAtLeast(1) to
        (safeHeight * scale).roundToInt().coerceAtLeast(1)
}

private fun ImageBitmap.toPixelImage(): PixelImage {
    val source = toPixelMap()
    val pixels = IntArray(width * height)

    for (y in 0 until height) {
        for (x in 0 until width) {
            pixels[y * width + x] = source[x, y].toArgb()
        }
    }

    return PixelImage(width = width, height = height, pixels = pixels)
}

package com.mrboomdev.scrollix.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.mrboomdev.scrollix.data.media.gunzip
import com.mrboomdev.scrollix.features.home.TgsAnimatedImage
import com.mrboomdev.scrollix.fetchUrlBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * MAX serves its sticker animations as gzipped Telegram Lottie (`tgs`) JSON
 * under an `application/octet-stream` type and no `Content-Encoding` header.
 * Decoding the raw bytes as text yields binary noise, which is why a pack
 * sticker stayed a still frame even though the document was there.
 *
 * The documents are identical to TGS, so they are drawn by the same platform
 * renderer as Telegram stickers: the native Lottie view on Android and
 * Compottie on the desktop.
 */
internal suspend fun loadLottieJson(url: String): String? {
    LottieCache[url]?.let { cached -> return cached }

    val bytes = withContext(Dispatchers.IO) { fetchUrlBytes(url) } ?: return null

    val plain = if (bytes.size > 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte()) {
        gunzip(bytes)
    } else {
        bytes
    } ?: return null

    val json = plain.decodeToString().takeIf { text -> text.trimStart().startsWith("{") }
        ?: return null

    if (LottieCache.size >= LottieCacheLimit) {
        LottieCache.keys.firstOrNull()?.let(LottieCache::remove)
    }

    LottieCache[url] = json
    return json
}

/** Every message and picker cell reuses one download per document. */
private const val LottieCacheLimit = 64
private val LottieCache = mutableMapOf<String, String>()

/** Draws a MAX sticker document as an endlessly looping animation. */
@Composable
internal fun LottieSticker(
    json: String,
    modifier: Modifier
) {
    TgsAnimatedImage(
        json = json,
        modifier = modifier
    )
}

package com.mrboomdev.scrollix.features.explore

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import javax.imageio.ImageIO
import javax.imageio.metadata.IIOMetadataNode

/**
 * A GIF for the feed card. Coil's GIF decoder is Android-only, so desktop
 * decodes the frames with the JDK's own ImageIO reader and plays them here.
 * Frames are only decoded once per URL and the decoded bitmaps stay in memory
 * for as long as the card is composed.
 */
@Composable
internal actual fun AnimatedNetworkImage(
    url: String,
    contentDescription: String?,
    contentScale: ContentScale,
    modifier: Modifier
) {
    val animation by produceState<GifAnimation?>(initialValue = null, url) {
        value = withContext(Dispatchers.IO) { runCatching { loadGif(url) }.getOrNull() }
    }

    val gif = animation
    if (gif == null || gif.images.isEmpty()) {
        Box(modifier)
        return
    }

    var frameIndex by remember(url) { mutableIntStateOf(0) }

    LaunchedEffect(gif) {
        if (gif.images.size <= 1) return@LaunchedEffect

        while (true) {
            delay(gif.delaysMs[frameIndex.coerceIn(0, gif.delaysMs.lastIndex)].coerceAtLeast(20L))
            frameIndex = (frameIndex + 1) % gif.images.size
        }
    }

    Image(
        bitmap = gif.images[frameIndex.coerceIn(0, gif.images.lastIndex)],
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale
    )
}

private class GifAnimation(
    val images: List<ImageBitmap>,
    val delaysMs: List<Long>
)

private fun loadGif(url: String): GifAnimation {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 10_000
        readTimeout = 15_000
        setRequestProperty("User-Agent", "Scrollix/1.0")
        setRequestProperty("Accept", "image/gif,image/*")
    }

    try {
        val bytes = connection.inputStream.use { it.readBytes() }
        val reader = ImageIO.getImageReadersByFormatName("gif").next()
            ?: return GifAnimation(emptyList(), emptyList())

        return ImageIO.createImageInputStream(bytes.inputStream()).use { input ->
            reader.input = input
            val count = reader.getNumImages(true)
            val images = ArrayList<ImageBitmap>(count)
            val delays = ArrayList<Long>(count)

            repeat(count) { index ->
                images += reader.read(index).toComposeImageBitmap()
                delays += gifDelayMs(reader.getImageMetadata(index))
            }

            reader.dispose()
            GifAnimation(images, delays)
        }
    } finally {
        connection.disconnect()
    }
}

/** GIF graphic-control extension stores the delay in hundredths of a second. */
private fun gifDelayMs(metadata: javax.imageio.metadata.IIOMetadata): Long {
    val root = metadata.getAsTree("javax_imageio_gif_image_1.0") as? IIOMetadataNode
    val control = root?.childNodes?.let { nodes ->
        (0 until nodes.length)
            .map { nodes.item(it) as? IIOMetadataNode }
            .firstOrNull { it?.nodeName == "GraphicControlExtension" }
    }

    val hundredths = control?.getAttribute("delayTime")?.toLongOrNull() ?: 10L
    return (hundredths * 10L).coerceIn(20L, 1_000L)
}

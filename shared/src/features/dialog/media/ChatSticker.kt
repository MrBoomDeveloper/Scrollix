package com.mrboomdev.scrollix.features.dialog.media

import com.mrboomdev.scrollix.data.model.DialogFolderEmoji
import com.mrboomdev.scrollix.data.model.DialogFolderEmojiFormat
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageStickerFormat
import com.mrboomdev.scrollix.data.provider.MediaSession
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.features.home.FolderEmojiImage
import com.mrboomdev.scrollix.features.home.WebmSticker
import com.mrboomdev.scrollix.fetchUrlBytes
import com.mrboomdev.scrollix.ui.components.decodeImageBitmap

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.github.alexzhirkevich.compottie.Compottie
import io.github.alexzhirkevich.compottie.LottieCompositionSpec
import io.github.alexzhirkevich.compottie.rememberLottieComposition
import io.github.alexzhirkevich.compottie.rememberLottiePainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val StickerSize = 200.dp
private val StickerMaxSize = 260.dp

@Composable
internal fun ChatSticker(
    media: MessageMedia,
    session: MediaSession?,
    onClick: (() -> Unit)? = null
) {
    val settings by AppSettingsStore.state.collectAsState()
    val scale = settings.stickerScale.coerceIn(0.5f, 1.5f)
    val fileId = media.stickerFileId
    var data by remember(fileId, session) { mutableStateOf<ByteArray?>(null) }
    var isLoading by remember(fileId, session) { mutableStateOf(fileId != null) }
    var bitmap by remember(fileId) { mutableStateOf<ImageBitmap?>(null) }
    // MAX ships most stickers as Lottie animations; the static image only
    // shows the first frame, so the animation is fetched separately.
    var lottieJson by remember(media.lottieUrl) { mutableStateOf<String?>(null) }

    LaunchedEffect(media.lottieUrl) {
        lottieJson = media.lottieUrl?.let { url ->
            withContext(Dispatchers.IO) { fetchUrlBytes(url) }
                ?.decodeToString()
                ?.takeIf { json -> json.trimStart().startsWith("{") }
        }
    }

    LaunchedEffect(fileId, session) {
        data = session?.loadMediaBytes(
            fileId = fileId,
            uniqueId = media.stickerUniqueId ?: media.fileUniqueId
        )
        isLoading = false
    }

    LaunchedEffect(data, media.stickerFormat) {
        val bytes = data

        bitmap = if (
            bytes != null &&
            media.stickerFormat == MessageStickerFormat.Webp
        ) {
            withContext(Dispatchers.Default) {
                decodeImageBitmap(bytes)
            }
        } else {
            null
        }
    }

    val decoded = bitmap
    val animationData = data
    // The dimensions that come with the message are stable. Letting the
    // decoded bitmap redefine the ratio would resize the item (and shift
    // every message below it) as soon as the sticker finishes loading.
    val aspectRatio = when {
        media.width > 0 && media.height > 0 -> media.width.toFloat() / media.height
        decoded != null && decoded.height > 0 -> decoded.width.toFloat() / decoded.height
        else -> 1f
    }
    // Keep the box at the sticker's own aspect ratio: capping the width
    // without shrinking the height would squish landscape WebM stickers.
    val preferredWidth = (StickerSize * scale * aspectRatio)
        .coerceAtMost(StickerMaxSize * scale)

    val emoji = remember(
        fileId,
        data,
        media.minithumbnail,
        media.stickerFormat,
        media.needsRepainting
    ) {
        DialogFolderEmoji(
            customEmojiId = fileId?.toLong() ?: 0L,
            offset = 0,
            length = 0,
            fallback = "🙂",
            needsRepainting = media.needsRepainting,
            format = when (media.stickerFormat) {
                MessageStickerFormat.Tgs -> DialogFolderEmojiFormat.Tgs
                MessageStickerFormat.Webm -> DialogFolderEmojiFormat.Webm
                MessageStickerFormat.Webp -> DialogFolderEmojiFormat.Webp
            },
            thumbnail = media.minithumbnail,
            data = data
        )
    }

    // Nothing is drawn in place of the sticker while it loads; the sticker
    // itself fades in once its bytes (or preview) are available.
    val lottieAnimation = lottieJson

    val contentAlpha by animateFloatAsState(
        targetValue = if (data != null || media.minithumbnail != null) 1f else 0f,
        animationSpec = tween(durationMillis = 160),
        label = "stickerFadeIn"
    )

    // A sticker may never be wider than the space it is drawn in. A fixed
    // width overflowed a narrow chat bubble, which both cropped the artwork
    // and made it look shifted away from its own side.
    BoxWithConstraints {
        val width = preferredWidth.coerceAtMost(maxWidth)
        val height = if (aspectRatio > 0f) width / aspectRatio else width

        Box(
            modifier = Modifier
                .size(width, height)
                .then(
                    if (onClick != null) {
                        Modifier.clickable(onClick = onClick)
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            when {
                lottieAnimation != null -> LottieSticker(
                    json = lottieAnimation,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(contentAlpha)
                )

                decoded != null -> Image(
                    bitmap = decoded,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(contentAlpha),
                    contentScale = ContentScale.Fit
                )

                media.stickerFormat == MessageStickerFormat.Webm && animationData != null -> {
                    WebmSticker(
                        stickerId = fileId?.toLong() ?: 0L,
                        data = animationData,
                        width = width,
                        height = height,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(contentAlpha)
                    ) {
                        // An empty fallback: no emoji placeholder, just the
                        // blank reserved space until the animation is ready.
                    }
                }

                data != null || media.minithumbnail != null -> FolderEmojiImage(
                    emoji = emoji,
                    animate = true,
                    size = height,
                    color = Color.Unspecified,
                    contentModifier = Modifier
                        .fillMaxSize()
                        .alpha(contentAlpha),
                    showFallback = false
                )

                // While the bytes are on their way the reserved space stays
                // empty; the sticker itself fades in when it arrives.
                isLoading -> Unit

                else -> Text(
                    text = "Sticker",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }
    }
}

@Composable
private fun LottieSticker(
    json: String,
    modifier: Modifier
) {
    val compositionResult = rememberLottieComposition(json) {
        LottieCompositionSpec.JsonString(json)
    }
    val composition = compositionResult.value ?: return
    val painter = rememberLottiePainter(
        composition = composition,
        iterations = Compottie.IterateForever
    )

    Image(
        painter = painter,
        contentDescription = null,
        modifier = modifier,
        contentScale = ContentScale.Fit
    )
}

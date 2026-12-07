package com.mrboomdev.scrollix.features.dialog.media

import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.provider.MediaSession
import com.mrboomdev.scrollix.features.dialog.message.layoutMediaGroup
import com.mrboomdev.scrollix.ui.components.BytesImage
import com.mrboomdev.scrollix.ui.components.MediaImage
import com.mrboomdev.scrollix.ui.components.MediaLoadingIndicator

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val GallerySpacing = 2.dp

/** Bubble width a media group may take, like Telegram's photo bubble. */
private val GalleryMaxWidth = 320.dp

/**
 * The grid of an album message. Rows and tile sizes come from the source
 * aspect ratios through [layoutMediaGroup], so a group of three or four photos
 * keeps readable proportions instead of being cropped into squares, and the
 * whole grid has a fixed height before any bytes are decoded.
 */
@Composable
internal fun MessageGallery(
    media: List<MessageMedia>,
    session: MediaSession?,
    onOpen: (Int) -> Unit
) {
    val ratios = remember(media) { media.map(::mediaAspectRatio) }

    // An album may take at most half of the application window, whatever the
    // source aspect ratio is. The previous fixed 300 dp cap was shorter than
    // a landscape photo on a phone and left most of the artwork cropped away.
    val density = LocalDensity.current
    val windowHeight = with(density) {
        LocalWindowInfo.current.containerSize.height.toDp()
    }
    val albumMaxHeight = (windowHeight / 2).coerceAtLeast(160.dp)

    BoxWithConstraints(
        modifier = Modifier
            .widthIn(max = GalleryMaxWidth)
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
    ) {
        val rows = remember(ratios, maxWidth) {
            layoutMediaGroup(
                ratios = ratios,
                availableWidth = maxWidth.coerceAtMost(GalleryMaxWidth),
                gap = GallerySpacing,
                maxHeight = albumMaxHeight
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(GallerySpacing)) {
            rows.forEach { row ->
                Row(
                    // Rows share the bubble width, so the single photo of
                    // the last row can be centered inside it.
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(
                        GallerySpacing,
                        // A group of three ends with a single photo of the
                        // upper row's height; it sits centered like in
                        // Telegram instead of hugging the left edge.
                        if (row.tiles.size == 1) {
                            Alignment.CenterHorizontally
                        } else {
                            Alignment.Start
                        }
                    )
                ) {
                    row.tiles.forEach { tile ->
                        val item = media.getOrNull(tile.index) ?: return@forEach

                        GalleryTile(
                            modifier = Modifier.size(tile.width, tile.height),
                            media = item,
                            session = session,
                            onClick = { onOpen(tile.index) }
                        )
                    }
                }
            }
        }
    }
}

/**
 * The ratio the layout is built from. Dimensions that arrive with the message
 * are stable; a decoded preview can be cropped, so it is never used here.
 */
private fun mediaAspectRatio(media: MessageMedia): Float {
    return if (media.width > 0 && media.height > 0) {
        media.width.toFloat() / media.height
    } else {
        1f
    }
}

@Composable
private fun GalleryTile(
    media: MessageMedia,
    session: MediaSession?,
    modifier: Modifier,
    onClick: () -> Unit
) {
    // A minithumbnail is a fresh byte array on every mapping of the message, and
    // byte arrays compare by identity: keying on it reset the state whenever the
    // window was rebuilt and made every picture flash blurred again. The content
    // hash identifies the thumbnail without depending on the instance.
    val thumbnailKey = media.minithumbnail?.let { bytes ->
        bytes.size to bytes.contentHashCode()
    }

    var loaded by remember(media.previewFileId, thumbnailKey, media.fileId, session) {
        mutableStateOf(false)
    }
    var failed by remember(media.previewFileId, thumbnailKey, media.fileId, session) {
        mutableStateOf(false)
    }
    var revealed by remember(media.fileId, media.fileUniqueId) {
        mutableStateOf(!media.isSpoiler)
    }

    val fileId = media.previewFileId ?: media.fileId
    val uniqueId = media.previewUniqueId ?: media.fileUniqueId

    val isVideo = media.kind == MessageMediaKind.Video ||
        media.kind == MessageMediaKind.Animation ||
        media.kind == MessageMediaKind.VideoNote

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable {
                if (!revealed) revealed = true else onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        media.minithumbnail?.let { bytes ->
            BytesImage(
                bytes = bytes,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .loadingBlur(!loaded)
                    .mediaSpoilerBlur(!revealed, radius = 18.dp),
                contentScale = ContentScale.Crop
            )
        }

        if (fileId != null || uniqueId != null) {
            MediaImage(
                session = session,
                fileId = fileId,
                uniqueId = uniqueId,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .loadingBlur(!loaded)
                    .mediaSpoilerBlur(!revealed, radius = 18.dp),
                contentScale = ContentScale.Crop,
                onLoading = { loaded = false },
                onSuccess = { loaded = true },
                onError = { failed = true }
            )
        }

        if (!revealed) {
            SpoilerOverlay(onReveal = { revealed = true })
        }

        // The minithumbnail already covers the tile, so a spinner over it
        // would claim the picture is still missing after it is visible.
        if (!loaded && !failed && media.minithumbnail == null) {
            MediaLoadingIndicator(size = 22.dp)
        }

        if (isVideo && revealed) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "▶",
                    color = Color.White,
                    fontSize = 12.sp
                )
            }
        }
    }
}

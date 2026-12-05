package com.mrboomdev.scrollix.features.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mrboomdev.scrollix.data.model.FeedMedia
import com.mrboomdev.scrollix.data.model.FeedMediaKind
import com.mrboomdev.scrollix.ui.icons.play_arrow_icon

/** How wide one card of the carousel is; the peek shows that more exists. */
private val CarouselItemWidth = 300.dp

/**
 * The attachments of a feed card.
 *
 * Several attachments scroll as a Material 3 carousel, so a gallery of twenty
 * images is browsable from the feed instead of only its first picture, while a
 * single attachment keeps the shape its provider reported. A tap hands the
 * attachment to [FeedMediaViewer], which opens it fullscreen.
 */
@Composable
internal fun FeedPostMedia(
    media: List<FeedMedia>,
    /** Opening is a tap target of the card itself, so it is optional. */
    onOpenMedia: ((index: Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (media.isEmpty()) return

    val open: ((Int) -> Unit)? = onOpenMedia?.let { callback ->
        { index -> callback(index) }
    }

    if (media.size == 1) {
        val single = media.first()

        FeedMediaContent(
            media = single,
            modifier = modifier
                .fillMaxWidth()
                .aspectRatio(single.aspectRatio())
                .clip(MaterialTheme.shapes.large)
                .then(if (open != null) Modifier.clickable { open(0) } else Modifier)
        )

        return
    }

    BoxWithConstraints(modifier = modifier) {
        // A carousel needs an explicit height: an unbounded one measured to
        // zero, which is why a post with several attachments drew nothing.
        val height = (maxWidth / media.first().aspectRatio()).coerceIn(
            minimumValue = 160.dp,
            maximumValue = 420.dp
        )

        FeedMediaCarousel(
            media = media,
            height = height,
            onOpen = open
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedMediaCarousel(
    media: List<FeedMedia>,
    height: androidx.compose.ui.unit.Dp,
    onOpen: ((Int) -> Unit)?
) {
    val state = rememberCarouselState { media.size }

    HorizontalMultiBrowseCarousel(
        state = state,
        modifier = Modifier
            .fillMaxWidth()
            .height(height),
        preferredItemWidth = CarouselItemWidth,
        itemSpacing = 6.dp
    ) { index ->
        val item = media[index]

        FeedMediaContent(
            media = item,
            modifier = Modifier
                .fillMaxSize()
                .clip(MaterialTheme.shapes.large)
                .then(if (onOpen != null) Modifier.clickable { onOpen(index) } else Modifier)
        )
    }
}

/** One attachment, drawn as a still. Video playback belongs to the viewer. */
@Composable
private fun FeedMediaContent(
    media: FeedMedia,
    modifier: Modifier = Modifier
) {
    val still = when (media.kind) {
        FeedMediaKind.Video -> media.thumbnailUrl ?: media.url
        FeedMediaKind.Gif -> media.thumbnailUrl ?: media.url
        FeedMediaKind.Photo -> media.url
    }

    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainer),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            modifier = Modifier.fillMaxSize(),
            model = still,
            contentDescription = null,
            contentScale = ContentScale.Crop
        )

        if (media.kind != FeedMediaKind.Photo) {
            // The badge says the card plays before it is opened, and it keeps
            // an animated attachment identifiable from a plain photo.
            PlayBadge()
        }
    }
}

@Composable
internal fun PlayBadge(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.55f)
    ) {
        Icon(
            modifier = Modifier
                .padding(10.dp)
                .size(28.dp),
            tint = Color.White,
            imageVector = play_arrow_icon,
            contentDescription = "Play"
        )
    }
}

/** Card shape of an attachment, clamped so one odd asset cannot break it. */
internal fun FeedMedia.aspectRatio(): Float {
    if (width <= 0 || height <= 0) return 16f / 9f
    return (width.toFloat() / height.toFloat()).coerceIn(0.75f, 1.9f)
}

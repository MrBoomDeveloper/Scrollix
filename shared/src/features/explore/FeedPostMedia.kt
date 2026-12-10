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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.mrboomdev.scrollix.data.model.FeedMedia
import com.mrboomdev.scrollix.data.model.FeedMediaKind
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.platform.media.createVideoPlayer
import com.mrboomdev.scrollix.ui.components.VideoRenderSurface
import com.mrboomdev.scrollix.ui.icons.play_arrow_icon

/** How wide one card of the carousel is; the peek shows that more exists. */
private val CarouselItemWidth = 300.dp

/** Heavy enough that a still gives nothing away at a glance. */
private val NsfwBlurRadius = 32.dp

/**
 * The attachments of a feed card.
 *
 * Several attachments scroll as a Material 3 carousel, so a gallery of twenty
 * images is browsable from the feed instead of only its first picture, while a
 * single attachment keeps the shape its provider reported. A tap hands the
 * attachment to [FeedMediaViewer], which opens it fullscreen.
 *
 * An adult post is drawn like any other but blurred: the first tap only
 * reveals it, and opening the viewer is the second tap. Hiding its media
 * entirely used to make an NSFW post look empty and left every Redgifs clip
 * unresolved.
 */
@Composable
internal fun FeedPostMedia(
    media: List<FeedMedia>,
    /** Opening is a tap target of the card itself, so it is optional. */
    onOpenMedia: ((index: Int) -> Unit)? = null,
    isNsfw: Boolean = false,
    modifier: Modifier = Modifier
) {
    if (media.isEmpty()) return

    val settings by AppSettingsStore.state.collectAsState()
    val shouldBlur = isNsfw && settings.blurNsfwMedia
    var revealed by remember(media, shouldBlur) { mutableStateOf(!shouldBlur) }

    val open: ((Int) -> Unit)? = if (revealed) {
        onOpenMedia?.let { callback -> { index -> callback(index) } }
    } else {
        null
    }

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .blur(if (revealed) 0.dp else NsfwBlurRadius)
        ) {
            FeedPostMediaContent(
                media = media,
                onOpen = open,
                autoplay = settings.autoplayFeedMedia,
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (!revealed) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clickable(onClickLabel = "Reveal adult media") {
                        revealed = true
                    },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = Color.Black.copy(alpha = 0.65f)
                ) {
                    Text(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        text = "NSFW — tap to view",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun FeedPostMediaContent(
    media: List<FeedMedia>,
    onOpen: ((Int) -> Unit)?,
    autoplay: Boolean,
    modifier: Modifier = Modifier
) {
    if (media.size == 1) {
        val single = media.first()

        FeedMediaContent(
            media = single,
            // A single attachment is the post's whole media block, so it is
            // fitted instead of cropped: the card shows all of it.
            contentScale = ContentScale.Fit,
            autoplay = autoplay,
            modifier = modifier
                .aspectRatio(single.aspectRatio())
                .clip(MaterialTheme.shapes.large)
                .then(if (onOpen != null) Modifier.clickable { onOpen(0) } else Modifier)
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
            autoplay = autoplay,
            onOpen = onOpen
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeedMediaCarousel(
    media: List<FeedMedia>,
    height: androidx.compose.ui.unit.Dp,
    autoplay: Boolean,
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
            // Only the page the carousel rests on plays; the neighbours stay
            // stills so two players never compete for audio and bandwidth.
            autoplay = autoplay && state.currentItem == index,
            modifier = Modifier
                .fillMaxSize()
                .clip(MaterialTheme.shapes.large)
                .then(if (onOpen != null) Modifier.clickable { onOpen(index) } else Modifier)
        )
    }
}

/** One attachment, drawn as a still or played inline when allowed. */
@Composable
private fun FeedMediaContent(
    media: FeedMedia,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    autoplay: Boolean = false
) {
    val still = when (media.kind) {
        FeedMediaKind.Video -> media.thumbnailUrl ?: media.url
        FeedMediaKind.Gif -> media.thumbnailUrl ?: media.url
        FeedMediaKind.Photo -> media.url
    }

    // Muted autoplay also covers a video whose post carries only the direct
    // file: the player falls back to that URL when the stream is rejected.
    val canPlayInline = autoplay &&
        media.kind != FeedMediaKind.Photo &&
        !(media.streamUrl ?: media.url).isNullOrBlank()

    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainer),
        contentAlignment = Alignment.Center
    ) {
        if (canPlayInline) {
            FeedInlineVideo(media = media)
        } else if (media.kind == FeedMediaKind.Gif) {
            // A gallery GIF has no video rendition, and Coil's animated decoder
            // is Android-only. The actual draws the frames on desktop too.
            AnimatedNetworkImage(
                url = media.url,
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            FeedMediaImage(
                modifier = Modifier.fillMaxSize(),
                model = still,
                contentScale = contentScale
            )

            if (media.kind != FeedMediaKind.Photo) {
                // The badge says the card plays before it is opened, and it
                // keeps an animated attachment identifiable from a plain photo.
                PlayBadge()
            }
        }
    }
}

/**
 * The inline player of a feed card. It starts muted as soon as the card is on
 * screen; opening the viewer is still what unmutes and gives full controls.
 */
@Composable
private fun FeedInlineVideo(media: FeedMedia) {
    val url = media.streamUrl ?: return
    val player = remember(url) { createVideoPlayer() }
    var isPlaying by remember(url) { mutableStateOf(false) }

    DisposableEffect(player) {
        onDispose { player.stop() }
    }

    LaunchedEffect(url) {
        player.setMuted(true)
        isPlaying = runCatching {
            player.loadUrl(url, autoPlay = true)
        }.getOrDefault(false)

        // A manifest can be rejected by a CDN while the progressive file next
        // to it still plays. Try the post's direct URL before falling back to
        // a still image.
        if (!isPlaying && media.url != url) {
            isPlaying = runCatching {
                player.loadUrl(media.url, autoPlay = true)
            }.getOrDefault(false)
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (isPlaying) {
            VideoRenderSurface(player, Modifier.fillMaxSize())
        } else {
            FeedMediaImage(
                modifier = Modifier.fillMaxSize(),
                model = media.thumbnailUrl ?: media.url,
                contentScale = ContentScale.Crop
            )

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

/**
 * A feed picture with a spinner until the bitmap is on screen. Explore used
 * to draw an empty block while a large photo was downloading, which read as a
 * broken post.
 */
@Composable
private fun FeedMediaImage(
    model: Any?,
    contentScale: ContentScale,
    modifier: Modifier = Modifier
) {
    var loaded by remember(model) { mutableStateOf(false) }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        AsyncImage(
            modifier = Modifier.fillMaxSize(),
            model = model,
            contentDescription = null,
            contentScale = contentScale,
            onState = { state ->
                loaded = state is AsyncImagePainter.State.Success ||
                    state is AsyncImagePainter.State.Error
            }
        )

        if (!loaded) {
            CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                strokeWidth = 2.dp
            )
        }
    }
}

/** One animated GIF, played where Coil cannot decode it (desktop JVM). */
@Composable
internal expect fun AnimatedNetworkImage(
    url: String,
    contentDescription: String?,
    contentScale: ContentScale,
    modifier: Modifier
)

/** Card shape of an attachment, clamped so one odd asset cannot break it. */
internal fun FeedMedia.aspectRatio(): Float {
    if (width <= 0 || height <= 0) return 16f / 9f
    return (width.toFloat() / height.toFloat()).coerceIn(0.75f, 1.9f)
}

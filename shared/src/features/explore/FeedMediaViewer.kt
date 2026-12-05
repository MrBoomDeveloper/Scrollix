package com.mrboomdev.scrollix.features.explore

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.mrboomdev.scrollix.data.model.FeedMedia
import com.mrboomdev.scrollix.data.model.FeedMediaKind
import com.mrboomdev.scrollix.platform.PlatformBackHandler
import com.mrboomdev.scrollix.platform.media.createVideoPlayer
import com.mrboomdev.scrollix.ui.components.VideoRenderSurface
import com.mrboomdev.scrollix.ui.components.clampZoomOffset
import com.mrboomdev.scrollix.ui.icons.close_icon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * One post's attachments as a fullscreen viewer.
 *
 * Feed attachments are links, not provider files, so they cannot go through
 * [com.mrboomdev.scrollix.ui.components.MediaViewer]. The viewer is an overlay
 * instead of a route for the same reason it is in a chat: back closes it and
 * must not pop the feed behind it.
 */
object FeedMediaViewer {
    data class Request(
        val media: List<FeedMedia>,
        val index: Int,
        /** Bytes of a video attachment; null when the post cannot play. */
        val loadVideo: (suspend (FeedMedia) -> ByteArray?)? = null,
        val caption: String = ""
    )

    private val _request = MutableStateFlow<Request?>(null)
    val request: StateFlow<Request?> = _request.asStateFlow()

    fun show(
        media: List<FeedMedia>,
        index: Int = 0,
        loadVideo: (suspend (FeedMedia) -> ByteArray?)? = null,
        caption: String = ""
    ) {
        if (media.isEmpty()) return

        _request.value = Request(
            media = media,
            index = index.coerceIn(0, media.lastIndex),
            loadVideo = loadVideo,
            caption = caption
        )
    }

    fun close() {
        _request.value = null
    }

    val isShowing: Boolean
        get() = _request.value != null
}

@Composable
fun FeedMediaViewerOverlay() {
    val current by FeedMediaViewer.request.collectAsState()
    val request = current ?: return

    PlatformBackHandler(enabled = true, onBack = FeedMediaViewer::close)

    val pagerState = rememberPagerState(
        initialPage = request.index.coerceIn(0, request.media.lastIndex),
        pageCount = { request.media.size }
    )
    val page = pagerState.currentPage.coerceIn(0, request.media.lastIndex)
    var isZoomed by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState.currentPage) {
        isZoomed = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.96f))
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            // A zoomed photo pans instead of paging, the same rule the chat
            // gallery follows.
            userScrollEnabled = !isZoomed
        ) { index ->
            val media = request.media[index]

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 56.dp, bottom = 72.dp),
                contentAlignment = Alignment.Center
            ) {
                if (media.kind == FeedMediaKind.Video) {
                    FeedFullscreenVideo(
                        media = media,
                        loadVideo = request.loadVideo,
                        active = index == page
                    )
                } else {
                    FeedFullscreenImage(
                        media = media,
                        onZoomChange = { zoomed -> if (index == page) isZoomed = zoomed }
                    )
                }
            }
        }

        Text(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(16.dp),
            text = "${page + 1} / ${request.media.size}",
            color = Color.White,
            fontSize = 14.sp
        )

        IconButton(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
            onClick = FeedMediaViewer::close
        ) {
            Icon(
                tint = Color.White,
                imageVector = close_icon,
                contentDescription = "Close"
            )
        }

        request.caption.takeIf { it.isNotBlank() }?.let { caption ->
            Text(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 20.dp),
                text = caption,
                color = Color.White,
                maxLines = 4,
                style = MaterialTheme.typography.bodyMedium
            )
        }

        if (request.media.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                repeat(request.media.size) { index ->
                    Box(
                        modifier = Modifier
                            .size(if (index == page) 7.dp else 5.dp)
                            .background(
                                color = if (index == page) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.White.copy(alpha = 0.4f)
                                },
                                shape = androidx.compose.foundation.shape.CircleShape
                            )
                    )
                }
            }
        }
    }
}

/** A fullscreen photo: pinch to zoom, drag while zoomed, double tap to toggle. */
@Composable
private fun FeedFullscreenImage(
    media: FeedMedia,
    onZoomChange: (Boolean) -> Unit
) {
    var scale by remember(media.url) { mutableFloatStateOf(1f) }
    var offset by remember(media.url) { mutableStateOf(Offset.Zero) }
    var container by remember { mutableStateOf(IntSize.Zero) }

    fun clamp(target: Offset, value: Float): Offset = clampZoomOffset(
        target = target,
        scale = value,
        containerWidth = container.width,
        containerHeight = container.height
    )

    val transformState = rememberTransformableState { zoomChange, panChange, _ ->
        val next = (scale * zoomChange).coerceIn(MinZoom, MaxZoom)

        scale = next
        offset = if (next <= MinZoom) Offset.Zero else clamp(offset + panChange, next)
        onZoomChange(next > MinZoom)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size -> container = size }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            }
            .transformable(
                state = transformState,
                canPan = { scale > MinZoom },
                lockRotationOnZoomPan = true
            )
            .pointerInput(media.url) {
                detectTapGestures(
                    onDoubleTap = { position ->
                        if (scale > MinZoom) {
                            scale = MinZoom
                            offset = Offset.Zero
                            onZoomChange(false)
                        } else {
                            val focus = Offset(
                                x = (container.width / 2f - position.x) * (DoubleTapZoom - 1f),
                                y = (container.height / 2f - position.y) * (DoubleTapZoom - 1f)
                            )

                            scale = DoubleTapZoom
                            offset = clamp(focus, DoubleTapZoom)
                            onZoomChange(true)
                        }
                    }
                )
            }
    ) {
        AsyncImage(
            modifier = Modifier.fillMaxSize(),
            model = media.url,
            contentDescription = null,
            contentScale = ContentScale.Fit
        )
    }
}

/**
 * A feed video, played fullscreen. The bytes are requested as soon as the page
 * is shown, because opening the viewer is already the intent to watch.
 */
@Composable
private fun FeedFullscreenVideo(
    media: FeedMedia,
    loadVideo: (suspend (FeedMedia) -> ByteArray?)?,
    active: Boolean
) {
    val player = remember(media.url) { createVideoPlayer() }
    val state by player.state.collectAsState()

    var isLoading by remember(media.url) { mutableStateOf(loadVideo != null) }
    var failed by remember(media.url) { mutableStateOf(false) }

    DisposableEffect(player) {
        onDispose { player.stop() }
    }

    LaunchedEffect(media.url, media.streamUrl, active) {
        if (!active) {
            player.pause()
            return@LaunchedEffect
        }

        if (!isLoading) {
            player.play()
            return@LaunchedEffect
        }

        // A manifest is played straight away, with its audio track and
        // without a download. Only a platform that cannot open a stream falls
        // back to fetching the whole file.
        val stream = media.streamUrl

        if (stream != null && runCatching {
                player.loadUrl(stream, autoPlay = true)
            }.getOrDefault(false)
        ) {
            failed = false
            isLoading = false
            return@LaunchedEffect
        }

        val bytes = loadVideo?.invoke(media)

        if (bytes == null) {
            isLoading = false
            failed = true
            return@LaunchedEffect
        }

        failed = !player.load(bytes, autoPlay = true)
        isLoading = false
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (!failed) {
            VideoRenderSurface(player, Modifier.fillMaxSize())
        }

        when {
            isLoading -> CircularProgressIndicator(
                modifier = Modifier.size(32.dp),
                strokeWidth = 2.dp
            )

            failed -> Text(
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                text = "Can't play this video"
            )

            !state.isPlaying -> PlayBadge(
                modifier = Modifier.clickable(
                    onClickLabel = "Play",
                    onClick = { player.play() }
                )
            )
        }

        if (!isLoading && !failed && state.isPlaying) {
            // Any tap pauses, so the video does not have to be closed to stop
            // its sound.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        onClickLabel = "Pause",
                        onClick = { player.pause() }
                    )
            )
        }
    }
}

private const val MinZoom = 1f
private const val MaxZoom = 5f
private const val DoubleTapZoom = 2.5f

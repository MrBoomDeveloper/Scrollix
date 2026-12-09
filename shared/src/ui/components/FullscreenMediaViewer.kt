package com.mrboomdev.scrollix.ui.components

import com.mrboomdev.scrollix.clickableNoIndication
import com.mrboomdev.scrollix.data.storage.saveFileToDevice
import com.mrboomdev.scrollix.platform.PlatformBackHandler
import com.mrboomdev.scrollix.platform.clipboard.copyImageToClipboard
import com.mrboomdev.scrollix.ui.icons.close_icon
import com.mrboomdev.scrollix.ui.notice.NoticeCenter

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * One attachment a [FullscreenMediaViewer] can show.
 *
 * The viewer owns the chrome — paging, zoom, the counter, the caption and the
 * download — while the caller supplies what the page draws. That is what lets a
 * chat photo, a feed picture and a profile avatar share one viewer while each
 * still loads its own bytes.
 */
data class FullscreenMediaEntry(
    /** A page that plays instead of zooming: taps belong to the player. */
    val isVideo: Boolean = false,
    val caption: String = "",
    /** Draws the page; [active] is true for the page on screen. */
    val content: @Composable (modifier: Modifier, active: Boolean) -> Unit,
    /**
     * Draws the small tile of the thumbnail strip. Entries without one keep
     * the strip hidden, so a viewer with a single attachment stays clean.
     */
    val thumbnail: (@Composable (modifier: Modifier) -> Unit)? = null,
    /** Loads the bytes the Download action saves; null hides the action. */
    val saveBytes: (suspend () -> ByteArray?)? = null,
    val saveName: String = "media"
)

/**
 * The one fullscreen media viewer of the app.
 *
 * It is an overlay instead of a route: back closes it and must not pop the chat
 * or the feed behind it. Chat media, Explore media and profile avatars all
 * reach it through their own small adapters.
 */
object FullscreenMediaViewer {
    data class Request(
        val entries: List<FullscreenMediaEntry>,
        val index: Int
    )

    private val _request = MutableStateFlow<Request?>(null)
    val request: StateFlow<Request?> = _request.asStateFlow()

    fun show(entries: List<FullscreenMediaEntry>, index: Int = 0) {
        if (entries.isEmpty()) return

        _request.value = Request(
            entries = entries,
            index = index.coerceIn(0, entries.lastIndex)
        )
    }

    fun close() {
        _request.value = null
    }

    val isShowing: Boolean
        get() = _request.value != null
}

@Composable
fun FullscreenMediaViewerHost() {
    val current by FullscreenMediaViewer.request.collectAsState()
    val request = current ?: return

    PlatformBackHandler(enabled = true, onBack = FullscreenMediaViewer::close)

    val pagerState = rememberPagerState(
        initialPage = request.index.coerceIn(0, request.entries.lastIndex),
        pageCount = { request.entries.size }
    )
    val page = pagerState.currentPage.coerceIn(0, request.entries.lastIndex)
    val entry = request.entries[page]

    // While the photo is zoomed, a horizontal drag pans it instead of paging.
    var isZoomed by remember { mutableStateOf(false) }
    var isSaving by remember(entry) { mutableStateOf(false) }
    var saved by remember(entry) { mutableStateOf(false) }
    var isCopying by remember(entry) { mutableStateOf(false) }
    var copied by remember(entry) { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    // A strip of every attachment, like the chat gallery always had. It is
    // drawn only when the entries can draw their own tiles.
    val hasThumbnails = request.entries.any { item -> item.thumbnail != null }
    val stripState = rememberLazyListState()

    LaunchedEffect(pagerState.currentPage) {
        isZoomed = false
    }

    LaunchedEffect(page, hasThumbnails) {
        if (hasThumbnails) stripState.animateScrollToItem(page)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.96f))
            .clickableNoIndication(onClick = FullscreenMediaViewer::close)
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            userScrollEnabled = !isZoomed
        ) { index ->
            val item = request.entries[index]

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 64.dp, bottom = if (hasThumbnails) 104.dp else 96.dp),
                contentAlignment = Alignment.Center
            ) {
                if (item.isVideo) {
                    item.content(Modifier.fillMaxSize(), index == page)
                } else {
                    ZoomableMediaPage(
                        entry = item,
                        active = index == page,
                        onZoomChange = { zoomed ->
                            // Only the visible page may block paging.
                            if (index == page) isZoomed = zoomed
                        }
                    )
                }
            }
        }

        Text(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(16.dp),
            text = "${page + 1} / ${request.entries.size}",
            color = Color.White,
            fontSize = 14.sp
        )

        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            entry.saveBytes?.let { loadBytes ->
                if (!entry.isVideo) {
                    TextButton(
                        enabled = !isCopying && !isSaving,
                        onClick = {
                            scope.launch {
                                isCopying = true

                                val bytes = loadBytes()
                                val success = bytes != null && copyImageToClipboard(bytes)

                                copied = success
                                isCopying = false

                                if (success) {
                                    NoticeCenter.info("Image copied to the clipboard")
                                } else {
                                    NoticeCenter.error("Could not copy the image")
                                }
                            }
                        }
                    ) {
                        Text(
                            color = Color.White,
                            text = when {
                                isCopying -> "Copying…"
                                copied -> "Copied"
                                else -> "Copy"
                            }
                        )
                    }
                }

                TextButton(
                    enabled = !isSaving && !isCopying,
                    onClick = {
                        scope.launch {
                            isSaving = true

                            val bytes = loadBytes()

                            saved = bytes != null && saveFileToDevice(
                                fileName = entry.saveName,
                                bytes = bytes
                            ) != null

                            isSaving = false
                        }
                    }
                ) {
                    Text(
                        color = Color.White,
                        text = when {
                            isSaving -> "Saving…"
                            saved -> "Saved"
                            else -> "Download"
                        }
                    )
                }
            }

            IconButton(onClick = FullscreenMediaViewer::close) {
                Icon(
                    tint = Color.White,
                    imageVector = close_icon,
                    contentDescription = "Close"
                )
            }
        }

        // The sides page as well, which is what a mouse expects on desktop.
        if (request.entries.size > 1) {
            if (page > 0) {
                PageArrow(text = "‹", alignment = Alignment.CenterStart) {
                    scope.launch { pagerState.animateScrollToPage(page - 1) }
                }
            }

            if (page < request.entries.lastIndex) {
                PageArrow(text = "›", alignment = Alignment.CenterEnd) {
                    scope.launch { pagerState.animateScrollToPage(page + 1) }
                }
            }
        }

        // Drawn on a scrim so it stays readable over bright pictures.
        if (entry.caption.isNotBlank()) {
            Text(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        bottom = if (hasThumbnails) 96.dp else 40.dp
                    )
                    .background(
                        color = Color.Black.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                text = entry.caption,
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 4
            )
        }

        if (hasThumbnails) {
            LazyRow(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.35f))
                    .padding(vertical = 10.dp),
                state = stripState,
                contentPadding = PaddingValues(horizontal = 12.dp),
                // A strip that fits is centered instead of hugging the left
                // edge; a longer one still scrolls from the start.
                horizontalArrangement = Arrangement.spacedBy(
                    8.dp,
                    Alignment.CenterHorizontally
                )
            ) {
                itemsIndexed(request.entries) { index, item ->
                    MediaThumbnailTile(
                        thumbnail = item.thumbnail,
                        isVideo = item.isVideo,
                        isSelected = index == page,
                        onClick = {
                            scope.launch { pagerState.animateScrollToPage(index) }
                        }
                    )
                }
            }
        } else if (request.entries.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                repeat(request.entries.size) { index ->
                    Box(
                        modifier = Modifier
                            .size(if (index == page) 7.dp else 5.dp)
                            .background(
                                color = if (index == page) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.White.copy(alpha = 0.4f)
                                },
                                shape = CircleShape
                            )
                    )
                }
            }
        }
    }
}

/** One tile of the thumbnail strip. */
@Composable
private fun MediaThumbnailTile(
    thumbnail: (@Composable (Modifier) -> Unit)?,
    isVideo: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(54.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.45f))
            .then(
                if (isSelected) {
                    Modifier.border(
                        width = 2.dp,
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(6.dp)
                    )
                } else {
                    Modifier
                }
            )
            .clickable(
                onClickLabel = "Show attachment",
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        thumbnail?.invoke(Modifier.fillMaxSize())

        if (isVideo) {
            Text(
                text = "▶",
                color = Color.White,
                fontSize = 14.sp
            )
        }
    }
}

@Composable
private fun BoxScope.PageArrow(
    text: String,
    alignment: Alignment,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .align(alignment)
            .padding(12.dp)
            .size(42.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 28.sp
        )
    }
}

/**
 * A photo page: pinch to zoom, drag while zoomed, double tap to toggle. The
 * content itself is whatever the caller draws, so every kind of picture zooms
 * the same way.
 */
@Composable
private fun ZoomableMediaPage(
    entry: FullscreenMediaEntry,
    active: Boolean,
    onZoomChange: (Boolean) -> Unit
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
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
            .pointerInput(entry) {
                detectTapGestures(
                    onDoubleTap = { position ->
                        if (scale > MinZoom) {
                            scale = MinZoom
                            offset = Offset.Zero
                            onZoomChange(false)
                        } else {
                            // The picture grows around the point that was
                            // tapped instead of the middle of the screen.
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
        entry.content(Modifier.fillMaxSize(), active)
    }
}

/**
 * Keeps a zoomed picture inside its container: panning stops at the edges, so
 * the photo cannot be dragged off screen leaving an empty frame.
 */
fun clampZoomOffset(
    target: Offset,
    scale: Float,
    containerWidth: Int,
    containerHeight: Int
): Offset {
    if (scale <= 1f) return Offset.Zero

    val maxX = (containerWidth * (scale - 1f) / 2f).coerceAtLeast(0f)
    val maxY = (containerHeight * (scale - 1f) / 2f).coerceAtLeast(0f)

    return Offset(
        x = target.x.coerceIn(-maxX, maxX),
        y = target.y.coerceIn(-maxY, maxY)
    )
}

/** Fitted zoom; below this the photo is not considered zoomed in. */
private const val MinZoom = 1f
private const val MaxZoom = 5f
private const val DoubleTapZoom = 2.5f

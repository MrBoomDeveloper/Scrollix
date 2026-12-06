package com.mrboomdev.scrollix.features.explore

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.mrboomdev.scrollix.data.model.FeedMedia
import com.mrboomdev.scrollix.data.model.FeedMediaKind
import com.mrboomdev.scrollix.platform.media.createVideoPlayer
import com.mrboomdev.scrollix.ui.components.FullscreenMediaEntry
import com.mrboomdev.scrollix.ui.components.FullscreenMediaViewer
import com.mrboomdev.scrollix.ui.components.VideoRenderSurface

/**
 * A post's attachments as a fullscreen viewer.
 *
 * Feed attachments are links, not provider files, so their pages draw from the
 * URL; the viewer itself is the app's shared one, which means a feed picture
 * pages and zooms exactly like a chat photo.
 */
object FeedMediaViewer {
    fun show(
        media: List<FeedMedia>,
        index: Int = 0,
        /** Bytes of a video attachment; null when the post cannot play. */
        loadVideo: (suspend (FeedMedia) -> ByteArray?)? = null,
        caption: String = ""
    ) {
        FullscreenMediaViewer.show(
            entries = media.map { item -> item.fullscreenEntry(loadVideo, caption) },
            index = index
        )
    }

    fun close() = FullscreenMediaViewer.close()

    val isShowing: Boolean
        get() = FullscreenMediaViewer.isShowing
}

private fun FeedMedia.fullscreenEntry(
    loadVideo: (suspend (FeedMedia) -> ByteArray?)?,
    caption: String
): FullscreenMediaEntry {
    // A GIF that carries a manifest is a real video stream, not a still.
    val isVideo = kind == FeedMediaKind.Video ||
        (kind == FeedMediaKind.Gif && !streamUrl.isNullOrBlank())

    return FullscreenMediaEntry(
        isVideo = isVideo,
        caption = caption,
        content = { modifier, active ->
            if (isVideo) {
                FeedFullscreenVideo(
                    media = this,
                    loadVideo = loadVideo,
                    active = active,
                    modifier = modifier
                )
            } else {
                AsyncImage(
                    modifier = modifier,
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Fit
                )
            }
        },
        thumbnail = { modifier ->
            AsyncImage(
                modifier = modifier,
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop
            )
        },
        saveBytes = loadVideo?.let { load ->
            suspend { load(this) }
        },
        saveName = url.substringAfterLast('/').substringBefore('?').ifBlank { "media" }
    )
}

/**
 * A feed video, played fullscreen. The bytes are requested as soon as the page
 * is shown, because opening the viewer is already the intent to watch.
 */
@Composable
private fun FeedFullscreenVideo(
    media: FeedMedia,
    loadVideo: (suspend (FeedMedia) -> ByteArray?)?,
    active: Boolean,
    modifier: Modifier = Modifier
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

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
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

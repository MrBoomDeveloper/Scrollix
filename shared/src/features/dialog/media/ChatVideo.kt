package com.mrboomdev.scrollix.features.dialog.media

import com.mrboomdev.scrollix.data.media.WebmAnimation
import com.mrboomdev.scrollix.data.media.loadWebmAnimation
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.provider.MediaSession
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.features.dialog.MediaBubbleBox
import com.mrboomdev.scrollix.features.dialog.MediaCornerRadius
import com.mrboomdev.scrollix.platform.audio.createVoicePlayer
import com.mrboomdev.scrollix.ui.components.BytesImage
import com.mrboomdev.scrollix.ui.components.MediaImage
import com.mrboomdev.scrollix.ui.components.MediaLoadingIndicator

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val RoundVideoNoteSize = 250.dp

@Composable
fun ChatVideoPreview(
    media: MessageMedia,
    session: MediaSession?,
    isRound: Boolean = false,
    onClick: () -> Unit
) {
    var posterLoaded by remember(media.previewFileId) { mutableStateOf(false) }
    var posterFailed by remember(media.previewFileId) { mutableStateOf(false) }
    var animation by remember(media.fileId, session, isRound) {
        mutableStateOf<WebmAnimation?>(null)
    }
    var videoBytes by remember(media.fileId, session, isRound) {
        mutableStateOf<ByteArray?>(null)
    }
    var isLoading by remember(media.fileId, session, isRound) {
        mutableStateOf(isRound)
    }
    // Data saver → round video notes are not loaded until allowed again.
    val videoNotesAllowed = AppSettingsStore.state.value.dataSaving.videoNotes
    var revealed by remember(media.fileId, media.fileUniqueId) {
        mutableStateOf(!media.isSpoiler)
    }
    val roundSizePx = with(LocalDensity.current) {
        RoundVideoNoteSize.roundToPx()
    }

    LaunchedEffect(
        media.minithumbnail,
        media.previewFileId,
        media.fileId,
        session,
        isRound,
        roundSizePx,
        videoNotesAllowed
    ) {
        if (isRound && videoNotesAllowed) {
            val fileId = media.fileId

            if (fileId != null) {
                val bytes = session?.loadMediaBytes(fileId, media.fileUniqueId)

                if (bytes != null) {
                    videoBytes = bytes

                    animation = loadWebmAnimation(
                        customEmojiId = fileId.toLong(),
                        bytes = bytes,
                        widthPx = roundSizePx,
                        heightPx = roundSizePx
                    )
                }
            }
        }

        isLoading = false
    }

    val aspectRatio = if (media.width > 0 && media.height > 0) {
        media.width.toFloat() / media.height
    } else {
        16f / 9f
    }
    val minithumbnail = media.minithumbnail
    val hasPoster = minithumbnail != null || posterLoaded || !posterFailed
    val webm = animation

    var frameIndex by remember(webm) { mutableIntStateOf(0) }
    var isPlaying by remember(webm) { mutableStateOf(true) }
    var progress by remember(webm) { mutableFloatStateOf(0f) }
    var playedNanos by remember(webm) { mutableLongStateOf(0L) }
    var loopCount by remember(webm) { mutableIntStateOf(0) }
    var isMuted by remember(media.fileId) { mutableStateOf(true) }
    val voicePlayer = remember { createVoicePlayer() }

    DisposableEffect(voicePlayer) {
        onDispose {
            voicePlayer.stop()
        }
    }

    LaunchedEffect(webm, isPlaying) {
        val current = webm ?: return@LaunchedEffect
        if (!isPlaying || current.frames.isEmpty()) return@LaunchedEffect

        val frameRate = current.frameRate.coerceAtLeast(1f)
        val frameDuration = (1_000_000_000.0 / frameRate)
            .toLong()
            .coerceAtLeast(1L)
        val totalNanos = (frameDuration * current.frames.size).coerceAtLeast(1L)
        val startPosition = playedNanos.coerceIn(0L, totalNanos - 1L)
        var startedAt = 0L
        var nextLoopAt = totalNanos

        while (isPlaying) {
            withFrameNanos { now ->
                if (startedAt == 0L) startedAt = now

                val elapsedPosition = startPosition + (now - startedAt)
                val position = elapsedPosition % totalNanos
                playedNanos = position

                frameIndex = ((position / frameDuration).toInt())
                    .coerceIn(0, current.frames.lastIndex)
                progress = (position.toFloat() / totalNanos).coerceIn(0f, 1f)

                // Round video notes loop forever, restarting the ring each time.
                if (elapsedPosition >= nextLoopAt) {
                    nextLoopAt += totalNanos
                    loopCount++
                }
            }
        }
    }

    LaunchedEffect(webm, isMuted, isPlaying, loopCount, videoBytes, voicePlayer) {
        if (!isRound || isMuted || !isPlaying || webm == null) {
            voicePlayer.stop()
            return@LaunchedEffect
        }

        val bytes = videoBytes ?: return@LaunchedEffect
        voicePlayer.play(bytes, playedNanos / 1_000_000L) { }
    }

    // Telegram sizes a video from the picture and caps its longest edge, so
    // a clip does not grow with the window and a portrait one does not turn
    // into a letterboxed band.
    val videoModifier = Modifier
        .clip(if (isRound) CircleShape else RoundedCornerShape(MediaCornerRadius))
        .background(MaterialTheme.colorScheme.surfaceContainer)
        .clickable {
            if (!revealed) {
                revealed = true
                return@clickable
            }

            if (!isRound) {
                onClick()
                return@clickable
            }

            // Video notes start silent and are unmuted by tapping them.
            isMuted = !isMuted
        }

    val videoContent: @Composable BoxScope.() -> Unit = {
        when {
            isRound && revealed && webm != null && webm.frames.isNotEmpty() -> {
                Image(
                    bitmap = webm.frames[frameIndex.coerceIn(0, webm.frames.lastIndex)],
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )

                RoundPlaybackRing(progress = progress)
            }

            hasPoster -> {
                val posterModifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (isRound && isLoading) {
                            Modifier.blur(12.dp)
                        } else {
                            Modifier
                        }
                    )
                    .mediaSpoilerBlur(!revealed)

                if (minithumbnail != null) {
                    BytesImage(
                        bytes = minithumbnail,
                        contentDescription = null,
                        modifier = posterModifier,
                        contentScale = ContentScale.Crop
                    )
                }

                MediaImage(
                    session = session,
                    fileId = media.previewFileId,
                    uniqueId = media.previewUniqueId,
                    contentDescription = null,
                    modifier = posterModifier,
                    contentScale = ContentScale.Crop,
                    onSuccess = { posterLoaded = true },
                    onError = { posterFailed = true }
                )
            }

            isRound && isLoading -> Unit

            else -> Text(
                text = "Video",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.secondary
            )
        }

        if (!revealed) {
            SpoilerOverlay(onReveal = { revealed = true })
        }

        // The poster stays visible underneath while the video is being
        // downloaded and decoded. A round note also waits on its animation;
        // any other video waits on its poster image.
        // When a minithumbnail is present the tile already shows a frame, so a
        // spinner would be a false "still loading" signal.
        val posterLoading = media.minithumbnail == null &&
            media.previewFileId != null &&
            !posterLoaded &&
            !posterFailed

        if (revealed && ((isRound && webm == null && isLoading) || posterLoading)) {
            MediaLoadingIndicator()
        }

        if (!isRound && revealed) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "▶",
                    color = Color.White,
                    fontSize = 22.sp
                )
            }
        }
    }

    if (isRound) {
        Box(
            modifier = Modifier
                .size(RoundVideoNoteSize)
                .then(videoModifier),
            contentAlignment = Alignment.Center,
            content = videoContent
        )
    } else {
        MediaBubbleBox(
            aspectRatio = aspectRatio.coerceIn(0.6f, 2.5f),
            modifier = videoModifier,
            content = videoContent
        )
    }
}

@Composable
private fun RoundPlaybackRing(progress: Float) {
    val progressColor = MaterialTheme.colorScheme.primary

    Canvas(Modifier.fillMaxSize()) {
        val strokeWidth = 3.dp.toPx()
        val inset = strokeWidth / 2f
        val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
        val topLeft = Offset(inset, inset)

        drawArc(
            color = Color.Black.copy(alpha = 0.35f),
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth)
        )

        drawArc(
            color = progressColor,
            startAngle = -90f,
            sweepAngle = 360f * progress.coerceIn(0f, 1f),
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth)
        )
    }
}

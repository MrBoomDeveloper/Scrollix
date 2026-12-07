package com.mrboomdev.scrollix.ui.components

import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.provider.MediaSession
import com.mrboomdev.scrollix.platform.media.StreamingMedia
import com.mrboomdev.scrollix.platform.media.VideoPlayback
import com.mrboomdev.scrollix.platform.media.VideoPlaybackState
import com.mrboomdev.scrollix.platform.media.createVideoPlayer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Draws video output. Android attaches a TextureView; desktop draws frames. */
@Composable
expect fun VideoRenderSurface(player: VideoPlayback, modifier: Modifier)

/**
 * A complete in-app video player: poster while loading, play/pause, seek bar,
 * elapsed/total time, mute and an error state. The surrounding fullscreen
 * viewer owns closing and downloading.
 */
@Composable
fun VideoPlayer(
    media: MessageMedia,
    session: MediaSession?,
    modifier: Modifier = Modifier,
    isActive: Boolean = true
) {
    val player = remember(media.fileId, media.fileUniqueId) { createVideoPlayer() }
    val scope = rememberCoroutineScope()
    val state by player.state.collectAsState()
    var loadError by remember(media.fileId, media.fileUniqueId) {
        mutableStateOf<String?>(null)
    }
    var isMuted by remember(media.fileId) { mutableStateOf(false) }
    var isSeeking by remember(media.fileId) { mutableStateOf(false) }
    var streamAttempted by remember(media.fileId, media.fileUniqueId) {
        mutableStateOf(false)
    }
    var seekValue by remember(media.fileId) { mutableLongStateOf(0L) }
    var qualityIndex by remember(media.fileId) { mutableIntStateOf(-1) }

    val qualities = media.videoQualities
    val selectedQuality = qualities.getOrNull(qualityIndex)
    val servedFileId = selectedQuality?.fileId ?: media.fileId
    val servedUniqueId = selectedQuality?.fileUniqueId ?: media.fileUniqueId

    val durationMs = state.durationMs.takeIf { it > 0L }
        ?: (media.durationSeconds.toLong() * 1000L).coerceAtLeast(0L)
    val positionMs = if (isSeeking) seekValue else state.positionMs

    DisposableEffect(player) {
        onDispose { player.stop() }
    }

    /** Last resort: fetch the whole file when a range stream makes no progress. */
    suspend fun loadDownloaded(): Boolean {
        val fileId = servedFileId ?: return false
        val bytes = session?.loadMediaBytes(fileId, servedUniqueId)

        if (bytes == null) {
            loadError = "Couldn't download this video"
            return false
        }

        loadError = null

        return player.load(bytes, startPositionMs = 0L, autoPlay = isActive).also { loaded ->
            if (!loaded) loadError = "Can't play this video"
        }
    }

    LaunchedEffect(servedFileId, servedUniqueId, session) {
        val fileId = servedFileId
        if (fileId == null) {
            loadError = "This video isn't available"
            return@LaunchedEffect
        }

        player.stop()

        // A provider that can hand over windows of a file is played before the
        // whole video arrives; only one that cannot falls back to a download.
        val currentSession = session

        if (currentSession != null && currentSession.supportsMediaRanges && media.size > 0L) {
            val streamed = player.loadStream(
                media = StreamingMedia(
                    fileId = fileId,
                    size = media.size,
                    read = { offset, length ->
                        currentSession.loadMediaRange(fileId, servedUniqueId, offset, length)
                    }
                ),
                autoPlay = isActive
            )

            if (streamed) {
                loadError = null
                streamAttempted = true

                // A range source can report success and then stall: TDLib may
                // never finish the first window, and some CDNs keep a request
                // open forever. If the player has not advanced after a short
                // grace period, fall back to the full download instead of
                // leaving the spinner up for minutes.
                kotlinx.coroutines.delay(20_000L)

                val state = player.state.value
                val madeProgress = state.isPlaying || state.positionMs > 0L

                if (isActive && !madeProgress && state.error == null) {
                    player.stop()
                    loadDownloaded()
                }

                return@LaunchedEffect
            }
        }

        // The decoder is driven from the main thread on every platform; the
        // download above is the only part that runs off it.
        loadDownloaded()
    }

    // A stream may open and then fail while decoding. Downloading the file is
    // slower but much more reliable than leaving the viewer on the error frame.
    LaunchedEffect(state.error, streamAttempted) {
        if (state.error != null && streamAttempted) {
            streamAttempted = false
            player.stop()
            loadDownloaded()
        }
    }

    LaunchedEffect(player, isActive) {
        if (isActive) {
            player.play()
        } else {
            player.pause()
        }
    }

    LaunchedEffect(player, isMuted) {
        player.setMuted(isMuted)
    }

    val error = loadError ?: state.error

    Box(
        modifier = modifier
            .background(Color.Black)
            .clickable {
                if (state.isPlaying) player.pause() else player.play()
            },
        contentAlignment = Alignment.Center
    ) {
        if (state.frame == null) {
            media.minithumbnail?.let { thumbnail ->
                BytesImage(
                    bytes = thumbnail,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            }

            MediaImage(
                session = session,
                fileId = media.previewFileId,
                uniqueId = media.previewUniqueId,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )
        }

        VideoRenderSurface(
            player = player,
            modifier = Modifier.fillMaxSize()
        )

        if (error != null) {
            Text(
                modifier = Modifier.padding(24.dp),
                text = error,
                color = Color.White,
                fontSize = 14.sp
            )
        } else if (state.isBuffering || (state.durationMs == 0L && state.frame == null)) {
            // A stream knows how much of the file it already fetched, so the
            // wait is shown as progress instead of an open-ended spinner.
            if (state.totalBytes > 0L) {
                StreamWaitBadge(
                    bufferedBytes = state.bufferedBytes,
                    totalBytes = state.totalBytes,
                    remainingSeconds = state.remainingSeconds
                )
            } else {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    color = Color.White
                )
            }
        }

        if (error == null) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable {},
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (qualities.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            modifier = Modifier.weight(1f),
                            text = "Quality",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 11.sp
                        )

                        QualityLabel(
                            text = "Auto",
                            selected = qualityIndex == -1,
                            onClick = { qualityIndex = -1 }
                        )

                        qualities.forEachIndexed { index, quality ->
                            QualityLabel(
                                text = quality.label,
                                selected = qualityIndex == index,
                                onClick = { qualityIndex = index }
                            )
                        }
                    }
                }

                Slider(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    value = positionMs.toFloat()
                        .coerceIn(0f, durationMs.toFloat().coerceAtLeast(1f)),
                    onValueChange = { value ->
                        isSeeking = true
                        seekValue = value.toLong()
                    },
                    onValueChangeFinished = {
                        scope.launch { player.seekTo(seekValue) }
                        isSeeking = false
                    },
                    valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        modifier = Modifier
                            .clickable {
                                if (state.isPlaying) player.pause() else player.play()
                            }
                            .padding(6.dp),
                        text = if (state.isPlaying) "⏸" else "▶",
                        color = Color.White,
                        fontSize = 18.sp
                    )

                    Text(
                        modifier = Modifier.weight(1f),
                        text = "${formatVideoTime(positionMs)} / " +
                            formatVideoTime(durationMs),
                        color = Color.White,
                        fontSize = 12.sp
                    )

                    Text(
                        modifier = Modifier
                            .clickable { isMuted = !isMuted }
                            .padding(6.dp),
                        text = if (isMuted) "🔇" else "🔊",
                        color = Color.White,
                        fontSize = 18.sp
                    )
                }
            }
        }
    }
}

/**
 * How much of a stream is already here, and how long the rest is estimated to
 * take. Both numbers come from the source that fetches the windows.
 */
@Composable
private fun StreamWaitBadge(
    bufferedBytes: Long,
    totalBytes: Long,
    remainingSeconds: Long
) {
    val fraction = (bufferedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
    val percent = (fraction * 100f).toInt()

    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        LinearProgressIndicator(
            modifier = Modifier
                .width(160.dp)
                .height(4.dp),
            progress = { fraction },
            color = Color.White,
            trackColor = Color.White.copy(alpha = 0.24f)
        )

        Text(
            text = "$percent%",
            color = Color.White,
            fontSize = 13.sp
        )

        if (remainingSeconds > 0L) {
            Text(
                text = "~${formatStreamWait(remainingSeconds)} left",
                color = Color.White.copy(alpha = 0.75f),
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun QualityLabel(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Text(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (selected) Color.White.copy(alpha = 0.28f)
                else Color.White.copy(alpha = 0.08f)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        text = text,
        color = Color.White,
        fontSize = 12.sp
    )
}

/** A waiting estimate, short enough to sit under a progress bar. */
private fun formatStreamWait(seconds: Long): String = when {
    seconds >= 3600L -> "${seconds / 3600L}h ${(seconds % 3600L) / 60L}m"
    seconds >= 60L -> "${seconds / 60L}m ${seconds % 60L}s"
    else -> "${seconds}s"
}

private fun formatVideoTime(milliseconds: Long): String {
    val safeSeconds = (milliseconds / 1000L).coerceAtLeast(0L)
    val hours = safeSeconds / 3600L
    val minutes = (safeSeconds % 3600L) / 60L
    val seconds = safeSeconds % 60L

    return if (hours > 0L) {
        "$hours:${minutes.toString().padStart(2, '0')}:" +
            seconds.toString().padStart(2, '0')
    } else {
        "$minutes:${seconds.toString().padStart(2, '0')}"
    }
}

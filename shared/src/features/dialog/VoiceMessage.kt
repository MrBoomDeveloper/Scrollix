package com.mrboomdev.scrollix.features.dialog

import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.platform.audio.createVoicePlayer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun VoiceMessagePlayer(
    media: MessageMedia,
    session: AccountSession?,
    /** Width of the player; the chat uses the default, lists fill their row. */
    modifier: Modifier = Modifier.width(280.dp)
) {
    var isPlaying by remember(media.fileId) { mutableStateOf(false) }
    var isLoading by remember(media.fileId) { mutableStateOf(false) }
    var positionMs by remember(media.fileId) { mutableLongStateOf(0L) }
    var isSeeking by remember(media.fileId) { mutableStateOf(false) }
    var seekValue by remember(media.fileId) { mutableFloatStateOf(0f) }
    var speed by remember(media.fileId) { mutableFloatStateOf(1f) }
    val player = remember { createVoicePlayer() }
    val scope = rememberCoroutineScope()
    val durationMs = (media.durationSeconds.toLong() * 1000L).coerceAtLeast(1L)
    val waveform = remember(media.fileId, media.fileUniqueId) {
        decodeVoiceWaveform(media.waveform ?: ByteArray(0))
    }

    DisposableEffect(player) {
        onDispose {
            player.stop()
        }
    }

    LaunchedEffect(isPlaying, player) {
        while (isPlaying) {
            positionMs = player.positionMs()
            delay(200)
        }
    }

    Row(
        modifier = modifier.padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .clickable {
                    if (isPlaying) {
                        val pausedAt = positionMs
                        player.stop()
                        isPlaying = false
                        positionMs = pausedAt
                        return@clickable
                    }

                    val fileId = media.fileId ?: return@clickable

                    scope.launch {
                        isLoading = true
                        val bytes = session?.loadMediaBytes(fileId, media.fileUniqueId)
                        isLoading = false

                        if (bytes != null) {
                            isPlaying = player.play(bytes, positionMs) {
                                isPlaying = false
                                positionMs = 0L
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Text(
                    text = if (isPlaying) "⏸" else "▶",
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontSize = 14.sp
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            if (media.kind == MessageMediaKind.Audio) {
                Text(
                    text = media.fileName ?: "Audio",
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val shownPosition = if (isSeeking) seekValue else positionMs.toFloat()

            if (waveform.isEmpty()) {
                // A message without a stored waveform keeps the plain slider.
                Slider(
                    modifier = Modifier.fillMaxWidth(),
                    value = shownPosition.coerceIn(0f, durationMs.toFloat()),
                    onValueChange = { value ->
                        isSeeking = true
                        seekValue = value
                    },
                    onValueChangeFinished = {
                        isSeeking = false
                        positionMs = seekValue.toLong()
                        player.seekTo(seekValue.toLong())
                    },
                    valueRange = 0f..durationMs.toFloat()
                )
            } else {
                WaveformSeekBar(
                    modifier = Modifier.fillMaxWidth(),
                    levels = waveform,
                    progress = (shownPosition / durationMs).coerceIn(0f, 1f),
                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f),
                    playedColor = MaterialTheme.colorScheme.primary,
                    onSeekPreview = { fraction ->
                        // Dragging only moves the preview, so playback is not
                        // restarted for every pixel.
                        isSeeking = true
                        seekValue = fraction * durationMs
                    },
                    onSeek = { fraction ->
                        isSeeking = false
                        positionMs = (fraction * durationMs).toLong()
                        player.seekTo(positionMs)
                    }
                )
            }
        }

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "${formatDuration((positionMs / 1000L).toInt())} / " +
                    formatDuration(media.durationSeconds),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary
            )

            if (player.supportsSpeed) {
                TextButton(
                    onClick = {
                        val next = when (speed) {
                            1f -> 1.5f
                            1.5f -> 2f
                            else -> 1f
                        }

                        speed = next
                        player.setSpeed(next)
                    }
                ) {
                    Text(
                        text = when (speed) {
                            1.5f -> "1.5x"
                            2f -> "2x"
                            else -> "1x"
                        },
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }
}

private fun formatDuration(seconds: Int): String {
    val safeSeconds = seconds.coerceAtLeast(0)
    val minutes = safeSeconds / 60
    val remaining = safeSeconds % 60

    return if (minutes > 0) {
        "$minutes:${remaining.toString().padStart(2, '0')}"
    } else {
        "0:${remaining.toString().padStart(2, '0')}"
    }
}

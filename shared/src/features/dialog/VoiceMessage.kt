package com.mrboomdev.scrollix.features.dialog

import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.platform.audio.createVoicePlayer
import com.mrboomdev.scrollix.ui.icons.pause_icon
import com.mrboomdev.scrollix.ui.icons.play_arrow_icon

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A voice message, drawn as the pill Telegram uses: a rounded play control, the
 * waveform and the time. The pill is lighter than the bubble it sits on, so the
 * player reads as one control instead of loose pieces on the bubble.
 */
@Composable
internal fun VoiceMessagePlayer(
    media: MessageMedia,
    session: AccountSession?,
    /** Whether the message is the outgoing one; the pill takes its colors from it. */
    isOutgoing: Boolean = false,
    /**
     * Width of the player; the chat uses the default, lists fill their row.
     * A fixed width was wider than the bubble on a phone and clipped the
     * waveform; the player now caps at Telegram's width and fills whatever the
     * bubble can give it.
     */
    modifier: Modifier = Modifier
        .widthIn(max = 280.dp)
        .fillMaxWidth()
) {
    var isPlaying by remember(media.fileId) { mutableStateOf(false) }
    var isLoading by remember(media.fileId) { mutableStateOf(false) }
    var positionMs by remember(media.fileId) { mutableLongStateOf(0L) }
    var isSeeking by remember(media.fileId) { mutableStateOf(false) }
    var seekValue by remember(media.fileId) { mutableFloatStateOf(0f) }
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

    val contentColor = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val secondaryColor = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f)
    } else {
        MaterialTheme.colorScheme.secondary
    }
    val playedColor = if (isOutgoing) {
        MaterialTheme.colorScheme.onPrimary
    } else {
        MaterialTheme.colorScheme.primary
    }

    fun togglePlayback() {
        if (isPlaying) {
            val pausedAt = positionMs
            player.stop()
            isPlaying = false
            positionMs = pausedAt
            return
        }

        val fileId = media.fileId ?: return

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
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(
                if (isOutgoing) {
                    MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.12f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
            )
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (isOutgoing) contentColor else playedColor)
                .clickable { togglePlayback() },
            contentAlignment = Alignment.Center
        ) {
            when {
                isLoading -> CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = if (isOutgoing) playedColor else contentColor
                )

                isPlaying -> Icon(
                    modifier = Modifier.size(20.dp),
                    imageVector = pause_icon,
                    contentDescription = "Pause",
                    tint = if (isOutgoing) playedColor else contentColor
                )

                else -> Icon(
                    modifier = Modifier.size(22.dp),
                    imageVector = play_arrow_icon,
                    contentDescription = "Play",
                    tint = if (isOutgoing) playedColor else contentColor
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            if (media.kind == MessageMediaKind.Audio) {
                Text(
                    text = media.fileName ?: "Audio",
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor,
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
                    color = contentColor.copy(alpha = 0.35f),
                    playedColor = playedColor,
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

        Text(
            text = if (isPlaying || isSeeking || positionMs > 0L) {
                formatVoiceDuration(
                    ((if (isSeeking) seekValue else positionMs.toFloat()) / 1000f).toInt()
                )
            } else {
                formatVoiceDuration(media.durationSeconds)
            },
            style = MaterialTheme.typography.labelSmall,
            color = secondaryColor
        )
    }
}

private fun formatVoiceDuration(seconds: Int): String {
    val safeSeconds = seconds.coerceAtLeast(0)
    val minutes = safeSeconds / 60
    val remaining = safeSeconds % 60

    return if (minutes > 0) {
        "$minutes:${remaining.toString().padStart(2, '0')}"
    } else {
        "0:${remaining.toString().padStart(2, '0')}"
    }
}

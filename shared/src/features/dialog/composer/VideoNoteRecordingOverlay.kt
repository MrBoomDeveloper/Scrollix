package com.mrboomdev.scrollix.features.dialog.composer

import com.mrboomdev.scrollix.platform.media.MediaRecordingController
import com.mrboomdev.scrollix.platform.media.VideoNotePreview
import com.mrboomdev.scrollix.ui.icons.send_icon

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * The whole screen while a circle video message is being recorded: the chat
 * behind it is blurred by the caller, and the live camera circle sits in the
 * middle instead of in the composer, where a 96 dp preview was too small to
 * frame the face and pushed the recording controls into the chat.
 */
@Composable
internal fun VideoNoteRecordingOverlay(
    controller: MediaRecordingController,
    elapsedMs: Long,
    waveform: List<Float>,
    isActive: Boolean,
    isSending: Boolean,
    canSwitchCamera: Boolean = false,
    onSwitchCamera: () -> Unit = {},
    onCancel: () -> Unit,
    onSend: () -> Unit
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .semantics { contentDescription = "Recording a video message" }
    ) {
        val diameter = minOf(maxWidth - 48.dp, maxHeight * 0.45f, 320.dp)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(diameter)
                    .clip(CircleShape)
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                VideoNotePreview(
                    controller = controller,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                )

                if (!isActive) {
                    Text(
                        text = "Starting the camera…",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            Text(
                text = elapsedLabel(elapsedMs),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.titleLarge
            )

            Spacer(Modifier.height(10.dp))

            RecordingWaveform(
                modifier = Modifier
                    .widthIn(max = 260.dp)
                    .fillMaxWidth(),
                levels = waveform,
                color = MaterialTheme.colorScheme.error
            )

            Spacer(Modifier.height(24.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (canSwitchCamera) {
                    TextButton(
                        enabled = isActive,
                        onClick = onSwitchCamera
                    ) {
                        Text("Flip camera")
                    }

                    Spacer(Modifier.width(4.dp))
                }

                TextButton(onClick = onCancel) {
                    Text("Cancel")
                }

                Spacer(Modifier.width(12.dp))

                FilledIconButton(
                    enabled = isActive && !isSending,
                    onClick = onSend
                ) {
                    Icon(
                        imageVector = send_icon,
                        contentDescription = "Send"
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Text(
                text = "The camera is only used for this message.",
                color = Color.White.copy(alpha = 0.7f),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

/** `0:00` up to an hour, then `1:02:03`. */
private fun elapsedLabel(elapsedMs: Long): String {
    val totalSeconds = elapsedMs / 1000L
    val seconds = totalSeconds % 60
    val minutes = (totalSeconds / 60) % 60
    val hours = totalSeconds / 3600

    return if (hours > 0) {
        "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "$minutes:${seconds.toString().padStart(2, '0')}"
    }
}

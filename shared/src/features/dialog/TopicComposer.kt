package com.mrboomdev.scrollix.features.dialog

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.diagnostics.AppLog
import com.mrboomdev.scrollix.data.model.CustomEmojiSpan
import com.mrboomdev.scrollix.data.model.MessageTextFormat
import com.mrboomdev.scrollix.data.model.OutgoingAttachment
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.features.dialog.composer.ComposerFormattingBar
import com.mrboomdev.scrollix.features.dialog.composer.ComposerInputRow
import com.mrboomdev.scrollix.features.dialog.composer.ComposerLinkDialog
import com.mrboomdev.scrollix.features.dialog.composer.ComposerTextFormat
import com.mrboomdev.scrollix.features.dialog.composer.VideoNoteRecordingOverlay
import com.mrboomdev.scrollix.features.dialog.composer.adjustFormatting
import com.mrboomdev.scrollix.features.dialog.composer.applyLink
import com.mrboomdev.scrollix.features.dialog.composer.clearFormatting
import com.mrboomdev.scrollix.features.dialog.composer.toggleFormatting
import com.mrboomdev.scrollix.features.dialog.adjustCustomEmojiSpans
import com.mrboomdev.scrollix.platform.files.PickedFile
import com.mrboomdev.scrollix.platform.files.rememberFilePicker
import com.mrboomdev.scrollix.platform.media.MediaRecordingKind
import com.mrboomdev.scrollix.platform.media.RecordedMedia
import com.mrboomdev.scrollix.platform.media.rememberMediaRecorder
import com.mrboomdev.scrollix.ui.components.EmojiPickerDialog
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The topic composer. It is the same input row as the main chat composer:
 * formatting over a selection, images and files through the blocking album
 * review, voice and circle video notes, the emoji picker and a server draft.
 * Only sending targets the topic instead of the chat itself.
 */
@Composable
internal fun TopicComposer(
    session: AccountSession,
    providerDialogId: String,
    topicId: Long,
    onSent: () -> Unit,
    modifier: Modifier = Modifier
) {
    var input by remember(topicId) { mutableStateOf("") }
    var selection by remember(topicId) { mutableStateOf(TextRange.Zero) }
    var customEmojis by remember(topicId) { mutableStateOf<List<CustomEmojiSpan>>(emptyList()) }
    var formatting by remember(topicId) { mutableStateOf<List<MessageTextFormat>>(emptyList()) }
    var showAttachmentMenu by remember { mutableStateOf(false) }
    var showEmojiPicker by remember { mutableStateOf(false) }
    var showLinkDialog by remember { mutableStateOf(false) }
    var isSending by remember { mutableStateOf(false) }
    var error by remember(topicId) { mutableStateOf<String?>(null) }
    var pendingFiles by remember { mutableStateOf<List<PickedFile>?>(null) }
    var pendingAsPhotos by remember { mutableStateOf(false) }
    var reviewCaption by remember { mutableStateOf("") }
    var draftLoaded by remember(topicId) { mutableStateOf(false) }
    var draftJob by remember(topicId) { mutableStateOf<Job?>(null) }

    val recorder = rememberMediaRecorder()
    var isRecording by remember { mutableStateOf(false) }
    var isSendingRecording by remember { mutableStateOf(false) }
    var recordingKind by remember { mutableStateOf(MediaRecordingKind.Voice) }
    var recordingElapsed by remember { mutableLongStateOf(0L) }
    var recordingWaveform by remember { mutableStateOf<List<Float>>(emptyList()) }
    var recordedMedia by remember { mutableStateOf<RecordedMedia?>(null) }

    val scope = rememberCoroutineScope()
    val emojiInteraction = remember { MutableInteractionSource() }

    fun takeAttachments(files: List<PickedFile>, asPhotos: Boolean) {
        if (files.isNotEmpty()) {
            pendingFiles = files
            pendingAsPhotos = asPhotos
            reviewCaption = input
        }
    }

    val filePicker = rememberFilePicker(
        onImagesPicked = { files -> takeAttachments(files, asPhotos = true) },
        onFilesPicked = { files -> takeAttachments(files, asPhotos = false) }
    )

    fun saveDraftSoon() {
        if (!draftLoaded) return

        draftJob?.cancel()
        draftJob = scope.launch {
            delay(600)
            session.saveDraft(
                providerDialogId = providerDialogId,
                text = input,
                customEmojis = customEmojis,
                formatting = formatting,
                threadId = topicId
            )
        }
    }

    LaunchedEffect(topicId) {
        session.loadDraft(providerDialogId, threadId = topicId).onSuccess { draft ->
            if (input.isEmpty()) {
                input = draft.text
                customEmojis = draft.customEmojis
                formatting = draft.formatting
                selection = TextRange(draft.text.length)
            }

            draftLoaded = true
            if (input.isNotEmpty()) saveDraftSoon()
        }.onFailure {
            draftLoaded = true
        }
    }

    LaunchedEffect(isRecording) {
        if (!isRecording) return@LaunchedEffect

        while (isRecording) {
            delay(100)
            recordingElapsed += 100
            val amplitude = recorder.currentAmplitude().coerceIn(0f, 1f)
            recordingWaveform = (recordingWaveform + amplitude).takeLast(48)
        }
    }

    fun textChanged(newText: String, newSelection: TextRange) {
        customEmojis = adjustCustomEmojiSpans(input, newText, customEmojis)
        formatting = formatting.adjustFormatting(oldText = input, newText = newText)
        input = newText
        selection = newSelection
        saveDraftSoon()
    }

    fun insertEmoji(emoji: String, emojiId: Long? = null) {
        val start = selection.min.coerceIn(0, input.length)
        val end = selection.max.coerceIn(start, input.length)
        val newText = input.substring(0, start) + emoji + input.substring(end)

        customEmojis = adjustCustomEmojiSpans(input, newText, customEmojis)
        formatting = formatting.adjustFormatting(oldText = input, newText = newText)

        if (emojiId != null) {
            customEmojis = customEmojis + CustomEmojiSpan(
                start = start,
                end = start + emoji.length,
                emojiId = emojiId
            )
        }

        input = newText
        selection = TextRange(start + emoji.length)
        saveDraftSoon()
    }

    fun sendText() {
        val text = input.trim()
        if (text.isEmpty() || isSending) return

        isSending = true
        error = null

        scope.launch {
            session.sendTopicMessage(
                providerDialogId = providerDialogId,
                topicId = topicId,
                text = text,
                customEmojis = customEmojis,
                formatting = formatting
            ).onSuccess {
                input = ""
                selection = TextRange.Zero
                customEmojis = emptyList()
                formatting = emptyList()
                draftJob?.cancel()
                draftJob = null
                saveDraftSoon()
                onSent()
            }.onFailure { failure ->
                error = failure.message ?: "Failed to send the message"
            }

            isSending = false
        }
    }

    fun sendAttachments(files: List<PickedFile>, asPhotos: Boolean, caption: String) {
        if (isSending) return

        isSending = true
        error = null

        scope.launch {
            session.sendTopicFiles(
                providerDialogId = providerDialogId,
                topicId = topicId,
                attachments = files.map { file ->
                    OutgoingAttachment(path = file.path, asPhoto = asPhotos)
                },
                caption = caption
            ).onSuccess {
                pendingFiles = null
                reviewCaption = ""
                input = ""
                selection = TextRange.Zero
                customEmojis = emptyList()
                formatting = emptyList()
                onSent()
            }.onFailure { failure ->
                error = failure.message ?: "Failed to send the attachments"
            }

            isSending = false
        }
    }

    fun beginRecording(kind: MediaRecordingKind) {
        error = null
        recordingKind = kind

        if (recorder.start(kind)) {
            recordingElapsed = 0L
            recordingWaveform = emptyList()
            isRecording = true
        } else {
            error = "The microphone or camera is not available"
        }
    }

    fun finishRecording(send: Boolean) {
        if (!isRecording) return
        val recorded = recorder.stop()
        isRecording = false
        recordedMedia = recorded

        if (recorded == null) {
            error = "Nothing was recorded"
            return
        }

        if (!send) {
            recorder.release(recorded)
            recordedMedia = null
            return
        }

        isSendingRecording = true

        scope.launch {
            val result = if (recorded.kind == MediaRecordingKind.Voice) {
                session.sendTopicVoiceNote(
                    providerDialogId = providerDialogId,
                    topicId = topicId,
                    path = recorded.path,
                    durationSeconds = (recorded.durationMs / 1000L).toInt().coerceAtLeast(1)
                )
            } else {
                session.sendTopicVideoNote(
                    providerDialogId = providerDialogId,
                    topicId = topicId,
                    path = recorded.path,
                    durationSeconds = (recorded.durationMs / 1000L).toInt().coerceAtLeast(1)
                )
            }

            result.onSuccess {
                // TDLib reads the local file while it uploads the note, so a
                // sent recording is kept and pruned by the recorder later.
                recordedMedia = null
                onSent()
            }.onFailure { failure ->
                AppLog.error(
                    "send",
                    "Could not send a topic ${recorded.kind} to $providerDialogId: " +
                        (failure.message ?: "unknown error"),
                    failure
                )
                error = failure.message ?: "Failed to send the recording"
            }

            isSendingRecording = false
        }
    }

    Box(modifier = modifier) {
        Column(Modifier.fillMaxWidth()) {
            if (!selection.collapsed || formatting.isNotEmpty()) {
                ComposerFormattingBar(
                    formatting = formatting,
                    selection = selection,
                    onToggle = { style: ComposerTextFormat ->
                        formatting = formatting.toggleFormatting(selection, style)
                        saveDraftSoon()
                    },
                    onEditLink = { showLinkDialog = true },
                    onClearFormatting = {
                        formatting = formatting.clearFormatting(selection)
                        saveDraftSoon()
                    }
                )
            }

            error?.let { message ->
                Text(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            ComposerInputRow(
                input = input,
                inputSelection = selection,
                inputCustomEmojis = customEmojis,
                inputFormatting = formatting,
                inputEmojiData = emptyMap(),
                inputEmojiAdaptive = emptySet(),
                isSending = isSending,
                canAttach = true,
                hasAttachments = false,
                showAttachmentMenu = showAttachmentMenu,
                showEmojiPicker = showEmojiPicker,
                videoMessageMode = false,
                isRecording = isRecording,
                emojiButtonInteraction = emojiInteraction,
                onAttachmentMenuChange = { showAttachmentMenu = it },
                onPickImages = { filePicker.pickImages() },
                onPickFiles = { filePicker.pickFiles() },
                onAddPoll = { error = "Polls are not available in topics yet" },
                onAddChecklist = null,
                onAddLocation = null,
                onEmojiAnchorChanged = {},
                onToggleEmojiPicker = { showEmojiPicker = !showEmojiPicker },
                onEditorFocused = { showEmojiPicker = false },
                onInputChange = { text, newSelection -> textChanged(text, newSelection) },
                onPasteImages = { false },
                onToggleVideoMessageMode = {},
                onBeginRecording = ::beginRecording,
                onSend = ::sendText
            )
        }

        if (isRecording) {
            VideoNoteRecordingOverlay(
                controller = recorder,
                elapsedMs = recordingElapsed,
                waveform = recordingWaveform,
                isActive = isRecording,
                isSending = isSendingRecording,
                canSwitchCamera = recorder.canSwitchCamera,
                onSwitchCamera = { recorder.switchCamera() },
                onCancel = { finishRecording(send = false) },
                onSend = { finishRecording(send = true) }
            )
        }
    }

    if (showEmojiPicker) {
        EmojiPickerDialog(
            session = session,
            onDismiss = { showEmojiPicker = false },
            onEmojiSelected = { emoji -> insertEmoji(emoji) },
            onCustomEmojiSelected = { emojiId, fallback -> insertEmoji(fallback, emojiId) }
        )
    }

    if (showLinkDialog) {
        ComposerLinkDialog(
            initialUrl = formatting
                .firstOrNull { span ->
                    span.url != null &&
                        span.start < selection.max &&
                        span.end > selection.min
                }
                ?.url
                .orEmpty(),
            onDismiss = { showLinkDialog = false },
            onConfirm = { url ->
                formatting = formatting.applyLink(selection, url)
                showLinkDialog = false
                saveDraftSoon()
            }
        )
    }

    pendingFiles?.let { files ->
        AlertDialog(
            onDismissRequest = { /* review blocks until Send or Discard */ },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text(if (files.size == 1) "Send file" else "Send ${files.size} files") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    files.forEach { file ->
                        Text(
                            text = file.name,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1
                        )
                    }

                    androidx.compose.material3.OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = reviewCaption,
                        onValueChange = { reviewCaption = it },
                        label = { Text("Caption") },
                        maxLines = 4
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isSending,
                    onClick = { sendAttachments(files, pendingAsPhotos, reviewCaption) }
                ) {
                    Text("Send")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isSending,
                    onClick = {
                        pendingFiles = null
                        reviewCaption = ""
                    }
                ) {
                    Text("Discard")
                }
            }
        )
    }
}

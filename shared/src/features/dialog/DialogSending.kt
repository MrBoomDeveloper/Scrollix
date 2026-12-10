package com.mrboomdev.scrollix.features.dialog

import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.MessageReactionOption
import com.mrboomdev.scrollix.data.model.MessageScheduling
import com.mrboomdev.scrollix.data.outbox.OutboxAttachment
import com.mrboomdev.scrollix.data.diagnostics.AppLog
import com.mrboomdev.scrollix.data.outbox.OutboxManager
import com.mrboomdev.scrollix.data.outbox.photoKeepsPhotoForm
import com.mrboomdev.scrollix.features.dialog.viewmodel.DialogScreenViewModel
import com.mrboomdev.scrollix.features.dialog.viewmodel.clearComposer
import com.mrboomdev.scrollix.isDesktopPlatform
import com.mrboomdev.scrollix.platform.media.MediaRecordingKind
import com.mrboomdev.scrollix.platform.media.RecordedMedia

import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

/**
 * Sending, editing and reactions. These run in the view-model scope, so a send
 * that is in flight when the composer is re-laid-out is not started twice.
 */
internal fun DialogScreenViewModel.applyMessageReaction(
    message: ChatMessage,
    option: MessageReactionOption
) {
    val currentSession = session ?: return

    val isChosen = message.reactions.any { reaction ->
        reaction.isChosen && if (option.customEmojiId != null) {
            reaction.customEmojiId == option.customEmojiId
        } else {
            reaction.customEmojiId == null &&
                MessageReactionOption(reaction.emoji).key == option.key
        }
    }

    viewModelScope.launch {
        if (isChosen) {
            currentSession.removeMessageReaction(
                providerDialogId = providerDialogId,
                messageId = message.messageId,
                emoji = option.sendableEmoji,
                customEmojiId = option.customEmojiId
            )
        } else {
            val result = currentSession.addMessageReaction(
                providerDialogId = providerDialogId,
                messageId = message.messageId,
                emoji = option.sendableEmoji,
                customEmojiId = option.customEmojiId
            )

            // A double tap always reacts: when the configured reaction is not
            // sendable in this chat, the first available fallback goes out
            // instead of failing silently.
            if (result.isFailure && option.key == doubleTapReaction?.key) {
                settings.doubleTapFallbacks
                    .map { emoji -> MessageReactionOption(emoji) }
                    .firstOrNull { candidate -> candidate.key != option.key }
                    ?.let { fallback ->
                        currentSession.addMessageReaction(
                            providerDialogId = providerDialogId,
                            messageId = message.messageId,
                            emoji = fallback.emoji
                        )
                    }
            }
        }
    }
}

internal fun DialogScreenViewModel.sendMessage(
    keyboardController: SoftwareKeyboardController?,
    scheduling: MessageScheduling? = null,
    silent: Boolean = false
) {
    val text = input.trim()
    val attachments = pendingAttachments
    val currentSession = session ?: return

    // A caption edit may empty the caption on purpose, so it is exempt from the
    // "nothing to send" guard.
    val editingCaption = editingMessage?.editsCaption == true

    if (text.isEmpty() && attachments.isEmpty() && !editingCaption) return
    if (editingMessage != null && attachments.isNotEmpty()) return
    // Edits keep their own flow; a scheduled or silent edit would target a
    // message that does not exist yet on the schedule path anyway.
    if (editingMessage != null && (scheduling != null || silent)) return

    // A phone keeps the keyboard open after sending, so the next message can
    // be typed without tapping the field again. Desktop hides it because the
    // input is not tied to an on-screen keyboard.
    if (isDesktopPlatform()) keyboardController?.hide()

    val editing = editingMessage

    // Editing keeps its flow, and attachments keep the blocking review modal;
    // only a plain text message is shown optimistically.
    if (editing != null || attachments.isNotEmpty()) {
        val spans = inputCustomEmojis
        val formatting = inputFormatting
        val replyToMessageId = replyingTo?.messageId

        // An attachment send keeps the caption until the album leaves the
        // queue, so a failure can be retried without retyping it.
        if (editing != null) {
            clearComposer()
            editingMessage = null

            viewModelScope.launch {
                isSending = true
                error = null

                val entry = OutboxManager.enqueueEdit(
                    providerId = currentSession.providerId,
                    accountId = currentSession.accountId,
                    providerDialogId = providerDialogId,
                    messageId = editing.messageId,
                    text = text,
                    customEmojis = spans,
                    formatting = formatting,
                    isCaptionEdit = editing.editsCaption
                )

                OutboxManager.sendNow(entry.id).onFailure { failure ->
                    error = failure.message ?: "Failed to edit message"
                }

                isSending = false
            }

            return
        }

        // A scheduled message stays in the queue instead of jumping the list.
        if (scheduling == null) {
            scrollRequest = ScrollRequest.Latest
        }

        val retryingEntryId = attachmentSendEntryId

        viewModelScope.launch {
            if (retryingEntryId != null) {
                startAttachmentSend(
                    entryId = retryingEntryId,
                    isNew = false,
                    attachments = outgoingAttachments()
                )
                return@launch
            }

            val entry = OutboxManager.enqueueFiles(
                providerId = currentSession.providerId,
                accountId = currentSession.accountId,
                providerDialogId = providerDialogId,
                attachments = outgoingAttachments(),
                caption = text,
                replyToMessageId = replyToMessageId,
                customEmojis = spans,
                formatting = formatting,
                scheduling = scheduling,
                silent = silent,
                threadId = threadId
            )

            startAttachmentSend(entry.id, isNew = true)
        }

        return
    }

    // The outbox shows the row immediately and owns the retry loop, so the
    // composer is free as soon as the entry is persisted. Retryable failures
    // (offline, timeout, flood wait) stay queued and are retried with backoff;
    // only a permanent provider error marks the row failed.
    val spans = inputCustomEmojis
    val formatting = inputFormatting
    val replyToMessageId = replyingTo?.messageId
    val quote = replyQuote

    clearComposer()
    replyingTo = null
    replyQuote = null
    error = null

    if (scheduling == null) {
        scrollRequest = ScrollRequest.Latest
    }

    viewModelScope.launch {
        val entry = OutboxManager.enqueue(
            providerId = currentSession.providerId,
            accountId = currentSession.accountId,
            providerDialogId = providerDialogId,
            text = text,
            replyToMessageId = replyToMessageId,
            replyQuote = quote,
            customEmojis = spans,
            formatting = formatting,
            scheduling = scheduling,
            silent = silent,
            threadId = threadId
        )

        OutboxManager.sendNow(entry.id).onFailure { failure ->
            error = failure.message ?: "Failed to send message"
        }
    }
}

/**
 * The queued form of the current review: a photo that should not be compressed
 * travels as a document, so the choice is captured before the send starts and
 * survives a retry.
 */
private fun DialogScreenViewModel.outgoingAttachments(): List<OutboxAttachment> =
    pendingAttachments.map { attachment ->
        OutboxAttachment(
            path = attachment.file.path,
            asPhoto = photoKeepsPhotoForm(
                asPhoto = attachment.asPhoto,
                compressPhotos = attachmentCompressPhotos
            ),
            isSpoiler = attachment.isSpoiler
        )
    }

/**
 * Runs one album attempt and keeps the review sheet open until the outcome is
 * known, so each row can show its own upload state.
 */
private fun DialogScreenViewModel.startAttachmentSend(
    entryId: String,
    isNew: Boolean,
    attachments: List<OutboxAttachment>? = null
) {
    attachmentSendEntryId = entryId
    attachmentSendError = null
    attachmentSendPaused = false

    attachmentSendJob = viewModelScope.launch {
        isSending = true

        val result = try {
            if (!isNew) OutboxManager.prepareRetry(entryId, attachments)
            OutboxManager.sendNow(entryId)
        } finally {
            isSending = false
            attachmentSendJob = null
        }

        if (attachmentSendPaused) return@launch

        result.onSuccess {
            // Delivered, or queued for a background retry: the review closes
            // and the pending bubble owns the rest.
            pendingAttachments = emptyList()
            replyingTo = null
            replyQuote = null
            clearComposer()
            showAttachmentMenu = false
            attachmentSendEntryId = null
            attachmentSendError = null
        }.onFailure { failure ->
            // Permanent failure: the rows stay so Retry needs no retyping.
            attachmentSendError = failure.message ?: "Failed to send attachments"
        }
    }
}

internal fun DialogScreenViewModel.pauseAttachmentSend() {
    val entryId = attachmentSendEntryId ?: return

    attachmentSendJob?.cancel()
    attachmentSendJob = null

    isSending = false
    attachmentSendPaused = true
    OutboxManager.pauseEntry(entryId)
}

internal fun DialogScreenViewModel.resumeAttachmentSend() {
    val entryId = attachmentSendEntryId ?: return
    if (isSending) return

    // The toggle can change while paused; the resumed attempt uses it.
    startAttachmentSend(
        entryId = entryId,
        isNew = false,
        attachments = outgoingAttachments()
    )
}

internal fun DialogScreenViewModel.sendRecordedMedia(recording: RecordedMedia) {
    val currentSession = session ?: return
    if (isSendingRecording) return

    isSendingRecording = true
    recordingError = null

    viewModelScope.launch {
        val durationSeconds = (recording.durationMs / 1000L)
            .toInt()
            .coerceAtLeast(1)

        val result = when (recording.kind) {
            MediaRecordingKind.Voice -> currentSession.sendVoiceNote(
                providerDialogId = providerDialogId,
                path = recording.path,
                durationSeconds = durationSeconds,
                threadId = threadId
            )

            MediaRecordingKind.VideoNote -> currentSession.sendVideoNote(
                providerDialogId = providerDialogId,
                path = recording.path,
                durationSeconds = durationSeconds,
                threadId = threadId
            )
        }

        isSendingRecording = false

        result.onSuccess {
            // The recording's file is deliberately kept: `sendMessage` only
            // queues the upload, so deleting the local file here made TDLib
            // drop a voice note or a circle before it reached the server.
            // Old recordings are pruned by the recorder on its next start.
            recordedMedia = null
            scrollRequest = ScrollRequest.Latest
        }.onFailure { failure ->
            AppLog.error(
                "send",
                "Could not send a ${recording.kind} to $providerDialogId: " +
                    (failure.message ?: "unknown error"),
                failure
            )

            // Keep the review dialog open so the note can be retried.
            recordingError = failure.message ?: "Failed to send the recording"
            recordedMedia = recording
        }
    }
}

/** Sends a composed checklist as its own message. */
internal fun DialogScreenViewModel.sendChecklist(draft: ChecklistDraft) {
    val currentSession = session ?: return
    val replyToMessageId = replyingTo?.messageId

    viewModelScope.launch {
        currentSession.sendChecklist(
            providerDialogId = providerDialogId,
            title = draft.title,
            tasks = draft.tasks,
            othersCanAddTasks = draft.othersCanAddTasks,
            othersCanMarkTasksAsDone = draft.othersCanMarkTasksAsDone,
            replyToMessageId = replyToMessageId,
            threadId = threadId
        ).onSuccess {
            replyingTo = null
            replyQuote = null
            scrollRequest = ScrollRequest.Latest
        }.onFailure { failure ->
            error = failure.message ?: "Failed to send the checklist"
        }
    }
}

/** Appends tasks to a checklist that is already on the server. */
internal fun DialogScreenViewModel.addChecklistTasks(
    target: ChatMessage,
    tasks: List<String>
) {
    val currentSession = session ?: return

    viewModelScope.launch {
        currentSession.addChecklistTasks(
            providerDialogId = providerDialogId,
            messageId = target.messageId,
            tasks = tasks
        ).onFailure { failure ->
            error = failure.message ?: "Failed to add tasks"
        }
    }
}

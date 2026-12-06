package com.mrboomdev.scrollix.data.api

import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.File
import dev.g000sha256.tdl.dto.Message
import dev.g000sha256.tdl.dto.MessageAnimation
import dev.g000sha256.tdl.dto.MessageAudio
import dev.g000sha256.tdl.dto.MessageDocument
import dev.g000sha256.tdl.dto.MessagePhoto
import dev.g000sha256.tdl.dto.MessageSendingStateFailed
import dev.g000sha256.tdl.dto.MessageSendingStatePending
import dev.g000sha256.tdl.dto.MessageVideo
import dev.g000sha256.tdl.dto.MessageVideoNote
import dev.g000sha256.tdl.dto.MessageVoiceNote
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import com.mrboomdev.scrollix.data.model.MessageScheduling
import com.mrboomdev.scrollix.data.model.OutgoingAttachment
import com.mrboomdev.scrollix.data.model.sessionExceptionFrom

/** How many already-finished sends are kept for a late waiter. */
private const val MaxRememberedSendResults = 64

/**
 * One TDLib message created for a local file. A paused upload is cancelled by
 * deleting this pending message: TDLib stops its upload and keeps the parts it
 * already received, so resuming re-sends the same path and continues.
 */
internal data class PendingUploadMessage(
    val chatId: Long,
    val messageId: Long
)

/**
 * Remembers the pending TDLib message for a local path. The outbox entry stays
 * alive until the send finishes, which is what keeps the background upload
 * notification and Pause all working for queued offline sends too.
 */
internal suspend fun TelegramSession.trackPendingUpload(path: String, message: Message) {
    if (path.isBlank()) return

    pendingUploadMutex.withLock {
        pendingUploadMessages
            .getOrPut(path) { mutableSetOf() }
            .add(PendingUploadMessage(chatId = message.chatId, messageId = message.id))

        // Keyed by file id, because the path TDLib uploads from is not always
        // the one the reader picked.
        message.uploadedFiles().forEach { file ->
            pendingUploadFileIds[file.id] = path
        }
    }
}

/** Every local file a message content uploads. */
private fun Message.uploadedFiles(): List<File> = when (val body = content) {
    is MessageDocument -> listOf(body.document.document)
    is MessagePhoto -> body.photo.sizes.map { size -> size.photo }
    is MessageVideo -> listOf(body.video.video)
    is MessageAnimation -> listOf(body.animation.animation)
    is MessageAudio -> listOf(body.audio.audio)
    is MessageVoiceNote -> listOf(body.voiceNote.voice)
    is MessageVideoNote -> listOf(body.videoNote.video)
    else -> emptyList()
}

/**
 * Waits for every message of a file send and keeps its local paths mapped to
 * the pending TDLib messages. Scheduled sends are acknowledged by the server
 * without uploading yet, so they intentionally skip the wait.
 */
internal suspend fun TelegramSession.awaitFileSend(
    messages: List<Message>,
    attachments: List<OutgoingAttachment>,
    scheduling: MessageScheduling?
): Result<Unit> {
    if (scheduling != null) return Result.success(Unit)

    messages.forEachIndexed { index, message ->
        if (message.sendingState !is MessageSendingStatePending) return@forEachIndexed

        attachments.getOrNull(index)?.path?.let { path ->
            trackPendingUpload(path, message)
        }
    }

    // Every file of the album is waited for even after one failed: an album is
    // uploaded in parallel, so the rest may still be delivered. Returning on
    // the first failure left those messages on the server while the entry
    // stayed failed, and a retry sent the album a second time.
    var failure: Result<Unit>? = null

    for (message in messages) {
        val result = awaitMessageSent(message)
        if (result.isFailure && failure == null) failure = result
    }

    return failure ?: Result.success(Unit)
}

/**
 * Waits for one message to leave the "pending" state. The send call returns as
 * soon as TDLib stores the message locally, long before its bytes reach the
 * server, so the wait is what turns the outbox entry into a real upload.
 *
 * A message that already finished before this was called is reported from
 * [TdlResult] instead of waiting forever.
 */
internal suspend fun TelegramSession.awaitMessageSent(message: Message): Result<Unit> {
    val initial = message.sendingState

    if (initial is MessageSendingStateFailed) {
        return Result.failure(sessionExceptionFrom("Message send failed"))
    }

    if (initial !is MessageSendingStatePending) {
        return Result.success(Unit)
    }

    val waiter = CompletableDeferred<Result<Unit>>()

    // The outcome can already be known: TDLib delivers a small file before the
    // first `getMessage`. Checking and registering under the same lock keeps
    // the update from slipping between the two.
    val alreadyFinished = pendingUploadMutex.withLock {
        completedSendResults.remove(message.id).also { finished ->
            if (finished == null) pendingSendWaiters[message.id] = waiter
        }
    }

    if (alreadyFinished != null) {
        forgetPendingMessage(message.id)
        return alreadyFinished
    }

    try {
        when (val current = client.getMessage(message.chatId, message.id)) {
            is TdlResult.Success -> when (val state = current.result.sendingState) {
                is MessageSendingStateFailed -> {
                    forgetPendingMessage(message.id)
                    return Result.failure(sessionExceptionFrom("Message send failed"))
                }

                is MessageSendingStatePending -> Unit
                else -> {
                    forgetPendingMessage(message.id)
                    return Result.success(Unit)
                }
            }

            // A temporary message that no longer exists was replaced by the
            // server copy, which is what a successful send looks like. It used
            // to be reported as "Not Found": the album was delivered while the
            // sheet claimed every file was lost, and a retry sent it again.
            is TdlResult.Failure -> if (current.code == 404) {
                val outcome = pendingUploadMutex.withLock {
                    completedSendResults.remove(message.id)
                }

                if (outcome != null) {
                    forgetPendingMessage(message.id)
                    return outcome
                }

                // The outcome update may still be on its way; a real failure
                // arrives as a failed sending state above.
                val waited = withTimeoutOrNull(2_000) { waiter.await() }
                forgetPendingMessage(message.id)
                return waited ?: Result.success(Unit)
            } else {
                forgetPendingMessage(message.id)
                return Result.failure(current.toSessionException())
            }
        }

        return waiter.await()
    } finally {
        pendingUploadMutex.withLock { pendingSendWaiters.remove(message.id) }
    }
}

/**
 * Finishes the waiter of a sent/failed message and forgets its path mapping.
 * Called from the update stream for [dev.g000sha256.tdl.dto.UpdateMessageSendSucceeded]
 * and [dev.g000sha256.tdl.dto.UpdateMessageSendFailed].
 */
internal suspend fun TelegramSession.completePendingSend(
    oldMessageId: Long,
    result: Result<Unit>
) {
    val waiter = pendingUploadMutex.withLock {
        val removed = pendingSendWaiters.remove(oldMessageId)

        // Nobody waits yet: keep the outcome for the call that is about to.
        if (removed == null) {
            completedSendResults[oldMessageId] = result

            while (completedSendResults.size > MaxRememberedSendResults) {
                completedSendResults.remove(completedSendResults.keys.first())
            }
        }

        forgetPendingMessageLocked(oldMessageId)
        removed
    }

    // Never complete a continuation while holding the mutex: its finally block
    // removes the same waiter and would deadlock a non-reentrant lock.
    waiter?.complete(result)
}

/** Drops a message from the path map after it finished outside an update. */
private suspend fun TelegramSession.forgetPendingMessage(messageId: Long) {
    pendingUploadMutex.withLock { forgetPendingMessageLocked(messageId) }
}

private fun TelegramSession.forgetPendingMessageLocked(messageId: Long) {
    pendingUploadMessages.values.forEach { messages ->
        messages.removeAll { pending -> pending.messageId == messageId }
    }

    pendingUploadMessages.entries.removeAll { (_, messages) -> messages.isEmpty() }

    pendingUploadFileIds.entries.removeAll { (_, path) -> path !in pendingUploadMessages }
}

/**
 * Stops the bytes of an in-flight send. TDLib exposes no cancel-upload call
 * for message files, but deleting the pending message stops its upload. The
 * path may be sent again by Resume; TDLib reuses the parts it already has.
 */
internal suspend fun TelegramSession.pauseUploadImpl(path: String): Result<Unit> {
    val (messages, waiters) = pendingUploadMutex.withLock {
        val pending = pendingUploadMessages.remove(path)?.toList().orEmpty()
        pendingUploadFileIds.entries.removeAll { (_, tracked) -> tracked == path }
        pending to pending.mapNotNull { message ->
            pendingSendWaiters.remove(message.messageId)
        }
    }

    if (messages.isEmpty()) return Result.success(Unit)

    waiters.forEach { waiter ->
        waiter.complete(Result.failure(sessionExceptionFrom("Upload paused")))
    }

    var failure: Throwable? = null

    for (pending in messages) {
        when (val result = client.deleteMessages(
            chatId = pending.chatId,
            messageIds = longArrayOf(pending.messageId),
            revoke = false
        )) {
            is TdlResult.Success -> removeMessages(
                chatId = pending.chatId,
                messageIds = longArrayOf(pending.messageId)
            )

            is TdlResult.Failure -> failure = result.toSessionException()
        }
    }

    return failure?.let { Result.failure(it) } ?: Result.success(Unit)
}

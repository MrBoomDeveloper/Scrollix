package com.mrboomdev.scrollix.data.api

import com.mrboomdev.scrollix.data.model.CustomEmojiSpan
import com.mrboomdev.scrollix.data.model.MessageTextFormat
import com.mrboomdev.scrollix.data.model.OutgoingAttachment
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.FormattedText
import dev.g000sha256.tdl.dto.InputDocument
import dev.g000sha256.tdl.dto.InputFileLocal
import dev.g000sha256.tdl.dto.InputMessageDocument
import dev.g000sha256.tdl.dto.InputMessagePhoto
import dev.g000sha256.tdl.dto.InputMessageVideoNote
import dev.g000sha256.tdl.dto.InputMessageVoiceNote
import dev.g000sha256.tdl.dto.InputPhoto
import dev.g000sha256.tdl.dto.InputVideoNote
import dev.g000sha256.tdl.dto.InputVoiceNote
import dev.g000sha256.tdl.dto.InputMessageContent
import dev.g000sha256.tdl.dto.MessageTopic
import dev.g000sha256.tdl.dto.MessageTopicDirectMessages
import dev.g000sha256.tdl.dto.MessageTopicForum
import kotlinx.coroutines.CancellationException

/** Both topic flavours, monoforum first; a forum call fails on a monoforum. */
private fun topicCandidates(topicId: Long): List<MessageTopic> = listOf(
    MessageTopicDirectMessages(topicId),
    MessageTopicForum(topicId.toInt())
)

internal suspend fun TelegramSession.sendTopicFilesImpl(
    providerDialogId: String,
    topicId: Long,
    attachments: List<OutgoingAttachment>,
    caption: String,
    customEmojis: List<CustomEmojiSpan>,
    formatting: List<MessageTextFormat>
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid dialog id"))

    if (attachments.isEmpty()) {
        return Result.failure(IllegalArgumentException("No attachments selected"))
    }

    if (attachments.size > 10) {
        return Result.failure(IllegalArgumentException("An album can contain at most 10 files"))
    }

    val trimmed = caption.trim()
    val contents = attachments.mapIndexed { index, attachment ->
        val fileCaption = if (index == 0 && trimmed.isNotEmpty()) {
            FormattedText(
                text = trimmed,
                entities = customEmojiEntities(caption, customEmojis) +
                    formattingEntities(caption, formatting)
            )
        } else {
            null
        }

        if (attachment.asPhoto) {
            val dimensions = imageDimensions(attachment.path)
            InputMessagePhoto(
                photo = InputPhoto(
                    photo = InputFileLocal(attachment.path),
                    thumbnail = null,
                    video = null,
                    addedStickerFileIds = intArrayOf(),
                    width = dimensions?.first ?: 0,
                    height = dimensions?.second ?: 0
                ),
                caption = fileCaption,
                showCaptionAboveMedia = false,
                selfDestructType = null,
                hasSpoiler = false
            )
        } else {
            InputMessageDocument(
                document = InputDocument(
                    document = InputFileLocal(attachment.path),
                    thumbnail = null,
                    disableContentTypeDetection = false
                ),
                caption = fileCaption
            )
        }
    }

    return try {
        var lastFailure: TdlResult.Failure? = null

        for (topic in topicCandidates(topicId)) {
            if (contents.size == 1) {
                val result = client.sendMessage(
                    chatId = chatId,
                    topicId = topic,
                    inputMessageContent = contents.single()
                )

                when (result) {
                    is TdlResult.Success -> {
                        upsertMessage(result.result)
                        return awaitFileSend(
                            messages = listOf(result.result),
                            attachments = attachments,
                            scheduling = null
                        )
                    }

                    is TdlResult.Failure -> lastFailure = result
                }
            } else {
                val result = client.sendMessageAlbum(
                    chatId = chatId,
                    topicId = topic,
                    inputMessageContents = contents.toTypedArray()
                )

                when (result) {
                    is TdlResult.Success -> {
                        val messages = result.result.messages.filterNotNull()
                        messages.forEach(::upsertMessage)
                        return awaitFileSend(
                            messages = messages,
                            attachments = attachments,
                            scheduling = null
                        )
                    }

                    is TdlResult.Failure -> lastFailure = result
                }
            }
        }

        Result.failure(lastFailure?.toSessionException() ?: Exception("Message was not sent"))
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.sendTopicVoiceNoteImpl(
    providerDialogId: String,
    topicId: Long,
    path: String,
    durationSeconds: Int
): Result<Unit> {
    val content = InputMessageVoiceNote(
        voiceNote = InputVoiceNote(
            voiceNote = InputFileLocal(path),
            duration = durationSeconds.coerceAtLeast(1),
            waveform = byteArrayOf()
        ),
        caption = FormattedText("", emptyArray()),
        selfDestructType = null
    )

    return sendTopicContent(providerDialogId, topicId, content)
}

internal suspend fun TelegramSession.sendTopicVideoNoteImpl(
    providerDialogId: String,
    topicId: Long,
    path: String,
    durationSeconds: Int
): Result<Unit> {
    val content = InputMessageVideoNote(
        videoNote = InputVideoNote(
            videoNote = InputFileLocal(path),
            thumbnail = null,
            duration = durationSeconds.coerceIn(1, 60),
            length = 240
        ),
        selfDestructType = null
    )

    return sendTopicContent(providerDialogId, topicId, content)
}

private suspend fun TelegramSession.sendTopicContent(
    providerDialogId: String,
    topicId: Long,
    content: InputMessageContent
): Result<Unit> {
    val chatId = providerDialogId.toLongOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid dialog id"))

    return try {
        var lastFailure: TdlResult.Failure? = null

        for (topic in topicCandidates(topicId)) {
            when (val result = client.sendMessage(
                chatId = chatId,
                topicId = topic,
                inputMessageContent = content
            )) {
                is TdlResult.Success -> {
                    upsertMessage(result.result)
                    return Result.success(Unit)
                }

                is TdlResult.Failure -> lastFailure = result
            }
        }

        Result.failure(lastFailure?.toSessionException() ?: Exception("Message was not sent"))
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

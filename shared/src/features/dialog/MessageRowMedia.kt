package com.mrboomdev.scrollix.features.dialog

import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.features.dialog.media.ChatAnimationPreview
import com.mrboomdev.scrollix.features.dialog.media.ChatSticker
import com.mrboomdev.scrollix.features.dialog.media.ChatVideoPreview
import com.mrboomdev.scrollix.features.dialog.media.MessageGallery
import com.mrboomdev.scrollix.features.dialog.message.MessageChecklistCard
import com.mrboomdev.scrollix.features.dialog.message.MessageFileCard
import com.mrboomdev.scrollix.ui.components.MediaViewer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The media slot of one message row: a checklist, a poll, a gallery, an album
 * or a single attachment. Returns the lambda [MessageBubble] draws, or null
 * when the message has nothing to show.
 *
 * Row state stays in the message area; this only reports what the user did, so
 * the two files stay independent.
 */
@Composable
internal fun rememberMessageMediaContent(
    message: ChatMessage,
    session: AccountSession?,
    scope: CoroutineScope,
    customEmojiData: Map<Long, ByteArray>,
    customEmojiAdaptive: Set<Long>,
    onOpenStickerSet: (Long) -> Unit,
    onAddChecklistTasks: (ChatMessage) -> Unit,
    onError: (String) -> Unit
): (@Composable () -> Unit)? {
    val checklist = message.checklist
    val poll = message.poll
    val mediaItems = message.allMedia
    val media = mediaItems.firstOrNull()

    return when {
        checklist != null -> {
            {
                MessageChecklistCard(
                    checklist = checklist,
                    isOutgoing = message.isOutgoing,
                    customEmojiData = customEmojiData,
                    customEmojiAdaptive = customEmojiAdaptive,
                    onToggleTask = { task ->
                        if (session != null && checklist.canMarkTasksAsDone) {
                            scope.launch {
                                session.setChecklistTasksDone(
                                    providerDialogId = message.providerDialogId,
                                    messageId = message.messageId,
                                    taskIds = listOf(task.id),
                                    done = !task.isDone
                                ).onFailure { throwable ->
                                    onError(
                                        throwable.message ?: "Failed to update the checklist"
                                    )
                                }
                            }
                        }
                    },
                    onAddTasks = if (
                        checklist.canAddTasks &&
                        session?.supportsChecklistAuthoring == true
                    ) {
                        { onAddChecklistTasks(message) }
                    } else {
                        null
                    }
                )
            }
        }

        poll != null -> {
            {
                MessagePollCard(
                    poll = poll,
                    isOutgoing = message.isOutgoing,
                    session = session,
                    customEmojiData = customEmojiData,
                    customEmojiAdaptive = customEmojiAdaptive,
                    canClose = message.isOutgoing && session?.supportsPollClosing == true,
                    onClosePoll = {
                        if (session != null) {
                            scope.launch {
                                session.stopPoll(
                                    providerDialogId = message.providerDialogId,
                                    messageId = message.messageId
                                ).onFailure { throwable ->
                                    onError(throwable.message ?: "Failed to stop the poll")
                                }
                            }
                        }
                    },
                    onOptionClick = { option ->
                        if (session != null) {
                            scope.launch {
                                val optionIds = if (poll.allowsMultipleAnswers) {
                                    val chosen = poll.options
                                        .filter { it.isChosen }
                                        .map { it.id }

                                    if (option.isChosen) {
                                        chosen - option.id
                                    } else {
                                        chosen + option.id
                                    }
                                } else {
                                    listOf(option.id)
                                }

                                session.votePoll(
                                    providerDialogId = message.providerDialogId,
                                    messageId = message.messageId,
                                    optionIds = optionIds
                                ).onFailure { throwable ->
                                    onError(throwable.message ?: "Failed to vote")
                                }
                            }
                        }
                    },
                    onRetractVote = {
                        if (session != null) {
                            scope.launch {
                                session.votePoll(
                                    providerDialogId = message.providerDialogId,
                                    messageId = message.messageId,
                                    optionIds = emptyList()
                                ).onFailure { throwable ->
                                    onError(throwable.message ?: "Failed to retract vote")
                                }
                            }
                        }
                    }
                )
            }
        }

        mediaItems.size > 1 && mediaItems.all { item -> item.isGalleryMedia() } -> {
            {
                MessageGallery(
                    media = mediaItems,
                    session = session
                ) { index ->
                    MediaViewer.showGallery(
                        media = mediaItems,
                        initialIndex = index,
                        session = session,
                        caption = message.text
                    )
                }
            }
        }

        mediaItems.size > 1 -> {
            {
                // A media album can contain documents. Those must render as file
                // cards, not be sent through the image gallery.
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (item in mediaItems) {
                        when (item.kind) {
                            MessageMediaKind.Photo -> MessageImagePreview(
                                media = item,
                                session = session
                            ) {
                                MediaViewer.showImage(item, session, caption = message.text)
                            }

                            MessageMediaKind.Video -> ChatVideoPreview(
                                media = item,
                                session = session
                            ) {
                                MediaViewer.showVideo(item, session, caption = message.text)
                            }

                            MessageMediaKind.Animation -> ChatAnimationPreview(
                                media = item,
                                session = session
                            ) {
                                MediaViewer.showVideo(item, session, caption = message.text)
                            }

                            MessageMediaKind.VideoNote -> ChatVideoPreview(
                                media = item,
                                session = session,
                                isRound = true
                            ) {
                                MediaViewer.showVideo(item, session, caption = message.text)
                            }

                            MessageMediaKind.VoiceNote,
                            MessageMediaKind.Audio -> VoiceMessagePlayer(
                                media = item,
                                session = session,
                                isOutgoing = message.isOutgoing
                            )

                            MessageMediaKind.File -> MessageFileCard(
                                media = item,
                                session = session,
                                isOutgoing = message.isOutgoing
                            )

                            MessageMediaKind.Sticker -> ChatSticker(
                                media = item,
                                session = session,
                                onClick = {
                                    item.stickerSetId?.let { setId -> onOpenStickerSet(setId) }
                                }
                            )
                        }
                    }
                }
            }
        }

        media == null -> null

        media.kind == MessageMediaKind.Photo -> {
            {
                MessageImagePreview(media = media, session = session) {
                    MediaViewer.showImage(
                        media = media,
                        session = session,
                        caption = message.text
                    )
                }
            }
        }

        media.kind == MessageMediaKind.Sticker -> {
            {
                ChatSticker(
                    media = media,
                    session = session,
                    onClick = {
                        media.stickerSetId?.let { setId -> onOpenStickerSet(setId) }
                    }
                )
            }
        }

        media.kind == MessageMediaKind.Animation -> {
            {
                ChatAnimationPreview(media, session) {
                    MediaViewer.showVideo(
                        media = media,
                        session = session,
                        caption = message.text
                    )
                }
            }
        }

        media.kind == MessageMediaKind.Video -> {
            {
                ChatVideoPreview(media, session) {
                    MediaViewer.showVideo(
                        media = media,
                        session = session,
                        caption = message.text
                    )
                }
            }
        }

        media.kind == MessageMediaKind.VideoNote -> {
            {
                ChatVideoPreview(media, session, isRound = true) {
                    MediaViewer.showVideo(
                        media = media,
                        session = session,
                        caption = message.text
                    )
                }
            }
        }

        media.kind == MessageMediaKind.VoiceNote ||
            media.kind == MessageMediaKind.Audio -> {
            { VoiceMessagePlayer(media, session, message.isOutgoing) }
        }

        media.kind == MessageMediaKind.File -> {
            {
                MessageFileCard(
                    media = media,
                    session = session,
                    isOutgoing = message.isOutgoing
                )
            }
        }

        else -> null
    }
}

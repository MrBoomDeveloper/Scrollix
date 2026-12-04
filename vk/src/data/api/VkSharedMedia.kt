package com.mrboomdev.scrollix.data.vk

import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.model.SessionErrorCode
import com.mrboomdev.scrollix.data.model.SessionException
import com.mrboomdev.scrollix.data.model.SharedMediaKind
import com.mrboomdev.scrollix.data.vk.network.parsePeerId

/** Pages of `messages.getHistory` read per shared-media request. */
private const val SharedMediaHistoryPageSize = 200

/** At most this many history pages are scanned for one shared-media page. */
private const val SharedMediaMaxPages = 5

/**
 * VK has no shared-media method that also names the sender and the date, and
 * `messages.getHistoryAttachments` returns only `message_id` and the
 * attachment. The history is paged and filtered instead, so the grid keeps the
 * real timestamp, text and sender of every message.
 *
 * [fromMessageId] is the global message id of the last row already shown; the
 * next page starts right below it.
 */
internal suspend fun VkSession.loadVkSharedMedia(
    providerDialogId: String,
    kind: SharedMediaKind,
    fromMessageId: Long,
    limit: Int
): List<ChatMessage> {
    val peerId = parsePeerId(providerDialogId)
        ?: throw SessionException(SessionErrorCode.InvalidRequest, "Invalid VK peer id")

    if (api == null) {
        throw SessionException(SessionErrorCode.Network, "VK is not connected")
    }

    val wanted = limit.coerceIn(1, 100)
    val collected = mutableListOf<ChatMessage>()
    var cursor = fromMessageId
    var pages = 0

    while (collected.size < wanted && pages < SharedMediaMaxPages) {
        pages++

        val page = fetchHistory(peerId, cursor, SharedMediaHistoryPageSize)
        if (page.messages.isEmpty()) break

        collected += page.messages
            .filter { message -> kind.matchesMessage(message) }
            .sortedByDescending { message -> message.messageId }

        val oldest = page.messages.minOfOrNull { message -> message.messageId } ?: break
        if (oldest <= 1) break
        if (cursor > 0 && oldest >= cursor) break

        // The anchor is included in the next page again and removed by the
        // id dedupe below; skipping it with `oldest - 1` would lose a message
        // when ids are not contiguous.
        cursor = oldest
    }

    return collected
        .distinctBy { message -> message.messageId }
        .take(wanted)
}

private fun SharedMediaKind.matchesMessage(message: ChatMessage): Boolean {
    val media = message.media

    return when (this) {
        SharedMediaKind.Photo -> media?.kind == MessageMediaKind.Photo
        SharedMediaKind.Video -> media?.kind == MessageMediaKind.Video
        SharedMediaKind.Animation -> media?.kind == MessageMediaKind.Animation
        SharedMediaKind.Voice -> media?.kind == MessageMediaKind.VoiceNote
        SharedMediaKind.File ->
            media?.kind == MessageMediaKind.File || media?.kind == MessageMediaKind.Audio
        SharedMediaKind.Link -> message.linkPreview != null
    }
}

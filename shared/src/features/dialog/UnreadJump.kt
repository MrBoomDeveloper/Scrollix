package com.mrboomdev.scrollix.features.dialog

import com.mrboomdev.scrollix.data.model.ChatMessage

/**
 * Row the unread jump should land on. The boundary is stored as the raw id of
 * the first unread message, which may be any member of a media album, so the
 * row that owns the id is looked up instead of assuming a plain message row.
 * Returns null when the anchor is unknown or has not been loaded yet.
 */
internal fun unreadJumpRowId(messages: List<ChatMessage>, anchorMessageId: Long?): String? =
    anchorMessageId?.let { id ->
        messages.firstOrNull { message -> id in message.allMessageIds }?.rowId
    }

/**
 * How many unread messages are still below the top edge.
 *
 * The chat opens on the first unread message, so everything after it is
 * unread; scrolling past the boundary has to subtract the rows that moved
 * above the viewport. Counting rows from the top edge alone over-counted
 * outgoing messages and kept a full badge after every unread row had already
 * been passed.
 *
 * Albums are one row but several messages, so their [ChatMessage.allMessageIds]
 * is the weight. Service messages and this account's own messages never count
 * toward the unread badge.
 */
internal fun unreadRemaining(
    messages: List<ChatMessage>,
    anchorRowIndex: Int,
    firstVisibleIndex: Int,
    unreadAtOpen: Int
): Int {
    if (unreadAtOpen <= 0) return 0
    if (anchorRowIndex < 0) return unreadAtOpen
    if (firstVisibleIndex <= anchorRowIndex) return unreadAtOpen

    val passed = messages
        .subList(anchorRowIndex, firstVisibleIndex.coerceAtMost(messages.size))
        .sumOf { message ->
            if (message.isOutgoing || message.isService) {
                0
            } else {
                message.allMessageIds.size
            }
        }

    return (unreadAtOpen - passed).coerceIn(0, unreadAtOpen)
}

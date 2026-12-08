package com.mrboomdev.scrollix.data.notifications

import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotificationCoordinatorTest {
    @Test
    fun `the first observation only seeds the counter`() {
        assertFalse(
            shouldShowMessageNotification(
                previousUnread = null,
                unread = 4,
                isSavedMessages = false,
                scopeMuted = false,
                dialogMuted = false,
                isVisible = false
            )
        )
    }

    @Test
    fun `an increasing unread count notifies`() {
        assertTrue(
            shouldShowMessageNotification(
                previousUnread = 1,
                unread = 2,
                isSavedMessages = false,
                scopeMuted = false,
                dialogMuted = false,
                isVisible = false
            )
        )
    }

    @Test
    fun `the same or a lower count stays silent`() {
        assertFalse(decision(previous = 2, unread = 2))
        assertFalse(decision(previous = 2, unread = 1))
    }

    @Test
    fun `saved messages never notify`() {
        assertFalse(decision(isSavedMessages = true))
    }

    @Test
    fun `a muted scope or chat stays silent`() {
        assertFalse(decision(scopeMuted = true))
        assertFalse(decision(dialogMuted = true))
    }

    @Test
    fun `the visible open chat is suppressed`() {
        assertFalse(decision(isVisible = true))
    }

    @Test
    fun `all conditions pass for a background chat`() {
        assertTrue(decision())
    }

    @Test
    fun `a spoiler picture never reaches the notification`() {
        assertFalse(
            media(kind = MessageMediaKind.Photo, isSpoiler = true)
                .notificationPictureAllowed()
        )
    }

    @Test
    fun `only picture media is attached to the notification`() {
        assertTrue(media(MessageMediaKind.Photo).notificationPictureAllowed())
        assertTrue(media(MessageMediaKind.Video).notificationPictureAllowed())
        assertTrue(media(MessageMediaKind.Animation).notificationPictureAllowed())
        assertTrue(media(MessageMediaKind.VideoNote).notificationPictureAllowed())

        assertFalse(media(MessageMediaKind.Sticker).notificationPictureAllowed())
        assertFalse(media(MessageMediaKind.VoiceNote).notificationPictureAllowed())
        assertFalse(media(MessageMediaKind.Audio).notificationPictureAllowed())
        assertFalse(media(MessageMediaKind.File).notificationPictureAllowed())
    }

    private fun media(
        kind: MessageMediaKind,
        isSpoiler: Boolean = false
    ): MessageMedia = MessageMedia(kind = kind, isSpoiler = isSpoiler)

    private fun decision(
        previous: Int? = 1,
        unread: Int = 2,
        isSavedMessages: Boolean = false,
        scopeMuted: Boolean = false,
        dialogMuted: Boolean = false,
        isVisible: Boolean = false
    ): Boolean = shouldShowMessageNotification(
        previousUnread = previous,
        unread = unread,
        isSavedMessages = isSavedMessages,
        scopeMuted = scopeMuted,
        dialogMuted = dialogMuted,
        isVisible = isVisible
    )
}

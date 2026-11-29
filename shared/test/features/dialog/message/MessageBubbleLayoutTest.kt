package com.mrboomdev.scrollix.features.dialog.message

import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.model.MessageReply

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MessageBubbleLayoutTest {
    @Test
    fun `a caption-less photo is drawn without a bubble`() {
        assertTrue(message(photo()).hasFrameFreeMedia())
        assertTrue(message(video()).hasFrameFreeMedia())
    }

    @Test
    fun `a forward keeps its bubble for the header`() {
        assertFalse(
            message(photo()).copy(forwardedFromName = "Ann").hasFrameFreeMedia()
        )
    }

    @Test
    fun `a blank forward origin is not a header`() {
        assertTrue(
            message(photo()).copy(forwardedFromName = "").hasFrameFreeMedia()
        )
    }

    @Test
    fun `a caption keeps the bubble`() {
        assertFalse(message(photo()).copy(text = "look").hasFrameFreeMedia())
    }

    @Test
    fun `a file or a voice note always has a bubble`() {
        assertFalse(
            message(MessageMedia(kind = MessageMediaKind.File)).hasFrameFreeMedia()
        )
        assertFalse(
            message(MessageMedia(kind = MessageMediaKind.VoiceNote)).hasFrameFreeMedia()
        )
    }

    @Test
    fun `an album of photos and videos stays bare`() {
        val album = message(photo()).copy(
            mediaItems = listOf(photo(), video()),
            media = null
        )

        assertTrue(album.hasFrameFreeMedia())
    }

    @Test
    fun `an album with a document needs the bubble`() {
        val album = message(photo()).copy(
            mediaItems = listOf(
                photo(),
                MessageMedia(kind = MessageMediaKind.File)
            ),
            media = null
        )

        assertFalse(album.hasFrameFreeMedia())
    }

    @Test
    fun `a reply quote keeps the bubble except for stickers and video notes`() {
        val reply = MessageReply(messageId = 3, text = "hi")

        assertFalse(message(photo()).copy(replyTo = reply).hasFrameFreeMedia())
        assertTrue(
            message(MessageMedia(kind = MessageMediaKind.Sticker))
                .copy(replyTo = reply)
                .hasFrameFreeMedia()
        )
    }

    private fun photo() = MessageMedia(kind = MessageMediaKind.Photo)

    private fun video() = MessageMedia(kind = MessageMediaKind.Video)

    private fun message(media: MessageMedia): ChatMessage {
        return ChatMessage(
            providerId = "telegram",
            accountId = "account",
            providerDialogId = "dialog",
            messageId = 7,
            senderId = 1,
            text = "",
            timestamp = 0,
            isOutgoing = true,
            media = media
        )
    }
}

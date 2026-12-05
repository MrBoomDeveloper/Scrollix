package com.mrboomdev.scrollix.data.reddit

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RedditDirectMessageTest {
    @Test
    fun peerRoundTripsThroughTheDialogId() {
        val id = redditDirectMessageId("Snoo_User")

        assertEquals("dm:snoo_user", id)
        assertTrue(isRedditDirectMessage(id))
        assertEquals("snoo_user", redditDirectMessagePeer(id))

        assertFalse(isRedditDirectMessage("Android"))
        assertNull(redditDirectMessagePeer("Android"))
    }

    @Test
    fun receivedMessageIsIncomingAndUnread() {
        val data = Json.parseToJsonElement(INCOMING).jsonObject
        val message = mapRedditDirectMessage("account", "dm:alice", data, "bob")

        assertNotNull(message)
        assertEquals("u/alice", message.senderName)
        assertEquals("Hello there", message.text)
        assertFalse(message.isOutgoing)
        assertFalse(message.isRead)
        assertEquals(100_000L, message.timestamp)
        assertEquals(redditId36ToLong("abc"), message.messageId)
    }

    @Test
    fun sentMessageIsOutgoingAndRead() {
        val data = Json.parseToJsonElement(SENT).jsonObject
        val message = mapRedditDirectMessage("account", "dm:alice", data, "bob")

        assertNotNull(message)
        assertTrue(message.isOutgoing)
        assertTrue(message.isRead)
        // An empty body still shows the subject instead of a blank row.
        assertEquals("re: Hi", message.text)
    }

    private companion object {
        const val INCOMING = """
        {
          "id": "abc",
          "name": "t4_abc",
          "author": "alice",
          "dest": "bob",
          "body": "Hello there",
          "subject": "Hi",
          "created": 100.0,
          "new": true
        }
        """

        const val SENT = """
        {
          "id": "def",
          "name": "t4_def",
          "author": "bob",
          "dest": "alice",
          "body": "",
          "subject": "re: Hi",
          "created": 200.0,
          "new": false
        }
        """
    }
}

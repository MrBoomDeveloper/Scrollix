package com.mrboomdev.scrollix.data.reddit

import com.mrboomdev.scrollix.data.model.DialogKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RedditMatrixChatTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun roomIdsAreRecognisedAsChatRooms() {
        assertTrue(isRedditMatrixRoom("!abc:reddit.com"))
        assertFalse(isRedditMatrixRoom("dm:snoo_user"))
        assertFalse(isRedditMatrixRoom("Android"))
    }

    @Test
    fun syncRoomBecomesADirectDialogWithItsUnreadCount() {
        val root = json.parseToJsonElement(SyncAnswer).jsonObject
        val rooms = parseRedditMatrixRooms(root, ownUserId = "@t2_me:reddit.com")

        assertEquals(1, rooms.size)

        val room = rooms.single()
        assertEquals("!abc:reddit.com", room.id)
        assertEquals("u/Alice", room.title)
        assertEquals(2, room.memberCount)
        assertTrue(room.isDirect)
        assertEquals(3, room.unreadCount)
        assertEquals("Hi!", room.lastMessage)
        assertTrue(room.lastMessageIsOutgoing)
        assertEquals(1_700_000_001_000L, room.lastTimestamp)

        val avatar = room.avatarUrl ?: error("The room avatar should resolve")
        assertTrue(
            avatar.startsWith(
                "https://www.reddit.com/chat/_matrix/media/r0/thumbnail/reddit.com/AbCdEf"
            )
        )
    }

    @Test
    fun groupRoomKeepsItsJoinedMemberCount() {
        val root = json.parseToJsonElement(GroupAnswer).jsonObject
        val room = parseRedditMatrixRooms(root, ownUserId = "@t2_me:reddit.com").single()

        assertEquals("u/Alice", room.title)
        assertEquals(4, room.memberCount)
        assertFalse(room.isDirect)
        assertNull(room.avatarUrl)
    }

    @Test
    fun timelineMapsTextEventsAndSkipsEncryptedOnes() {
        val events = json.parseToJsonElement(TimelineEvents).jsonArray

        val messages = mapRedditMatrixMessages(
            accountId = "account",
            providerDialogId = "!abc:reddit.com",
            ownUserId = "@t2_me:reddit.com",
            members = mapOf(
                "@t2_alice:reddit.com" to "u/Alice",
                "@t2_me:reddit.com" to "u/Me"
            ),
            chunk = events.mapNotNull { event -> event as? kotlinx.serialization.json.JsonObject }
        )

        assertEquals(2, messages.size)
        assertEquals("Hey there", messages.first().text)
        assertEquals("u/Alice", messages.first().senderName)
        assertFalse(messages.first().isOutgoing)
        assertEquals("u/Me", messages.last().senderName)
        assertTrue(messages.last().isOutgoing)
    }

    @Test
    fun imageEventBecomesAPhotoWithItsCaption() {
        val messages = mapRedditMatrixMessages(
            accountId = "account",
            providerDialogId = "!abc:reddit.com",
            ownUserId = "@t2_me:reddit.com",
            members = mapOf("@t2_alice:reddit.com" to "u/Alice"),
            chunk = listOf(
                json.parseToJsonElement(ImageEvent).jsonObject
            )
        )

        val message = messages.single()
        assertEquals("Look at this", message.text)

        val media = message.media ?: error("The image should become media")
        assertEquals(com.mrboomdev.scrollix.data.model.MessageMediaKind.Photo, media.kind)
        assertEquals("cat.jpg", media.fileName)
        assertEquals("image/jpeg", media.mimeType)
        assertEquals(128L, media.width.toLong())
        assertEquals(96L, media.height.toLong())
        assertEquals(
            "https://www.reddit.com/chat/_matrix/media/r0/download/reddit.com/AbCdEf",
            media.fileUniqueId
        )
    }

    @Test
    fun mediaWithoutAnUploadedUrlIsSkipped() {
        val messages = mapRedditMatrixMessages(
            accountId = "account",
            providerDialogId = "!abc:reddit.com",
            ownUserId = "@t2_me:reddit.com",
            members = emptyMap(),
            chunk = listOf(json.parseToJsonElement(ImageWithoutUrl).jsonObject)
        )

        assertTrue(messages.isEmpty())
    }

    @Test
    fun contentTypesAreGuessedFromTheFileName() {
        assertEquals("image/png", matrixContentType("shot.PNG", asPhoto = false))
        assertEquals("video/mp4", matrixContentType("clip.mp4", asPhoto = false))
        assertEquals("application/pdf", matrixContentType("notes.pdf", asPhoto = false))
        assertEquals("image/jpeg", matrixContentType("picked", asPhoto = true))
        assertEquals(
            "application/octet-stream",
            matrixContentType("picked", asPhoto = false)
        )
    }

    @Test
    fun eventIdsKeepAStablePositiveId() {
        val first = redditMatrixMessageId("\$event:reddit.com")

        assertEquals(first, redditMatrixMessageId("\$event:reddit.com"))
        assertTrue(first > 0)
    }

    @Test
    fun nonMatrixAvatarIsRejected() {
        assertNull(redditMatrixMediaUrl("https://example.com/a.png", 96))
        assertNull(redditMatrixMediaUrl("mxc://", 96))
    }

    private companion object {
        const val ImageEvent = """
        {
          "type": "m.room.message", "event_id": "${'$'}image:reddit.com",
          "sender": "@t2_alice:reddit.com", "origin_server_ts": 1700000000000,
          "content": {
            "msgtype": "m.image",
            "body": "cat.jpg",
            "filename": "Look at this",
            "url": "mxc://reddit.com/AbCdEf",
            "info": { "mimetype": "image/jpeg", "size": 4096, "w": 128, "h": 96 }
          }
        }
        """

        const val ImageWithoutUrl = """
        {
          "type": "m.room.message", "event_id": "${'$'}image:reddit.com",
          "sender": "@t2_alice:reddit.com", "origin_server_ts": 1700000000000,
          "content": { "msgtype": "m.image", "body": "broken.jpg" }
        }
        """

        const val SyncAnswer = """
        {
          "rooms": {
            "join": {
              "!abc:reddit.com": {
                "summary": { "m.joined_member_count": 2 },
                "unread_notifications": { "notification_count": 3 },
                "state": {
                  "events": [
                    { "type": "m.room.name", "content": { "name": "u/Alice" } },
                    { "type": "m.room.avatar", "content": { "url": "mxc://reddit.com/AbCdEf" } },
                    { "type": "m.room.member", "state_key": "@t2_alice:reddit.com",
                      "content": { "membership": "join", "displayname": "u/Alice" } },
                    { "type": "m.room.member", "state_key": "@t2_me:reddit.com",
                      "content": { "membership": "join", "displayname": "u/Me" } }
                  ]
                },
                "timeline": {
                  "events": [
                    { "type": "m.room.message", "event_id": "${'$'}first:reddit.com",
                      "sender": "@t2_alice:reddit.com", "origin_server_ts": 1699999990000,
                      "content": { "msgtype": "m.text", "body": "Hey there" } },
                    { "type": "m.room.message", "event_id": "${'$'}second:reddit.com",
                      "sender": "@t2_me:reddit.com", "origin_server_ts": 1700000000000,
                      "content": { "msgtype": "m.text", "body": "Hi!" } },
                    { "type": "m.room.encrypted", "event_id": "${'$'}encrypted:reddit.com",
                      "sender": "@t2_alice:reddit.com", "origin_server_ts": 1700000001000,
                      "content": { "algorithm": "m.megolm.v1.aes-sha2" } }
                  ]
                }
              }
            }
          }
        }
        """

        const val TimelineEvents = """
        [
          { "type": "m.room.message", "event_id": "${'$'}first:reddit.com",
            "sender": "@t2_alice:reddit.com", "origin_server_ts": 1699999990000,
            "content": { "msgtype": "m.text", "body": "Hey there" } },
          { "type": "m.room.message", "event_id": "${'$'}second:reddit.com",
            "sender": "@t2_me:reddit.com", "origin_server_ts": 1700000000000,
            "content": { "msgtype": "m.text", "body": "Hi!" } },
          { "type": "m.room.encrypted", "event_id": "${'$'}encrypted:reddit.com",
            "sender": "@t2_alice:reddit.com", "origin_server_ts": 1700000001000,
            "content": { "algorithm": "m.megolm.v1.aes-sha2" } }
        ]
        """

        const val GroupAnswer = """
        {
          "rooms": {
            "join": {
              "!group:reddit.com": {
                "summary": { "m.joined_member_count": 4 },
                "state": {
                  "events": [
                    { "type": "m.room.member", "state_key": "@t2_alice:reddit.com",
                      "content": { "membership": "join", "displayname": "u/Alice" } },
                    { "type": "m.room.member", "state_key": "@t2_me:reddit.com",
                      "content": { "membership": "join", "displayname": "u/Me" } }
                  ]
                },
                "timeline": { "events": [] }
              }
            }
          }
        }
        """
    }
}

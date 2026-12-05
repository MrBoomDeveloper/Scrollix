package com.mrboomdev.scrollix.data.reddit

import com.mrboomdev.scrollix.data.model.FeedComment
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RedditFeedMappingTest {
    @Test
    fun postPreviewBecomesAFeedItem() {
        val node = Json.parseToJsonElement(POST_PREVIEW).jsonObject
        val item = mapRedditGraphQlFeedItem("account", node)

        assertNotNull(item)
        assertEquals("t3_1yc8r1l", item.id)
        assertEquals("u/bob", item.authorName)
        assertEquals("https://i.redd.it/thumb.jpg", item.authorAvatar?.url)
        assertEquals("r/Android", item.communityName)
        assertEquals("full markdown body", item.body)
        assertEquals("https://i.redd.it/image.jpg", item.imageUrl)
        assertEquals(42, item.likesCount)
        assertEquals(7, item.commentsCount)
        assertEquals(1_796_408_843_000L, item.createdAt)
        assertEquals("Android", item.providerDialogId)
        assertEquals(redditId36ToLong("1yc8r1l"), item.providerMessageId)
    }

    @Test
    fun epochSecondsAreScaledToMillis() {
        val node = Json.parseToJsonElement(
            POST_PREVIEW.replace("\"createdAt\": 1796408843000", "\"createdAt\": 1796408843")
        ).jsonObject

        assertEquals(1_796_408_843_000L, mapRedditGraphQlFeedItem("account", node)?.createdAt)
    }

    @Test
    fun sduiNodesWithoutAPostAreSkipped() {
        val node = Json.parseToJsonElement("""{"__typename": "AdSpotlightVideoCell"}""")
            .jsonObject

        assertNull(mapRedditGraphQlFeedItem("account", node))
    }

    @Test
    fun commentTreeIsFlattenedWithItsDepth() {
        val children = Json.parseToJsonElement(COMMENTS).jsonArray
            .map { element -> element.jsonObject }

        val comments = mutableListOf<FeedComment>()
        collectRedditComments(children, comments)

        assertEquals(2, comments.size)

        val top = comments[0]
        assertEquals("u/alice", top.authorName)
        assertEquals("t1_c1", top.id)
        assertEquals("Top level", top.body)
        assertEquals(0, top.depth)
        assertEquals(5, top.score)
        assertTrue(top.isOp)
        assertEquals(100_000L, top.createdAt)

        val reply = comments[1]
        assertEquals(1, reply.depth)
        assertTrue(reply.isDeleted)
        assertEquals("t1_c2", reply.id)
    }

    @Test
    fun morePlaceholderIsNotAComment() {
        val node = Json.parseToJsonElement(
            """{"kind": "more", "data": {"count": 3, "id": "abc"}}"""
        ).jsonObject

        val comments = mutableListOf<FeedComment>()
        collectRedditComments(listOf(node), comments)

        assertEquals(0, comments.size)
    }

    private companion object {
        const val POST_PREVIEW = """
        {
          "__typename": "PostPreviewComponent",
          "id": "component-1",
          "post": {
            "__typename": "SubredditPost",
            "id": "t3_1yc8r1l",
            "createdAt": 1796408843000,
            "title": "Hello Reddit",
            "isNsfw": false,
            "isSpoiler": false,
            "score": 42,
            "commentCount": 7,
            "permalink": "/r/Android/comments/1yc8r1l/hello/",
            "content": { "preview": "short preview", "markdown": "full markdown body" },
            "authorInfo": {
              "__typename": "Redditor",
              "id": "t2_1",
              "displayName": "bob",
              "prefixedName": "u/bob",
              "icon": { "url": "https://i.redd.it/thumb.jpg" }
            },
            "media": {
              "still": {
                "content": {
                  "url": "https://i.redd.it/image.jpg",
                  "dimensions": { "width": 640, "height": 480 }
                }
              }
            },
            "subreddit": { "name": "Android", "prefixedName": "r/Android" }
          }
        }
        """

        const val COMMENTS = """
        [
          {
            "kind": "t1",
            "data": {
              "id": "c1",
              "name": "t1_c1",
              "author": "alice",
              "body": "Top level",
              "score": 5,
              "created_utc": 100,
              "depth": 0,
              "is_submitter": true,
              "replies": {
                "kind": "Listing",
                "data": {
                  "children": [
                    {
                      "kind": "t1",
                      "data": {
                        "id": "c2",
                        "name": "t1_c2",
                        "author": "[deleted]",
                        "body": "",
                        "depth": 1,
                        "removed": true
                      }
                    }
                  ]
                }
              }
            }
          },
          {
            "kind": "more",
            "data": { "count": 3, "id": "abc" }
          }
        ]
        """
    }
}

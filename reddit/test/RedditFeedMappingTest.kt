package com.mrboomdev.scrollix.data.reddit

import com.mrboomdev.scrollix.data.model.FeedComment
import com.mrboomdev.scrollix.data.model.FeedMediaKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RedditFeedMappingTest {
    @Test
    fun listingPostCarriesItsProfilesAndEveryGalleryImage() {
        val post = Json.parseToJsonElement(GALLERY_POST).jsonObject
        val item = mapRedditFeedItem("account", post)

        assertNotNull(item)
        assertEquals("t3_abc123", item.id)
        assertEquals("u/bob", item.authorName)
        assertEquals("bob", item.authorHandle)
        assertEquals("r/Android", item.communityName)
        assertEquals("Android", item.communityId)
        assertEquals(1_796_408_843_000L, item.createdAt)

        // gallery_data decides the order, not the metadata's key order, and
        // `&amp;` is unescaped or the image link never loads.
        assertEquals(2, item.media.size)
        assertEquals(
            "https://i.redd.it/two.jpg?width=800&format=pjpg",
            item.media[0].url
        )
        assertEquals(800, item.media[0].width)
        assertEquals(1000, item.media[0].height)
        assertEquals("https://i.redd.it/one.jpg", item.media[1].url)
        assertTrue(item.media.all { media -> media.kind == FeedMediaKind.Photo })
    }

    @Test
    fun animatedGalleryItemStaysAGif() {
        val post = Json.parseToJsonElement(
            """
            {
              "id": "anim",
              "title": "Animated gallery",
              "author": "bob",
              "is_gallery": true,
              "gallery_data": { "items": [ { "media_id": "a1" } ] },
              "media_metadata": {
                "a1": {
                  "e": "AnimatedImage",
                  "s": { "u": "https://i.redd.it/anim.gif", "x": 400, "y": 400 }
                }
              }
            }
            """
        ).jsonObject

        val item = mapRedditFeedItem("account", post)

        assertNotNull(item)
        assertEquals(FeedMediaKind.Gif, item.media.single().kind)
    }

    @Test
    fun videoPostIsPlayableAndKeepsItsStill() {
        val post = Json.parseToJsonElement(VIDEO_POST).jsonObject
        val item = mapRedditFeedItem("account", post)

        assertNotNull(item)
        assertEquals(1, item.media.size)

        val media = item.media.single()
        assertEquals(FeedMediaKind.Video, media.kind)
        assertEquals("https://v.redd.it/xyz/DASH_720.mp4?source=fallback", media.url)
        assertEquals("https://external-preview.redd.it/still.jpg", media.thumbnailUrl)
        assertEquals(1280, media.width)
        assertEquals(720, media.height)
    }

    @Test
    fun aDirectGifLinkBecomesAGif() {
        val post = Json.parseToJsonElement(GIF_POST).jsonObject
        val item = mapRedditFeedItem("account", post)

        assertNotNull(item)

        val media = item.media.single()
        assertEquals(FeedMediaKind.Gif, media.kind)
        assertEquals("https://i.imgur.com/animated.gif", media.url)
        assertEquals("https://preview.redd.it/first-frame.png", media.thumbnailUrl)
    }

    @Test
    fun aGifWithAnMp4PreviewBecomesAPlayableVideo() {
        val post = Json.parseToJsonElement(
            GIF_POST.replace(
                "\"preview\": {",
                "\"preview\": { \"reddit_video_preview\": { \"fallback_url\": \"https://v.redd.it/gif/DASH_480.mp4\" },"
            )
        ).jsonObject

        val item = mapRedditFeedItem("account", post)

        assertNotNull(item)

        val media = item.media.single()
        assertEquals(FeedMediaKind.Video, media.kind)
        assertEquals("https://v.redd.it/gif/DASH_480.mp4", media.url)
        assertNotNull(media.streamUrl)
    }

    @Test
    fun aDirectImageLinkBecomesAPhoto() {
        val post = Json.parseToJsonElement(
            GIF_POST.replace(
                "https://i.imgur.com/animated.gif",
                "https://i.imgur.com/photo.jpg?width=600"
            )
        ).jsonObject

        val item = mapRedditFeedItem("account", post)

        assertNotNull(item)
        assertEquals(FeedMediaKind.Photo, item.media.single().kind)
    }

    @Test
    fun aTextPostHasNoMedia() {
        val post = Json.parseToJsonElement(TEXT_POST).jsonObject
        val item = mapRedditFeedItem("account", post)

        assertNotNull(item)
        assertTrue(item.media.isEmpty())
    }

    @Test
    fun adultMediaIsMappedAndMarkedForTheBlur() {
        val post = Json.parseToJsonElement(
            GALLERY_POST.replace("\"is_gallery\": true", "\"is_gallery\": true, \"over_18\": true")
        ).jsonObject

        val item = mapRedditFeedItem("account", post)

        assertNotNull(item)
        // The card blurs these until a tap; dropping them made the post look
        // empty and left every Redgifs clip unresolved.
        assertTrue(item.isNsfw)
        assertEquals(2, item.media.size)
    }

    @Test
    fun adultRedgifsPostStillCarriesItsVideo() {
        val post = Json.parseToJsonElement(
            REDGIFS_POST.replace("\"author\": \"bob\"", "\"author\": \"bob\", \"over_18\": true")
        ).jsonObject

        val item = mapRedditFeedItem("account", post)

        assertNotNull(item)
        assertTrue(item.isNsfw)

        val media = item.media.single()
        assertEquals(FeedMediaKind.Video, media.kind)
        assertEquals("https://www.redgifs.com/watch/abc", media.url)
    }

    @Test
    fun deletedAuthorHasNoProfileToOpen() {
        val post = Json.parseToJsonElement(
            TEXT_POST.replace("\"author\": \"alice\"", "\"author\": \"[deleted]\"")
        ).jsonObject

        val item = mapRedditFeedItem("account", post)

        assertNotNull(item)
        assertEquals(null, item.authorHandle)
    }

    @Test
    fun commentForestKeepsEachTreesDepth() {
        val forest = Json.parseToJsonElement(COMMENT_FOREST).jsonObject
        val comments = mutableListOf<FeedComment>()

        collectRedditForestComments(forest, comments)

        assertEquals(2, comments.size)

        val top = comments[0]
        assertEquals("u/alice", top.authorName)
        assertEquals("t1_c1", top.id)
        assertEquals("Top level", top.body)
        assertEquals(0, top.depth)
        assertEquals(5, top.score)
        assertEquals(1_750_000_000_000L, top.createdAt)

        val reply = comments[1]
        assertEquals(1, reply.depth)
        assertEquals("t1_c2", reply.id)
        assertTrue(reply.isDeleted)
    }

    @Test
    fun publicListingCommentsAreFlattenedWhenGraphQlRefuses() {
        // The fallback route is still the nested `replies` listing, so the walk
        // has to keep each reply under its parent with the same depth.
        val children = Json.parseToJsonElement(COMMENTS).jsonArray
            .map { element -> element.jsonObject }
        val comments = mutableListOf<FeedComment>()

        collectRedditListingComments(children, comments)

        assertEquals(2, comments.size)
        assertEquals("u/alice", comments[0].authorName)
        assertEquals(0, comments[0].depth)
        assertTrue(comments[0].isOp)
        assertEquals("t1_c2", comments[1].id)
        assertEquals(1, comments[1].depth)
        assertTrue(comments[1].isDeleted)
    }

    @Test
    fun deletedCommentNodesAreSkipped() {
        val forest = Json.parseToJsonElement(
            """{"trees": [{"depth": 0, "node": {"__typename": "DeletedComment", "id": "c9"}}]}"""
        ).jsonObject

        val comments = mutableListOf<FeedComment>()
        collectRedditForestComments(forest, comments)

        assertEquals(0, comments.size)
    }

    private companion object {
        const val GALLERY_POST = """
        {
          "id": "abc123",
          "name": "t3_abc123",
          "title": "Gallery",
          "author": "bob",
          "subreddit": "Android",
          "subreddit_name_prefixed": "r/Android",
          "created_utc": 1796408843,
          "score": 10,
          "is_gallery": true,
          "gallery_data": {
            "items": [ { "media_id": "m2" }, { "media_id": "m1" } ]
          },
          "media_metadata": {
            "m1": {
              "e": "Image",
              "s": { "u": "https://i.redd.it/one.jpg", "x": 600, "y": 400 }
            },
            "m2": {
              "e": "Image",
              "s": { "u": "https://i.redd.it/two.jpg?width=800&amp;format=pjpg", "x": 800, "y": 1000 }
            }
          }
        }
        """

        const val VIDEO_POST = """
        {
          "id": "vid1",
          "name": "t3_vid1",
          "title": "A video",
          "author": "bob",
          "subreddit": "Android",
          "created_utc": 1796408843,
          "is_video": true,
          "media": {
            "reddit_video": {
              "fallback_url": "https://v.redd.it/xyz/DASH_720.mp4?source=fallback",
              "width": 1280,
              "height": 720
            }
          },
          "preview": {
            "images": [
              { "source": { "url": "https://external-preview.redd.it/still.jpg" } }
            ]
          }
        }
        """

        const val GIF_POST = """
        {
          "id": "gif1",
          "name": "t3_gif1",
          "title": "A gif",
          "author": "bob",
          "subreddit": "Android",
          "created_utc": 1796408843,
          "url_overridden_by_dest": "https://i.imgur.com/animated.gif",
          "preview": {
            "images": [
              { "source": { "url": "https://preview.redd.it/first-frame.png" } }
            ]
          }
        }
        """

        const val REDGIFS_POST = """
        {
          "id": "rg1",
          "name": "t3_rg1",
          "title": "A clip",
          "author": "bob",
          "subreddit": "Android",
          "created_utc": 1796408843,
          "url_overridden_by_dest": "https://www.redgifs.com/watch/abc",
          "preview": {
            "images": [
              { "source": { "url": "https://preview.redd.it/clip.jpg" } }
            ]
          }
        }
        """

        const val TEXT_POST = """
        {
          "id": "txt1",
          "name": "t3_txt1",
          "title": "Just text",
          "author": "alice",
          "subreddit": "Android",
          "created_utc": 1796408843,
          "selftext": "body"
        }
        """

        const val COMMENT_FOREST = """
        {
          "trees": [
            {
              "depth": 0,
              "node": {
                "__typename": "Comment",
                "id": "t1_c1",
                "createdAt": 1750000000000,
                "score": 5,
                "content": { "markdown": "Top level" },
                "authorInfo": { "__typename": "Redditor", "name": "alice", "prefixedName": "u/alice" }
              }
            },
            {
              "depth": 1,
              "node": {
                "__typename": "Comment",
                "id": "t1_c2",
                "createdAt": 120000,
                "isRemoved": true,
                "content": { "markdown": "" },
                "authorInfo": { "__typename": "UnavailableRedditor" }
              }
            }
          ]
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

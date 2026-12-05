package com.mrboomdev.scrollix.data.reddit

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.mrboomdev.scrollix.data.contract.ContractPlatformStorage
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.reddit.network.RedditApi
import com.mrboomdev.scrollix.data.reddit.network.RedditHttpResponse
import com.mrboomdev.scrollix.data.reddit.network.redditUrlEncode

class RedditMappingTest {
    @Test
    fun postIdsRoundTripThroughBase36() {
        val id = redditId36ToLong("1yc8r1l")
        assertNotNull(id)
        assertEquals("1yc8r1l", redditLongToId36(id))
    }

    @Test
    fun multiCommunitySeparatorIsEncoded() {
        assertEquals("Android%2Bprogramming", "Android+programming".let { name ->
            name.split('+').joinToString("%2B") { redditUrlEncode(it) }
        })
    }

    @Test
    fun subredditBecomesAReadOnlyChannel() {
        val data = Json.parseToJsonElement(SUBREDDIT).jsonObject
        val dialog = mapRedditSubreddit("account", data)

        assertNotNull(dialog)
        assertEquals("reddit", dialog.providerId)
        assertEquals("Android", dialog.providerDialogId)
        assertEquals(DialogKind.Channel, dialog.kind)
        assertEquals(false, dialog.canSendMessages)
        assertEquals(3_208_175, dialog.memberCount)
    }

    @Test
    fun textPostMapsWithoutMedia() {
        val data = Json.parseToJsonElement(TEXT_POST).jsonObject
        val message = mapRedditPost("account", "Android", data)

        assertNotNull(message)
        assertEquals("u/MishaalRahman", message.senderName)
        assertEquals("r/Android", mapRedditFeedItem("account", data)?.communityName)
        assertNull(message.media)
        assertEquals(63, message.commentsCount)
    }

    @Test
    fun loginRejectionIsReadPerFieldInsteadOfTheFirstValue() {
        val api = RedditApi(
            json = Json,
            storage = ContractPlatformStorage(),
            accountId = "account"
        )

        // Reddit answers with one entry per field and always flags
        // recaptcha_token, which used to be read as the whole reason.
        val message = api.loginFailure(
            RedditHttpResponse(
                status = 400,
                body = "{\"error\":{\"params\":{\"identifier\":" +
                    "\"USERNAME_DOES_NOT_EXIST\",\"recaptcha_token\":\"INVALID\"}," +
                    "\"id\":\"LT9bXK\"}}"
            )
        ).message.orEmpty()

        assertTrue(message.contains("does not exist"))
        assertTrue(message.contains("reCAPTCHA"))
        assertTrue(message.contains("browser"))
    }

    @Test
    fun loginRejectionWithoutFieldErrorsFallsBackToTheStatus() {
        val api = RedditApi(
            json = Json,
            storage = ContractPlatformStorage(),
            accountId = "account"
        )

        val message = api.loginFailure(
            RedditHttpResponse(status = 400, body = "{}")
        ).message.orEmpty()

        assertEquals("Reddit refused the sign-in (HTTP 400)", message)
    }

    @Test
    fun linkPostMapsANonRedditPreview() {
        val data = Json.parseToJsonElement(LINK_POST).jsonObject
        val item = mapRedditFeedItem("account", data)

        assertNotNull(item)
        assertEquals("r/news", item.communityName)
        assertTrue(item.media.isNotEmpty())
        assertEquals("t3_1yc81ab", item.id)
    }

    private companion object {
        const val SUBREDDIT = """
            {
              "display_name": "Android",
              "display_name_prefixed": "r/Android",
              "public_description": "Android news and discussion",
              "subscribers": 3208175,
              "icon_img": "https://b.thumbs.redditmedia.com/icon.png"
            }
        """

        const val TEXT_POST = """
            {
              "id": "1yabwps",
              "name": "t3_1yabwps",
              "title": "What is new in the December Android Drop",
              "author": "MishaalRahman",
              "author_fullname": "t2_abc",
              "subreddit": "Android",
              "subreddit_name_prefixed": "r/Android",
              "created_utc": 1796151691.0,
              "score": 216,
              "num_comments": 63,
              "selftext": "Today we are announcing multiple Android features.",
              "post_hint": "self",
              "over_18": false,
              "spoiler": false
            }
        """

        const val LINK_POST = """
            {
              "id": "1yc81ab",
              "name": "t3_1yc81ab",
              "title": "Supreme Court rules against parent challenging state vaccine laws",
              "author": "wds1",
              "subreddit": "news",
              "subreddit_name_prefixed": "r/news",
              "created_utc": 1796338574.0,
              "score": 28063,
              "num_comments": 6737,
              "post_hint": "link",
              "url_overridden_by_dest": "https://www.npr.org/story",
              "domain": "npr.org",
              "preview": {
                "images": [
                  {
                    "source": {
                      "url": "https://external-preview.redd.it/story.jpeg",
                      "width": 1400,
                      "height": 788
                    }
                  }
                ]
              },
              "over_18": false,
              "spoiler": false
            }
        """
    }
}

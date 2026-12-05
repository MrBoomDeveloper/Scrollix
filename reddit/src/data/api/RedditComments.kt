package com.mrboomdev.scrollix.data.reddit

import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.FeedComment
import com.mrboomdev.scrollix.data.model.FeedCommentThread
import com.mrboomdev.scrollix.data.model.FeedItem
import com.mrboomdev.scrollix.data.model.SessionErrorCode
import com.mrboomdev.scrollix.data.model.SessionException
import com.mrboomdev.scrollix.data.reddit.network.RedditPostCommentsQuery
import com.mrboomdev.scrollix.data.reddit.network.array
import com.mrboomdev.scrollix.data.reddit.network.bool
import com.mrboomdev.scrollix.data.reddit.network.int
import com.mrboomdev.scrollix.data.reddit.network.long
import com.mrboomdev.scrollix.data.reddit.network.obj
import com.mrboomdev.scrollix.data.reddit.network.objects
import com.mrboomdev.scrollix.data.reddit.network.string
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Loads one post with its discussion.
 *
 * The private JSON route (`oauth.reddit.com/comments/<id>`) is closed to this
 * client, so the discussion comes from Reddit's internal GraphQL
 * `PostComments` operation, the one the official app calls. That endpoint
 * answers 401 to a token it does not recognize, so a refusal falls back to the
 * public web listing, which serves the same thread to a plain reader.
 */
internal suspend fun RedditSession.loadRedditComments(
    postId: String,
    limit: Int
): FeedCommentThread {
    val id36 = postId.removePrefix("t3_").takeIf { value -> value.isNotBlank() }
        ?: throw SessionException(
            SessionErrorCode.InvalidRequest,
            "The Reddit post id is missing"
        )

    return try {
        loadRedditCommentsFromGraphQl(id36, limit)
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: SessionException) {
        loadRedditCommentsFromListing(id36, limit)
    }
}

/**
 * The internal GraphQL discussion: `PostComments` returns the post header and
 * its comment forest already flattened with each node's depth.
 */
private suspend fun RedditSession.loadRedditCommentsFromGraphQl(
    id36: String,
    limit: Int
): FeedCommentThread {
    val postInfo = api.graphQl(
        operationName = "PostComments",
        query = RedditPostCommentsQuery,
        variables = buildJsonObject {
            put("id", "t3_$id36")
            put("maxDepth", 8)
            put("count", limit.coerceIn(1, 500))
        }
    ).obj("postInfoById")
        ?: throw SessionException(
            SessionErrorCode.NotFound,
            "Reddit did not return that post"
        )

    val comments = mutableListOf<FeedComment>()
    collectRedditForestComments(postInfo.obj("commentForest"), comments)

    return FeedCommentThread(
        post = mapRedditCommentPost(accountId, id36, postInfo, comments),
        comments = comments
    )
}

/**
 * The public listing: two pages, the post first and the nested comment tree
 * second. It needs no token, which is exactly what makes it a fallback.
 */
private suspend fun RedditSession.loadRedditCommentsFromListing(
    id36: String,
    limit: Int
): FeedCommentThread {
    val pages = api.publicListings(
        path = "comments/$id36.json",
        query = mapOf(
            "limit" to limit.coerceIn(1, 500).toString(),
            "depth" to "6",
            "sort" to "confidence",
            "showmore" to "false",
            "raw_json" to "1"
        )
    )

    val post = pages.firstOrNull()
        ?.children
        ?.firstOrNull()
        ?.let { child -> mapRedditFeedItem(accountId, child.obj("data") ?: child) }
        ?: throw SessionException(
            SessionErrorCode.NotFound,
            "Reddit did not return that post"
        )

    val comments = mutableListOf<FeedComment>()
    collectRedditListingComments(pages.getOrNull(1)?.children.orEmpty(), comments)

    return FeedCommentThread(post = post, comments = comments)
}

/**
 * Maps the post header of a discussion. `postInfoById` carries less than a feed
 * card, so the pieces it does not return fall back to the subreddit and to the
 * post id instead of rendering an empty card.
 */
internal fun mapRedditCommentPost(
    accountId: String,
    id36: String,
    postInfo: JsonObject,
    comments: List<FeedComment>
): FeedItem {
    val subreddit = postInfo.obj("subreddit")
    val community = subreddit?.string("prefixedName")
        ?: subreddit?.string("name")?.let { name -> "r/$name" }
    val authorInfo = postInfo.obj("authorInfo")
    val author = authorInfo?.string("prefixedName")
        ?.removePrefix("u/")
        ?: authorInfo?.string("name")
        ?: "[deleted]"

    return FeedItem(
        id = "t3_$id36",
        providerId = RedditProviderId,
        accountId = accountId,
        authorName = "u/$author",
        authorAvatar = Avatar.fromName(author)
            .copy(url = authorInfo?.obj("icon")?.string("url")),
        communityName = community,
        communityAvatar = community?.let { name ->
            Avatar.fromName(name).copy(url = subreddit?.obj("styles")?.string("icon"))
        },
        title = postInfo.string("title").orEmpty(),
        commentsCount = postInfo.int("commentCount") ?: comments.size,
        providerDialogId = subreddit?.string("name"),
        providerMessageId = redditId36ToLong(id36)
    )
}

/** Collects the flattened `commentForest` trees, keeping each one's depth. */
internal fun collectRedditForestComments(
    forest: JsonObject?,
    out: MutableList<FeedComment>
) {
    forest?.array("trees")?.objects().orEmpty().forEach { tree ->
        val node = tree.obj("node") ?: return@forEach
        if (node.string("__typename") != "Comment") return@forEach

        val id = node.string("id") ?: return@forEach
        val authorInfo = node.obj("authorInfo")
        val author = authorInfo?.string("prefixedName")
            ?.removePrefix("u/")
            ?: authorInfo?.string("name")
        val removed = node.bool("isRemoved") ?: false
        val deleted = author.isNullOrBlank() || removed
        val body = node.obj("content")?.string("markdown").orEmpty()

        if (body.isBlank() && !deleted) return@forEach

        out += FeedComment(
            id = id,
            authorName = if (deleted) "[deleted]" else "u/$author",
            authorAvatar = Avatar.fromName(if (deleted) "[deleted]" else author.orEmpty())
                .copy(url = authorInfo?.obj("icon")?.string("url")),
            body = body,
            score = node.int("score")?.takeUnless { removed },
            createdAt = redditTimestampMillis(node.long("createdAt") ?: 0L),
            depth = (tree.int("depth") ?: 0).coerceIn(0, 8),
            isDeleted = deleted
        )
    }
}

/** Walks the nested `replies` listing, keeping each comment's own depth. */
internal fun collectRedditListingComments(
    children: List<JsonObject>,
    out: MutableList<FeedComment>
) {
    children.forEach { child ->
        if (child.string("kind") != "t1") return@forEach

        val data = child.obj("data") ?: return@forEach
        val author = data.string("author").orEmpty()
        val deleted = author.isBlank() || author == "[deleted]"
        val body = data.string("body").orEmpty()

        if (body.isBlank() && !deleted) return@forEach

        val id = data.string("name") ?: data.string("id") ?: return@forEach
        val scoreHidden = data.bool("score_hidden") ?: false

        out += FeedComment(
            id = id,
            authorName = if (deleted) "[deleted]" else "u/$author",
            authorAvatar = Avatar.fromName(if (deleted) "[deleted]" else author),
            body = body,
            score = data.int("score")?.takeUnless { scoreHidden },
            createdAt = (data.long("created_utc") ?: 0L) * 1_000L,
            depth = (data.int("depth") ?: 0).coerceIn(0, 8),
            isDeleted = deleted || (data.bool("removed") ?: false),
            isOp = data.bool("is_submitter") ?: false
        )

        collectRedditListingComments(
            data.obj("replies")
                ?.obj("data")
                ?.array("children")
                .objects(),
            out
        )
    }
}

/** Reddit sends epoch milliseconds here, but older payloads used seconds. */
private fun redditTimestampMillis(value: Long): Long =
    if (value in 1..9_999_999_999L) value * 1_000L else value

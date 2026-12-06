package com.mrboomdev.scrollix.data.reddit

import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.FeedComment
import com.mrboomdev.scrollix.data.model.FeedCommentPage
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
 * `oauth.reddit.com/comments/<id>` answers a 403 block page even with a valid
 * bearer, and the internal `PostComments` operation on `gql-fed.reddit.com`
 * refuses every token this client can mint with `NOT_AUTHENTICATED`. The web
 * listing is the route that works: with the sign-in cookie it serves the same
 * thread the site renders. GraphQL stays as the fallback for a session that
 * has no cookie to send.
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

    if (api.hasSessionCookie) return loadRedditCommentsFromListing(id36, limit)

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
            "raw_json" to "1",
            // The card header draws the community icon, which the listing
            // only carries inside the subreddit detail block.
            "sr_detail" to "true"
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
    val pending = mutableListOf<String>()
    collectRedditListingComments(pages.getOrNull(1)?.children.orEmpty(), comments, pending)

    return FeedCommentThread(
        post = post,
        comments = enrichCommentAvatars(comments),
        pendingCommentIds = pending
    )
}

/**
 * Fills in the branches the discussion listing truncated.
 *
 * Reddit marks them with a `more` child that names the comment ids it left
 * out; `api/morechildren` answers those ids together with whatever it hid in
 * turn, so a long thread is paged instead of silently missing.
 */
internal suspend fun RedditSession.loadRedditMoreComments(
    postId: String,
    commentIds: List<String>
): FeedCommentPage {
    val id36 = postId.removePrefix("t3_")
    val ids = commentIds.distinct().filter { id -> id.isNotBlank() }.take(100)

    if (ids.isEmpty()) return FeedCommentPage()

    val root = api.postForm(
        path = "api/morechildren",
        form = mapOf(
            "api_type" to "json",
            "link_id" to "t3_$id36",
            "children" to ids.joinToString(","),
            "sort" to "confidence",
            "depth" to "6",
            "limit_children" to "false",
            "raw_json" to "1"
        )
    )

    val things = root.obj("json")
        ?.obj("data")
        ?.array("things")
        .objects()

    val comments = mutableListOf<FeedComment>()
    val pending = mutableListOf<String>()
    collectRedditListingComments(things, comments, pending)

    return FeedCommentPage(
        comments = enrichCommentAvatars(comments),
        // The answer may hide branches again; whatever it named stays
        // reachable instead of disappearing with the stub that was consumed.
        pendingCommentIds = pending.distinct()
    )
}

/**
 * Gives the comments the avatars a listing does not include.
 *
 * Reddit puts an author's icon in the GraphQL shape, but the public listing a
 * signed-in session reads carries only the name, so the icon comes from each
 * author's own `about`. Lookups are capped and cached per session: a thread
 * with a hundred comments by two people costs two requests, and one nobody
 * answers leaves the initials in place.
 */
internal suspend fun RedditSession.enrichCommentAvatars(
    comments: List<FeedComment>
): List<FeedComment> {
    val authors = comments
        .mapNotNull { comment -> comment.authorName.handleOrNull() }
        .distinct()
        .take(25)

    if (authors.isEmpty()) return comments

    val icons = authors.associateWith { name -> commentAvatar(name) }

    return comments.map { comment ->
        if (comment.authorAvatar?.url != null) return@map comment

        val handle = comment.authorName.handleOrNull() ?: return@map comment
        val icon = icons[handle] ?: return@map comment

        comment.copy(
            authorAvatar = (comment.authorAvatar ?: Avatar.fromName(handle)).copy(url = icon)
        )
    }
}

/** The bare handle of a comment author, or null for a deleted one. */
private fun String.handleOrNull(): String? = removePrefix("u/")
    .takeIf { name -> name.isNotBlank() && name != "[deleted]" }

/** One author's avatar, cached for the session. */
private suspend fun RedditSession.commentAvatar(name: String): String? {
    if (commentAvatars.containsKey(name)) return commentAvatars[name]

    val icon = runCatching {
        val data = api.getObject(
            path = "user/${com.mrboomdev.scrollix.data.reddit.network.redditUrlEncode(name)}/about",
            query = mapOf("raw_json" to "1")
        ).obj("data")

        (data?.string("snoovatar_img") ?: data?.string("icon_img"))
            ?.let(::redditUnescapeHtml)
            ?.takeIf { url -> url.startsWith("http") }
    }.getOrNull()

    commentAvatars[name] = icon
    return icon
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
    out: MutableList<FeedComment>,
    /** Ids of the branches a `more` child withheld, in listing order. */
    pending: MutableList<String> = mutableListOf()
) {
    children.forEach { child ->
        if (child.string("kind") == "more") {
            val data = child.obj("data") ?: return@forEach

            data.array("children")
                .objects()
                .mapNotNull { id -> id.toString().trim('"').takeIf(String::isNotBlank) }
                .forEach(pending::add)

            return@forEach
        }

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
            isOp = data.bool("is_submitter") ?: false,
            userVote = when (data.bool("likes")) {
                true -> 1
                false -> -1
                null -> 0
            },
            isSaved = data.bool("saved") ?: false
        )

        collectRedditListingComments(
            data.obj("replies")
                ?.obj("data")
                ?.array("children")
                .objects(),
            out,
            pending
        )
    }
}

/** Reddit sends epoch milliseconds here, but older payloads used seconds. */
private fun redditTimestampMillis(value: Long): Long =
    if (value in 1..9_999_999_999L) value * 1_000L else value

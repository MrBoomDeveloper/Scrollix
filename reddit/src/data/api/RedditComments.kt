package com.mrboomdev.scrollix.data.reddit

import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.FeedComment
import com.mrboomdev.scrollix.data.model.FeedCommentThread
import com.mrboomdev.scrollix.data.model.SessionErrorCode
import com.mrboomdev.scrollix.data.model.SessionException
import com.mrboomdev.scrollix.data.reddit.network.array
import com.mrboomdev.scrollix.data.reddit.network.bool
import com.mrboomdev.scrollix.data.reddit.network.int
import com.mrboomdev.scrollix.data.reddit.network.long
import com.mrboomdev.scrollix.data.reddit.network.obj
import com.mrboomdev.scrollix.data.reddit.network.objects
import com.mrboomdev.scrollix.data.reddit.network.string
import kotlinx.serialization.json.JsonObject

/**
 * Loads one post with its discussion.
 *
 * Reddit answers `comments/<id>` with two listings: the post and the comment
 * tree. Replies are nested inside each comment, so the tree is flattened with
 * its own depth instead of being paged again. There is no write path here; the
 * screen is read-only.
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

    val pages = api.listings(
        path = "comments/$id36",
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
    collectRedditComments(pages.getOrNull(1)?.children.orEmpty(), comments)

    return FeedCommentThread(post = post, comments = comments)
}

/** Walks the nested `replies` listing, keeping each comment's own depth. */
internal fun collectRedditComments(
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

        collectRedditComments(
            data.obj("replies")
                ?.obj("data")
                ?.array("children")
                .objects(),
            out
        )
    }
}

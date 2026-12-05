package com.mrboomdev.scrollix.data.reddit

import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.FeedItem
import com.mrboomdev.scrollix.data.reddit.network.bool
import com.mrboomdev.scrollix.data.reddit.network.int
import com.mrboomdev.scrollix.data.reddit.network.long
import com.mrboomdev.scrollix.data.reddit.network.obj
import com.mrboomdev.scrollix.data.reddit.network.string
import kotlinx.serialization.json.JsonObject

/**
 * One `homeV3` feed element as the Explore screen shows it.
 *
 * The connection interleaves many SDUI units; only `PostPreviewComponent`
 * carries a post, so every other node is skipped instead of being rendered as
 * an empty card.
 */
internal fun mapRedditGraphQlFeedItem(accountId: String, node: JsonObject): FeedItem? {
    val post = node.obj("post") ?: return null
    val title = post.string("title") ?: return null

    val id36 = post.string("id")
        ?.removePrefix("t3_")
        ?.takeIf { value -> value.isNotBlank() }
        ?: post.string("permalink")
            ?.substringAfter("/comments/")
            ?.substringBefore('/')
            ?.takeIf { value -> value.isNotBlank() }
        ?: return null

    val authorInfo = post.obj("authorInfo")
    val author = authorInfo?.string("prefixedName")
        ?.removePrefix("u/")
        ?: authorInfo?.string("displayName")
        ?: authorInfo?.string("name")
    val isDeleted = author.isNullOrBlank()
    val authorName = if (isDeleted) "[deleted]" else author

    val subreddit = post.obj("subreddit")
    val community = subreddit?.string("prefixedName")
        ?: subreddit?.string("name")?.let { name -> "r/$name" }

    // The node carries the icon the feed preview shows next to the name.
    val communityIcon = subreddit?.obj("styles")
        ?.string("icon")
        ?.takeIf { url -> url.startsWith("http") }

    val content = post.obj("content")
    val createdAt = post.long("createdAt")?.let(::redditTimestampMillis) ?: 0L

    return FeedItem(
        id = "t3_$id36",
        providerId = RedditProviderId,
        accountId = accountId,
        authorName = "u/$authorName",
        authorAvatar = Avatar.fromName(authorName)
            .copy(url = authorInfo?.obj("icon")?.string("url")),
        communityName = community,
        communityAvatar = community?.let { name ->
            Avatar.fromName(name).copy(url = communityIcon)
        },
        title = title,
        body = content?.string("markdown") ?: content?.string("preview").orEmpty(),
        imageUrl = post.obj("media")
            ?.obj("still")
            ?.obj("content")
            ?.string("url"),
        createdAt = createdAt,
        likesCount = post.int("score"),
        commentsCount = post.int("commentCount"),
        isNsfw = post.bool("isNsfw") ?: false,
        isSpoiler = post.bool("isSpoiler") ?: false,
        providerDialogId = subreddit?.string("name"),
        providerMessageId = redditId36ToLong(id36)
    )
}

/**
 * `createdAt` is an epoch value on this schema. Older payloads mixed seconds
 * and milliseconds, so a value that cannot be milliseconds is scaled up.
 */
private fun redditTimestampMillis(value: Long): Long =
    if (value in 1..9_999_999_999L) value * 1_000L else value

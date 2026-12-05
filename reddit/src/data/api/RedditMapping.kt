package com.mrboomdev.scrollix.data.reddit

import kotlinx.serialization.json.JsonObject
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.Dialog
import com.mrboomdev.scrollix.data.model.DialogIdentity
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.model.FeedItem
import com.mrboomdev.scrollix.data.model.MessageLinkPreview
import com.mrboomdev.scrollix.data.model.MessageMedia
import com.mrboomdev.scrollix.data.model.MessageMediaKind
import com.mrboomdev.scrollix.data.reddit.network.array
import com.mrboomdev.scrollix.data.reddit.network.bool
import com.mrboomdev.scrollix.data.reddit.network.int
import com.mrboomdev.scrollix.data.reddit.network.long
import com.mrboomdev.scrollix.data.reddit.network.obj
import com.mrboomdev.scrollix.data.reddit.network.objects
import com.mrboomdev.scrollix.data.reddit.network.redditMediaId
import com.mrboomdev.scrollix.data.reddit.network.string

private const val PreviewDescriptionLimit = 160

/**
 * Reddit HTML-escapes URLs (`&amp;`) unless the request asks for `raw_json=1`,
 * which breaks avatar links, so every mapped URL goes through this.
 */
internal fun redditUnescapeHtml(value: String): String =
    value.replace("&amp;", "&").replace("\\/", "/")

/**
 * Reddit's `id36` is the base-36 form of the post's numeric id, and its
 * `name` is `t3_<id36>`. Decoding it gives a stable Long that is unique per
 * post and sorts the same way as the numeric id, which is what the message
 * window expects.
 */
internal fun redditId36ToLong(id36: String): Long? =
    id36.trim().toLongOrNull(36)

internal fun redditLongToId36(id: Long): String =
    id.toString(36)

/** Fullname (`t3_<id36>`) the vote and save endpoints take for a post. */
internal fun redditFullname(postId: String): String =
    if (postId.startsWith("t3_")) postId else "t3_$postId"

/** Subreddit's channel dialog. Subreddits are this provider's channels. */
internal fun mapRedditSubreddit(accountId: String, data: JsonObject): Dialog? {
    val name = data.string("display_name")
        ?: data.string("display_name_prefixed")?.removePrefix("r/")
        ?: return null

    val title = data.string("display_name_prefixed") ?: "r/$name"
    val subscribers = data.int("subscribers")
    val description = data.string("public_description")
        ?: data.string("description")

    return Dialog(
        providerId = RedditProviderId,
        accountId = accountId,
        providerDialogId = name,
        identity = DialogIdentity(RedditProviderId, name.lowercase()),
        kind = DialogKind.Channel,
        title = title,
        statusText = subscribers?.let { count -> "${formatCount(count)} members" },
        preview = description
            ?.take(PreviewDescriptionLimit)
            ?.replace('\n', ' ')
            ?.trim()
            ?.ifBlank { null }
            ?: subscribers?.let { count -> "${formatCount(count)} members" }
            ?: "Subreddit",
        timestamp = 0,
        memberCount = subscribers,
        isPublic = true,
        username = name,
        canSendMessages = false,
        canPinMessages = false,
        canDeleteMessages = false,
        canBeDeletedForAllUsers = false,
        avatar = Avatar(
            initials = title.removePrefix("r/").take(1).uppercase(),
            colorSeed = name.hashCode(),
            url = redditCommunityIcon(data)
        )
    )
}

/** One post as a read-only channel message. */
internal fun mapRedditPost(
    accountId: String,
    providerDialogId: String,
    post: JsonObject
): ChatMessage? {
    val id36 = post.string("id")
        ?: post.string("name")?.removePrefix("t3_")
        ?: return null

    val messageId = redditId36ToLong(id36) ?: return null
    val author = post.string("author") ?: "[deleted]"
    val title = post.string("title") ?: return null
    val selfText = post.string("selftext").orEmpty()
    val isNsfw = post.bool("over_18") ?: false
    val imageUrl = redditImageUrl(post)
    val image = imageUrl
        ?.takeUnless { isNsfw }
        ?.let { url -> redditImage(post, url) }

    return ChatMessage(
        providerId = RedditProviderId,
        accountId = accountId,
        providerDialogId = providerDialogId,
        messageId = messageId,
        senderName = "u/$author",
        senderAvatar = Avatar.fromName(author),
        senderId = redditAuthorId(post, author),
        text = if (selfText.isBlank()) title else "$title\n\n$selfText",
        timestamp = (post.long("created_utc") ?: 0L) * 1_000L,
        isOutgoing = false,
        media = image,
        linkPreview = redditLinkPreview(post, imageUrl != null),
        commentsCount = post.int("num_comments"),
        canBeDeleted = false,
        canBeDeletedForEveryone = false,
        canBeForwarded = true,
        isRead = true
    )
}

/** One feed card. The same post shape backs both feed tabs. */
internal fun mapRedditFeedItem(accountId: String, post: JsonObject): FeedItem? {
    val id36 = post.string("id")
        ?: post.string("name")?.removePrefix("t3_")
        ?: return null

    val title = post.string("title") ?: return null
    val author = post.string("author") ?: "[deleted]"
    val subreddit = post.string("subreddit")
    val messageId = redditId36ToLong(id36)
    val isNsfw = post.bool("over_18") ?: false

    val communityName = post.string("subreddit_name_prefixed")
        ?: subreddit?.let { name -> "r/$name" }

    return FeedItem(
        id = post.string("name") ?: "t3_$id36",
        providerId = RedditProviderId,
        accountId = accountId,
        authorName = "u/$author",
        authorAvatar = Avatar.fromName(author),
        communityName = communityName,
        communityAvatar = communityName?.let { name ->
            Avatar.fromName(name).copy(url = redditCommunityIcon(post))
        },
        title = title,
        body = post.string("selftext").orEmpty(),
        imageUrl = redditImageUrl(post).takeUnless { isNsfw },
        createdAt = (post.long("created_utc") ?: 0L) * 1_000L,
        likesCount = post.int("score"),
        commentsCount = post.int("num_comments"),
        isNsfw = isNsfw,
        isSpoiler = post.bool("spoiler") ?: false,
        providerDialogId = subreddit,
        providerMessageId = messageId
    )
}

/**
 * Icon of the subreddit a payload describes: listings carry `community_icon`,
 * `about` pages and posts carry `icon_img`.
 */
internal fun redditCommunityIcon(data: JsonObject): String? =
    (data.string("community_icon") ?: data.string("icon_img"))
        ?.takeIf { url -> url.startsWith("http") }
        ?.let(::redditUnescapeHtml)

/** Best preview image of a post, or null for text-only posts. */
internal fun redditImageUrl(post: JsonObject): String? {
    val preview = post.obj("preview")
        ?.array("images")
        ?.objects()
        ?.firstOrNull()
        ?.obj("source")
        ?.string("url")

    if (preview != null) return preview

    val thumbnail = post.string("thumbnail") ?: return null

    return thumbnail.takeIf { url ->
        url.startsWith("http") &&
            url != "self" &&
            url != "default" &&
            url != "nsfw" &&
            url != "spoiler"
    }
}

private fun redditImage(post: JsonObject, url: String): MessageMedia {
    val source = post.obj("preview")
        ?.array("images")
        ?.objects()
        ?.firstOrNull()
        ?.obj("source")

    val fileId = redditMediaId(url)

    return MessageMedia(
        kind = MessageMediaKind.Photo,
        previewFileId = fileId,
        previewUniqueId = url,
        fileId = fileId,
        fileUniqueId = url,
        mimeType = "image/jpeg",
        width = source.int("width") ?: 0,
        height = source.int("height") ?: 0,
        isSpoiler = post.bool("spoiler") ?: false
    )
}

private fun redditLinkPreview(post: JsonObject, hasImage: Boolean): MessageLinkPreview? {
    if (hasImage) return null
    if (post.string("post_hint") != "link") return null

    val url = post.string("url_overridden_by_dest")
        ?: post.string("url")
        ?: return null

    if (
        "reddit.com" in url ||
        "redd.it" in url ||
        url.endsWith(".jpg") ||
        url.endsWith(".jpeg") ||
        url.endsWith(".png") ||
        url.endsWith(".gif") ||
        url.endsWith(".webp")
    ) {
        return null
    }

    val domain = post.string("domain") ?: url.substringAfter("://").substringBefore('/')

    return MessageLinkPreview(
        url = url,
        displayUrl = domain,
        siteName = domain,
        title = post.string("title").orEmpty()
    )
}

private fun redditAuthorId(post: JsonObject, author: String): Long {
    return post.string("author_fullname")
        ?.removePrefix("t2_")
        ?.toLongOrNull(36)
        ?: author.hashCode().toLong()
}

private fun formatCount(count: Int): String = when {
    count >= 1_000_000 -> "${count / 1_000_000}M"
    count >= 1_000 -> "${count / 1_000}K"
    else -> count.toString()
}

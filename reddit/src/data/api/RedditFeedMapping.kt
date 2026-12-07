package com.mrboomdev.scrollix.data.reddit

import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.FeedItem
import com.mrboomdev.scrollix.data.model.FeedMedia
import com.mrboomdev.scrollix.data.model.FeedMediaKind
import com.mrboomdev.scrollix.data.reddit.network.array
import com.mrboomdev.scrollix.data.reddit.network.bool
import com.mrboomdev.scrollix.data.reddit.network.int
import com.mrboomdev.scrollix.data.reddit.network.long
import com.mrboomdev.scrollix.data.reddit.network.obj
import com.mrboomdev.scrollix.data.reddit.network.objects
import com.mrboomdev.scrollix.data.reddit.network.string
import kotlinx.serialization.json.JsonObject

/** Extensions a post's direct link must have to be its media, not a page. */
private val MediaExtensions = listOf(".jpg", ".jpeg", ".png", ".webp", ".gif")

/**
 * One post of a listing as the Explore screen shows it.
 *
 * A post can carry several attachments: a gallery holds every image of it, a
 * video post is its stream plus a still, and a plain post is a single link or
 * its preview image. [redditFeedMedia] collects them in the provider's order,
 * because a card that showed only the first one silently dropped the rest.
 */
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

    val handle = author.takeIf { name ->
        name.isNotBlank() && name != "[deleted]"
    }

    return FeedItem(
        id = post.string("name") ?: "t3_$id36",
        providerId = RedditProviderId,
        accountId = accountId,
        authorName = "u/$author",
        authorAvatar = Avatar.fromName(author),
        authorHandle = handle,
        communityName = communityName,
        communityAvatar = communityName?.let { name ->
            Avatar.fromName(name).copy(url = redditCommunityIcon(post))
        },
        communityId = subreddit,
        title = title,
        body = post.string("selftext").orEmpty(),
        // Adult media is mapped like any other: the card blurs it and asks for
        // a tap before it is drawn. Dropping it here also dropped every
        // Redgifs clip, because a clip is only resolved through its media.
        media = redditFeedMedia(post),
        createdAt = (post.long("created_utc") ?: 0L) * 1_000L,
        likesCount = post.int("score"),
        commentsCount = post.int("num_comments"),
        isNsfw = isNsfw,
        isSpoiler = post.bool("spoiler") ?: false,
        providerDialogId = subreddit,
        providerMessageId = messageId,
        // `likes` is true, false or absent for "not voted"; `saved` survives a
        // refresh, so the card keeps its filled buttons.
        userVote = when (post.bool("likes")) {
            true -> 1
            false -> -1
            null -> 0
        },
        isSaved = post.bool("saved") ?: false
    )
}

/**
 * Every attachment of a post, in the order Reddit lists it.
 *
 * Galleries first: their `gallery_data` order is the one the author published.
 * Then a hosted video, then the post's own image link, and finally the preview
 * image Reddit renders for the card.
 */
internal fun redditFeedMedia(post: JsonObject): List<FeedMedia> {
    redditGalleryMedia(post).takeIf { it.isNotEmpty() }?.let { return it }
    redditVideoMedia(post)?.let { return listOf(it) }
    redditRedgifsMedia(post)?.let { return listOf(it) }
    redditDirectMedia(post)?.let { return listOf(it) }
    redditPreviewMedia(post)?.let { return listOf(it) }

    return emptyList()
}

/**
 * The images of a gallery post. [JsonObject] keys are not ordered, so the
 * published order comes from `gallery_data`; metadata order is the fallback
 * for a payload that carries it without the gallery.
 */
private fun redditGalleryMedia(post: JsonObject): List<FeedMedia> {
    val metadata = post.obj("media_metadata") ?: return emptyList()
    val published = post.obj("gallery_data")
        ?.array("items")
        ?.objects()
        ?.mapNotNull { item -> item.string("media_id") }
        .orEmpty()

    val order = published.ifEmpty { metadata.keys.toList() }

    return order.mapNotNull { id ->
        val entry = metadata.obj(id) ?: return@mapNotNull null
        val source = entry.obj("s") ?: return@mapNotNull null

        val url = (source.string("u") ?: source.string("gif"))
            ?.let(::redditUnescapeHtml)
            ?.takeIf { it.startsWith("http") }
            ?: return@mapNotNull null

        FeedMedia(
            url = url,
            kind = if (entry.string("e") == "AnimatedImage") {
                FeedMediaKind.Gif
            } else {
                FeedMediaKind.Photo
            },
            width = source.int("x") ?: 0,
            height = source.int("y") ?: 0
        )
    }.distinctBy { media -> media.url }
}

/** A `v.redd.it` post: the stream plus the still the card shows first. */
private fun redditVideoMedia(post: JsonObject): FeedMedia? {
    val video = post.obj("media")?.obj("reddit_video") ?: return null
    val url = video.string("fallback_url")?.let(::redditUnescapeHtml) ?: return null

    // The hosted video is published twice: `fallback_url` is a DASH video
    // track with no audio, and the manifests next to it carry both tracks.
    // Playing the manifest is what makes the sound work.
    val base = url.substringBefore('?').substringBeforeLast('/', missingDelimiterValue = "")
    val hls = video.string("hls_url")?.let(::redditUnescapeHtml)
        ?: base.takeIf { it.isNotBlank() }?.let { root -> "$root/HLSPlaylist.m3u8" }

    // GIF posts hosted on v.redd.it are also represented as a video. Their
    // fallback MP4 is a short silent loop; the HLS manifest is the rendition
    // that commonly fails, so use the progressive file for those posts.
    val isGif = post.bool("is_gif") == true

    return FeedMedia(
        url = url,
        kind = FeedMediaKind.Video,
        thumbnailUrl = redditPreviewUrl(post),
        streamUrl = (if (isGif) url else hls)?.takeIf { it.startsWith("http") },
        width = video.int("width") ?: 0,
        height = video.int("height") ?: 0
    )
}

/**
 * A link to a Redgifs clip.
 *
 * The page itself is not playable, so the card is marked as a video and the
 * provider resolves the actual file through Redgifs' API when the feed loads.
 */
private fun redditRedgifsMedia(post: JsonObject): FeedMedia? {
    val dest = (post.string("url_overridden_by_dest") ?: post.string("url"))
        ?.let(::redditUnescapeHtml)
        ?: return null

    if (redgifsId(dest) == null) return null

    return FeedMedia(
        url = dest,
        kind = FeedMediaKind.Video,
        thumbnailUrl = redditPreviewUrl(post)
    )
}

/** A post that links straight to an image or an animated GIF. */
private fun redditDirectMedia(post: JsonObject): FeedMedia? {
    val url = (post.string("url_overridden_by_dest") ?: post.string("url"))
        ?.let(::redditUnescapeHtml)
        ?.takeIf { it.startsWith("http") }
        ?: return null

    val path = url.substringBefore('?').lowercase()
    val isGif = path.endsWith(".gif")

    if (!isGif && MediaExtensions.none { extension -> path.endsWith(extension) }) return null

    // A GIF post is published by Reddit as an MP4 preview, which is playable
    // without an Android-only GIF decoder. The raw .gif stays the fallback.
    if (isGif) {
        redditGifVideoPreview(post)?.let { return it }
    }

    return FeedMedia(
        url = url,
        kind = if (isGif) FeedMediaKind.Gif else FeedMediaKind.Photo,
        thumbnailUrl = if (isGif) redditPreviewUrl(post) else null
    )
}

/** The MP4 rendition Reddit renders for an animated GIF post. */
private fun redditGifVideoPreview(post: JsonObject): FeedMedia? {
    val preview = post.obj("preview")?.obj("reddit_video_preview") ?: return null
    val url = preview.string("fallback_url")?.let(::redditUnescapeHtml)
        ?: return null

    // A GIF has no audio to lose, and Reddit's HLS rendition is the part that
    // most often fails on a phone (or is rejected by the CDN); the progressive
    // MP4 from `fallback_url` plays everywhere and is enough for a silent
    // clip. Keep HLS only as metadata for the fullscreen player, not as the
    // required inline source.
    return FeedMedia(
        url = url,
        kind = FeedMediaKind.Video,
        thumbnailUrl = redditPreviewUrl(post),
        streamUrl = url.takeIf { it.startsWith("http") }
    )
}

/** The still Reddit rendered for the card, for a post with no own media. */
private fun redditPreviewMedia(post: JsonObject): FeedMedia? {
    val source = post.obj("preview")
        ?.array("images")
        ?.objects()
        ?.firstOrNull()
        ?.obj("source")
        ?: return null

    val url = source.string("url")?.let(::redditUnescapeHtml) ?: return null

    return FeedMedia(
        url = url,
        width = source.int("width") ?: 0,
        height = source.int("height") ?: 0
    )
}

private fun redditPreviewUrl(post: JsonObject): String? = post.obj("preview")
    ?.array("images")
    ?.objects()
    ?.firstOrNull()
    ?.obj("source")
    ?.string("url")
    ?.let(::redditUnescapeHtml)

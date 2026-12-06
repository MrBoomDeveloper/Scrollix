package com.mrboomdev.scrollix.data.model

import androidx.compose.runtime.Stable

/**
 * A feed the app can show on the Explore screen. Providers implement the ones
 * they can back; the screen renders a tab only when at least one session
 * supports it.
 */
enum class FeedKind {
    ForYou,
    Following
}

/** Direction of a vote, matching the values Reddit's vote endpoint takes. */
enum class FeedVote(val direction: Int) {
    Down(-1),
    None(0),
    Up(1)
}

/** What kind of attachment a feed post carries. */
enum class FeedMediaKind {
    Photo,
    Gif,
    Video
}

/**
 * One attachment of a feed post. A post may carry several: Reddit's galleries
 * hold up to twenty images, and a video post is a video plus its still.
 *
 * [url] is the media itself. [thumbnailUrl] is the still shown before a video
 * or a GIF is played, and [width]/[height] let the card keep the right shape
 * while the bytes load.
 */
data class FeedMedia(
    val url: String,
    val kind: FeedMediaKind = FeedMediaKind.Photo,
    val thumbnailUrl: String? = null,
    /**
     * A manifest (DASH `.mpd` or HLS `.m3u8`) the video plays from without a
     * download. It is what carries the separate audio track a progressive
     * file of the same post does not have.
     */
    val streamUrl: String? = null,
    val width: Int = 0,
    val height: Int = 0
)

/** Whose posts a feed screen shows. */
enum class FeedTarget {
    Community,
    User
}

/**
 * Ordering a community or a user profile can be listed in. A provider that
 * cannot back one of them keeps only the sorts it serves.
 */
enum class FeedSort(val label: String) {
    Hot("Hot"),
    New("New"),
    Top("Top")
}

/**
 * One provider-independent post of a feed. Providers map their own post shape
 * onto this so the Explore screen never depends on a concrete messenger.
 *
 * [id] is the provider's stable post id, not a list position: the same post
 * may come back from two pages and must be de-duplicated by it.
 */
@Stable
data class FeedItem(
    val id: String,
    val providerId: String,
    val accountId: String,
    val authorName: String,
    val authorAvatar: Avatar? = null,
    /**
     * The author's raw handle (no `u/` prefix), used to open their profile.
     * Null when the post has no reachable author.
     */
    val authorHandle: String? = null,
    /** Community or channel the post belongs to, already display-ready. */
    val communityName: String? = null,
    /** Avatar of that community; null when the provider exposes none. */
    val communityAvatar: Avatar? = null,
    /** Provider id of the community, used to open its profile. */
    val communityId: String? = null,
    val title: String,
    val body: String = "",
    /** Every attachment of the post, in the order the provider lists them. */
    val media: List<FeedMedia> = emptyList(),
    val createdAt: Long = 0,
    val likesCount: Int? = null,
    val dislikesCount: Int? = null,
    val commentsCount: Int? = null,
    val isNsfw: Boolean = false,
    val isSpoiler: Boolean = false,
    /** Dialog that shows the post's discussion, when the provider has one. */
    val providerDialogId: String? = null,
    val providerMessageId: Long? = null,
    /** The reader's own vote: 1 up, -1 down, 0 none. */
    val userVote: Int = 0,
    /** True when the reader saved (bookmarked) the post. */
    val isSaved: Boolean = false
) {
    /** Identity used to merge pages and key list rows across accounts. */
    val key: String
        get() = "$providerId:$accountId:$id"
}

/** One page of a feed. A null [nextCursor] means the feed has no more pages. */
data class FeedPage(
    val items: List<FeedItem> = emptyList(),
    val nextCursor: String? = null
)

/**
 * One comment of a post's discussion. [depth] is the provider's nesting level,
 * so a reply renders indented under the comment it answers.
 */
data class FeedComment(
    val id: String,
    val authorName: String,
    val authorAvatar: Avatar? = null,
    val body: String,
    val score: Int? = null,
    val createdAt: Long = 0,
    val depth: Int = 0,
    val isDeleted: Boolean = false,
    /** True when the comment was written by the post's author. */
    val isOp: Boolean = false,
    /** The reader's own vote: 1 up, -1 down, 0 none. */
    val userVote: Int = 0,
    /** True when the reader saved (bookmarked) the comment. */
    val isSaved: Boolean = false
)

/**
 * Comments a provider withheld behind its own "more" marker, returned by one
 * follow-up request together with whatever nesting it hid in turn.
 */
data class FeedCommentPage(
    val comments: List<FeedComment> = emptyList(),
    val pendingCommentIds: List<String> = emptyList()
)

/**
 * A post together with the comments loaded for its read-only screen.
 *
 * [pendingCommentIds] are the branches the provider truncated: a thread with a
 * thousand comments cannot arrive in one answer, and without these the reader
 * would never see them at all.
 */
data class FeedCommentThread(
    val post: FeedItem,
    val comments: List<FeedComment> = emptyList(),
    val pendingCommentIds: List<String> = emptyList()
)
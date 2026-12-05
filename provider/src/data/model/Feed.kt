package com.mrboomdev.scrollix.data.model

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

/**
 * One provider-independent post of a feed. Providers map their own post shape
 * onto this so the Explore screen never depends on a concrete messenger.
 *
 * [id] is the provider's stable post id, not a list position: the same post
 * may come back from two pages and must be de-duplicated by it.
 */
data class FeedItem(
    val id: String,
    val providerId: String,
    val accountId: String,
    val authorName: String,
    val authorAvatar: Avatar? = null,
    /** Community or channel the post belongs to, already display-ready. */
    val communityName: String? = null,
    /** Avatar of that community; null when the provider exposes none. */
    val communityAvatar: Avatar? = null,
    val title: String,
    val body: String = "",
    val imageUrl: String? = null,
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
    val isOp: Boolean = false
)

/** A post together with the comments loaded for its read-only screen. */
data class FeedCommentThread(
    val post: FeedItem,
    val comments: List<FeedComment> = emptyList()
)

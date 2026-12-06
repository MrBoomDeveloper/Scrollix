package com.mrboomdev.scrollix.data.provider

import com.mrboomdev.scrollix.data.model.FeedCommentThread
import com.mrboomdev.scrollix.data.model.FeedKind
import com.mrboomdev.scrollix.data.model.FeedPage
import com.mrboomdev.scrollix.data.model.FeedSort
import com.mrboomdev.scrollix.data.model.FeedTarget
import com.mrboomdev.scrollix.data.model.FeedVote
import com.mrboomdev.scrollix.data.model.SessionErrorCode
import com.mrboomdev.scrollix.data.model.SessionException

/**
 * Feed capability of an account session.
 *
 * It is a separate interface because not every messenger has a public feed,
 * and the Explore screen only asks the sessions that do. [cursor] is opaque to
 * the screen: a provider may use a page token, a timestamp or an id.
 */
interface FeedSession {
    val accountId: String
    val feedProviderId: String

    /** Feeds this session can load. The screen hides the other tabs. */
    val supportedFeeds: Set<FeedKind>

    /**
     * Loads one page of [kind]. A null [cursor] starts at the newest page;
     * [FeedPage.nextCursor] is passed back for the next one.
     */
    suspend fun loadFeed(
        kind: FeedKind,
        cursor: String? = null,
        limit: Int = 25
    ): Result<FeedPage>

    /** The orderings a community or a user profile offers. */
    val supportedSorts: Set<FeedSort>
        get() = setOf(FeedSort.Hot)

    /**
     * Loads one page of a community's or a user's posts, which is what their
     * profile screen shows. [id] is the community's name or the user's handle,
     * without a prefix. Providers without profiles keep the default failure.
     */
    suspend fun loadTargetFeed(
        target: FeedTarget,
        id: String,
        sort: FeedSort = FeedSort.Hot,
        cursor: String? = null,
        limit: Int = 25
    ): Result<FeedPage> = Result.failure(
        SessionException(
            SessionErrorCode.Unsupported,
            "Profiles are not supported by this messenger"
        )
    )

    /**
     * Loads the discussion of one post for the read-only comments screen.
     * [postId] is the [com.mrboomdev.scrollix.data.model.FeedItem.id] the feed
     * returned. Providers without discussions keep the default failure.
     */
    suspend fun loadComments(
        postId: String,
        limit: Int = 100
    ): Result<FeedCommentThread> = Result.failure(
        SessionException(
            SessionErrorCode.Unsupported,
            "Comments are not supported by this messenger"
        )
    )

    /**
     * Loads the branches a discussion hid behind its "more" marker, which is
     * how a provider truncates a thread that does not fit one answer.
     * [commentIds] are the ids [FeedCommentThread.pendingCommentIds] carried.
     */
    suspend fun loadMoreComments(
        postId: String,
        commentIds: List<String>
    ): Result<com.mrboomdev.scrollix.data.model.FeedCommentPage> = Result.success(
        com.mrboomdev.scrollix.data.model.FeedCommentPage()
    )

    /** Casts the reader's vote on one comment of [postId]. */
    suspend fun voteComment(
        postId: String,
        commentId: String,
        vote: FeedVote
    ): Result<Unit> = Result.failure(
        SessionException(SessionErrorCode.Unsupported, "Voting on comments is not supported")
    )

    /** Saves or unsaves one comment of [postId] in the reader's own list. */
    suspend fun setCommentSaved(
        postId: String,
        commentId: String,
        saved: Boolean
    ): Result<Unit> = Result.failure(
        SessionException(SessionErrorCode.Unsupported, "Saving comments is not supported")
    )

    /**
     * The public link of a post, used by the Share action. Null when the
     * provider addresses posts only inside the app.
     */
    fun sharePostLink(postId: String): String? = null

    /** Casts the reader's vote on a post of this feed. */
    suspend fun votePost(postId: String, vote: FeedVote): Result<Unit> = Result.failure(
        SessionException(SessionErrorCode.Unsupported, "Voting is not supported")
    )

    /** Saves or unsaves a post of this feed in the reader's own list. */
    suspend fun setPostSaved(postId: String, saved: Boolean): Result<Unit> = Result.failure(
        SessionException(SessionErrorCode.Unsupported, "Saving posts is not supported")
    )
}

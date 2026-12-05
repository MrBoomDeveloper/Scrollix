package com.mrboomdev.scrollix.data.provider

import com.mrboomdev.scrollix.data.model.FeedCommentThread
import com.mrboomdev.scrollix.data.model.FeedKind
import com.mrboomdev.scrollix.data.model.FeedPage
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

    /** Casts the reader's vote on a post of this feed. */
    suspend fun votePost(postId: String, vote: FeedVote): Result<Unit> = Result.failure(
        SessionException(SessionErrorCode.Unsupported, "Voting is not supported")
    )

    /** Saves or unsaves a post of this feed in the reader's own list. */
    suspend fun setPostSaved(postId: String, saved: Boolean): Result<Unit> = Result.failure(
        SessionException(SessionErrorCode.Unsupported, "Saving posts is not supported")
    )
}

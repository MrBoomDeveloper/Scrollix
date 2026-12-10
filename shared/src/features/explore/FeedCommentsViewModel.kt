package com.mrboomdev.scrollix.features.explore

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.FeedComment
import com.mrboomdev.scrollix.data.model.FeedCommentThread
import com.mrboomdev.scrollix.data.model.FeedItem
import com.mrboomdev.scrollix.data.model.FeedVote
import com.mrboomdev.scrollix.data.provider.FeedSession
import kotlinx.coroutines.launch

/** Loads one post's discussion. Writing a comment is not offered. */
internal class FeedCommentsViewModel(
    private val accountId: String,
    private val postId: String,
    initialPost: FeedItem? = takePreview(accountId, postId)
) : ViewModel() {
    // The feed already has the post on screen when the reader opens its
    // comments, so the header is painted from that copy instead of waiting
    // for the discussion request to return the same post.
    var thread by mutableStateOf(
        initialPost?.let { post ->
            FeedCommentThread(post = post)
        }
    )
        private set

    var isLoading by mutableStateOf(false)
        private set

    /** A branch request is running; the "more" row shows its spinner. */
    var isLoadingMore by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    init {
        load()
    }

    /**
     * Appends the branches the discussion truncated. A provider that hid more
     * of them inside its answer keeps the row visible for another tap.
     */
    fun loadMore() {
        val current = thread ?: return
        val ids = current.pendingCommentIds

        if (ids.isEmpty() || isLoadingMore) return

        val session = ApiManager.session(accountId) as? com.mrboomdev.scrollix.data.provider.FeedSession
        if (session == null) {
            error = "Comments are unavailable for this account"
            return
        }

        isLoadingMore = true

        viewModelScope.launch {
            session.loadMoreComments(current.post.id, ids).fold(
                onSuccess = { page ->
                    thread = current.copy(
                        comments = (current.comments + page.comments)
                            .distinctBy { comment -> comment.id },
                        pendingCommentIds = page.pendingCommentIds
                    )

                    isLoadingMore = false
                },
                onFailure = { cause ->
                    error = cause.message ?: "Could not load more comments"
                    isLoadingMore = false
                }
            )
        }
    }

    /**
     * Casts a vote on one comment. The score moves at once and the row is put
     * back the way it was when the provider refuses, like a feed card does.
     */
    fun voteComment(commentId: String, direction: Int) {
        if (direction == 0) return

        val current = thread ?: return
        val comment = current.comments.firstOrNull { it.id == commentId } ?: return
        val session = feedSession() ?: return
        val nextVote = if (comment.userVote == direction) 0 else direction

        updateComment(commentId) { existing ->
            existing.copy(
                userVote = nextVote,
                score = existing.score?.plus(nextVote - existing.userVote)
            )
        }

        viewModelScope.launch {
            val vote = when (nextVote) {
                1 -> FeedVote.Up
                -1 -> FeedVote.Down
                else -> FeedVote.None
            }

            session.voteComment(postId, commentId, vote).onFailure {
                updateComment(commentId) { existing ->
                    existing.copy(userVote = comment.userVote, score = comment.score)
                }
            }
        }
    }

    /** Bookmarks one comment, or removes it from the reader's saved list. */
    fun toggleCommentSaved(commentId: String) {
        val current = thread ?: return
        val comment = current.comments.firstOrNull { it.id == commentId } ?: return
        val session = feedSession() ?: return
        val nextSaved = !comment.isSaved

        updateComment(commentId) { existing -> existing.copy(isSaved = nextSaved) }

        viewModelScope.launch {
            session.setCommentSaved(postId, commentId, nextSaved).onFailure {
                updateComment(commentId) { existing -> existing.copy(isSaved = comment.isSaved) }
            }
        }
    }

    /** Votes on the post shown above the discussion. */
    fun votePost(direction: Int) {
        if (direction == 0) return

        val current = thread ?: return
        val post = current.post
        val session = feedSession() ?: return
        val nextVote = if (post.userVote == direction) 0 else direction

        updatePost { existing ->
            existing.copy(
                userVote = nextVote,
                likesCount = (existing.likesCount ?: 0) + (nextVote - existing.userVote)
            )
        }

        viewModelScope.launch {
            val vote = when (nextVote) {
                1 -> FeedVote.Up
                -1 -> FeedVote.Down
                else -> FeedVote.None
            }

            session.votePost(post.id, vote).onFailure {
                updatePost { existing ->
                    existing.copy(userVote = post.userVote, likesCount = post.likesCount)
                }
            }
        }
    }

    /** Shares the post shown above the discussion. */
    fun sharePost() {
        val post = thread?.post ?: return
        shareFeedPost(post, feedSession()?.sharePostLink(post.id))
    }

    /** Bookmarks the post shown above the discussion. */
    fun togglePostSaved() {
        val current = thread ?: return
        val post = current.post
        val session = feedSession() ?: return
        val nextSaved = !post.isSaved

        updatePost { existing -> existing.copy(isSaved = nextSaved) }

        viewModelScope.launch {
            session.setPostSaved(post.id, nextSaved).onFailure {
                updatePost { existing -> existing.copy(isSaved = post.isSaved) }
            }
        }
    }

    private fun feedSession(): FeedSession? = ApiManager.session(accountId) as? FeedSession

    internal companion object {
        private val previews = mutableMapOf<String, FeedItem>()

        /** Hands the feed's own copy of [post] to the comments screen. */
        fun rememberPreview(post: FeedItem) {
            previews["${post.accountId}:${post.id}"] = post
        }

        /** Takes the handed copy once; a later open loads the post again. */
        fun takePreview(accountId: String, postId: String): FeedItem? =
            previews.remove("$accountId:$postId")
    }

    private fun updateComment(commentId: String, transform: (FeedComment) -> FeedComment) {
        val current = thread ?: return

        thread = current.copy(
            comments = current.comments.map { comment ->
                if (comment.id == commentId) transform(comment) else comment
            }
        )
    }

    private fun updatePost(transform: (FeedItem) -> FeedItem) {
        val current = thread ?: return
        thread = current.copy(post = transform(current.post))
    }

    fun load() {
        if (isLoading) return

        val session = ApiManager.session(accountId) as? FeedSession
        if (session == null) {
            error = "Comments are unavailable for this account"
            return
        }

        isLoading = true
        error = null

        viewModelScope.launch {
            session.loadComments(postId).fold(
                onSuccess = { loaded ->
                    thread = loaded
                    isLoading = false
                },
                onFailure = { cause ->
                    error = cause.message ?: "Could not load the comments"
                    isLoading = false
                }
            )
        }
    }
}

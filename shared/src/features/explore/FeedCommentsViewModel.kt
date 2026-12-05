package com.mrboomdev.scrollix.features.explore

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.FeedCommentThread
import com.mrboomdev.scrollix.data.provider.FeedSession
import kotlinx.coroutines.launch

/** Loads one post's discussion. Writing a comment is not offered. */
internal class FeedCommentsViewModel(
    private val accountId: String,
    private val postId: String
) : ViewModel() {
    var thread by mutableStateOf<FeedCommentThread?>(null)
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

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

    var error by mutableStateOf<String?>(null)
        private set

    init {
        load()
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

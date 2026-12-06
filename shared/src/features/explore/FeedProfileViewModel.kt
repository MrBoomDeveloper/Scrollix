package com.mrboomdev.scrollix.features.explore

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.FeedItem
import com.mrboomdev.scrollix.data.model.FeedMedia
import com.mrboomdev.scrollix.data.model.FeedSort
import com.mrboomdev.scrollix.data.model.FeedTarget
import com.mrboomdev.scrollix.data.model.FeedVote
import com.mrboomdev.scrollix.data.provider.FeedSession
import com.mrboomdev.scrollix.data.provider.MediaSession
import kotlinx.coroutines.launch

private const val ProfilePageSize = 25

/**
 * The posts of one community or one user, in the ordering the reader picked.
 *
 * Only this target is loaded: the profile screen knows its id up front, so a
 * page is requested as soon as the screen opens and never for anything else.
 */
internal class FeedProfileViewModel(
    private val accountId: String,
    private val target: FeedTarget,
    private val id: String
) : ViewModel() {
    var state by mutableStateOf(ExploreFeedState(isLoading = true))
        private set

    var sort by mutableStateOf(FeedSort.Hot)
        private set

    /** Sorts the provider backs; the picker hides the others. */
    var supportedSorts by mutableStateOf<Set<FeedSort>>(emptySet())
        private set

    val listState = LazyListState()

    private var session: FeedSession? = null
    private var cursor: String? = null
    private var ended = false
    private var generation = 0

    init {
        viewModelScope.launch {
            ApiManager.sessions.collect { sessions ->
                val next = sessions.values
                    .filterIsInstance<FeedSession>()
                    .firstOrNull { candidate -> candidate.accountId == accountId }

                if (next === session) return@collect

                session = next
                supportedSorts = next?.supportedSorts.orEmpty()
                reload()
            }
        }
    }

    fun selectSort(next: FeedSort) {
        if (next == sort) return

        sort = next
        reload()
    }

    fun reload() {
        generation += 1
        cursor = null
        ended = false
        state = ExploreFeedState(isLoading = true)

        load(reset = true, expectedGeneration = generation)
    }

    fun loadMore() {
        if (state.isLoading || state.isLoadingMore || state.endReached) return

        load(reset = false, expectedGeneration = generation)
    }

    /** Same optimistic vote as the Explore tabs: the arrow reacts on tap. */
    fun vote(item: FeedItem, direction: Int) {
        if (direction == 0) return

        val current = session ?: return
        val nextVote = if (item.userVote == direction) 0 else direction

        updateItem(item) { existing ->
            existing.copy(
                userVote = nextVote,
                likesCount = (existing.likesCount ?: 0) + (nextVote - existing.userVote)
            )
        }

        val vote = when (nextVote) {
            1 -> FeedVote.Up
            -1 -> FeedVote.Down
            else -> FeedVote.None
        }

        viewModelScope.launch {
            current.votePost(item.id, vote).onFailure {
                updateItem(item) { existing ->
                    existing.copy(userVote = item.userVote, likesCount = item.likesCount)
                }
            }
        }
    }

    fun share(item: FeedItem) {
        shareFeedPost(item, session?.sharePostLink(item.id))
    }

    fun toggleSaved(item: FeedItem) {
        val current = session ?: return
        val nextSaved = !item.isSaved

        updateItem(item) { existing -> existing.copy(isSaved = nextSaved) }

        viewModelScope.launch {
            current.setPostSaved(item.id, nextSaved).onFailure {
                updateItem(item) { existing -> existing.copy(isSaved = item.isSaved) }
            }
        }
    }

    /** Bytes of a video attachment; the provider authorises them by URL. */
    suspend fun loadVideoBytes(media: FeedMedia): ByteArray? {
        val current = session as? MediaSession ?: return null

        return current.loadFileIfUnique(
            fileId = media.url.hashCode(),
            uniqueId = media.url
        ).getOrNull()
    }

    private fun load(reset: Boolean, expectedGeneration: Int) {
        val current = session

        if (current == null) {
            state = ExploreFeedState(
                isLoading = false,
                error = "This account cannot show profiles",
                endReached = true
            )

            return
        }

        state = state.copy(
            isLoading = reset,
            isLoadingMore = !reset,
            error = null
        )

        viewModelScope.launch {
            val result = current.loadTargetFeed(
                target = target,
                id = id,
                sort = sort,
                cursor = if (reset) null else cursor,
                limit = ProfilePageSize
            )

            if (expectedGeneration != generation) return@launch

            result.onSuccess { page ->
                cursor = page.nextCursor
                ended = page.nextCursor.isNullOrBlank()

                state = ExploreFeedState(
                    items = if (reset) {
                        page.items
                    } else {
                        (state.items + page.items).distinctBy { item -> item.key }
                    },
                    isLoading = false,
                    endReached = ended
                )
            }.onFailure { cause ->
                state = ExploreFeedState(
                    items = state.items,
                    isLoading = false,
                    error = cause.message ?: "Could not load this profile",
                    endReached = ended
                )
            }
        }
    }

    private fun updateItem(item: FeedItem, transform: (FeedItem) -> FeedItem) {
        state = state.copy(
            items = state.items.map { existing ->
                if (existing.key == item.key) transform(existing) else existing
            }
        )
    }
}

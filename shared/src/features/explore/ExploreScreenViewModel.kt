package com.mrboomdev.scrollix.features.explore

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.FeedItem
import com.mrboomdev.scrollix.data.model.FeedKind
import com.mrboomdev.scrollix.data.model.FeedMedia
import com.mrboomdev.scrollix.data.model.FeedVote
import com.mrboomdev.scrollix.data.provider.FeedSession
import com.mrboomdev.scrollix.data.provider.MediaSession
import kotlinx.coroutines.launch

private const val FeedPageSize = 25

/** One tab's loaded pages, loading flags and error. */
internal data class ExploreFeedState(
    val items: List<FeedItem> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val error: String? = null,
    val endReached: Boolean = false
)

/**
 * Owns the Explore feed tabs.
 *
 * Every account session that implements [FeedSession] contributes pages. A
 * provider's cursor is kept per feed and per session, so a second provider can
 * be added later without its pages ending another provider's feed. Pages are
 * de-duplicated by [FeedItem.key]: a post shown in both For you and Following,
 * or fetched again after a refresh, must not appear twice.
 */
internal class ExploreScreenViewModel : ViewModel() {
    var forYou by mutableStateOf(ExploreFeedState())
        private set

    var following by mutableStateOf(ExploreFeedState())
        private set

    /** The tab the picker shows; the other one is not loaded until opened. */
    var selectedKind by mutableStateOf(FeedKind.ForYou)
        private set

    // Scroll belongs to the tab, not to the composition: a tab switch (or
    // leaving Explore) must bring the reader back where they were.
    val forYouListState = LazyListState()
    val followingListState = LazyListState()

    private var feedSessions: List<FeedSession> = emptyList()
    private var generation = 0

    /** Tabs whose first page was asked for at least once. */
    private val requested = mutableSetOf<FeedKind>()

    private val cursors = mutableMapOf<FeedKind, MutableMap<String, String?>>()
    private val ended = mutableMapOf<FeedKind, MutableSet<String>>()

    init {
        viewModelScope.launch {
            ApiManager.sessions.collect { sessions ->
                val next = sessions.values.filterIsInstance<FeedSession>()
                val nextIds = next.map(::sessionKey)
                val currentIds = feedSessions.map(::sessionKey)

                if (nextIds == currentIds) return@collect

                feedSessions = next
                refresh()
            }
        }
    }

 /** The visible tab, used by the "Refresh feed" action. */
    fun refresh() {
        refresh(selectedKind)
    }

    /**
     * Reloads one tab. The other tab is emptied and marked as not loaded, so
     * it fetches again when it is opened instead of loading while invisible.
     */
    fun refresh(kind: FeedKind) {
        generation += 1
        cursors.clear()
        ended.clear()
        requested.clear()
        requested += kind

        forYou = initial(FeedKind.ForYou)
        following = initial(FeedKind.Following)

        load(kind, reset = true, expectedGeneration = generation)
    }

    /**
     * Loads a tab the first time it becomes visible. Two tabs never load at
     * once: the one the reader did not open keeps its spinner until then.
     */
    fun ensureLoaded(kind: FeedKind) {
        if (kind in requested) return

        requested += kind
        load(kind, reset = true, expectedGeneration = generation)
    }

    fun select(kind: FeedKind) {
        selectedKind = kind
    }

    fun listState(kind: FeedKind): LazyListState = when (kind) {
        FeedKind.ForYou -> forYouListState
        FeedKind.Following -> followingListState
    }

    fun loadMore(kind: FeedKind) {
        val state = stateOf(kind)
        if (state.isLoading || state.isLoadingMore || state.endReached) return

        load(kind, reset = false, expectedGeneration = generation)
    }

    private fun initial(kind: FeedKind): ExploreFeedState {
        val supported = feedSessions.any { session -> kind in session.supportedFeeds }

        return ExploreFeedState(
            isLoading = supported,
            endReached = !supported
        )
    }

    private fun load(kind: FeedKind, reset: Boolean, expectedGeneration: Int) {
        val providers = feedSessions.filter { session -> kind in session.supportedFeeds }

        if (providers.isEmpty()) {
            setState(kind, ExploreFeedState(endReached = true))
            return
        }

        val before = stateOf(kind)
        if (!reset && (before.isLoading || before.isLoadingMore || before.endReached)) return

        if (reset) {
            cursors[kind] = mutableMapOf()
            ended[kind] = mutableSetOf()
        }

        val currentCursors = cursors.getOrPut(kind) { mutableMapOf() }
        val currentEnded = ended.getOrPut(kind) { mutableSetOf() }

        setState(
            kind = kind,
            state = before.copy(
                isLoading = reset,
                isLoadingMore = !reset,
                error = null,
                endReached = false
            )
        )

        viewModelScope.launch {
            val fetched = mutableListOf<FeedItem>()
            var failure: String? = null

            providers.forEach { session ->
                val id = sessionKey(session)
                if (id in currentEnded) return@forEach

                val cursor = if (reset) null else currentCursors[id]
                val result = session.loadFeed(
                    kind = kind,
                    cursor = cursor,
                    limit = FeedPageSize
                )

                result.onSuccess { page ->
                    fetched += page.items

                    val nextCursor = page.nextCursor
                    if (nextCursor.isNullOrBlank()) {
                        currentEnded += id
                    } else {
                        currentCursors[id] = nextCursor
                    }
                }.onFailure { cause ->
                    failure = cause.message ?: "Could not load the feed"
                }
            }

            if (expectedGeneration != generation) return@launch

            // Every provider answers in its own order; the page order is not
            // a timeline. Merging by time is what actually mixes the
            // providers into one feed instead of a block per provider.
            val merged = mergeFeedItems(
                previous = if (reset) emptyList() else before.items,
                fetched = fetched
            )

            setState(
                kind = kind,
                state = ExploreFeedState(
                    items = merged,
                    isLoading = false,
                    isLoadingMore = false,
                    error = failure,
                    endReached = providers.all { session ->
                        sessionKey(session) in currentEnded
                    }
                )
            )
        }
    }

    /**
     * Casts a vote and updates the card at once, so the arrow reacts on tap.
     * A provider refusal puts the card back the way it was.
     */
    fun vote(item: FeedItem, direction: Int) {
        if (direction == 0) return

        val nextVote = if (item.userVote == direction) 0 else direction
        val session = sessionOf(item) ?: return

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
            session.votePost(item.id, vote).onFailure {
                updateItem(item) { existing ->
                    existing.copy(
                        userVote = item.userVote,
                        likesCount = item.likesCount
                    )
                }
            }
        }
    }

    /** Shares the post's link, or copies it on a platform without a share sheet. */
    fun share(item: FeedItem) {
        shareFeedPost(item, sessionOf(item)?.sharePostLink(item.id))
    }

    /** Bookmarks the post, or removes it from the reader's saved list. */
    fun toggleSaved(item: FeedItem) {
        val session = sessionOf(item) ?: return
        val nextSaved = !item.isSaved

        updateItem(item) { existing -> existing.copy(isSaved = nextSaved) }

        viewModelScope.launch {
            session.setPostSaved(item.id, nextSaved).onFailure {
                updateItem(item) { existing -> existing.copy(isSaved = item.isSaved) }
            }
        }
    }

    private fun updateItem(item: FeedItem, transform: (FeedItem) -> FeedItem) {
        fun List<FeedItem>.updated() = map { existing ->
            if (existing.key == item.key) transform(existing) else existing
        }

        forYou = forYou.copy(items = forYou.items.updated())
        following = following.copy(items = following.items.updated())
    }

    /**
     * Bytes of one attachment. A feed post addresses its media by URL, which
     * the session downloads on demand: nothing is fetched until a video is
     * actually played.
     */
    suspend fun loadVideoBytes(item: FeedItem, media: FeedMedia): ByteArray? {
        val session = sessionOf(item) as? MediaSession ?: return null

        return session.loadFileIfUnique(
            fileId = media.url.hashCode(),
            uniqueId = media.url
        ).getOrNull()
    }

    private fun sessionOf(item: FeedItem): FeedSession? = feedSessions.firstOrNull { session ->
        session.feedProviderId == item.providerId && session.accountId == item.accountId
    }

    private fun stateOf(kind: FeedKind): ExploreFeedState = when (kind) {
        FeedKind.ForYou -> forYou
        FeedKind.Following -> following
    }

    private fun setState(kind: FeedKind, state: ExploreFeedState) {
        when (kind) {
            FeedKind.ForYou -> forYou = state
            FeedKind.Following -> following = state
        }
    }

    private fun sessionKey(session: FeedSession): String =
        "${session.feedProviderId}:${session.accountId}"
}

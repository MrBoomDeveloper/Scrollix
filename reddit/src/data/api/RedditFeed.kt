package com.mrboomdev.scrollix.data.reddit

import com.mrboomdev.scrollix.data.model.FeedKind
import com.mrboomdev.scrollix.data.model.FeedPage
import com.mrboomdev.scrollix.data.model.FeedSort
import com.mrboomdev.scrollix.data.model.FeedTarget
import com.mrboomdev.scrollix.data.reddit.network.RedditListing
import com.mrboomdev.scrollix.data.reddit.network.obj
import com.mrboomdev.scrollix.data.reddit.network.redditUrlEncode

/**
 * Loads one Reddit feed page.
 *
 * Both tabs are read from the public JSON listings: `best` for For you and the
 * `hot` page of the followed communities for Following. The SDUI `homeV3`
 * connection the official app uses answers with a single still per post, which
 * would drop every gallery image, GIF and video from the card, so the listing
 * is the feed this screen can actually render.
 *
 * - For you is Reddit's ranked `best` listing.
 * - Following is the `hot` listing of the communities this reader follows.
 *   Only real subscriptions count: an anonymous reader has none, so the feed
 *   stays empty instead of showing communities nobody followed. Reddit
 *   separates the names with `+`, which has to be sent as `%2B`.
 */
internal suspend fun RedditSession.loadRedditFeed(
    kind: FeedKind,
    cursor: String?,
    limit: Int
): FeedPage {
    val path = when (kind) {
        FeedKind.ForYou -> "best"
        FeedKind.Following -> {
            val communities = followingSubreddits()

            if (communities.isEmpty()) {
                return FeedPage(items = emptyList(), nextCursor = null)
            }

            val names = communities.joinToString("%2B") { name ->
                redditUrlEncode(name)
            }

            "r/$names/hot"
        }
    }

    return loadFeedListing(path, cursor, limit)
}

/**
 * One page of a community's or a user's posts for their profile screen.
 * Reddit serves both under the same listing shape: `r/<name>/<sort>` and
 * `user/<name>/<sort>`.
 */
internal suspend fun RedditSession.loadRedditTargetFeed(
    target: FeedTarget,
    id: String,
    sort: FeedSort,
    cursor: String?,
    limit: Int
): FeedPage {
    val prefix = when (target) {
        FeedTarget.Community -> "r"
        FeedTarget.User -> "user"
    }

    val path = "$prefix/${redditUrlEncode(id)}/${sort.name.lowercase()}"

    return loadFeedListing(path, cursor, limit)
}

private suspend fun RedditSession.loadFeedListing(
    path: String,
    cursor: String?,
    limit: Int
): FeedPage {
    val query = buildMap {
        put("limit", limit.coerceIn(1, 100).toString())
        put("raw_json", "1")
        // A post carries no community icon of its own; the detail block does.
        put("sr_detail", "true")
        cursor?.takeIf { it.isNotBlank() }?.let { value -> put("after", value) }
    }

    val listing: RedditListing = api.listing(path = path, query = query)

    val items = listing.children.mapNotNull { child ->
        val data = child.obj("data") ?: return@mapNotNull null
        mapRedditFeedItem(accountId, data)
    }

    // A Redgifs link is only a page until its API names the file behind it,
    // so the page is completed before the feed sees it.
    return FeedPage(
        items = resolveRedgifs(items).distinctBy { item -> item.key },
        nextCursor = listing.after
    )
}

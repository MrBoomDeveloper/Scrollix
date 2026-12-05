package com.mrboomdev.scrollix.data.reddit

import com.mrboomdev.scrollix.data.model.FeedKind
import com.mrboomdev.scrollix.data.model.FeedPage
import com.mrboomdev.scrollix.data.reddit.network.RedditFollowingHomeVariant
import com.mrboomdev.scrollix.data.reddit.network.RedditFollowingQuery
import com.mrboomdev.scrollix.data.reddit.network.RedditForYouQuery
import com.mrboomdev.scrollix.data.reddit.network.RedditListing
import com.mrboomdev.scrollix.data.reddit.network.obj
import com.mrboomdev.scrollix.data.reddit.network.objects
import com.mrboomdev.scrollix.data.reddit.network.redditUrlEncode
import com.mrboomdev.scrollix.data.reddit.network.array
import com.mrboomdev.scrollix.data.reddit.network.string
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Loads one Reddit feed page.
 *
 * For you and Following are Reddit's own home feeds: `homeV3` at
 * `gql-fed.reddit.com`, the same operations the official app calls. They need a
 * signed-in reader, so an anonymous reader (or a rejected GraphQL answer) falls
 * back to the public listings: `best` for For you and the `hot` page of the
 * followed communities for Following.
 */
internal suspend fun RedditSession.loadRedditFeed(
    kind: FeedKind,
    cursor: String?,
    limit: Int
): FeedPage {
    if (api.hasUserToken) {
        val page = runCatching { loadGraphQlFeed(kind, cursor) }.getOrNull()

        // A home page can answer without any post preview (ads, carousels and
        // other SDUI units); only trust that when the page was already opened.
        if (page != null && (page.items.isNotEmpty() || cursor != null)) return page
    }

    return loadPublicFeed(kind, cursor, limit)
}

/** One `homeV3` page, mapped to the posts it carries. */
private suspend fun RedditSession.loadGraphQlFeed(
    kind: FeedKind,
    cursor: String?
): FeedPage {
    val (operationName, query) = when (kind) {
        FeedKind.ForYou -> "HomeFeedSdui" to RedditForYouQuery
        FeedKind.Following -> "FollowingFeed" to RedditFollowingQuery
    }

    val variables = buildJsonObject {
        put("sort", "BEST")
        put("time", "ALL")
        cursor?.takeIf { it.isNotBlank() }?.let { value -> put("after", value) }

        if (kind == FeedKind.Following) {
            put(
                "feedContext",
                buildJsonObject { put("homeVariant", RedditFollowingHomeVariant) }
            )
        }
    }

    val connection = api.graphQl(operationName, query, variables)
        .obj("homeV3")
        ?.obj("elements")
        ?: error("Reddit returned no home feed")

    val items = connection.array("edges")
        .objects()
        .mapNotNull { edge ->
            edge.obj("node")?.let { node -> mapRedditGraphQlFeedItem(accountId, node) }
        }

    return FeedPage(
        items = items.distinctBy { item -> item.key },
        nextCursor = connection.obj("pageInfo")?.string("endCursor")
    )
}

/**
 * The public listings the app may read with an installed-client token.
 *
 * - For you is Reddit's ranked `best` listing.
 * - Following is the `hot` listing of the communities this reader follows.
 *   Only real subscriptions count: an anonymous reader has none, so the feed
 *   stays empty instead of showing communities nobody followed. Reddit
 *   separates the names with `+`, which has to be sent as `%2B`.
 */
private suspend fun RedditSession.loadPublicFeed(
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

    val query = buildMap {
        put("limit", limit.coerceIn(1, 100).toString())
        put("raw_json", "1")
        cursor?.takeIf { it.isNotBlank() }?.let { value -> put("after", value) }
    }

    val listing: RedditListing = api.listing(path = path, query = query)

    val items = listing.children.mapNotNull { child ->
        val data = child.obj("data") ?: return@mapNotNull null
        mapRedditFeedItem(accountId, data)
    }

    return FeedPage(
        items = items.distinctBy { item -> item.key },
        nextCursor = listing.after
    )
}

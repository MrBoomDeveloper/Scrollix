package com.mrboomdev.scrollix.features.explore

import com.mrboomdev.scrollix.data.model.FeedItem

/**
 * Merges the pages of every provider into one timeline.
 *
 * Each provider answers its own page in its own order, so appending the pages
 * one after another showed a block of one provider and then a block of the
 * next. A mixed feed is ordered by time instead, newest first. The row key
 * breaks ties, so items that share a timestamp never swap places between
 * pages.
 *
 * Pages that arrive later go through the same merge: a post fetched with the
 * next page takes its place in the timeline instead of landing at the tail of
 * its provider's block.
 */
internal fun mergeFeedItems(
    previous: List<FeedItem>,
    fetched: List<FeedItem>
): List<FeedItem> = (previous + fetched)
    .distinctBy(FeedItem::key)
    .sortedWith(
        compareByDescending<FeedItem> { item -> item.createdAt }
            .thenBy { item -> item.key }
    )

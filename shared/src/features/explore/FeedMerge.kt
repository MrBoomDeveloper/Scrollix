package com.mrboomdev.scrollix.features.explore

import com.mrboomdev.scrollix.data.model.FeedItem

/**
 * Appends the pages of every provider in the order the providers returned
 * them.
 *
 * Sorting the combined list by time looked right on the first page but moved
 * posts from page two above the reader's current position, where they were
 * never seen. A feed is an append-only timeline: an item keeps the slot it
 * arrived in, and a duplicate is dropped instead of being moved.
 */
internal fun mergeFeedItems(
    previous: List<FeedItem>,
    fetched: List<FeedItem>
): List<FeedItem> = (previous + fetched).distinctBy(FeedItem::key)

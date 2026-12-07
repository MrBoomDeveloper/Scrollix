package com.mrboomdev.scrollix.features.explore

import com.mrboomdev.scrollix.data.model.FeedItem
import kotlin.test.Test
import kotlin.test.assertEquals

class FeedMergeTest {
    private fun item(provider: String, id: String, createdAt: Long) = FeedItem(
        id = id,
        providerId = provider,
        accountId = "account",
        authorName = "author",
        title = "post $id",
        createdAt = createdAt
    )

    @Test
    fun `pages keep the order the providers returned`() {
        val merged = mergeFeedItems(
            previous = emptyList(),
            fetched = listOf(
                item("reddit", "r2", 200),
                item("reddit", "r1", 100),
                item("x", "x2", 190),
                item("x", "x1", 90)
            )
        )

        assertEquals(listOf("r2", "r1", "x2", "x1"), merged.map { it.id })
    }

    @Test
    fun `a later page stays below the posts already shown`() {
        val previous = listOf(item("reddit", "r2", 200), item("x", "x2", 190))

        val merged = mergeFeedItems(
            previous = previous,
            fetched = listOf(item("reddit", "r1", 100), item("x", "x1", 300))
        )

        assertEquals(listOf("r2", "x2", "r1", "x1"), merged.map { it.id })
    }

    @Test
    fun `a post fetched twice is shown once`() {
        val merged = mergeFeedItems(
            previous = listOf(item("reddit", "r1", 100)),
            fetched = listOf(item("reddit", "r1", 100), item("x", "x1", 90))
        )

        assertEquals(listOf("r1", "x1"), merged.map { it.id })
    }

    @Test
    fun `posts without a timestamp keep their page order`() {
        val merged = mergeFeedItems(
            previous = emptyList(),
            fetched = listOf(
                item("b", "b1", 0),
                item("a", "a1", 0),
                item("b", "b2", 50)
            )
        )

        assertEquals(listOf("b1", "a1", "b2"), merged.map { it.id })
    }
}

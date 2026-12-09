package com.mrboomdev.scrollix.features.home

import kotlin.test.Test
import kotlin.test.assertEquals

class PinnedOrderTest {
    private val a = "a:1"
    private val b = "a:2"
    private val c = "a:3"

    @Test
    fun `row dragged down lands after the target`() {
        assertEquals(
            listOf(b, c, a),
            movePinnedRowInOrder(listOf(a, b, c), fromRowKey = a, toRowKey = c)
        )
    }

    @Test
    fun `row dragged up lands before the target`() {
        assertEquals(
            listOf(c, a, b),
            movePinnedRowInOrder(listOf(a, b, c), fromRowKey = c, toRowKey = a)
        )
    }

    @Test
    fun `merged row keeps its copies together`() {
        val merged = "a:9|b:9"

        assertEquals(
            listOf(a, b, "a:9", "b:9", c),
            movePinnedRowInOrder(
                order = listOf(a, "a:9", "b:9", b, c),
                fromRowKey = merged,
                toRowKey = b
            )
        )
    }

    @Test
    fun `unknown rows leave the order untouched`() {
        val order = listOf(a, b)

        assertEquals(order, movePinnedRowInOrder(order, "x:1", toRowKey = b))
        assertEquals(order, movePinnedRowInOrder(order, fromRowKey = a, toRowKey = "x:1"))
    }
}

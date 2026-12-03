package com.mrboomdev.scrollix.features.dialog

import com.mrboomdev.scrollix.features.dialog.message.groupIndices
import com.mrboomdev.scrollix.features.dialog.message.layoutMediaGroup

import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The media grid is pure layout maths: these tests protect the rules a reader
 * notices (no holes, equal heights inside a row, nothing taller than the cap)
 * without rendering anything.
 */
class MediaGroupLayoutTest {
    private val available = 300.dp
    private val gap = 2.dp

    @Test
    fun `two photos make one row, three make 2 plus 1, four make a 2x2`() {
        assertEquals(listOf(listOf(0, 1)), groupIndices(2))
        assertEquals(listOf(listOf(0, 1), listOf(2)), groupIndices(3))
        assertEquals(listOf(listOf(0, 1), listOf(2, 3)), groupIndices(4))
    }

    @Test
    fun `a trailing single photo is paired with one from the previous row`() {
        // A row of four tiles read as "everything squeezed into one line".
        assertEquals(listOf(listOf(0, 1, 2), listOf(3, 4), listOf(5, 6)), groupIndices(7))
        assertEquals(listOf(listOf(0, 1, 2), listOf(3, 4)), groupIndices(5))
        assertEquals(listOf(listOf(0, 1, 2), listOf(3, 4, 5)), groupIndices(6))
    }

    @Test
    fun `no row ever holds more than three tiles`() {
        for (count in 1..12) {
            assertTrue(
                groupIndices(count).all { row -> row.size <= 3 },
                "a group of $count photos produced a row wider than three tiles"
            )
        }
    }

    @Test
    fun `every row fills the available width`() {
        val rows = layoutMediaGroup(
            ratios = listOf(1.5f, 0.8f, 1f, 2f),
            availableWidth = available,
            gap = gap
        )

        assertTrue(rows.isNotEmpty())

        rows.forEach { row ->
            val width = row.tiles.sumOf { tile -> tile.width.value.toDouble() } +
                gap.value * (row.tiles.size - 1)

            assertTrue(
                kotlin.math.abs(width - available.value) < 0.5,
                "row ${row.tiles.size} tiles spans $width instead of ${available.value}"
            )
        }
    }

    @Test
    fun `a 2x2 grid has one height for both rows`() {
        val rows = layoutMediaGroup(
            ratios = listOf(1f, 0.6f, 2.5f, 1f),
            availableWidth = available,
            gap = gap
        )

        assertEquals(2, rows.size)
        assertEquals(rows[0].height, rows[1].height)
        assertEquals(2, rows[0].tiles.size)
        assertEquals(2, rows[1].tiles.size)
    }

    @Test
    fun `a panorama is capped and still fills the row`() {
        val rows = layoutMediaGroup(
            ratios = listOf(3f, 3f),
            availableWidth = available,
            gap = gap
        )

        val row = rows.single()

        assertTrue(row.height <= 300.dp)
        assertTrue(row.tiles.all { tile -> tile.width > 0.dp && tile.height > 0.dp })
    }

    @Test
    fun `an unknown ratio falls back to a square`() {
        val rows = layoutMediaGroup(
            ratios = listOf(0f, Float.NaN),
            availableWidth = available,
            gap = gap
        )

        val row = rows.single()
        assertEquals(2, row.tiles.size)
        assertTrue(row.tiles.all { tile -> tile.width.value.isFinite() })
    }

    @Test
    fun `an empty group and a zero width produce nothing`() {
        assertTrue(layoutMediaGroup(emptyList(), available, gap).isEmpty())
        assertTrue(layoutMediaGroup(listOf(1f), 0.dp, gap).isEmpty())
    }
}

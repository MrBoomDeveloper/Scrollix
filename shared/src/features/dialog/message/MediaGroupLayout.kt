package com.mrboomdev.scrollix.features.dialog.message

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One tile of a media group: its place in the source list and its exact size. */
data class MediaGridTile(
    val index: Int,
    val width: Dp,
    val height: Dp
)

/** A row of equally high tiles that together fill the available width. */
data class MediaGridRow(
    val tiles: List<MediaGridTile>,
    val height: Dp
)

/**
 * Telegram-like layout of a media group (1..N photos, videos or GIFs).
 *
 * Rows are built from the source aspect ratios, never from a decoded preview
 * (a preview can be cropped, which would resize the row after it decodes).
 * Widths inside a row are proportional to their ratios, so a row fills the
 * available width exactly and the height stays the same for every tile of the
 * row - that is what keeps the list from shifting while it scrolls.
 *
 * Grouping matches Telegram: one photo alone, two side by side, three as two
 * plus one, four as two rows of two, and anything larger as rows of at most
 * three. A leftover single photo is paired with one photo of the previous row
 * instead of being folded into it: folding used to produce a row of four tiny
 * tiles, which read as "everything in one line".
 */
fun layoutMediaGroup(
    ratios: List<Float>,
    availableWidth: Dp,
    gap: Dp = 2.dp,
    minHeight: Dp = 72.dp,
    maxHeight: Dp = 300.dp
): List<MediaGridRow> {
    if (ratios.isEmpty() || availableWidth <= 0.dp) return emptyList()

    val width = availableWidth.value
    val gapWidth = gap.value.coerceAtLeast(0f)
    val minRow = minHeight.value.coerceAtLeast(1f)
    val maxRow = maxHeight.value.coerceAtLeast(minRow)

    val safe = ratios.map { ratio ->
        ratio
            .takeIf { value -> value.isFinite() && value > 0f }
            ?.coerceIn(0.4f, 3f)
            ?: 1f
    }

    val groups = groupIndices(safe.size)

    if (safe.size == 4) {
        // A 2x2 grid looks wrong with rows of different heights, so both rows
        // share the taller of the two.
        val top = rowFor(listOf(0, 1), safe, width, gapWidth, minRow, maxRow)
        val bottom = rowFor(listOf(2, 3), safe, width, gapWidth, minRow, maxRow)
        val height = maxOf(top.height.value, bottom.height.value)

        return listOf(
            rowFor(listOf(0, 1), safe, width, gapWidth, height, height),
            rowFor(listOf(2, 3), safe, width, gapWidth, height, height)
        )
    }

    val rows = groups.map { indices ->
        rowFor(indices, safe, width, gapWidth, minRow, maxRow)
    }.toMutableList()

    // A group that ends with a single photo keeps the height of the row above
    // and centers that photo. Stretching it to the whole width turned a square
    // into a tile larger than the rest of the album, which read as a broken
    // layout next to Telegram.
    if (rows.size > 1 && rows.last().tiles.size == 1) {
        val previous = rows[rows.lastIndex - 1]
        val tile = rows.last().tiles.single()
        val ratio = if (tile.height.value > 0f) {
            tile.width.value / tile.height.value
        } else {
            1f
        }

        rows[rows.lastIndex] = MediaGridRow(
            tiles = listOf(
                MediaGridTile(
                    index = tile.index,
                    width = (ratio * previous.height.value)
                        .coerceIn(1f, width)
                        .dp,
                    height = previous.height
                )
            ),
            height = previous.height
        )
    }

    return rows
}

/**
 * Splits the item indices into rows. Large groups use rows of three; a
 * trailing row with a single item is folded into the previous one instead of
 * leaving a hole.
 */
internal fun groupIndices(count: Int): List<List<Int>> {
    if (count <= 0) return emptyList()
    if (count == 1) return listOf(listOf(0))
    if (count == 2) return listOf(listOf(0, 1))
    // Telegram shows three photos as two on the first row and the third on the
    // next one, not as a strip of three.
    if (count == 3) return listOf(listOf(0, 1), listOf(2))
    // Four photos read as a 2x2 grid, not as one very wide row.
    if (count == 4) return listOf(listOf(0, 1), listOf(2, 3))

    val chunkSize = 3
    val rows = mutableListOf<MutableList<Int>>()
    var index = 0

    while (index < count) {
        val end = minOf(index + chunkSize, count)
        rows += (index until end).toMutableList()
        index = end
    }

    // 7 becomes 3 + 2 + 2, not 3 + 3 + 1 and never 3 + 4: a row wider than
    // three tiles shrinks every picture into a strip, which is what a reader
    // notices first.
    if (rows.size > 1 && rows.last().size == 1) {
        val orphan = rows.removeAt(rows.lastIndex).first()
        val previous = rows.last()

        if (previous.size > 1) {
            rows += mutableListOf(previous.removeAt(previous.lastIndex), orphan)
        } else {
            previous += orphan
        }
    }

    return rows
}

private fun rowFor(
    indices: List<Int>,
    ratios: List<Float>,
    availableWidth: Float,
    gap: Float,
    minHeight: Float,
    maxHeight: Float
): MediaGridRow {
    val ratioSum = indices.sumOf { index -> ratios[index].toDouble() }.toFloat()
    val gaps = gap * (indices.size - 1).coerceAtLeast(0)

    val height = ((availableWidth - gaps) / ratioSum.coerceAtLeast(0.01f))
        .coerceIn(minHeight, maxHeight)

    val widths = indices.map { index -> ratios[index] * height }
    val totalWidth = widths.sum()

    // A clamped height leaves the row narrower than the bubble. Widths are
    // stretched back to the full width; the tiles then crop their content a
    // little more, so the picture is never distorted or letterboxed.
    val scale = if (totalWidth > 0f) {
        (availableWidth - gaps) / totalWidth
    } else {
        1f
    }

    return MediaGridRow(
        tiles = indices.mapIndexed { slot, index ->
            MediaGridTile(
                index = index,
                width = (widths[slot] * scale).coerceAtLeast(1f).dp,
                height = height.dp
            )
        },
        height = height.dp
    )
}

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
 * Grouping matches what readers expect: one photo alone, two side by side,
 * three in a row, four as two rows of two, and anything larger as justified
 * rows of three with the leftover folded into the previous row.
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

    return groups.map { indices ->
        rowFor(indices, safe, width, gapWidth, minRow, maxRow)
    }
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
    if (count == 3) return listOf(listOf(0, 1, 2))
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

    // 4 items become 2 + 2; 7 become 3 + 4 rather than 3 + 3 + 1.
    if (rows.size > 1 && rows.last().size == 1) {
        val orphan = rows.removeAt(rows.lastIndex).first()
        rows.last() += orphan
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

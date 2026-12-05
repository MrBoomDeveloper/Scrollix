package com.mrboomdev.scrollix.features.dialog.message

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** One tile of a [JustifiedMediaGrid]; the ratio is width / height. */
data class JustifiedMediaItem(
	val key: Any,
	val aspectRatio: Float
)

/**
 * Lays media out the way Telegram and Google Photos do: rows of equal height,
 * with every tile's width proportional to its aspect ratio so the row exactly
 * fills the available width. The only empty space left is the gap between
 * tiles, never a hole in the grid.
 */
@Composable
fun JustifiedMediaGrid(
	items: List<JustifiedMediaItem>,
	modifier: Modifier = Modifier,
	gap: Dp = 4.dp,
	targetRowHeight: Dp = 160.dp,
	maxRowHeight: Dp = 240.dp,
	content: @Composable (JustifiedMediaItem, Modifier) -> Unit
) {
	BoxWithConstraints(modifier = modifier) {
		val rows = remember(items, maxWidth, gap, targetRowHeight, maxRowHeight) {
			buildJustifiedRows(
				items = items,
				availableWidth = maxWidth,
				gap = gap,
				targetRowHeight = targetRowHeight,
				maxRowHeight = maxRowHeight
			)
		}

		LazyColumn(
			modifier = Modifier.fillMaxSize(),
			verticalArrangement = Arrangement.spacedBy(gap)
		) {
			itemsIndexed(
				items = rows,
				key = { _, row ->
					row.items.joinToString("|") { it.item.key.toString() }
				}
			) { _, row ->
				Row(
					modifier = Modifier
						.fillMaxWidth()
						.height(row.height),
					horizontalArrangement = Arrangement.spacedBy(gap)
				) {
					row.items.forEach { slot ->
						Box(
							modifier = Modifier
								.weight(slot.weight)
								.fillMaxSize()
						) {
							content(slot.item, Modifier.fillMaxSize())
						}
					}
				}
			}
		}
	}
}

internal data class JustifiedMediaSlot(
	val item: JustifiedMediaItem,
	val weight: Float
)

internal data class JustifiedMediaRow(
	val items: List<JustifiedMediaSlot>,
	val height: Dp
)

/**
 * Правильный алгоритм как в Google Photos / Telegram:
 * 1. Копим картинки, пока высота строки не станет меньше targetRowHeight.
 * 2. Когда становится меньше — фиксируем строку.
 * 3. Последнюю строку тоже выравниваем по ширине (не оставляем дырку).
 */
internal fun buildJustifiedRows(
	items: List<JustifiedMediaItem>,
	availableWidth: Dp,
	gap: Dp,
	targetRowHeight: Dp,
	maxRowHeight: Dp
): List<JustifiedMediaRow> {
	if (items.isEmpty() || availableWidth <= 0.dp) return emptyList()

	val widthPx = availableWidth.value
	val gapPx = gap.value.coerceAtLeast(0f)
	val targetH = targetRowHeight.value.coerceAtLeast(48f)
	val maxH = maxRowHeight.value.coerceAtLeast(targetH)

	val rows = mutableListOf<JustifiedMediaRow>()
	var currentItems = mutableListOf<JustifiedMediaItem>()
	var currentRatioSum = 0f

	fun createRow(itemsInRow: List<JustifiedMediaItem>, forceMaxHeight: Boolean = false): JustifiedMediaRow {
		val ratioSum = itemsInRow.sumOf { it.aspectRatio.toDouble() }.toFloat()
		val gaps = gapPx * (itemsInRow.size - 1).coerceAtLeast(0)
		val availableForImages = (widthPx - gaps).coerceAtLeast(1f)

		// Высота строки
		var height = availableForImages / ratioSum

		if (forceMaxHeight) {
			// Для последней строки не даём ей быть слишком высокой
			height = height.coerceAtMost(maxH)
		} else {
			height = height.coerceIn(targetH * 0.7f, maxH)
		}

		val slots = itemsInRow.map { item ->
			JustifiedMediaSlot(
				item = item,
				weight = item.aspectRatio
			)
		}

		return JustifiedMediaRow(items = slots, height = height.dp)
	}

	for (item in items) {
		val ratio = item.aspectRatio
			.takeIf { it.isFinite() && it > 0f }
			?.coerceIn(0.35f, 3.5f)
			?: 1f

		// Временно добавляем
		currentItems.add(item.copy(aspectRatio = ratio))
		currentRatioSum += ratio

		val gaps = gapPx * (currentItems.size - 1)
		val heightIfAdded = (widthPx - gaps) / currentRatioSum

		// Если высота стала меньше или равна целевой — фиксируем строку
		if (heightIfAdded <= targetH && currentItems.size > 1) {
			// Убираем последнюю добавленную, чтобы она пошла в следующую строку
			val last = currentItems.removeAt(currentItems.lastIndex)
			currentRatioSum -= last.aspectRatio

			rows += createRow(currentItems)

			// Начинаем новую строку с этой картинки
			currentItems = mutableListOf(last)
			currentRatioSum = last.aspectRatio
		}
	}

	// Последняя строка
	if (currentItems.isNotEmpty()) {
		rows += createRow(currentItems, forceMaxHeight = true)
	}

	return rows
}
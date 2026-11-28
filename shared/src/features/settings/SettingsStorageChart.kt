package com.mrboomdev.scrollix.features.settings

import com.mrboomdev.scrollix.data.storage.CacheStore

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * What the cache is made of, as one stacked bar plus a legend. The bar is a
 * single Row of segments rather than a drawing library: there is one series,
 * no axes and no interaction, so a charting dependency would only add weight.
 */
@Composable
internal fun StorageUsageChart(
    sizes: Map<CacheStore.Category, Long>,
    temporaryBytes: Long
) {
    val categories = CacheStore.Category.entries
    val colors = categories.map { category -> storageCategoryColor(category) }
    val temporaryColor = MaterialTheme.colorScheme.outline

    val total = sizes.values.sum() + temporaryBytes

    if (total <= 0) {
        Text(
            text = "Nothing is cached yet.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )

        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
        ) {
            var x = 0f

            categories.forEachIndexed { index, category ->
                val bytes = sizes[category] ?: 0L
                if (bytes <= 0) return@forEachIndexed

                val width = size.width * (bytes.toFloat() / total.toFloat())
                drawRect(color = colors[index], topLeft = Offset(x, 0f), size = Size(width, size.height))
                x += width
            }

            if (temporaryBytes > 0) {
                val width = size.width * (temporaryBytes.toFloat() / total.toFloat())
                drawRect(
                    color = temporaryColor,
                    topLeft = Offset(x, 0f),
                    size = Size(width, size.height)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                modifier = Modifier.weight(1f),
                text = "Total on this device",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )

            Text(
                text = formatCacheSize(total),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        categories.forEachIndexed { index, category ->
            StorageLegendRow(
                color = colors[index],
                title = category.title,
                bytes = sizes[category] ?: 0L,
                total = total
            )
        }

        if (temporaryBytes > 0) {
            StorageLegendRow(
                color = temporaryColor,
                title = "Temporary files",
                bytes = temporaryBytes,
                total = total
            )
        }
    }
}

@Composable
private fun StorageLegendRow(
    color: Color,
    title: String,
    bytes: Long,
    total: Long
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        ColourDot(color)

        Text(
            modifier = Modifier.weight(1f),
            text = title,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )

        Text(
            text = formatCacheSize(bytes),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )

        Text(
            modifier = Modifier.padding(start = 4.dp),
            text = "${(bytes * 100 / total.coerceAtLeast(1))}%",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )
    }
}

@Composable
private fun ColourDot(color: Color) {
    Canvas(modifier = Modifier.size(10.dp)) {
        drawCircle(color = color)
    }
}

/** Stable colors so the same category always reads the same on the bar. */
@Composable
private fun storageCategoryColor(category: CacheStore.Category): Color {
    val scheme = MaterialTheme.colorScheme

    return when (category) {
        CacheStore.Category.Dialogs -> scheme.primary
        CacheStore.Category.Messages -> scheme.tertiary
        CacheStore.Category.Media -> scheme.secondary
    }
}

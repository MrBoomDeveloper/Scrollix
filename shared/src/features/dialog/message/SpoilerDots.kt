package com.mrboomdev.scrollix.features.dialog.message

import com.mrboomdev.scrollix.systemReduceMotion

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Telegram-style spoiler particles: a field of tiny dots that drift and twinkle
 * over the hidden content instead of a flat block. The field is generated from
 * integer hashes, so it stays stable between frames and messages while only the
 * phase is animated.
 */
@Composable
internal fun SpoilerDotsCover(
    modifier: Modifier = Modifier,
    color: Color = Color.White
) {
    val phase by spoilerPhase()

    Canvas(modifier = modifier) {
        clipRect(0f, 0f, size.width, size.height) {
            drawDotField(
                area = Rect(0f, 0f, size.width, size.height),
                phase = phase,
                color = color,
                cell = 7.dp.toPx()
            )
        }
    }
}

/**
 * Telegram's text spoiler is not the star field of photos: it is a dense,
 * rapidly twinkling speckle over the bubble background. The glyphs stay
 * transparent, so the pattern itself is what hides the text.
 */
@Composable
internal fun SpoilerNoiseOverText(
    layout: TextLayoutResult?,
    ranges: List<IntRange>,
    modifier: Modifier = Modifier,
    color: Color = Color.Black
) {
    if (layout == null || ranges.isEmpty()) return

    val phase by spoilerPhase(durationMillis = 900)
    val rects = remember(layout, ranges) {
        ranges.flatMap { range -> textSpoilerRects(layout, range) }
    }

    Canvas(modifier = modifier) {
        val cell = 3.dp.toPx()

        rects.forEach { rect ->
            if (rect.width <= 0f || rect.height <= 0f) return@forEach

            clipRect(rect.left, rect.top, rect.right, rect.bottom) {
                drawSpeckleField(
                    area = rect,
                    phase = phase,
                    color = color,
                    cell = cell
                )
            }
        }
    }
}

/**
 * One full turn per few seconds. Reduced motion freezes the field instead of
 * hiding it, because the dots are also what makes a spoiler recognizable.
 */
@Composable
private fun spoilerPhase(durationMillis: Int = 2600): State<Float> {
    if (systemReduceMotion()) {
        return remember { mutableFloatStateOf(0f) }
    }

    return rememberInfiniteTransition(label = "spoiler-dots").animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMillis, easing = LinearEasing),
            repeatMode = androidx.compose.animation.core.RepeatMode.Restart
        ),
        label = "spoiler-dots-phase"
    )
}

/**
 * Short round strokes scattered over [area], each with its own flicker phase.
 * A cell that is skipped leaves a hole, which is what makes the texture read as
 * noise rather than as a pattern.
 */
private fun DrawScope.drawSpeckleField(
    area: Rect,
    phase: Float,
    color: Color,
    cell: Float
) {
    val strokeWidth = 1.1.dp.toPx()
    val startX = (area.left / cell).toInt() - 1
    val endX = (area.right / cell).toInt() + 1
    val startY = (area.top / cell).toInt() - 1
    val endY = (area.bottom / cell).toInt() + 1

    for (x in startX..endX) {
        for (y in startY..endY) {
            val first = hash(x, y, 11)
            val second = hash(x, y, 12)
            val third = hash(x, y, 13)

            // Sparse holes keep the texture irregular.
            if (third < 0.34f) continue

            val cx = x * cell + cell / 2f + (first - 0.5f) * cell * 0.9f
            val cy = y * cell + cell / 2f + (second - 0.5f) * cell * 0.9f

            if (cx < area.left || cx > area.right || cy < area.top || cy > area.bottom) {
                continue
            }

            // Each speckle blinks on its own rhythm; the cell hash is its
            // phase offset so neighbours never pulse in sync.
            // Every multiplier is a whole turn of [phase], so the field meets
            // itself exactly when the animation wraps instead of jumping.
            val flicker = 0.25f + 0.75f * (0.5f + 0.5f * sin(phase * 2f + third * 6.283f))
            val angle = first * 6.283f + phase
            val halfLength = (0.45f + second * 0.9f) * cell

            drawLine(
                color = color.copy(alpha = color.alpha * flicker),
                start = Offset(
                    cx - cos(angle) * halfLength,
                    cy - sin(angle) * halfLength
                ),
                end = Offset(
                    cx + cos(angle) * halfLength,
                    cy + sin(angle) * halfLength
                ),
                strokeWidth = strokeWidth * (0.7f + first * 0.6f),
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
        }
    }
}

private fun DrawScope.drawDotField(
    area: Rect,
    phase: Float,
    color: Color,
    cell: Float
) {
    val radius = 1.15.dp.toPx()
    val startX = (area.left / cell).toInt() - 1
    val endX = (area.right / cell).toInt() + 1
    val startY = (area.top / cell).toInt() - 1
    val endY = (area.bottom / cell).toInt() + 1

    for (x in startX..endX) {
        for (y in startY..endY) {
            val first = hash(x, y, 1)
            val second = hash(x, y, 2)
            val third = hash(x, y, 3)

            // Gaps between the dots: the reference look is sparse and uneven,
            // not a regular grid.
            if (third < 0.28f) continue

            val jitterX = (first - 0.5f) * cell * 0.9f
            val jitterY = (second - 0.5f) * cell * 0.9f
            val driftX = sin(phase + third * 6.283f) * cell * 0.22f
            val driftY = cos(phase + first * 6.283f) * cell * 0.22f

            val cx = x * cell + cell / 2f + jitterX + driftX
            val cy = y * cell + cell / 2f + jitterY + driftY

            if (cx < area.left || cx > area.right || cy < area.top || cy > area.bottom) {
                continue
            }

            val twinkle = 0.30f + 0.70f * (0.5f + 0.5f * sin(phase * 2f + second * 6.283f))
            val dotRadius = radius * (0.45f + third * 0.85f)

            drawCircle(
                color = color.copy(alpha = color.alpha * twinkle),
                radius = dotRadius,
                center = Offset(cx, cy)
            )
        }
    }
}

/**
 * Per-line background strips of one spoiler range. The text background is a
 * rectangle per line, so the dots have to follow the same shape.
 */
private fun textSpoilerRects(layout: TextLayoutResult, range: IntRange): List<Rect> {
    if (layout.lineCount <= 0 || range.isEmpty()) return emptyList()

    val textLength = layout.layoutInput.text.length
    val start = range.first.coerceIn(0, textLength)
    val end = (range.last + 1).coerceIn(start, textLength)
    if (start >= end) return emptyList()

    val firstLine = layout.getLineForOffset(start)
    val lastLine = layout.getLineForOffset(end - 1)
    val rects = mutableListOf<Rect>()

    for (line in firstLine..lastLine) {
        val lineStart = layout.getLineStart(line)
        val lineEnd = layout.getLineEnd(line, visibleEnd = true)
        val lineTextStart = maxOf(start, lineStart)
        val lineTextEnd = minOf(end, lineEnd)

        if (lineTextStart >= lineTextEnd) continue

        val left = layout.getBoundingBox(lineTextStart).left
        val right = layout.getBoundingBox(lineTextEnd - 1).right
        val top = layout.getLineTop(line)
        val bottom = layout.getLineBottom(line)

        rects += Rect(
            left = left,
            top = top,
            right = maxOf(right, left + 1f),
            bottom = bottom
        )
    }

    return rects
}

/** Deterministic pseudo-random value in `0..1` for a grid cell. */
private fun hash(x: Int, y: Int, seed: Int): Float {
    var value = x * 374761393 + y * 668265263 + seed * 1274126177
    value = (value xor (value shr 13)) * 1274126177
    value = value xor (value shr 16)

    return (value and 0x7FFFFFFF) / 2_147_483_647f
}

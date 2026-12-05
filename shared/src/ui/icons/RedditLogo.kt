package com.mrboomdev.scrollix.ui.icons

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Reddit's orange brand mark. The Snoo face is drawn from primitives so the
 * provider does not need a bitmap or an extra icon dependency.
 */
@Composable
fun RedditLogoIcon(
	modifier: Modifier = Modifier,
	size: Dp = 16.dp
) {
	Canvas(
		modifier = modifier
			.size(size)
			.clip(CircleShape)
	) {
		val width = this.size.width
		val height = this.size.height
		val face = Color.White
		val dark = Color(0xFF8A2A00)

		drawRect(color = Color(0xFFFF4500))

		// Antenna.
		drawLine(
			color = face,
			start = Offset(width * 0.5f, height * 0.30f),
			end = Offset(width * 0.5f, height * 0.12f),
			strokeWidth = width * 0.045f
		)
		drawCircle(
			color = face,
			radius = width * 0.055f,
			center = Offset(width * 0.5f, height * 0.11f)
		)

		// Ears and head.
		drawCircle(
			color = face,
			radius = width * 0.10f,
			center = Offset(width * 0.24f, height * 0.48f)
		)
		drawCircle(
			color = face,
			radius = width * 0.10f,
			center = Offset(width * 0.76f, height * 0.48f)
		)
		drawCircle(
			color = face,
			radius = width * 0.30f,
			center = Offset(width * 0.5f, height * 0.62f)
		)

		// Eyes and smile.
		drawCircle(
			color = dark,
			radius = width * 0.055f,
			center = Offset(width * 0.40f, height * 0.58f)
		)
		drawCircle(
			color = dark,
			radius = width * 0.055f,
			center = Offset(width * 0.60f, height * 0.58f)
		)
		drawLine(
			color = dark,
			start = Offset(width * 0.40f, height * 0.72f),
			end = Offset(width * 0.60f, height * 0.72f),
			strokeWidth = width * 0.035f
		)
	}
}

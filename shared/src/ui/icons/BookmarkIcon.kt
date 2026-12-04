package com.mrboomdev.scrollix.ui.icons

import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

@Suppress("CheckReturnValue")
public val bookmark_icon by lazy {
	ImageVector.Builder(
		name = "bookmark",
		defaultWidth = 24.dp,
		defaultHeight = 24.dp,
		viewportWidth = 24f,
		viewportHeight = 24f,
	)
		.apply {
			path(
				fill = SolidColor(Color.Black),
				fillAlpha = 1f,
				stroke = null,
				strokeAlpha = 1f,
				strokeLineWidth = 1f,
				strokeLineCap = StrokeCap.Butt,
				strokeLineJoin = StrokeJoin.Bevel,
				strokeLineMiter = 1f,
				pathFillType = PathFillType.NonZero,
			) {
				moveTo(5f, 21f)
				verticalLineTo(5f)
				quadTo(5f, 4.17f, 5.59f, 3.59f)
				reflectiveQuadTo(7f, 3f)
				horizontalLineTo(17f)
				quadToRelative(0.82f, 0f, 1.41f, 0.59f)
				reflectiveQuadTo(19f, 5f)
				verticalLineTo(21f)
				lineTo(12f, 18f)
				lineTo(5f, 21f)
				close()
				moveTo(7f, 17.95f)
				lineTo(12f, 15.8f)
				lineToRelative(5f, 2.15f)
				verticalLineTo(5f)
				horizontalLineTo(7f)
				verticalLineTo(17.95f)
				close()
				moveTo(7f, 5f)
				horizontalLineTo(17f)
				horizontalLineTo(12f)
				horizontalLineTo(7f)
				close()
			}
		}
		.build()
}
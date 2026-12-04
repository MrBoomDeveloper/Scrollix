package com.mrboomdev.scrollix.ui.icons

import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

@Suppress("CheckReturnValue")
public val like_icon by lazy {
	ImageVector.Builder(
		name = "thumb_up",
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
				moveTo(18f, 21f)
				horizontalLineTo(7f)
				verticalLineTo(8f)
				lineTo(14f, 1f)
				lineToRelative(1.25f, 1.25f)
				quadToRelative(0.18f, 0.17f, 0.29f, 0.47f)
				reflectiveQuadTo(15.65f, 3.3f)
				verticalLineTo(3.65f)
				lineTo(14.55f, 8f)
				horizontalLineTo(21f)
				quadToRelative(0.8f, 0f, 1.4f, 0.6f)
				reflectiveQuadTo(23f, 10f)
				verticalLineToRelative(2f)
				quadToRelative(0f, 0.17f, -0.05f, 0.38f)
				reflectiveQuadToRelative(-0.1f, 0.38f)
				lineToRelative(-3f, 7.05f)
				quadToRelative(-0.23f, 0.5f, -0.75f, 0.85f)
				reflectiveQuadTo(18f, 21f)
				close()
				moveTo(9f, 19f)
				horizontalLineToRelative(9f)
				lineToRelative(3f, -7f)
				verticalLineTo(10f)
				horizontalLineTo(12f)
				lineTo(13.35f, 4.5f)
				lineTo(9f, 8.85f)
				verticalLineTo(19f)
				close()
				moveTo(9f, 8.85f)
				verticalLineTo(10f)
				verticalLineToRelative(2f)
				verticalLineToRelative(7f)
				verticalLineTo(8.85f)
				close()
				moveTo(7f, 8f)
				verticalLineToRelative(2f)
				horizontalLineTo(4f)
				verticalLineToRelative(9f)
				horizontalLineTo(7f)
				verticalLineToRelative(2f)
				horizontalLineTo(2f)
				verticalLineTo(8f)
				horizontalLineTo(7f)
				close()
			}
		}
		.build()
}
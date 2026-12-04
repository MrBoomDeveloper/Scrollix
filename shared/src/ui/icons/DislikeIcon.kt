package com.mrboomdev.scrollix.ui.icons

import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

@Suppress("CheckReturnValue")
public val dislike_icon by lazy {
	ImageVector.Builder(
		name = "thumb_down",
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
				moveTo(6f, 3f)
				horizontalLineTo(17f)
				verticalLineTo(16f)
				lineToRelative(-7f, 7f)
				lineTo(8.75f, 21.75f)
				quadTo(8.58f, 21.58f, 8.46f, 21.28f)
				reflectiveQuadTo(8.35f, 20.7f)
				verticalLineTo(20.35f)
				lineTo(9.45f, 16f)
				horizontalLineTo(3f)
				quadTo(2.2f, 16f, 1.6f, 15.4f)
				reflectiveQuadTo(1f, 14f)
				verticalLineTo(12f)
				quadTo(1f, 11.83f, 1.05f, 11.63f)
				reflectiveQuadToRelative(0.1f, -0.38f)
				lineToRelative(3f, -7.05f)
				quadTo(4.38f, 3.7f, 4.9f, 3.35f)
				reflectiveQuadTo(6f, 3f)
				close()
				moveToRelative(9f, 2f)
				horizontalLineTo(6f)
				lineTo(3f, 12f)
				verticalLineToRelative(2f)
				horizontalLineToRelative(9f)
				lineToRelative(-1.35f, 5.5f)
				lineTo(15f, 15.15f)
				verticalLineTo(5f)
				close()
				moveToRelative(0f, 10.15f)
				verticalLineTo(14f)
				verticalLineTo(12f)
				verticalLineTo(5f)
				verticalLineTo(15.15f)
				close()
				moveTo(17f, 16f)
				verticalLineTo(14f)
				horizontalLineToRelative(3f)
				verticalLineTo(5f)
				horizontalLineTo(17f)
				verticalLineTo(3f)
				horizontalLineToRelative(5f)
				verticalLineTo(16f)
				horizontalLineTo(17f)
				close()
			}
		}
		.build()
}
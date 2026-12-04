package com.mrboomdev.scrollix.ui.icons

import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

@Suppress("CheckReturnValue")
public val auto_delete_icon by lazy {
	ImageVector.Builder(
		name = "auto_delete",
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
				moveTo(7f, 6f)
				verticalLineToRelative(4f)
				quadToRelative(0f, 0f, 0f, 2.04f)
				reflectiveQuadTo(7f, 17f)
				quadToRelative(0f, 0.52f, 0f, 1.02f)
				reflectiveQuadTo(7f, 19f)
				verticalLineTo(6f)
				close()
				moveToRelative(4.25f, 15f)
				horizontalLineTo(7f)
				quadTo(6.18f, 21f, 5.59f, 20.41f)
				reflectiveQuadTo(5f, 19f)
				verticalLineTo(6f)
				horizontalLineTo(4f)
				verticalLineTo(4f)
				horizontalLineTo(9f)
				verticalLineTo(3f)
				horizontalLineToRelative(6f)
				verticalLineTo(4f)
				horizontalLineToRelative(5f)
				verticalLineTo(6f)
				horizontalLineTo(19f)
				verticalLineToRelative(4.3f)
				quadTo(18.58f, 10.17f, 18.01f, 10.09f)
				reflectiveQuadTo(17f, 10f)
				verticalLineTo(6f)
				horizontalLineTo(7f)
				verticalLineTo(19f)
				horizontalLineToRelative(3.3f)
				quadToRelative(0.15f, 0.52f, 0.4f, 1.04f)
				reflectiveQuadTo(11.25f, 21f)
				close()
				moveTo(9f, 17f)
				horizontalLineToRelative(1f)
				quadToRelative(0f, -1.58f, 0.5f, -2.59f)
				reflectiveQuadTo(11f, 13.4f)
				verticalLineTo(8f)
				horizontalLineTo(9f)
				verticalLineToRelative(9f)
				close()
				moveToRelative(4f, -5.75f)
				quadToRelative(0.43f, -0.28f, 0.96f, -0.55f)
				reflectiveQuadTo(15f, 10.3f)
				verticalLineTo(8f)
				horizontalLineTo(13f)
				verticalLineToRelative(3.25f)
				close()
				moveToRelative(0.46f, 9.29f)
				quadTo(12f, 19.08f, 12f, 17f)
				reflectiveQuadToRelative(1.46f, -3.54f)
				reflectiveQuadTo(17f, 12f)
				reflectiveQuadToRelative(3.54f, 1.46f)
				quadTo(22f, 14.93f, 22f, 17f)
				reflectiveQuadToRelative(-1.46f, 3.54f)
				reflectiveQuadTo(17f, 22f)
				reflectiveQuadTo(13.46f, 20.54f)
				close()
				moveToRelative(5.19f, -1.19f)
				lineToRelative(0.7f, -0.7f)
				lineTo(17.5f, 16.8f)
				verticalLineTo(14f)
				horizontalLineToRelative(-1f)
				verticalLineToRelative(3.2f)
				lineToRelative(2.15f, 2.15f)
				close()
			}
		}
		.build()
}
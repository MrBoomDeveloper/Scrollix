package com.mrboomdev.scrollix.ui.theme

import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

@Composable
fun ScrollixTheme(content: @Composable () -> Unit) {
	MaterialExpressiveTheme(
		content = content,
		typography = scrollixTypography(),
		colorScheme = darkColorScheme(
			background = Color.Black,
			surface = Color.Black,
			surfaceContainer = Color(0xff050505),
			surfaceContainerHigh = Color(0xff151515),
			surfaceContainerHighest = Color(0xff202020),
			secondaryContainer = Color(0xFF3A1E5A),
			secondary = Color(0xFFCCB5F3)
		),
	)
}
package com.mrboomdev.scrollix.ui.theme

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable

@Composable
fun ScrollixPreviewTheme(content: @Composable () -> Unit) {
	ScrollixTheme {
		Surface {
			content()
		}
	}
}
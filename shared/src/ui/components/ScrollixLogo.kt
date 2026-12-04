package com.mrboomdev.scrollix.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.ui.icons.scrollix_icon
import com.mrboomdev.scrollix.ui.theme.ScrollixTheme

@Composable
fun ScrollixLogo() {
	Row(
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(4.dp)
	) {
		Icon(
			modifier = Modifier.size(32.dp),
			tint = MaterialTheme.colorScheme.onSurface,
			imageVector = scrollix_icon,
			contentDescription = null
		)

		Text(
			text = "Scrollix",
			fontWeight = FontWeight.Medium,
			color = MaterialTheme.colorScheme.onSurface,
			style = MaterialTheme.typography.titleLarge
		)
	}
}

@Composable
@Preview
private fun ScrollixLogoPreview() {
	ScrollixTheme { 
		ScrollixLogo()
	}
}
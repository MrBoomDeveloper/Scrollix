package com.mrboomdev.scrollix.features.onboarding

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.ui.icons.scrollix_icon
import com.mrboomdev.scrollix.ui.theme.ScrollixPreviewTheme

/**
 * The onboarding screen without the platform pieces (window insets and the
 * file picker), so it can be drawn by a preview from common code.
 */
@Composable
internal fun OnboardingScreen(
    onAddAccount: () -> Unit,
	onRestoreBackup: () -> Unit,
    modifier: Modifier = Modifier,
    isReading: Boolean = false
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.Bottom
    ) {
        Icon(
            modifier = Modifier.size(128.dp),
            tint = MaterialTheme.colorScheme.primary,
            imageVector = scrollix_icon,
            contentDescription = null
        )

        Text(
            modifier = Modifier.semantics { heading() },
            text = "Scrollix",
            style = MaterialTheme.typography.displayLarge
        )

        Text(
            style = MaterialTheme.typography.titleMedium,
            text = buildAnnotatedString {
                append("Now all chats and feeds are ")
                withStyle(SpanStyle(
                    color = MaterialTheme.colorScheme.primary
                )) {
                    append("truly yours! ")
                }
				append("Everything now will be ")
				withStyle(SpanStyle(
					color = MaterialTheme.colorScheme.primary
				)) {
					append("much easier ")
				}
				append("and better!")
            }
        )

        Button(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
			contentPadding = PaddingValues(vertical = 12.dp),
            onClick = onAddAccount
        ) {
            Text("Let's begin")
        }

        TextButton(
            modifier = Modifier.fillMaxWidth(),
            enabled = !isReading,
            onClick = onRestoreBackup
        ) {
            Text(if (isReading) "Reading the backup…" else "Restore a backup")
        }
    }
}

@Composable
@Preview(showBackground = true)
private fun OnboardingScreenPreview() {
    ScrollixPreviewTheme {
        OnboardingScreen(
            onAddAccount = {},
			onRestoreBackup = {}
        )
    }
}
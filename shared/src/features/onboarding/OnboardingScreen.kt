package com.mrboomdev.scrollix.features.onboarding

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.SettingsImportPreview
import com.mrboomdev.scrollix.data.storage.readFileBytes
import com.mrboomdev.scrollix.features.settings.PendingRestore
import com.mrboomdev.scrollix.features.settings.RestorePreviewDialog
import com.mrboomdev.scrollix.platform.files.rememberFilePicker
import com.mrboomdev.scrollix.ui.icons.scrollix_icon
import com.mrboomdev.scrollix.ui.theme.ScrollixPreviewTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The first-run screen. It offers the two ways of starting: restoring a
 * settings backup, or signing in. Picking a messenger happens on the next
 * screen, so the entry point itself has only one primary action. The permission
 * list is explanatory only — every permission is still requested when the
 * feature that needs it is used, never from here.
 */
@Composable
fun OnboardingScreen(
    onAddAccount: () -> Unit,
    onSkip: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var pendingRestore by remember { mutableStateOf<PendingRestore?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var isReading by remember { mutableStateOf(false) }

    val filePicker = rememberFilePicker(
        onImagesPicked = {},
        onFilesPicked = { picked ->
            picked.firstOrNull()?.let { file ->
                isReading = true
                message = null

                scope.launch {
                    val text = withContext(Dispatchers.IO) {
                        readFileBytes(file.path)?.decodeToString()
                    }

                    isReading = false

                    if (text == null) {
                        message = "Could not read ${file.name}."
                        return@launch
                    }

                    // Nothing is written before the preview is confirmed.
                    when (val preview = AppSettingsStore.previewImport(text)) {
                        is SettingsImportPreview.Refused -> message = preview.reason
                        is SettingsImportPreview.Ready -> pendingRestore = PendingRestore(
                            fileName = file.name,
                            preview = preview
                        )
                    }
                }
            }
        }
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
			.verticalScroll(rememberScrollState())
            .padding(24.dp),
		verticalArrangement = Arrangement.Bottom
    ) {
		Icon(
			modifier = Modifier.size(64.dp),
			tint = MaterialTheme.colorScheme.primary,
			imageVector = scrollix_icon,
			contentDescription = null
		)

        Text(
            modifier = Modifier.semantics { heading() },
            text = "Scrollix",
            style = MaterialTheme.typography.headlineLarge
        )

        Text(
            style = MaterialTheme.typography.titleMedium,
			text = buildAnnotatedString {
				append("Now all chats and feeds are ")

				withStyle(SpanStyle(
					color = MaterialTheme.colorScheme.primary
				)) {
					append("truly yours")
				}
			}
        )

        Button(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            onClick = onAddAccount
        ) {
            Text("Let's begin")
        }

        OutlinedButton(
            modifier = Modifier.fillMaxWidth(),
            enabled = !isReading,
            onClick = { filePicker.pickFiles() }
        ) {
            Text(if (isReading) "Reading the backup…" else "Restore a backup")
        }

        TextButton(
            modifier = Modifier.fillMaxWidth(),
            onClick = onSkip
        ) {
            Text("Skip for now")
        }
    }

    pendingRestore?.let { restore ->
        RestorePreviewDialog(
            fileName = restore.fileName,
            preview = restore.preview,
            onDismiss = { pendingRestore = null },
            onConfirm = {
                AppSettingsStore.applyImport(restore.preview.settings)
                pendingRestore = null
                message = "Restored settings from ${restore.fileName}."

                // The restored settings never carry accounts, so signing in
                // stays the next step.
                onAddAccount()
            }
        )
    }
}

@Composable
@Preview(showBackground = true)
private fun OnboardingScreenPreview() {
	ScrollixPreviewTheme {
		OnboardingScreen(
			onAddAccount = {},
			onSkip = {}
		)
	}
}
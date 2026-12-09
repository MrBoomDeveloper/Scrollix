package com.mrboomdev.scrollix.features.onboarding

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.SettingsImportPreview
import com.mrboomdev.scrollix.data.storage.readFileBytes
import com.mrboomdev.scrollix.features.settings.PendingRestore
import com.mrboomdev.scrollix.features.settings.RestorePreviewDialog
import com.mrboomdev.scrollix.platform.files.rememberFilePicker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The first-run screen. It offers the two ways of starting: restoring a
 * settings backup, or signing in. Picking a messenger happens on the next
 * screen, so the entry point itself has only one primary action. The permission
 * list is explanatory only — every permission is still requested when the
 * feature that needs it is used, never from here.
 *
 * This wrapper keeps the platform pieces: the window insets and the file
 * picker. Both resolve to desktop-only classes when the IDE compiles common
 * code for a preview but draws it with layoutlib, so they must not share a file
 * with a `@Preview` — `OnboardingContent.kt` holds the previewable part.
 */
@Composable
fun OnboardingScreen(
    onAddAccount: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var pendingRestore by remember { mutableStateOf<PendingRestore?>(null) }
    var isReading by remember { mutableStateOf(false) }

    val filePicker = rememberFilePicker(
        onImagesPicked = {},
        onFilesPicked = { picked ->
            picked.firstOrNull()?.let { file ->
                isReading = true

                scope.launch {
                    val text = withContext(Dispatchers.IO) {
                        readFileBytes(file.path)?.decodeToString()
                    }

                    isReading = false
                    if (text == null) return@launch

                    // Nothing is written before the preview is confirmed.
                    when (val preview = AppSettingsStore.previewImport(text)) {
                        is SettingsImportPreview.Refused -> Unit
                        is SettingsImportPreview.Ready -> pendingRestore = PendingRestore(
                            fileName = file.name,
                            preview = preview
                        )
                    }
                }
            }
        }
    )

    OnboardingScreen(
        modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
        isReading = isReading,
        onAddAccount = onAddAccount,
		onRestoreBackup = { filePicker.pickFiles() }
    )

    pendingRestore?.let { restore ->
        RestorePreviewDialog(
            fileName = restore.fileName,
            preview = restore.preview,
            onDismiss = { pendingRestore = null },
            onConfirm = {
                AppSettingsStore.applyImport(restore.preview.settings)
                pendingRestore = null

                // The restored settings never carry accounts, so signing in
                // stays the next step.
                onAddAccount()
            }
        )
    }
}
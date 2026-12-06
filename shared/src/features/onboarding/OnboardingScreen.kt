package com.mrboomdev.scrollix.features.onboarding

import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.SettingsImportPreview
import com.mrboomdev.scrollix.data.storage.readFileBytes
import com.mrboomdev.scrollix.features.settings.PendingRestore
import com.mrboomdev.scrollix.features.settings.RestorePreviewDialog
import com.mrboomdev.scrollix.platform.files.rememberFilePicker
import com.mrboomdev.scrollix.ui.icons.image_icon
import com.mrboomdev.scrollix.ui.icons.microphone_icon
import com.mrboomdev.scrollix.ui.icons.notifications_icon
import com.mrboomdev.scrollix.ui.icons.storage_icon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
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
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                )
            )
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            modifier = Modifier.semantics { heading() },
            text = "Welcome to Scrollix",
            style = MaterialTheme.typography.headlineSmall
        )

        Text(
            text = "One chat list for every messenger you use. Sign in with the " +
                "messenger you use the most, or restore the settings of a previous " +
                "install first. Accounts are never part of a backup.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.secondary
        )

        Button(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            onClick = onAddAccount
        ) {
            Text("Add an account")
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

        message?.let { text ->
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )
        }

        Text(
            modifier = Modifier.padding(top = 8.dp).semantics { heading() },
            text = "What Scrollix may ask for",
            style = MaterialTheme.typography.titleMedium
        )

        PermissionRow(
            icon = notifications_icon,
            title = "Notifications",
            description = "Only new messages of unmuted chats. Android asks once " +
                "when the first notification is due."
        )

        PermissionRow(
            icon = microphone_icon,
            title = "Microphone and camera",
            description = "Only while you record a voice or video message, or take " +
                "a photo."
        )

        PermissionRow(
            icon = image_icon,
            title = "Photos and files",
            description = "Only when you attach a file or save one from a chat."
        )

        PermissionRow(
            icon = storage_icon,
            title = "Location and storage",
            description = "The location picker asks for access on first use and " +
                "closes if you decline; cached media stays on this device."
        )

        Text(
            text = "Every permission is requested only when the feature that " +
                "needs it is used. You can review them at any time in the " +
                "system settings.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )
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
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    description: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            modifier = Modifier.size(22.dp),
            imageVector = icon,
            tint = MaterialTheme.colorScheme.primary,
            contentDescription = null
        )

        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge
            )

            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )
        }
    }
}

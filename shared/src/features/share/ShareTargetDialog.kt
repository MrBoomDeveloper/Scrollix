package com.mrboomdev.scrollix.features.share

import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.AccountDialogEntry
import com.mrboomdev.scrollix.ui.components.AvatarImage
import com.mrboomdev.scrollix.ui.components.SavedMessagesAvatar
import com.mrboomdev.scrollix.ui.icons.close_icon
import com.mrboomdev.scrollix.ui.icons.search_icon
import com.mrboomdev.scrollix.ui.icons.share_icon
import com.mrboomdev.scrollix.ui.notice.AppNotice
import com.mrboomdev.scrollix.ui.notice.NoticeCenter

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

/**
 * Hosts the share sheet target: while [ShareTargetHandler] holds a payload,
 * this dialog asks which chats should receive it and queues one send per chat.
 */
@Composable
internal fun ShareTargetOverlay() {
    val pending by ShareTargetHandler.pending.collectAsState()
    val payload = pending ?: return

    ShareTargetSheet(
        payload = payload,
        onDismiss = { ShareTargetHandler.consume() }
    )
}

@Composable
private fun ShareTargetSheet(
    payload: SharedPayload,
    onDismiss: () -> Unit
) {
    val entries by ApiManager.dialogs.collectAsState()
    val scope = rememberCoroutineScope()

    var query by remember(payload.id) { mutableStateOf("") }
    var selectedKeys by remember(payload.id) { mutableStateOf<Set<String>>(emptySet()) }
    var isSending by remember(payload.id) { mutableStateOf(false) }

    val targets = remember(entries, query) { shareTargets(entries, query) }
    val accountCount = remember(entries) {
        entries.map { entry -> entry.account.id }.distinct().size
    }

    fun select(entry: AccountDialogEntry) {
        val key = shareTargetKey(entry)

        selectedKeys = if (key in selectedKeys) {
            selectedKeys - key
        } else {
            selectedKeys + key
        }
    }

    fun send() {
        val chosen = entries.filter { entry -> shareTargetKey(entry) in selectedKeys }
        if (chosen.isEmpty() || isSending) return

        isSending = true

        scope.launch {
            val accepted = sharePayloadTo(payload, chosen)

            ShareTargetHandler.consume()

            if (accepted > 0) {
                NoticeCenter.post(
                    AppNotice(
                        message = if (accepted == 1) {
                            "Shared to ${chosen.first().dialog.title}"
                        } else {
                            "Shared to $accepted chats"
                        }
                    )
                )
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isSending) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 440.dp)
                .heightIn(max = 640.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            shadowElevation = 16.dp
        ) {
            Column(
                modifier = Modifier.padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(start = 20.dp, end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        modifier = Modifier.size(20.dp),
                        imageVector = share_icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )

                    Text(
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 8.dp),
                        text = "Share to",
                        style = MaterialTheme.typography.titleLarge
                    )

                    IconButton(
                        enabled = !isSending,
                        onClick = onDismiss
                    ) {
                        Icon(
                            imageVector = close_icon,
                            contentDescription = "Cancel sharing"
                        )
                    }
                }

                SharedPayloadPreview(payload = payload)

                OutlinedTextField(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    placeholder = { Text("Search chats") },
                    leadingIcon = {
                        Icon(imageVector = search_icon, contentDescription = null)
                    },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    imageVector = close_icon,
                                    contentDescription = "Clear search"
                                )
                            }
                        }
                    } else {
                        null
                    }
                )

                if (targets.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (query.isBlank()) {
                                "No chats to share to yet"
                            } else {
                                "No chats match \"$query\""
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        items(
                            items = targets,
                            key = { entry -> shareTargetKey(entry) }
                        ) { entry ->
                            ShareTargetRow(
                                entry = entry,
                                selected = shareTargetKey(entry) in selectedKeys,
                                showAccount = accountCount > 1,
                                onClick = { select(entry) }
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        enabled = !isSending,
                        onClick = onDismiss
                    ) {
                        Text("Cancel")
                    }

                    Button(
                        enabled = selectedKeys.isNotEmpty() && !isSending,
                        onClick = { send() }
                    ) {
                        if (isSending) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Text(
                                if (selectedKeys.isEmpty()) {
                                    "Send"
                                } else {
                                    "Send (${selectedKeys.size})"
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SharedPayloadPreview(payload: SharedPayload) {
    val text = payload.text.trim()

    if (text.isEmpty() && payload.files.isEmpty()) return

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (text.isNotEmpty()) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (payload.files.isNotEmpty()) {
                Text(
                    text = sharedFilesLabel(payload.files),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ShareTargetRow(
    entry: AccountDialogEntry,
    selected: Boolean,
    showAccount: Boolean,
    onClick: () -> Unit
) {
    val dialog = entry.dialog

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (dialog.isSavedMessages) {
            SavedMessagesAvatar(size = 40.dp)
        } else {
            AvatarImage(
                avatar = dialog.avatar,
                size = 40.dp
            )
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = dialog.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            if (showAccount) {
                Text(
                    text = entry.account.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Checkbox(
            checked = selected,
            onCheckedChange = { onClick() }
        )
    }
}

private fun shareTargetKey(entry: AccountDialogEntry): String {
    return "${entry.account.id}:${entry.dialog.providerDialogId}"
}

/** "photo.jpg, clip.mp4 and 2 more", so the sheet says what is being sent. */
private fun sharedFilesLabel(files: List<SharedFile>): String {
    val names = files.take(2).joinToString(", ") { file -> file.name }

    return when {
        files.size == 1 -> files.first().name
        files.size <= 2 -> names
        else -> "$names and ${files.size - 2} more"
    }
}

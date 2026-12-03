package com.mrboomdev.scrollix.features.chat

import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.isExpandedLayout
import com.mrboomdev.scrollix.ui.icons.arrow_back_icon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch

/**
 * Creates a new group or channel on the provider. The chat is created with the
 * account as its only member; people are added from the chat's management
 * screen afterwards.
 */
@Composable
fun CreateChatScreen(
    accountId: String,
    onBack: () -> Unit,
    onCreated: (providerDialogId: String) -> Unit
) {
    val session = remember(accountId) { ApiManager.session(accountId) }
    val isWide = isExpandedLayout()
    var isChannel by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var isCreating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            // The custom header has no app bar of its own, so the screen pads
            // itself out of the status bar area.
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                )
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = arrow_back_icon,
                    contentDescription = "Back"
                )
            }

            Text(
                modifier = Modifier.weight(1f),
                text = "New group or channel",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !isChannel,
                onClick = { isChannel = false },
                label = { Text("Group") }
            )

            FilterChip(
                selected = isChannel,
                onClick = { isChannel = true },
                label = { Text("Channel") }
            )
        }

        Text(
            text = if (isChannel) {
                "Channel members can read posts; only admins can write."
            } else {
                "Every member of a group can write to it."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.secondary
        )

        OutlinedTextField(
            modifier = Modifier.fillMaxWidth(),
            value = title,
            onValueChange = { value ->
                title = value
                error = null
            },
            label = { Text(if (isChannel) "Channel name" else "Group name") },
            singleLine = true
        )

        if (isChannel) {
            OutlinedTextField(
                modifier = Modifier.fillMaxWidth(),
                value = description,
                onValueChange = { value -> description = value },
                label = { Text("Description (optional)") },
                minLines = if (isWide) 4 else 2
            )
        }

        error?.let { message ->
            Text(
                text = message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }

        Button(
            enabled = title.isNotBlank() && !isCreating && session != null,
            onClick = {
                val current = session ?: return@Button
                isCreating = true
                error = null

                scope.launch {
                    val result = if (isChannel) {
                        current.createChannel(title.trim(), description.trim())
                    } else {
                        current.createGroup(title.trim())
                    }

                    isCreating = false
                    result
                        .onSuccess { providerDialogId -> onCreated(providerDialogId) }
                        .onFailure { failure -> error = failure.message ?: "Could not create the chat" }
                }
            }
        ) {
            Text(if (isCreating) "Creating…" else "Create")
        }
    }
}
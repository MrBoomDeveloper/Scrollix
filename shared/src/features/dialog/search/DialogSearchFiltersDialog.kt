package com.mrboomdev.scrollix.features.dialog.search

import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.ChatMemberInfo
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.ui.components.AvatarImage

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/**
 * Chooses whose messages the in-chat search shows. Members come from the
 * provider once, when the dialog opens; picking one only re-filters the page
 * that is already loaded, so it works on every provider.
 */
@Composable
internal fun DialogSearchFiltersDialog(
    providerDialogId: String,
    session: AccountSession?,
    selectedSenderId: Long?,
    selectedSenderName: String?,
    selectedFromMe: Boolean,
    selectedMediaFilter: DialogSearchFilter,
    selectedDateFilter: SearchDateFilter,
    onDismiss: () -> Unit,
    onApply: (
        senderId: Long?,
        senderName: String?,
        fromMe: Boolean,
        media: DialogSearchFilter,
        date: SearchDateFilter
    ) -> Unit
) {
    var members by remember(providerDialogId) { mutableStateOf<List<ChatMemberInfo>>(emptyList()) }
    var isLoading by remember(providerDialogId) { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }

    var senderId by remember(selectedSenderId) { mutableStateOf(selectedSenderId) }
    var senderName by remember(selectedSenderName) { mutableStateOf(selectedSenderName) }
    var fromMe by remember(selectedFromMe) { mutableStateOf(selectedFromMe) }
    var mediaFilter by remember(selectedMediaFilter) { mutableStateOf(selectedMediaFilter) }
    var dateFilter by remember(selectedDateFilter) { mutableStateOf(selectedDateFilter) }

    LaunchedEffect(session, providerDialogId) {
        val current = session ?: return@LaunchedEffect

        isLoading = true
        members = current.loadChatMembers(providerDialogId)
            .getOrDefault(emptyList())
        isLoading = false
    }

    val visibleMembers = remember(members, query) {
        val trimmed = query.trim()

        if (trimmed.isEmpty()) {
            members
        } else {
            members.filter { member ->
                member.name.contains(trimmed, ignoreCase = true) ||
                    member.username?.contains(trimmed, ignoreCase = true) == true
            }
        }
    }

    AlertDialog(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        onDismissRequest = onDismiss,
        title = { Text("Search filters") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Type",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )

                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    DialogSearchFilter.entries.forEach { entry ->
                        FilterChip(
                            selected = mediaFilter == entry,
                            onClick = { mediaFilter = entry },
                            label = { Text(entry.label) }
                        )
                    }
                }

                Text(
                    text = "Date",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )

                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SearchDateFilter.entries.forEach { entry ->
                        FilterChip(
                            selected = dateFilter == entry,
                            onClick = { dateFilter = entry },
                            label = { Text(entry.label) }
                        )
                    }
                }

                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("Find a person") }
                )

                LazyColumn(modifier = Modifier.heightIn(max = 280.dp)) {
                    item(key = "anyone") {
                        SenderRow(
                            selected = senderId == null && !fromMe,
                            title = "Anyone",
                            subtitle = "Every message in this chat",
                            avatar = null,
                            onClick = {
                                senderId = null
                                senderName = null
                                fromMe = false
                            }
                        )
                    }

                    item(key = "from_me") {
                        SenderRow(
                            selected = fromMe,
                            title = "From me",
                            subtitle = "Only messages this account sent",
                            avatar = null,
                            onClick = {
                                senderId = null
                                senderName = null
                                fromMe = true
                            }
                        )
                    }

                    items(visibleMembers, key = { member -> member.userId }) { member ->
                        SenderRow(
                            selected = !fromMe && senderId == member.userId,
                            title = member.customTitle?.let { "${member.name} · $it" }
                                ?: member.name,
                            subtitle = member.username?.let { "@$it" },
                            avatar = member.avatar,
                            onClick = {
                                senderId = member.userId
                                senderName = member.name
                                fromMe = false
                            }
                        )
                    }

                    if (isLoading) {
                        item(key = "loading") {
                            Text(
                                modifier = Modifier.padding(12.dp),
                                text = "Loading members…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onApply(senderId, senderName, fromMe, mediaFilter, dateFilter)
                    onDismiss()
                }
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun SenderRow(
    selected: Boolean,
    title: String,
    subtitle: String?,
    avatar: Avatar?,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AvatarImage(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape),
            avatar = avatar
        )

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1
            )

            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1
                )
            }
        }

        RadioButton(selected = selected, onClick = onClick)
    }
}

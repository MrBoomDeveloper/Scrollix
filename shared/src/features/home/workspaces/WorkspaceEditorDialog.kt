package com.mrboomdev.scrollix.features.home.workspaces

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.AccountRecord
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.storage.AppSettings
import com.mrboomdev.scrollix.data.workspaces.Workspace
import com.mrboomdev.scrollix.data.workspaces.WorkspaceType
import com.mrboomdev.scrollix.data.workspaces.accountWorkspaceFor
import com.mrboomdev.scrollix.data.workspaces.workspaceNameError
import com.mrboomdev.scrollix.ui.components.AvatarImage
import com.mrboomdev.scrollix.ui.icons.account_circle_icon
import com.mrboomdev.scrollix.ui.icons.add_icon
import com.mrboomdev.scrollix.ui.icons.folder_icon

/**
 * Create/rename dialog. Type and account are editable only while creating; a
 * new workspace never becomes active, matching the workspace contract.
 */
@Composable
internal fun WorkspaceEditorDialog(
    settings: AppSettings,
    initial: Workspace?,
    onDismiss: () -> Unit,
    onSave: (name: String, type: WorkspaceType, accountId: String?, iconName: String?) -> Unit
) {
    val accounts by ApiManager.accountState.collectAsState()
    val isEdit = initial != null

    var name by remember(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var type by remember(initial?.id) {
        mutableStateOf(initial?.type ?: WorkspaceType.Normal)
    }
    var accountId by remember(initial?.id) { mutableStateOf(initial?.accountId) }
    var iconName by remember(initial?.id) { mutableStateOf(initial?.iconName) }
    var showIconPicker by remember { mutableStateOf(false) }
    var accountMenuExpanded by remember { mutableStateOf(false) }

    val selectedAccount = accounts.accounts.firstOrNull { account ->
        account.id == accountId
    }

    val nameError = settings.workspaceNameError(name, exceptId = initial?.id)
    val accountError = if (type == WorkspaceType.Account && accountId == null) {
        "Choose an account."
    } else {
        null
    }
    val canSave = nameError == null && accountError == null

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = {
            Text(if (isEdit) "Edit workspace" else "New workspace")
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = name,
                    onValueChange = { value -> name = value },
                    singleLine = true,
                    label = { Text("Name") },
                    isError = nameError != null,
                    supportingText = nameError?.let { error ->
                        { Text(error) }
                    }
                )

                if (!isEdit) {
                    Text(
                        text = "Type",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.secondary
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = type == WorkspaceType.Normal,
                            onClick = { type = WorkspaceType.Normal },
                            label = { Text("Normal") },
                            leadingIcon = {
                                Icon(
                                    modifier = Modifier.size(18.dp),
                                    imageVector = folder_icon,
                                    contentDescription = null
                                )
                            }
                        )

                        FilterChip(
                            selected = type == WorkspaceType.Account,
                            onClick = { type = WorkspaceType.Account },
                            label = { Text("Account") },
                            leadingIcon = {
                                Icon(
                                    modifier = Modifier.size(18.dp),
                                    imageVector = account_circle_icon,
                                    contentDescription = null
                                )
                            }
                        )
                    }

                    Text(
                        text = if (type == WorkspaceType.Account) {
                            "All chats of one account, shown only here."
                        } else {
                            "Chats you move here manually."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                if (type == WorkspaceType.Account && !isEdit) {
                    Box {
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { accountMenuExpanded = true }
                        ) {
                            if (selectedAccount != null) {
                                AvatarImage(
                                    modifier = Modifier
                                        .size(22.dp)
                                        .padding(end = 8.dp),
                                    avatar = selectedAccount.avatar
                                        ?: Avatar.fromName(selectedAccount.displayName)
                                )

                                Text(
                                    modifier = Modifier.weight(1f),
                                    text = selectedAccount.displayName,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                Text(
                                    modifier = Modifier.weight(1f),
                                    text = "Choose an account"
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = accountMenuExpanded,
                            onDismissRequest = { accountMenuExpanded = false },
                            shape = MaterialTheme.shapes.extraLarge
                        ) {
                            accounts.accounts.forEach { account ->
                                AccountMenuRow(
                                    account = account,
                                    existingWorkspace = settings.accountWorkspaceFor(account.id),
                                    onClick = {
                                        accountId = account.id
                                        accountMenuExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    accountError?.let { error ->
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Icon",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.secondary
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showIconPicker = true }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            modifier = Modifier.size(40.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (iconName == null) {
                                    Icon(
                                        modifier = Modifier.size(20.dp),
                                        imageVector = add_icon,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    WorkspaceIconImage(
                                        iconName = iconName,
                                        size = 24.dp
                                    )
                                }
                            }
                        }

                        Text(
                            modifier = Modifier.weight(1f),
                            text = if (iconName == null) "Choose an icon" else "Change icon",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    onSave(
                        name.trim(),
                        type,
                        if (type == WorkspaceType.Account) accountId else null,
                        iconName
                    )
                    onDismiss()
                }
            ) {
                Text(if (isEdit) "Save" else "Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )

    if (showIconPicker) {
        WorkspaceIconPickerDialog(
            selectedName = iconName,
            onSelect = { selected -> iconName = selected },
            onDismiss = { showIconPicker = false }
        )
    }
}

@Composable
private fun AccountMenuRow(
    account: AccountRecord,
    existingWorkspace: Workspace?,
    onClick: () -> Unit
) {
    DropdownMenuItem(
        enabled = existingWorkspace == null,
        leadingIcon = {
            AvatarImage(
                modifier = Modifier.size(28.dp),
                avatar = account.avatar ?: Avatar.fromName(account.displayName)
            )
        },
        text = {
            Column {
                Text(
                    text = account.displayName,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = existingWorkspace?.let { workspace ->
                        "Already has the workspace \"${workspace.name}\"."
                    } ?: account.providerId.replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        onClick = onClick
    )
}

package com.mrboomdev.scrollix.features.chat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.ChatAdminPermissions
import com.mrboomdev.scrollix.data.model.ChatDefaultPermissions
import com.mrboomdev.scrollix.data.model.ChatManageInfo
import com.mrboomdev.scrollix.data.model.ChatMemberInfo
import com.mrboomdev.scrollix.data.model.ChatMembersFilter
import com.mrboomdev.scrollix.data.model.ChatRole
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.ui.components.AvatarImage
import com.mrboomdev.scrollix.ui.components.dialog.ConfirmDeleteDialog
import com.mrboomdev.scrollix.ui.icons.arrow_back_icon
import com.mrboomdev.scrollix.ui.icons.more_vertical_icon
import kotlinx.coroutines.launch

/**
 * The member list of a group or channel, opened from the profile's "Members"
 * row. Each row opens that user's profile and, when this account may manage
 * the chat, a three-dot menu offers the actions Telegram allows.
 */
@Composable
internal fun ChatMembersScreen(
    accountId: String,
    providerDialogId: String,
    onBack: () -> Unit,
    onOpenProfile: (Long) -> Unit
) {
    val scope = rememberCoroutineScope()
    val entries by ApiManager.dialogs.collectAsState()
    val dialog = remember(entries, accountId, providerDialogId) {
        entries.firstOrNull { entry ->
            entry.account.id == accountId && entry.dialog.providerDialogId == providerDialogId
        }?.dialog
    }
    val session = remember(accountId) { ApiManager.session(accountId) }

    var manage by remember(providerDialogId) { mutableStateOf<ChatManageInfo?>(null) }
    var members by remember(providerDialogId) { mutableStateOf<List<ChatMemberInfo>>(emptyList()) }
    var nextOffset by remember(providerDialogId) { mutableStateOf<Int?>(null) }
    var filter by remember(providerDialogId) { mutableStateOf(ChatMembersFilter.Recent) }
    var isLoading by remember(providerDialogId) { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<Long?>(null) }
    var promoteTarget by remember { mutableStateOf<ChatMemberInfo?>(null) }
    var restrictTarget by remember { mutableStateOf<ChatMemberInfo?>(null) }
    var removeTarget by remember { mutableStateOf<ChatMemberInfo?>(null) }
    var isBusy by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    suspend fun loadPage(append: Boolean) {
        val current = session ?: return
        val offset = if (append) nextOffset ?: return else 0

        if (!append) isLoading = true
        error = null

        current.loadChatMembersPage(
            providerDialogId = providerDialogId,
            filter = filter,
            offset = offset,
            limit = 100
        ).onSuccess { page ->
            members = if (append) members + page.members else page.members
            nextOffset = page.nextOffset
        }.onFailure { failure ->
            error = failure.message ?: "Could not load the member list"
        }

        isLoading = false
    }

    suspend fun reload() {
        val current = session ?: return
        manage = current.loadChatManageInfo(providerDialogId).getOrNull()
        loadPage(append = false)
    }

    LaunchedEffect(accountId, providerDialogId) {
        reload()
    }

    val role = manage?.role ?: dialog?.role
    val isOwner = role == ChatRole.Owner
    val canPromote = isOwner || manage?.permissions?.canPromoteMembers == true
    val canRestrict = isOwner || manage?.permissions?.canRestrictMembers == true
    val canManage = isOwner || canPromote || canRestrict

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(arrow_back_icon, contentDescription = "Back")
            }

            Column(Modifier.weight(1f)) {
                Text(
                    text = "Members",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                val count = manage?.memberCount ?: dialog?.memberCount
                if (count != null) {
                    Text(
                        text = formatMemberCount(count),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ChatMembersFilter.entries.forEach { item ->
                FilterChip(
                    selected = filter == item,
                    onClick = {
                        if (filter == item) return@FilterChip
                        filter = item
                        members = emptyList()
                        nextOffset = null
                        scope.launch { loadPage(append = false) }
                    },
                    label = { Text(item.memberLabel()) }
                )
            }
        }

        status?.let { message ->
            Text(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        error?.let { message ->
            Text(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        if (isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (members.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No members to show",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(members, key = { member -> member.userId }) { member ->
                    MemberRow(
                        member = member,
                        canManage = canManage && member.role != ChatRole.Owner,
                        canPromote = canPromote && member.role != ChatRole.Owner,
                        canRestrict = canRestrict && member.role != ChatRole.Owner,
                        menuOpen = menuFor == member.userId,
                        onOpenMenu = { menuFor = member.userId },
                        onDismissMenu = { menuFor = null },
                        onOpenProfile = { onOpenProfile(member.userId) },
                        onPromote = {
                            menuFor = null
                            promoteTarget = member
                        },
                        onRestrict = {
                            menuFor = null
                            restrictTarget = member
                        },
                        onDemote = {
                            menuFor = null
                            scope.launch {
                                isBusy = true
                                session?.demoteChatMember(providerDialogId, member.userId)
                                    ?.onSuccess {
                                        status = "${member.name} is no longer an administrator"
                                        reload()
                                    }
                                    ?.onFailure { error = it.message }
                                isBusy = false
                            }
                        },
                        onRemove = {
                            menuFor = null
                            removeTarget = member
                        }
                    )
                }

                if (nextOffset != null) {
                    item(key = "load-more") {
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { scope.launch { loadPage(append = true) } }
                        ) {
                            Text("Load more")
                        }
                    }
                }
            }
        }
    }

    promoteTarget?.let { member ->
        AlertDialog(
            onDismissRequest = { if (!isBusy) promoteTarget = null },
            title = { Text("Promote ${member.name}?") },
            text = {
                Text(
                    "They will receive administrator rights for this chat. " +
                        "You can adjust every permission later in chat management."
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = {
                        scope.launch {
                            isBusy = true
                            session?.promoteChatMember(
                                providerDialogId = providerDialogId,
                                userId = member.userId,
                                permissions = ChatAdminPermissions(
                                    canManageChat = true,
                                    canDeleteMessages = true,
                                    canInviteUsers = true,
                                    canPinMessages = true,
                                    canRestrictMembers = true
                                )
                            )
                                ?.onSuccess {
                                    status = "${member.name} is now an administrator"
                                    promoteTarget = null
                                    reload()
                                }
                                ?.onFailure { error = it.message }
                            isBusy = false
                        }
                    }
                ) {
                    Text("Promote")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = { promoteTarget = null }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    restrictTarget?.let { member ->
        AlertDialog(
            onDismissRequest = { if (!isBusy) restrictTarget = null },
            title = { Text("Restrict ${member.name}?") },
            text = {
                Text(
                    "They stay in the chat but lose permission to send messages, " +
                        "media, polls and reactions, and to invite or pin."
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = {
                        scope.launch {
                            isBusy = true
                            session?.restrictChatMember(
                                providerDialogId = providerDialogId,
                                userId = member.userId,
                                permissions = ChatDefaultPermissions(
                                    canSendBasicMessages = false,
                                    canSendMedia = false,
                                    canSendPolls = false,
                                    canAddLinkPreviews = false,
                                    canReactToMessages = false,
                                    canInviteUsers = false,
                                    canPinMessages = false,
                                    canChangeInfo = false
                                )
                            )
                                ?.onSuccess {
                                    status = "${member.name} is restricted"
                                    restrictTarget = null
                                    reload()
                                }
                                ?.onFailure { error = it.message }
                            isBusy = false
                        }
                    }
                ) {
                    Text("Restrict")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = { restrictTarget = null }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    removeTarget?.let { member ->
        ConfirmDeleteDialog(
            title = "Remove ${member.name}?",
            message = "They are removed from this chat. You can add them back later.",
            confirmLabel = "Remove",
            onConfirm = {
                removeTarget = null
                scope.launch {
                    isBusy = true
                    session?.removeChatMember(providerDialogId, member.userId)
                        ?.onSuccess {
                            status = "${member.name} was removed"
                            reload()
                        }
                        ?.onFailure { error = it.message }
                    isBusy = false
                }
            },
            onDismiss = { removeTarget = null }
        )
    }
}

@Composable
private fun MemberRow(
    member: ChatMemberInfo,
    canManage: Boolean,
    canPromote: Boolean,
    canRestrict: Boolean,
    menuOpen: Boolean,
    onOpenMenu: () -> Unit,
    onDismissMenu: () -> Unit,
    onOpenProfile: () -> Unit,
    onPromote: () -> Unit,
    onRestrict: () -> Unit,
    onDemote: () -> Unit,
    onRemove: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenProfile)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AvatarImage(
            modifier = Modifier.size(44.dp),
            avatar = member.avatar
        )

        Column(Modifier.weight(1f)) {
            Text(
                text = member.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            member.username?.takeIf { it.isNotBlank() }?.let { username ->
                Text(
                    text = "@${username.removePrefix("@")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val role = member.roleLabel()
            if (role != null) {
                Text(
                    text = role,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (canManage) {
            Box {
                IconButton(onClick = onOpenMenu) {
                    Icon(more_vertical_icon, contentDescription = "Member actions")
                }

                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = onDismissMenu
                ) {
                    if (member.role == ChatRole.Administrator) {
                        if (canPromote) {
                            DropdownMenuItem(
                                text = { Text("Demote") },
                                onClick = onDemote
                            )
                        }
                    } else {
                        if (canPromote) {
                            DropdownMenuItem(
                                text = { Text("Promote") },
                                onClick = onPromote
                            )
                        }

                        if (canRestrict) {
                            DropdownMenuItem(
                                text = { Text("Restrict") },
                                onClick = onRestrict
                            )
                        }
                    }

                    if (canRestrict || member.role == ChatRole.Administrator && canPromote) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Remove",
                                    color = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = onRemove
                        )
                    }
                }
            }
        }
    }
}

private fun ChatMembersFilter.memberLabel(): String = when (this) {
    ChatMembersFilter.Recent -> "Recent"
    ChatMembersFilter.Administrators -> "Admins"
    ChatMembersFilter.Banned -> "Banned"
    ChatMembersFilter.Restricted -> "Restricted"
}

private fun ChatMemberInfo.roleLabel(): String? = when (role) {
    ChatRole.Owner -> "Owner"
    ChatRole.Administrator -> customTitle?.ifBlank { null } ?: "Administrator"
    ChatRole.Restricted -> "Restricted"
    ChatRole.Banned -> "Banned"
    ChatRole.Member -> null
}

private fun formatMemberCount(count: Int): String = when {
    count >= 1_000_000 -> "${count / 1_000_000}M members"
    count >= 1_000 -> "${count / 1_000}K members"
    count == 1 -> "1 member"
    else -> "$count members"
}

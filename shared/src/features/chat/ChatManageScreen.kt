package com.mrboomdev.scrollix.features.chat

import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.storage.readFileBytes
import com.mrboomdev.scrollix.data.model.ChatAdminPermissions
import com.mrboomdev.scrollix.data.model.ChatDefaultPermissions
import com.mrboomdev.scrollix.data.model.ChatEventInfo
import com.mrboomdev.scrollix.data.model.ChatInviteLinkInfo
import com.mrboomdev.scrollix.data.model.ChatJoinRequestInfo
import com.mrboomdev.scrollix.data.model.ChatManageInfo
import com.mrboomdev.scrollix.data.model.ChatMemberInfo
import com.mrboomdev.scrollix.data.model.ChatMembersFilter
import com.mrboomdev.scrollix.data.model.ChatRole
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.ui.components.AvatarImage
import com.mrboomdev.scrollix.ui.components.ConfirmDeleteDialog
import com.mrboomdev.scrollix.platform.files.rememberFilePicker
import com.mrboomdev.scrollix.ui.icons.arrow_back_icon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Management of one group or channel: rename it, edit its description, invite
 * people, remove members, copy the invite link and leave the chat.
 */
@Composable
fun ChatManageScreen(
    accountId: String,
    providerDialogId: String,
    onBack: () -> Unit,
    onOpenChat: (providerDialogId: String) -> Unit = {}
) {
    val entries by ApiManager.dialogs.collectAsState()
    val dialog = remember(entries, accountId, providerDialogId) {
        entries.firstOrNull { entry ->
            entry.account.id == accountId && entry.dialog.providerDialogId == providerDialogId
        }?.dialog
    }

    val session = remember(accountId) { ApiManager.session(accountId) }
    val clipboard = LocalClipboardManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    // The route itself is not a permission check: a member could open it by
    // typing the id, so the screen verifies the role before showing tools.
    if (dialog != null && !dialog.canManageChat) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                    )
                )
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "You do not have permission to manage this chat.",
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                text = "Ask the owner to make you an administrator.",
                color = MaterialTheme.colorScheme.secondary
            )
            TextButton(onClick = onBack) { Text("Back") }
        }

        return
    }

    var title by remember(providerDialogId) { mutableStateOf(dialog?.title.orEmpty()) }
    var description by remember(providerDialogId) { mutableStateOf("") }
    var manage by remember(providerDialogId) { mutableStateOf<ChatManageInfo?>(null) }
    var isPublic by remember(providerDialogId) { mutableStateOf(false) }
    var username by remember(providerDialogId) { mutableStateOf("") }
    var usernameAvailable by remember { mutableStateOf<Boolean?>(null) }
    var isCheckingUsername by remember { mutableStateOf(false) }
    var isSavingPublic by remember { mutableStateOf(false) }
    var isSavingPhoto by remember { mutableStateOf(false) }
    var slowMode by remember(providerDialogId) { mutableStateOf(0) }
    var autoDeleteTime by remember(providerDialogId) { mutableStateOf(0) }
    var historyVisible by remember(providerDialogId) { mutableStateOf(true) }
    var signMessages by remember(providerDialogId) { mutableStateOf(false) }
    var discussionLink by remember { mutableStateOf("") }
    var showDefaultPermissions by remember { mutableStateOf(false) }
    var events by remember(providerDialogId) { mutableStateOf<List<ChatEventInfo>>(emptyList()) }
    var showTransfer by remember { mutableStateOf(false) }
    var transferTarget by remember { mutableStateOf("") }
    var transferPassword by remember { mutableStateOf("") }
    var isTransferring by remember { mutableStateOf(false) }
    var defaultPermissionsDraft by remember {
        mutableStateOf(ChatDefaultPermissions())
    }
    var members by remember(providerDialogId) { mutableStateOf<List<ChatMemberInfo>>(emptyList()) }
    var membersFilter by remember(providerDialogId) {
        mutableStateOf(ChatMembersFilter.Recent)
    }
    var membersNextOffset by remember(providerDialogId) { mutableStateOf<Int?>(null) }
    var membersTotal by remember(providerDialogId) { mutableStateOf<Int?>(null) }
    var rightsTarget by remember { mutableStateOf<ChatMemberInfo?>(null) }
    var rightsDraft by remember { mutableStateOf(ChatAdminPermissions()) }
    var inviteLinks by remember(providerDialogId) {
        mutableStateOf<List<ChatInviteLinkInfo>>(emptyList())
    }
    var joinRequests by remember(providerDialogId) {
        mutableStateOf<List<ChatJoinRequestInfo>>(emptyList())
    }
    var showCreateInvite by remember { mutableStateOf(false) }
    var inviteName by remember { mutableStateOf("") }
    var inviteMemberLimit by remember { mutableStateOf("") }
    var inviteExpireDays by remember { mutableStateOf("") }
    var inviteRequiresApproval by remember { mutableStateOf(false) }
    var isSavingInvite by remember { mutableStateOf(false) }
    var editInviteTarget by remember { mutableStateOf<ChatInviteLinkInfo?>(null) }
    var editInviteName by remember { mutableStateOf("") }
    var editInviteMemberLimit by remember { mutableStateOf("") }
    var editInviteExpireDays by remember { mutableStateOf("") }
    var editInviteRequiresApproval by remember { mutableStateOf(false) }
    var inviteQuery by remember(providerDialogId) { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showDeleteForEveryone by remember { mutableStateOf(false) }
    var deleteConfirmText by remember { mutableStateOf("") }
    var deleteCountdown by remember { mutableStateOf<Int?>(null) }
    var isDeleting by remember { mutableStateOf(false) }

    val filePicker = rememberFilePicker(
        onImagesPicked = { picked ->
            picked.firstOrNull()?.let { file ->
                scope.launch {
                    isSavingPhoto = true
                    error = null
                    status = null

                    val bytes = withContext(Dispatchers.IO) {
                        readFileBytes(file.path)
                    }

                    if (bytes == null) {
                        error = "Could not read the selected image"
                    } else {
                        session?.setChatPhoto(providerDialogId, bytes)
                            ?.onSuccess { status = "Photo updated" }
                            ?.onFailure { error = it.message }
                    }

                    isSavingPhoto = false
                }
            }
        },
        onFilesPicked = {}
    )

    suspend fun loadMembers(filter: ChatMembersFilter, append: Boolean) {
        val current = session ?: return
        val offset = if (append) membersNextOffset ?: return else 0

        current.loadChatMembersPage(
            providerDialogId = providerDialogId,
            filter = filter,
            offset = offset,
            limit = 100
        )
            .onSuccess { page ->
                members = if (append) members + page.members else page.members
                membersNextOffset = page.nextOffset
                membersTotal = page.totalCount
            }
            .onFailure { message -> error = message.message }
    }

    suspend fun refreshMembers() {
        loadMembers(membersFilter, append = false)
    }

    suspend fun reload() {
        val current = session ?: return

        current.loadChatManageInfo(providerDialogId)
            .onSuccess { info ->
                manage = info
                isPublic = info.settings.isPublic
                username = info.settings.username.orEmpty()
                title = info.title
                description = info.description
                inviteLinks = info.inviteLinks
                slowMode = info.settings.slowModeSeconds
                autoDeleteTime = info.settings.messageAutoDeleteTime
                historyVisible = info.settings.allHistoryAvailable
                signMessages = info.settings.signMessages
                defaultPermissionsDraft = info.settings.defaultPermissions
            }
            .onFailure { message ->
                // Management info needs rights; the basic fields still work
                // for an administrator without the "Manage chat" permission.
                error = message.message
                current.loadChatDescription(providerDialogId)
                    .onSuccess { description = it }
            }

        loadMembers(ChatMembersFilter.Recent, append = false)

        // Requests are visible only to administrators; a plain member just
        // sees an empty section instead of an error.
        current.loadChatJoinRequests(providerDialogId)
            .onSuccess { requests -> joinRequests = requests }

        current.loadChatEventLog(providerDialogId)
            .onSuccess { loaded -> events = loaded }
    }

    LaunchedEffect(accountId, providerDialogId) {
        reload()
    }

    // Deleting for everybody is irreversible, so it starts only after the
    // user typed the confirmation word and then waited out the visible
    // countdown. Leaving the dialog cancels everything.
    LaunchedEffect(showDeleteForEveryone, deleteCountdown) {
        val remaining = deleteCountdown ?: return@LaunchedEffect
        if (!showDeleteForEveryone) return@LaunchedEffect

        if (remaining > 0) {
            delay(1000)
            deleteCountdown = remaining - 1
            return@LaunchedEffect
        }

        isDeleting = true
        val result = session?.deleteChatForEveryone(providerDialogId)
        isDeleting = false

        result?.onSuccess { onBack() }?.onFailure { message ->
            error = message.message
            showDeleteForEveryone = false
            deleteCountdown = null
        }
    }

    val isOwner = (manage?.role ?: dialog?.role) == ChatRole.Owner
    val canChangeInfo = manage?.permissions?.canChangeInfo != false
    val canPromote = isOwner || manage?.permissions?.canPromoteMembers == true
    val canRestrict = isOwner || manage?.permissions?.canRestrictMembers == true
    val canInvite = isOwner || manage?.permissions?.canInviteUsers == true
    val isBasicGroup = manage?.isBasicGroup == true

    if (showDeleteForEveryone) {
        AlertDialog(
            onDismissRequest = {
                if (deleteCountdown == null && !isDeleting) {
                    showDeleteForEveryone = false
                    deleteConfirmText = ""
                }
            },
            title = { Text("Delete chat for everyone?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "This permanently deletes \"${dialog?.title ?: "the chat"}\" " +
                            "for every member and cannot be undone. Type confirm to continue."
                    )

                    OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = deleteConfirmText,
                        onValueChange = { deleteConfirmText = it },
                        label = { Text("confirm") },
                        enabled = deleteCountdown == null && !isDeleting,
                        singleLine = true
                    )

                    deleteCountdown?.let { remaining ->
                        Text(
                            text = if (isDeleting) {
                                "Deleting..."
                            } else {
                                "Deleting in $remaining s"
                            },
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = deleteConfirmText == "confirm" &&
                        deleteCountdown == null &&
                        !isDeleting,
                    onClick = {
                        // The keyboard would otherwise cover the countdown and
                        // its Cancel button for the whole wait.
                        keyboard?.hide()
                        deleteConfirmText = ""
                        deleteCountdown = 10
                    }
                ) {
                    Text(
                        text = "Delete for everyone",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showDeleteForEveryone = false
                        deleteConfirmText = ""
                        deleteCountdown = null
                    }
                ) {
                    Text(if (deleteCountdown != null) "Cancel" else "Close")
                }
            }
        )
    }

    if (confirmDelete) {
        ConfirmDeleteDialog(
            title = "Leave chat?",
            message = "The chat is removed from your list, but stays for the other members.",
            confirmLabel = "Leave",
            onConfirm = {
                confirmDelete = false
                scope.launch {
                    session?.leaveChat(providerDialogId)
                        ?.onSuccess { onBack() }
                        ?.onFailure { error = it.message }
                }
            },
            onDismiss = { confirmDelete = false }
        )
    }

    rightsTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { rightsTarget = null },
            title = { Text("Administrator rights") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        modifier = Modifier.padding(bottom = 8.dp),
                        text = target.name,
                        style = MaterialTheme.typography.bodyMedium
                    )

                    listOf(
                        PermissionToggle("Manage chat", rightsDraft.canManageChat) {
                            rightsDraft = rightsDraft.copy(canManageChat = it)
                        },
                        PermissionToggle("Change chat info", rightsDraft.canChangeInfo) {
                            rightsDraft = rightsDraft.copy(canChangeInfo = it)
                        },
                        PermissionToggle("Post messages", rightsDraft.canPostMessages) {
                            rightsDraft = rightsDraft.copy(canPostMessages = it)
                        },
                        PermissionToggle("Edit messages", rightsDraft.canEditMessages) {
                            rightsDraft = rightsDraft.copy(canEditMessages = it)
                        },
                        PermissionToggle("Delete messages", rightsDraft.canDeleteMessages) {
                            rightsDraft = rightsDraft.copy(canDeleteMessages = it)
                        },
                        PermissionToggle("Invite users", rightsDraft.canInviteUsers) {
                            rightsDraft = rightsDraft.copy(canInviteUsers = it)
                        },
                        PermissionToggle("Restrict members", rightsDraft.canRestrictMembers) {
                            rightsDraft = rightsDraft.copy(canRestrictMembers = it)
                        },
                        PermissionToggle("Pin messages", rightsDraft.canPinMessages) {
                            rightsDraft = rightsDraft.copy(canPinMessages = it)
                        },
                        PermissionToggle("Manage topics", rightsDraft.canManageTopics) {
                            rightsDraft = rightsDraft.copy(canManageTopics = it)
                        },
                        PermissionToggle("Add administrators", rightsDraft.canPromoteMembers) {
                            rightsDraft = rightsDraft.copy(canPromoteMembers = it)
                        },
                        PermissionToggle("Manage video chats", rightsDraft.canManageVideoChats) {
                            rightsDraft = rightsDraft.copy(canManageVideoChats = it)
                        },
                        PermissionToggle("Manage stories", rightsDraft.canPostStories) {
                            rightsDraft = rightsDraft.copy(
                                canPostStories = it,
                                canEditStories = it,
                                canDeleteStories = it
                            )
                        },
                        PermissionToggle("Remain anonymous", rightsDraft.isAnonymous) {
                            rightsDraft = rightsDraft.copy(isAnonymous = it)
                        }
                    ).forEach { toggle ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = toggle.label,
                                style = MaterialTheme.typography.bodyMedium
                            )

                            Switch(
                                checked = toggle.checked,
                                onCheckedChange = toggle.onChange
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isBusy,
                    onClick = {
                        scope.launch {
                            isBusy = true
                            error = null

                            session?.promoteChatMember(
                                providerDialogId = providerDialogId,
                                userId = target.userId,
                                permissions = rightsDraft
                            )
                                ?.onSuccess {
                                    rightsTarget = null
                                    status = "Rights updated"
                                    refreshMembers()
                                }
                                ?.onFailure { error = it.message }

                            isBusy = false
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { rightsTarget = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showTransfer) {
        AlertDialog(
            onDismissRequest = { if (!isTransferring) showTransfer = false },
            title = { Text("Transfer ownership") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "You will become an administrator and lose owner rights. " +
                            "This cannot be undone by you."
                    )

                    OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = transferTarget,
                        onValueChange = { transferTarget = it },
                        label = { Text("New owner: @username or user id") },
                        singleLine = true
                    )

                    OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = transferPassword,
                        onValueChange = { transferPassword = it },
                        label = { Text("Two-step verification password (if enabled)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !isTransferring && transferTarget.isNotBlank(),
                    onClick = {
                        scope.launch {
                            isTransferring = true
                            error = null

                            val raw = transferTarget.trim()
                            val userId = raw.toLongOrNull() ?: session
                                ?.resolveUsername(raw.removePrefix("@"))
                                ?.getOrNull()

                            if (userId == null) {
                                error = "Could not find that user"
                            } else {
                                session?.transferChatOwnership(
                                    providerDialogId = providerDialogId,
                                    userId = userId,
                                    password = transferPassword.ifBlank { null }
                                )
                                    ?.onSuccess {
                                        showTransfer = false
                                        transferTarget = ""
                                        transferPassword = ""
                                        status = "Ownership transferred"
                                        reload()
                                    }
                                    ?.onFailure { error = it.message }
                            }

                            isTransferring = false
                        }
                    }
                ) {
                    Text(
                        text = "Transfer",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isTransferring,
                    onClick = { showTransfer = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showDefaultPermissions) {
        AlertDialog(
            onDismissRequest = { showDefaultPermissions = false },
            title = { Text("Default member permissions") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        modifier = Modifier.padding(bottom = 8.dp),
                        text = "Applies to everyone who is not an administrator.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )

                    listOf(
                        PermissionToggle("Send messages", defaultPermissionsDraft.canSendBasicMessages) {
                            defaultPermissionsDraft =
                                defaultPermissionsDraft.copy(canSendBasicMessages = it)
                        },
                        PermissionToggle("Send media", defaultPermissionsDraft.canSendMedia) {
                            defaultPermissionsDraft =
                                defaultPermissionsDraft.copy(canSendMedia = it)
                        },
                        PermissionToggle("Send polls", defaultPermissionsDraft.canSendPolls) {
                            defaultPermissionsDraft =
                                defaultPermissionsDraft.copy(canSendPolls = it)
                        },
                        PermissionToggle("Add link previews", defaultPermissionsDraft.canAddLinkPreviews) {
                            defaultPermissionsDraft =
                                defaultPermissionsDraft.copy(canAddLinkPreviews = it)
                        },
                        PermissionToggle("React to messages", defaultPermissionsDraft.canReactToMessages) {
                            defaultPermissionsDraft =
                                defaultPermissionsDraft.copy(canReactToMessages = it)
                        },
                        PermissionToggle("Invite users", defaultPermissionsDraft.canInviteUsers) {
                            defaultPermissionsDraft =
                                defaultPermissionsDraft.copy(canInviteUsers = it)
                        },
                        PermissionToggle("Pin messages", defaultPermissionsDraft.canPinMessages) {
                            defaultPermissionsDraft =
                                defaultPermissionsDraft.copy(canPinMessages = it)
                        },
                        PermissionToggle("Change chat info", defaultPermissionsDraft.canChangeInfo) {
                            defaultPermissionsDraft =
                                defaultPermissionsDraft.copy(canChangeInfo = it)
                        }
                    ).forEach { toggle ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = toggle.label,
                                style = MaterialTheme.typography.bodyMedium
                            )

                            Switch(
                                checked = toggle.checked,
                                onCheckedChange = toggle.onChange
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = canChangeInfo && !isBusy,
                    onClick = {
                        scope.launch {
                            isBusy = true
                            error = null

                            session?.setDefaultChatPermissions(
                                providerDialogId,
                                defaultPermissionsDraft
                            )
                                ?.onSuccess {
                                    showDefaultPermissions = false
                                    status = "Default permissions updated"
                                }
                                ?.onFailure { error = it.message }

                            isBusy = false
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDefaultPermissions = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    editInviteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!isSavingInvite) editInviteTarget = null },
            title = { Text("Edit invite link") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = editInviteName,
                        onValueChange = { editInviteName = it.take(32) },
                        label = { Text("Name (optional)") },
                        singleLine = true
                    )

                    OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = editInviteMemberLimit,
                        onValueChange = { value ->
                            editInviteMemberLimit = value.filter(Char::isDigit)
                        },
                        label = { Text("Member limit (0 = unlimited)") },
                        singleLine = true
                    )

                    OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = editInviteExpireDays,
                        onValueChange = { value ->
                            editInviteExpireDays = value.filter(Char::isDigit)
                        },
                        label = { Text("Expires in days (0 = never)") },
                        singleLine = true
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            modifier = Modifier.weight(1f),
                            text = "Require administrator approval",
                            style = MaterialTheme.typography.bodyMedium
                        )

                        Switch(
                            checked = editInviteRequiresApproval,
                            onCheckedChange = { editInviteRequiresApproval = it }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = canInvite && !isSavingInvite,
                    onClick = {
                        scope.launch {
                            isSavingInvite = true
                            error = null

                            val days = editInviteExpireDays.toLongOrNull() ?: 0L
                            val expireDate = if (days > 0) {
                                System.currentTimeMillis() + days * 86_400_000L
                            } else {
                                0L
                            }

                            session?.editChatInviteLink(
                                providerDialogId = providerDialogId,
                                url = target.url,
                                name = editInviteName.trim(),
                                expireDate = expireDate,
                                memberLimit = editInviteMemberLimit.toIntOrNull() ?: 0,
                                requiresApproval = editInviteRequiresApproval
                            )
                                ?.onSuccess { updated ->
                                    inviteLinks = inviteLinks.map { link ->
                                        if (link.url == target.url) updated else link
                                    }
                                    editInviteTarget = null
                                    status = "Invite link updated"
                                }
                                ?.onFailure { error = it.message }

                            isSavingInvite = false
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isSavingInvite,
                    onClick = { editInviteTarget = null }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showCreateInvite) {
        AlertDialog(
            onDismissRequest = { if (!isSavingInvite) showCreateInvite = false },
            title = { Text("New invite link") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = inviteName,
                        onValueChange = { inviteName = it.take(32) },
                        label = { Text("Name (optional)") },
                        singleLine = true
                    )

                    OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = inviteMemberLimit,
                        onValueChange = { value ->
                            inviteMemberLimit = value.filter(Char::isDigit)
                        },
                        label = { Text("Member limit (0 = unlimited)") },
                        singleLine = true
                    )

                    OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = inviteExpireDays,
                        onValueChange = { value ->
                            inviteExpireDays = value.filter(Char::isDigit)
                        },
                        label = { Text("Expires in days (0 = never)") },
                        singleLine = true
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            modifier = Modifier.weight(1f),
                            text = "Require administrator approval",
                            style = MaterialTheme.typography.bodyMedium
                        )

                        Switch(
                            checked = inviteRequiresApproval,
                            onCheckedChange = { inviteRequiresApproval = it }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = canInvite && !isSavingInvite,
                    onClick = {
                        scope.launch {
                            isSavingInvite = true
                            error = null

                            val days = inviteExpireDays.toLongOrNull() ?: 0L
                            val expireDate = if (days > 0) {
                                System.currentTimeMillis() + days * 86_400_000L
                            } else {
                                0L
                            }

                            session?.createChatInviteLink(
                                providerDialogId = providerDialogId,
                                name = inviteName.trim(),
                                expireDate = expireDate,
                                memberLimit = inviteMemberLimit.toIntOrNull() ?: 0,
                                requiresApproval = inviteRequiresApproval
                            )
                                ?.onSuccess { link ->
                                    inviteLinks = inviteLinks + link
                                    showCreateInvite = false
                                    inviteName = ""
                                    inviteMemberLimit = ""
                                    inviteExpireDays = ""
                                    inviteRequiresApproval = false
                                    status = "Invite link created"
                                }
                                ?.onFailure { error = it.message }

                            isSavingInvite = false
                        }
                    }
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !isSavingInvite,
                    onClick = { showCreateInvite = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                )
            ),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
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
                    text = dialog?.title ?: "Manage chat",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                TextButton(onClick = { onOpenChat(providerDialogId) }) {
                    Text("Open")
                }
            }
        }

        item {
            HorizontalDivider()
            Text(
                modifier = Modifier.padding(top = 8.dp),
                text = "Chat info",
                style = MaterialTheme.typography.titleMedium
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AvatarImage(
                    avatar = dialog?.avatar,
                    size = 56.dp
                )

                Column(Modifier.weight(1f)) {
                    Text("Chat photo")
                    Text(
                        text = "A square image works best.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                TextButton(
                    enabled = canChangeInfo && !isSavingPhoto,
                    onClick = { filePicker.pickImages() }
                ) {
                    Text(if (isSavingPhoto) "Uploading..." else "Change")
                }

                if (dialog?.avatar?.image?.isNotEmpty() == true) {
                    TextButton(
                        enabled = canChangeInfo && !isSavingPhoto,
                        onClick = {
                            scope.launch {
                                isSavingPhoto = true
                                error = null
                                session?.deleteChatPhoto(providerDialogId)
                                    ?.onSuccess { status = "Photo removed" }
                                    ?.onFailure { error = it.message }
                                isSavingPhoto = false
                            }
                        }
                    ) {
                        Text("Remove")
                    }
                }
            }
        }

        item {
            OutlinedTextField(
                modifier = Modifier.fillMaxWidth(),
                value = title,
                onValueChange = { title = it },
                label = { Text("Title") },
                singleLine = true
            )
        }

        item {
            OutlinedTextField(
                modifier = Modifier.fillMaxWidth(),
                value = description,
                onValueChange = { description = it },
                label = { Text("Description") },
                minLines = 2
            )
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    enabled = !isBusy && title.isNotBlank() && canChangeInfo,
                    onClick = {
                        scope.launch {
                            isBusy = true
                            error = null
                            status = null
                            session?.setChatTitle(providerDialogId, title.trim())
                                ?.onFailure { error = it.message }
                            session?.setChatDescription(providerDialogId, description.trim())
                                ?.onFailure { error = it.message }
                            isBusy = false
                            status = "Saved"
                        }
                    }
                ) {
                    Text("Save")
                }

            }
        }

        manage?.let { info ->
            if (!info.isBasicGroup && info.kind != DialogKind.Direct) {
                item {
                    HorizontalDivider()
                    Text(
                        modifier = Modifier.padding(top = 8.dp),
                        text = "Public access",
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = if (info.kind == DialogKind.Channel) {
                                    "Public channel"
                                } else {
                                    "Public group"
                                }
                            )
                            Text(
                                text = "Anyone can find it by its @username.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }

                        Switch(
                            checked = isPublic,
                            enabled = canChangeInfo && !isSavingPublic,
                            onCheckedChange = { value ->
                                isPublic = value
                                usernameAvailable = null
                                error = null
                                status = null
                            }
                        )
                    }
                }

                if (isPublic) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                modifier = Modifier.weight(1f),
                                value = username,
                                onValueChange = { value ->
                                    username = value.trim().removePrefix("@")
                                    usernameAvailable = null
                                    error = null
                                },
                                label = { Text("Username") },
                                prefix = { Text("@") },
                                singleLine = true
                            )

                            TextButton(
                                enabled = username.isNotBlank() &&
                                    !isCheckingUsername &&
                                    !isSavingPublic,
                                onClick = {
                                    scope.launch {
                                        isCheckingUsername = true
                                        error = null
                                        usernameAvailable = null
                                        session?.checkChatUsername(providerDialogId, username)
                                            ?.onSuccess { usernameAvailable = it }
                                            ?.onFailure { error = it.message }
                                        isCheckingUsername = false
                                    }
                                }
                            ) {
                                Text(if (isCheckingUsername) "Checking..." else "Check")
                            }
                        }
                    }

                    usernameAvailable?.let { available ->
                        item {
                            Text(
                                text = if (available) {
                                    "@$username is available"
                                } else {
                                    "@$username is taken"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (available) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                        }
                    }
                }

                item {
                    Button(
                        enabled = canChangeInfo &&
                            !isSavingPublic &&
                            (!isPublic || username.isNotBlank()),
                        onClick = {
                            scope.launch {
                                isSavingPublic = true
                                error = null
                                status = null

                                session?.setChatPublic(
                                    providerDialogId = providerDialogId,
                                    isPublic = isPublic,
                                    username = username.ifBlank { null }
                                )
                                    ?.onSuccess {
                                        status = if (isPublic) {
                                            "The chat is now public"
                                        } else {
                                            "The chat is now private"
                                        }
                                        reload()
                                    }
                                    ?.onFailure { error = it.message }

                                isSavingPublic = false
                            }
                        }
                    ) {
                        Text("Save public access")
                    }
                }
            }
        }

        manage?.let { info ->
            if (!info.isBasicGroup && info.kind != DialogKind.Direct) {
                item {
                    HorizontalDivider()
                    Text(
                        modifier = Modifier.padding(top = 8.dp),
                        text = "Settings",
                        style = MaterialTheme.typography.titleMedium
                    )
                }

                item {
                    Text(
                        text = "Slow mode",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            0 to "Off",
                            10 to "10 s",
                            30 to "30 s",
                            60 to "1 min",
                            300 to "5 min",
                            900 to "15 min",
                            3600 to "1 h"
                        ).forEach { (seconds, label) ->
                            FilterChip(
                                selected = slowMode == seconds,
                                enabled = canChangeInfo,
                                onClick = {
                                    slowMode = seconds
                                    scope.launch {
                                        error = null
                                        session?.setChatSlowMode(providerDialogId, seconds)
                                            ?.onSuccess { status = "Slow mode updated" }
                                            ?.onFailure { error = it.message }
                                    }
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                }

                item {
                    Text(
                        text = "Auto-delete messages",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(
                            0 to "Off",
                            3600 to "1 h",
                            86_400 to "1 day",
                            604_800 to "7 days",
                            2_592_000 to "30 days"
                        ).forEach { (seconds, label) ->
                            FilterChip(
                                selected = autoDeleteTime == seconds,
                                enabled = canChangeInfo,
                                onClick = {
                                    autoDeleteTime = seconds
                                    scope.launch {
                                        error = null
                                        session?.setChatAutoDeleteTime(providerDialogId, seconds)
                                            ?.onSuccess { status = "Auto-delete updated" }
                                            ?.onFailure { error = it.message }
                                    }
                                },
                                label = { Text(label) }
                            )
                        }
                    }
                }

                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("History for new members")
                            Text(
                                text = "New members can read earlier messages.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }

                        Switch(
                            checked = historyVisible,
                            enabled = canChangeInfo,
                            onCheckedChange = { visible ->
                                historyVisible = visible
                                scope.launch {
                                    error = null
                                    session?.setChatHistoryVisibleToNewMembers(
                                        providerDialogId,
                                        visible
                                    )
                                        ?.onSuccess { status = "History setting updated" }
                                        ?.onFailure {
                                            error = it.message
                                            historyVisible = !visible
                                        }
                                }
                            }
                        )
                    }
                }

                if (info.kind == DialogKind.Channel) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                modifier = Modifier.weight(1f),
                                text = "Sign messages with the channel name"
                            )

                            Switch(
                                checked = signMessages,
                                enabled = canChangeInfo,
                                onCheckedChange = { enabled ->
                                    signMessages = enabled
                                    scope.launch {
                                        error = null
                                        session?.setChannelSignMessages(
                                            providerDialogId,
                                            enabled
                                        )
                                            ?.onSuccess { status = "Signature updated" }
                                            ?.onFailure {
                                                error = it.message
                                                signMessages = !enabled
                                            }
                                    }
                                }
                            )
                        }
                    }

                    item {
                        Text(
                            text = "Discussion group",
                            style = MaterialTheme.typography.bodyMedium
                        )

                        Text(
                            text = info.settings.discussionChatId
                                ?.let { id -> "Linked chat: $id" }
                                ?: "No discussion group linked yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                modifier = Modifier.weight(1f),
                                value = discussionLink,
                                onValueChange = { discussionLink = it },
                                label = { Text("t.me/name or @username") },
                                singleLine = true
                            )

                            TextButton(
                                enabled = canChangeInfo && discussionLink.isNotBlank(),
                                onClick = {
                                    scope.launch {
                                        error = null

                                        val raw = discussionLink.trim()
                                        val url = when {
                                            raw.startsWith("http") -> raw
                                            raw.startsWith("@") ->
                                                "https://t.me/${raw.drop(1)}"
                                            else -> "https://t.me/$raw"
                                        }

                                        session?.resolveTelegramLink(url)
                                            ?.onSuccess { chatId ->
                                                session.setChatDiscussionGroup(
                                                    providerDialogId,
                                                    chatId
                                                )
                                                    .onSuccess {
                                                        discussionLink = ""
                                                        status = "Discussion group linked"
                                                        reload()
                                                    }
                                                    .onFailure { error = it.message }
                                            }
                                            ?.onFailure { error = it.message }
                                    }
                                }
                            ) {
                                Text("Set")
                            }

                            if (info.settings.discussionChatId != null) {
                                TextButton(
                                    enabled = canChangeInfo,
                                    onClick = {
                                        scope.launch {
                                            error = null
                                            session?.setChatDiscussionGroup(providerDialogId, null)
                                                ?.onSuccess {
                                                    status = "Discussion group unlinked"
                                                    reload()
                                                }
                                                ?.onFailure { error = it.message }
                                        }
                                    }
                                ) {
                                    Text("Clear")
                                }
                            }
                        }
                    }
                }

                item {
                    TextButton(
                        enabled = canChangeInfo,
                        onClick = { showDefaultPermissions = true }
                    ) {
                        Text("Default member permissions")
                    }
                }
            }
        }

        if (manage != null && !isBasicGroup) {
            item {
                HorizontalDivider()
                Text(
                    modifier = Modifier.padding(top = 8.dp),
                    text = "Invite links",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            item {
                Button(
                    enabled = canInvite && !isSavingInvite,
                    onClick = { showCreateInvite = true }
                ) {
                    Text("Create link")
                }
            }

            if (inviteLinks.isEmpty()) {
                item {
                    Text(
                        text = "No invite links yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            items(inviteLinks, key = { link -> link.url }) { link ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            modifier = Modifier.weight(1f),
                            text = when {
                                link.isPrimary -> "Primary link"
                                link.name.isNotBlank() -> link.name
                                else -> "Invite link"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (link.requiresApproval) {
                            Text(
                                text = "Needs approval",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            modifier = Modifier.weight(1f),
                            text = link.url,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.MiddleEllipsis
                        )

                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(link.url))
                            status = "Link copied"
                        }) {
                            Text("Copy")
                        }
                    }

                    Text(
                        text = buildString {
                            append(link.memberCount)
                            append(" joined")
                            if (link.memberLimit > 0) {
                                append(" / ")
                                append(link.memberLimit)
                            }
                            if (link.expireDate > 0) {
                                val daysLeft = ((link.expireDate - System.currentTimeMillis()) / 86_400_000L).coerceAtLeast(0)
                                append(" · expires in ")
                                append(daysLeft)
                                append(" d")
                            }
                            if (link.pendingJoinRequestCount > 0) {
                                append(" · ")
                                append(link.pendingJoinRequestCount)
                                append(" pending")
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )

                    if (!link.isPrimary) {
                        TextButton(
                            enabled = canInvite,
                            onClick = {
                                editInviteTarget = link
                                editInviteName = link.name
                                editInviteMemberLimit = link.memberLimit
                                    .takeIf { it > 0 }
                                    ?.toString()
                                    .orEmpty()
                                editInviteExpireDays = if (link.expireDate > 0) {
                                    (((link.expireDate - System.currentTimeMillis()) /
                                        86_400_000L).coerceAtLeast(0)).toString()
                                } else {
                                    ""
                                }
                                editInviteRequiresApproval = link.requiresApproval
                            }
                        ) {
                            Text("Edit")
                        }

                        TextButton(
                            enabled = canInvite,
                            onClick = {
                                scope.launch {
                                    error = null
                                    session?.revokeChatInviteLink(providerDialogId, link.url)
                                        ?.onSuccess {
                                            inviteLinks = inviteLinks.filterNot {
                                                it.url == link.url
                                            }
                                            status = "Link revoked"
                                        }
                                        ?.onFailure { error = it.message }
                                }
                            }
                        ) {
                            Text("Revoke", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            item {
                HorizontalDivider()
                Text(
                    modifier = Modifier.padding(top = 8.dp),
                    text = "Join requests (${joinRequests.size})",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (joinRequests.isEmpty()) {
                item {
                    Text(
                        text = "No pending requests.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            items(joinRequests, key = { request -> request.userId }) { request ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AvatarImage(avatar = request.avatar, size = 36.dp)

                    Column(Modifier.weight(1f)) {
                        Text(
                            text = request.name,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        request.username?.let { username ->
                            Text(
                                text = "@$username",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    TextButton(
                        enabled = canInvite,
                        onClick = {
                            scope.launch {
                                session?.processChatJoinRequest(
                                    providerDialogId,
                                    request.userId,
                                    approve = true
                                )
                                    ?.onSuccess {
                                        joinRequests = joinRequests.filterNot {
                                            it.userId == request.userId
                                        }
                                        status = "Request approved"
                                    }
                                    ?.onFailure { error = it.message }
                            }
                        }
                    ) {
                        Text("Approve")
                    }

                    TextButton(
                        enabled = canInvite,
                        onClick = {
                            scope.launch {
                                session?.processChatJoinRequest(
                                    providerDialogId,
                                    request.userId,
                                    approve = false
                                )
                                    ?.onSuccess {
                                        joinRequests = joinRequests.filterNot {
                                            it.userId == request.userId
                                        }
                                        status = "Request declined"
                                    }
                                    ?.onFailure { error = it.message }
                            }
                        }
                    ) {
                        Text("Decline")
                    }
                }
            }
        }

        status?.let { message ->
            item {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }

        error?.let { message ->
            item {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }

        if (manage != null && !isBasicGroup && manage?.permissions?.canManageChat == true) {
            item {
                HorizontalDivider()
                Text(
                    modifier = Modifier.padding(top = 8.dp),
                    text = "Recent actions",
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (events.isEmpty()) {
                item {
                    Text(
                        text = "No recent actions available.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            items(events, key = { event -> event.id }) { event ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    AvatarImage(avatar = event.actorAvatar, size = 32.dp)

                    Column(Modifier.weight(1f)) {
                        Text(
                            text = event.actorName,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Text(
                            text = event.action,
                            style = MaterialTheme.typography.bodySmall
                        )

                        event.description?.let { description ->
                            Text(
                                text = description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }

                        Text(
                            text = formatEventDate(event.date),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }
        }

        item {
            HorizontalDivider()
            Text(
                modifier = Modifier.padding(top = 8.dp),
                text = buildString {
                    append("Members")
                    val total = membersTotal ?: manage?.memberCount
                    if (total != null) append(" ($total)")
                },
                style = MaterialTheme.typography.titleMedium
            )
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ChatMembersFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = membersFilter == filter,
                        onClick = {
                            membersFilter = filter
                            members = emptyList()
                            membersNextOffset = null
                            scope.launch { loadMembers(filter, append = false) }
                        },
                        label = { Text(filter.label) }
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    modifier = Modifier.weight(1f),
                    value = inviteQuery,
                    onValueChange = { inviteQuery = it },
                    label = { Text("Add by @username") },
                    singleLine = true
                )

                TextButton(
                    enabled = inviteQuery.isNotBlank() && session != null,
                    onClick = {
                        scope.launch {
                            val current = session ?: return@launch
                            error = null
                            current.resolveUsername(inviteQuery.trim().removePrefix("@"))
                                .onSuccess { userId ->
                                    current.addChatMembers(providerDialogId, listOf(userId))
                                        .onSuccess {
                                            inviteQuery = ""
                                            reload()
                                        }
                                        .onFailure { error = it.message }
                                }
                                .onFailure { error = it.message }
                        }
                    }
                ) {
                    Text("Add")
                }
            }
        }

        items(members, key = { member -> member.userId }) { member ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AvatarImage(
                    avatar = member.avatar,
                    size = 36.dp
                )

                Column(Modifier.weight(1f)) {
                    Text(
                        text = member.name,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    member.username?.let { username ->
                        Text(
                            text = "@$username",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }

                    member.roleLabel?.let { label ->
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    when (member.role) {
                        ChatRole.Owner -> Unit

                        ChatRole.Administrator -> {
                            TextButton(
                                enabled = canPromote,
                                onClick = {
                                    rightsDraft = member.permissions ?: ChatAdminPermissions()
                                    rightsTarget = member
                                }
                            ) {
                                Text("Rights")
                            }

                            TextButton(
                                enabled = canPromote,
                                onClick = {
                                    scope.launch {
                                        session?.demoteChatMember(
                                            providerDialogId,
                                            member.userId
                                        )
                                            ?.onSuccess { refreshMembers() }
                                            ?.onFailure { error = it.message }
                                    }
                                }
                            ) {
                                Text("Demote")
                            }
                        }

                        ChatRole.Banned,
                        ChatRole.Restricted -> {
                            TextButton(
                                enabled = canRestrict,
                                onClick = {
                                    scope.launch {
                                        session?.unbanChatMember(
                                            providerDialogId,
                                            member.userId
                                        )
                                            ?.onSuccess { refreshMembers() }
                                            ?.onFailure { error = it.message }
                                    }
                                }
                            ) {
                                Text(if (member.role == ChatRole.Banned) "Unban" else "Unrestrict")
                            }
                        }

                        ChatRole.Member -> {
                            if (canPromote) {
                                TextButton(
                                    onClick = {
                                        rightsDraft = ChatAdminPermissions(canManageChat = true)
                                        rightsTarget = member
                                    }
                                ) {
                                    Text("Promote")
                                }
                            }

                            if (canRestrict) {
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            session?.restrictChatMember(
                                                providerDialogId,
                                                member.userId,
                                                ChatDefaultPermissions(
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
                                                ?.onSuccess { refreshMembers() }
                                                ?.onFailure { error = it.message }
                                        }
                                    }
                                ) {
                                    Text("Restrict")
                                }
                            }

                            TextButton(
                                onClick = {
                                    scope.launch {
                                        session?.removeChatMember(
                                            providerDialogId,
                                            member.userId
                                        )
                                            ?.onSuccess { refreshMembers() }
                                            ?.onFailure { error = it.message }
                                    }
                                }
                            ) {
                                Text("Remove")
                            }
                        }
                    }
                }
            }
        }

        if (membersNextOffset != null) {
            item {
                TextButton(
                    onClick = {
                        scope.launch { loadMembers(membersFilter, append = true) }
                    }
                ) {
                    Text("Load more")
                }
            }
        }

        if (isOwner) {
            item {
                HorizontalDivider()
                TextButton(
                    modifier = Modifier.padding(top = 4.dp),
                    onClick = { showTransfer = true }
                ) {
                    Text("Transfer ownership")
                }
            }
        }

        item {
            HorizontalDivider()
                            TextButton(
                    modifier = Modifier.padding(top = 4.dp),
                    onClick = {
                        if (isOwner) {
                            showDeleteForEveryone = true
                        } else {
                            confirmDelete = true
                        }
                    }
                ) {
                Text(
                    text = if (isOwner) "Delete chat for everyone" else "Leave chat",
                    color = MaterialTheme.colorScheme.error
                )
            }
        }
        }
}

private val ChatMemberInfo.roleLabel: String?
    get() = when (role) {
        ChatRole.Owner -> "Owner"
        ChatRole.Administrator -> customTitle?.ifBlank { null } ?: "Administrator"
        ChatRole.Restricted -> "Restricted"
        ChatRole.Banned -> "Banned"
        ChatRole.Member -> null
    }

private val ChatMembersFilter.label: String
    get() = when (this) {
        ChatMembersFilter.Recent -> "Recent"
        ChatMembersFilter.Administrators -> "Admins"
        ChatMembersFilter.Banned -> "Banned"
        ChatMembersFilter.Restricted -> "Restricted"
    }

private fun formatEventDate(millis: Long): String {
    val date = Instant.fromEpochMilliseconds(millis)
        .toLocalDateTime(TimeZone.currentSystemDefault())

    val hour = date.hour.toString().padStart(2, '0')
    val minute = date.minute.toString().padStart(2, '0')

    return "${date.dayOfMonth}.${date.monthNumber}.${date.year} $hour:$minute"
}

private data class PermissionToggle(
    val label: String,
    val checked: Boolean,
    val onChange: (Boolean) -> Unit
)

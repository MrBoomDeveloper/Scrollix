package com.mrboomdev.scrollix.features.profile

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.DialogKind
import com.mrboomdev.scrollix.features.home.EmojiStatusIcon
import com.mrboomdev.scrollix.isExpandedLayout
import com.mrboomdev.scrollix.ui.components.AvatarImage
import com.mrboomdev.scrollix.ui.components.SkeletonList
import com.mrboomdev.scrollix.ui.components.avatarShape
import com.mrboomdev.scrollix.ui.components.dialog.ConfirmDeleteDialog
import com.mrboomdev.scrollix.ui.components.dialog.StickerSetDialog
import com.mrboomdev.scrollix.ui.components.dialog.StickerSetTarget
import com.mrboomdev.scrollix.ui.icons.*
import kotlinx.coroutines.launch

/**
 * The user profile: the header block, the pinned tracks, members, common
 * groups and the shared media tabs.
 *
 * Everything scrolls as one lazy list. Nested vertical scroll containers used
 * to make the page stick, and every tab owned a fresh list state, which is why
 * switching a tab threw the reader back to the top. The content of each tab is
 * emitted into this list by [profileSharedMediaItems], so there is exactly one
 * scrollable and its position can be remembered per tab.
 */
@Composable
internal fun ProfileScreen(
    accountId: String,
    providerDialogId: String,
    userId: Long? = null,
    ownAccount: Boolean = false,
    /** Opens a channel or group chat from the profile (personal channel, groups in common). */
    onOpenChat: (String) -> Unit = {},
    onMessage: (String) -> Unit = {},
    onOpenMessage: (Long) -> Unit = {},
    /** Opens the management screen; the caller only shows it when allowed. */
    onManageChat: (() -> Unit)? = null,
    /** Opens the full member list of a group or channel. */
    onOpenMembers: (() -> Unit)? = null,
    onBack: () -> Unit,
    viewModel: ProfileScreenViewModel = viewModel(
        key = "profile:$accountId:$providerDialogId:$userId:$ownAccount"
    ) {
        ProfileScreenViewModel(
            accountId = accountId,
            providerDialogId = providerDialogId,
            userId = userId,
            ownAccount = ownAccount
        )
    }
) {
    val isWide = isExpandedLayout()

    val details = viewModel.details

    // A user profile is addressed by userId even when it is opened from a
    // group member list, where the dialog behind it is the group. A direct
    // chat opened from its own header may carry no route userId at all, so a
    // payload that names a user counts too: without it those profiles lost
    // the block and contact actions entirely. `kind` is not filled in for a
    // user payload, so it must not decide this.
    val isUserProfile = userId != null || details?.userId != null
    val session = remember(accountId) { ApiManager.session(accountId) }
    val starBalance by session?.starBalance?.collectAsState()
        ?: remember { mutableStateOf(0L) }
    val entries by ApiManager.dialogs.collectAsState()
    val entry = entries.firstOrNull { entry ->
        entry.account.id == accountId &&
            entry.dialog.providerDialogId == providerDialogId
    }
    val isUpdatingSubscription = viewModel.isUpdatingSubscription
    val actionError = viewModel.actionError
    val isMuted = viewModel.isMuted
    // The profile payload may not know the membership yet while the dialog's
    // role already does; either one proves the account is in the chat.
    val isSubscribed = viewModel.isSubscribed ||
        entry?.dialog?.role == com.mrboomdev.scrollix.data.model.ChatRole.Member ||
        entry?.dialog?.role == com.mrboomdev.scrollix.data.model.ChatRole.Administrator ||
        entry?.dialog?.role == com.mrboomdev.scrollix.data.model.ChatRole.Owner
    var showAvatarViewer by remember(accountId, providerDialogId, userId) {
        mutableStateOf(false)
    }
    var showContactEditor by remember(accountId, providerDialogId) {
        mutableStateOf(false)
    }
    var contactFirstName by remember(accountId, providerDialogId) { mutableStateOf("") }
    var contactLastName by remember(accountId, providerDialogId) { mutableStateOf("") }
    var confirmRemoveContact by remember(accountId, providerDialogId) {
        mutableStateOf(false)
    }
    var openedEmojiPackId by remember(accountId, providerDialogId) {
        mutableStateOf<Long?>(null)
    }
    var confirmLeaveChat by remember(accountId, providerDialogId) {
        mutableStateOf(false)
    }
    val scope = rememberCoroutineScope()

    val dialog = entry?.dialog
    val profile = details

    // Actions follow the profile's own kind. A user is always a direct chat;
    // the dialog behind a member profile is the group and must not decide
    // what the buttons do.
    val profileKind = when {
        details?.kind != null -> details.kind
        isUserProfile -> DialogKind.Direct
        else -> dialog?.kind
    }
    val isChannel = profileKind == DialogKind.Channel

    val displayName = if (isUserProfile) {
        profile?.displayName ?: "Profile"
    } else {
        profile?.displayName ?: dialog?.title ?: "Profile"
    }
    val avatar = if (isUserProfile) {
        profile?.avatar ?: Avatar.fromName(displayName)
    } else {
        profile?.avatar ?: dialog?.avatar ?: Avatar.fromName(displayName)
    }

    if (confirmLeaveChat) {
        ConfirmDeleteDialog(
            title = if (isChannel) "Leave channel?" else "Leave group?",
            message = "${displayName} stays available for the other members; " +
                "only this account leaves it.",
            confirmLabel = "Leave",
            onConfirm = {
                confirmLeaveChat = false
                viewModel.leaveChat(onLeft = onBack)
            },
            onDismiss = { confirmLeaveChat = false }
        )
    }

    if (confirmRemoveContact) {
        ConfirmDeleteDialog(
            title = "Remove contact?",
            message = "${details?.displayName ?: "This user"} is removed from your " +
                "contacts on the provider. The chat stays in your list.",
            confirmLabel = "Remove",
            onConfirm = {
                confirmRemoveContact = false
                viewModel.removeContact()
            },
            onDismiss = { confirmRemoveContact = false }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            // The profile is a nested screen without the bottom bar, so it
            // keeps the navigation inset itself.
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top +
                        WindowInsetsSides.Horizontal +
                        WindowInsetsSides.Bottom
                )
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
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
                text = if (ownAccount) "Your profile" else "Profile",
                style = MaterialTheme.typography.titleLarge
            )

            // Only owners and administrators see the management entry point;
            // everybody else keeps the plain profile.
            if (
                !ownAccount &&
                !isUserProfile &&
                dialog?.canManageChat == true &&
                onManageChat != null
            ) {
                IconButton(onClick = onManageChat) {
                    Icon(
                        imageVector = edit_icon,
                        contentDescription = "Manage chat"
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)

        if (entry == null && profile == null && !ownAccount && !isUserProfile) {
            Text(
                modifier = Modifier.padding(24.dp),
                text = "This dialog is no longer available.",
                color = MaterialTheme.colorScheme.secondary
            )

            return@Column
        }

        val emojiStatusId = profile?.emojiStatusId
            ?: if (isUserProfile) null else dialog?.emojiStatusId

        // A user profile shows the skeleton until its own payload arrives:
        // painting the group's title or avatar first was the flash this
        // screen had to get rid of.
        if (isUserProfile && profile == null) {
            SkeletonList(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(24.dp),
                rows = 6
            )

            return@Column
        }
        val accentColors = (
            if (isSystemInDarkTheme()) {
                profile?.accentColorsDark
            } else {
                profile?.accentColorsLight
            }
        ).orEmpty()
        val accentBrush = accentColors
            .takeIf { it.isNotEmpty() }
            ?.let { colors ->
                Brush.linearGradient(
                    colors.map { color ->
                        Color(color or (0xFF shl 24)).copy(alpha = 0.32f)
                    }
                )
            }

        // Only the dialog and its form fields stay here; the mutation lives in
        // the view model, which the screen just calls.
        val openContactEditor: () -> Unit = {
            val parts = (profile?.displayName ?: dialog?.title).orEmpty()
                .trim()
                .split(' ')
                .filter { part -> part.isNotBlank() }

            contactFirstName = parts.firstOrNull().orEmpty()
            contactLastName = parts.drop(1).joinToString(" ")
            showContactEditor = true
        }

        val sharedMedia = remember(accountId, providerDialogId, session, isUserProfile, dialog?.kind) {
            providerDialogId
                .takeIf { id ->
                    id.isNotBlank() &&
                        !ownAccount &&
                        // A member profile is addressed through its group;
                        // the group's media is not this user's profile.
                        (!isUserProfile || dialog?.kind == DialogKind.Direct)
                }
                ?.let { id -> SharedMediaController(session, id) }
        }

        LaunchedEffect(sharedMedia, sharedMedia?.selectedTab) {
            sharedMedia?.ensureLoaded()
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            val listState = rememberLazyListState()
            val horizontalPadding = 24.dp
            val contentWidth = (maxWidth - horizontalPadding * 2).coerceAtLeast(0.dp)

            // Anchors of the tabs that have been scrolled past the header.
            val savedAnchors = remember { mutableStateMapOf<SharedMediaTab, Pair<Int, Int>>() }
            var pendingAnchor by remember { mutableStateOf<Pair<Int, Int>?>(null) }

            // The header is the first list item; every tab item is addressed
            // relative to it, so an anchor stays valid between tabs.
            LaunchedEffect(pendingAnchor) {
                val anchor = pendingAnchor ?: return@LaunchedEffect
                pendingAnchor = null
                listState.scrollToItem(ProfileMediaFirstItemIndex + anchor.first, anchor.second)
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(
                    start = horizontalPadding,
                    end = horizontalPadding,
                    top = 16.dp,
                    bottom = 24.dp
                )
            ) {
                item(key = "profile-header") {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (accentBrush != null) {
                                        Modifier
                                            .clip(RoundedCornerShape(24.dp))
                                            .background(accentBrush)
                                            .padding(16.dp)
                                    } else {
                                        Modifier
                                    }
                                ),
                            horizontalAlignment = if (isWide) {
                                Alignment.Start
                            } else Alignment.CenterHorizontally
                        ) {
                            Row(
                                modifier = Modifier
                                    .padding(bottom = 8.dp),
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                AvatarImage(
                                    modifier = Modifier.size(96.dp).then(if (accentBrush != null) {
                                        Modifier.border(
                                            width = 2.dp,
                                            brush = accentBrush,
                                            shape = avatarShape()
                                        )
                                    } else {
                                        Modifier
                                    }.then(
                                        // The same viewer opens for a group or
                                        // channel: its current photo is the one
                                        // page the provider exposes.
                                        Modifier.clickable { showAvatarViewer = true }
                                    )),
                                    avatar = avatar
                                )

                                AnimatedVisibility(isWide && !ownAccount) {
                                    ProfileScreenActions(
                                        kind = profileKind,
                                        role = if (isUserProfile) null else dialog?.role,
                                        phoneNumber = profile?.phoneNumber,
                                        isChannel = isChannel,
                                        isSubscribed = isSubscribed,
                                        isMembershipKnown = details?.isSubscribed != null ||
                                            dialog?.role != null,
                                        isUpdatingSubscription = isUpdatingSubscription,
                                        isMuted = isMuted,
                                        canBlock = isUserProfile &&
                                            details?.canBlock != false,
                                        isBlocked = details?.isBlocked == true,
                                        canManageContacts = isUserProfile &&
                                            details?.canManageContacts == true,
                                        isContact = details?.isContact == true,
                                        stretch = false,
                                        onEditContact = openContactEditor,
                                        onRemoveContact = { confirmRemoveContact = true },
                                        onMessage = {
                                            onMessage(
                                                if (isUserProfile) {
                                                    providerDialogId
                                                } else {
                                                    details?.discussionChatId ?: providerDialogId
                                                }
                                            )
                                        },
                                        onToggleSubscription = viewModel::toggleSubscription,
                                        onToggleMute = viewModel::toggleMute,
                                        onToggleBlock = viewModel::toggleBlock,
                                        onLeave = { confirmLeaveChat = true }
                                    )
                                }

                                AnimatedVisibility(isWide) {
                                    profile?.personalChannel?.let { channel ->
                                        PersonalChannelCard(
                                            channel = channel,
                                            onClick = { onOpenChat(channel.providerDialogId) },
                                            onPortrait = false
                                        )
                                    }
                                }
                            }

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ProviderLogoIcon(
                                    providerId = session?.providerId,
                                    size = 18.dp
                                )

                                Text(
                                    text = displayName,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center
                                )

                                if (
                                    profile?.isVerified == true ||
                                    (!isUserProfile && dialog?.isVerified == true)
                                ) {
                                    Icon(
                                        modifier = Modifier.size(22.dp),
                                        tint = MaterialTheme.colorScheme.primary,
                                        imageVector = verified_icon,
                                        contentDescription = "Verified"
                                    )
                                }

                                // A paid subscription is shown, never required:
                                // every feature this client offers stays
                                // available without it.
                                if (profile?.isPremium == true) {
                                    Icon(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                            )
                                            .padding(horizontal = 3.dp, vertical = 2.dp)
                                            .size(16.dp),
                                        imageVector = diamond_shine_icon,
                                        contentDescription = "Premium",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }

                                emojiStatusId?.let { emojiId ->
                                    // A status is a custom emoji of a pack;
                                    // opening it shows the pack the emoji
                                    // belongs to.
                                    EmojiStatusIcon(
                                        modifier = Modifier.clickable(enabled = session != null) {
                                            scope.launch {
                                                val setId = session
                                                    ?.loadCustomEmojiSetIds(listOf(emojiId))
                                                    ?.get(emojiId)

                                                if (setId != null) {
                                                    openedEmojiPackId = setId
                                                }
                                            }
                                        },
                                        emojiId = emojiId,
                                        session = session,
                                        size = 22.dp
                                    )
                                }
                            }

                            CompositionLocalProvider(
                                LocalContentColor provides MaterialTheme.colorScheme.secondary,
                                LocalTextStyle provides MaterialTheme.typography.bodyMedium
                            ) {
                                profile?.username?.takeIf { it.isNotBlank() }?.let { username ->
                                    Text("@${username.removePrefix("@")}")
                                }

                                // Only the own profile has a balance; buying
                                // stars and gifts happens elsewhere, so this is
                                // a read-only surface.
                                if (ownAccount && starBalance > 0) {
                                    Text("★ ${formatStarCount(starBalance)}")
                                }
                            }
                        }

                        AnimatedVisibility(!isWide && !ownAccount) {
                            ProfileScreenActions(
                                kind = profileKind,
                                role = if (isUserProfile) null else dialog?.role,
                                phoneNumber = profile?.phoneNumber,
                                isChannel = isChannel,
                                isSubscribed = isSubscribed,
                                isMembershipKnown = details?.isSubscribed != null ||
                                    dialog?.role != null,
                                isUpdatingSubscription = isUpdatingSubscription,
                                isMuted = isMuted,
                                canBlock = isUserProfile &&
                                    details?.canBlock != false,
                                isBlocked = details?.isBlocked == true,
                                canManageContacts = isUserProfile &&
                                    details?.canManageContacts == true,
                                isContact = details?.isContact == true,
                                stretch = true,
                                onEditContact = openContactEditor,
                                onRemoveContact = { confirmRemoveContact = true },
                                onMessage = {
                                    onMessage(
                                        if (isUserProfile) {
                                            providerDialogId
                                        } else {
                                            details?.discussionChatId ?: providerDialogId
                                        }
                                    )
                                },
                                onToggleSubscription = viewModel::toggleSubscription,
                                onToggleMute = viewModel::toggleMute,
                                onToggleBlock = viewModel::toggleBlock,
                                onLeave = { confirmLeaveChat = true }
                            )
                        }

                        ProfileScreenInfo(
                            profile = profile,
                            fallbackStatus = if (isUserProfile) null else dialog?.statusText
                        )

                        actionError?.let { message ->
                            Text(
                                modifier = Modifier.padding(top = 8.dp),
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        AnimatedVisibility(!isWide) {
                            profile?.personalChannel?.let { channel ->
                                PersonalChannelCard(
                                    channel = channel,
                                    onClick = { onOpenChat(channel.providerDialogId) },
                                    onPortrait = true
                                )
                            }
                        }

                        val tracks = profile?.tracks.orEmpty()

                        if (tracks.isNotEmpty()) {
                            TracksSection(
                                tracks = tracks,
                                session = session
                            )
                        }

                        val members = profile?.members.orEmpty()
                        val memberCount = profile?.memberCount ?: dialog?.memberCount
                        val isGroupOrChannel = dialog?.kind == DialogKind.Group ||
                            dialog?.kind == DialogKind.Channel

                        // A user profile has no member list; a group or channel
                        // always offers one, even when the preview payload did
                        // not carry a sample of its members.
                        if (!isUserProfile && isGroupOrChannel && onOpenMembers != null &&
                            (members.isNotEmpty() || (memberCount ?: 0) > 0)
                        ) {
                            MembersButton(
                                totalCount = memberCount,
                                onClick = onOpenMembers
                            )
                        }

                        val commonGroups = profile?.commonGroups.orEmpty()

                        if (commonGroups.isNotEmpty()) {
                            CommonGroupsSection(
                                groups = commonGroups,
                                onOpenGroup = { group ->
                                    onOpenChat(group.providerDialogId)
                                }
                            )
                        }
                    }
                }

                if (sharedMedia != null) {
					item(
						key = "shared-media-divider",
						contentType = "shared-media-divider"
					) {
						HorizontalDivider(
							modifier = Modifier.padding(top = 12.dp),
							color = MaterialTheme.colorScheme.surfaceContainer
						)
					}

                    // The tabs stay pinned to the top of the list while the
                    // rows of the selected tab scroll under them.
                    stickyHeader(key = "shared-media-tabs") {
                        ProfileSharedMediaTabs(
                            selected = sharedMedia.selectedTab,
                            onSelectTab = { tab ->
                                // Anchor only while the media area is on
                                // screen; above it the header position is the
                                // same for every tab. The first scrollable
                                // media item is read from the layout, because
                                // a pinned sticky header keeps its own index.
                                val firstMedia = listState.layoutInfo.visibleItemsInfo
                                    .firstOrNull { info ->
                                        info.index >= ProfileMediaFirstItemIndex
                                    }

                                if (firstMedia != null) {
                                    savedAnchors[sharedMedia.selectedTab] =
                                        (firstMedia.index - ProfileMediaFirstItemIndex) to
                                            firstMedia.offset.coerceAtLeast(0)

                                    pendingAnchor = savedAnchors[tab]
                                }

                                sharedMedia.select(tab)
                            }
                        )
                    }

                    profileSharedMediaItems(
                        controller = sharedMedia,
                        session = session,
                        contentWidth = contentWidth,
                        onOpenMessage = onOpenMessage
                    )
                }
            }
        }
    }

    if (showAvatarViewer) {
        ProfilePhotosViewer(
            userId = userId,
            session = session,
            fallbackAvatar = avatar,
            onFinished = { showAvatarViewer = false }
        )
    }

    val emojiPackId = openedEmojiPackId

    if (emojiPackId != null && session != null) {
        StickerSetDialog(
            target = StickerSetTarget.ById(emojiPackId),
            session = session,
            onDismiss = { openedEmojiPackId = null }
        )
    }

    if (showContactEditor) {
        AlertDialog(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            onDismissRequest = { showContactEditor = false },
            title = {
                Text(if (details?.isContact == true) "Edit contact" else "Add contact")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = contactFirstName,
                        onValueChange = { contactFirstName = it },
                        label = { Text("First name") },
                        singleLine = true
                    )

                    OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = contactLastName,
                        onValueChange = { contactLastName = it },
                        label = { Text("Last name") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        // Keep the dialog open when the name is rejected.
                        if (viewModel.saveContact(contactFirstName, contactLastName)) {
                            showContactEditor = false
                        }
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showContactEditor = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

/** The header and the sticky tab row come first; media rows follow them. */
private const val ProfileMediaFirstItemIndex = 2

@Composable
private fun MembersButton(
    totalCount: Int?,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)

        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .clickable(onClick = onClick),
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(16.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    modifier = Modifier.weight(1f),
                    text = "Members",
                    style = MaterialTheme.typography.titleMedium
                )

                if (totalCount != null) {
                    Text(
                        text = formatCount(totalCount),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }

                Icon(
                    imageVector = arrow_back_icon,
                    contentDescription = null,
                    modifier = Modifier
                        .size(18.dp)
                        .rotate(180f),
                    tint = MaterialTheme.colorScheme.secondary
                )
            }
        }
    }
}

internal fun formatCount(count: Int): String = formatStarCount(count.toLong())

private fun formatStarCount(count: Long): String {
    return count.toString()
        .reversed()
        .chunked(3)
        .joinToString(" ")
        .reversed()
}
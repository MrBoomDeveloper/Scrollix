package com.mrboomdev.scrollix.features.dialog

import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.ChatMessage
import com.mrboomdev.scrollix.data.model.ChatMessageThread
import com.mrboomdev.scrollix.data.model.MessageReactionInfo
import com.mrboomdev.scrollix.data.model.MessageReactionOption
import com.mrboomdev.scrollix.data.model.groupMessageAlbums
import com.mrboomdev.scrollix.data.provider.AccountSession
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.ReactionPreference
import com.mrboomdev.scrollix.data.storage.formatTime
import com.mrboomdev.scrollix.ui.components.AvatarImage
import com.mrboomdev.scrollix.ui.components.LoadingContent
import com.mrboomdev.scrollix.ui.icons.arrow_back_icon
import com.mrboomdev.scrollix.ui.icons.chat_bubble_icon
import com.mrboomdev.scrollix.ui.icons.mood_icon
import com.mrboomdev.scrollix.ui.icons.send_icon

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableStateMapOf

/**
 * The discussion of a channel post as a screen, matching the post comments of
 * Explore: the post on top, the comments under it, a reaction row on every
 * comment and the writer's profile one tap away. The modal thread dialog it
 * replaces could only read the discussion.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChannelCommentsScreen(
    accountId: String,
    providerDialogId: String,
    messageId: Long,
    onBack: () -> Unit,
    onOpenProfile: (userId: Long) -> Unit
) {
    val session = remember(accountId) {
        ApiManager.session(accountId) as? AccountSession
    }
    val settings by AppSettingsStore.state.collectAsState()
    val scope = rememberCoroutineScope()

    var post by remember(messageId) { mutableStateOf<ChatMessage?>(null) }
    var thread by remember(messageId) { mutableStateOf<ChatMessageThread?>(null) }
    var isLoading by remember(messageId) { mutableStateOf(true) }
    var error by remember(messageId) { mutableStateOf<String?>(null) }
    var input by remember(messageId) { mutableStateOf("") }
    var isSending by remember(messageId) { mutableStateOf(false) }

    // The provider returns album members as separate messages. Grouping them
    // keeps one row per album and gives the list unique keys.
    val commentRows = remember(thread?.messages) {
        thread?.messages.orEmpty()
            .groupMessageAlbums()
            .distinctBy { message -> message.rowId }
    }

    // Reactions are applied optimistically, so the tap answers at once.
    val reactions = remember(messageId) { mutableStateMapOf<Long, List<MessageReactionInfo>>() }

    fun reload() {
        val current = session ?: run {
            error = "Account session not found"
            isLoading = false
            return
        }

        scope.launch {
            isLoading = thread == null
            error = null

            post = current.loadMessage(providerDialogId, messageId).getOrNull()

            current.loadMessageThread(
                providerDialogId = providerDialogId,
                messageId = messageId
            ).onSuccess { loaded ->
                thread = loaded

                loaded.messages.forEach { message ->
                    reactions[message.messageId] = message.reactions
                }
            }.onFailure { failure ->
                error = failure.message ?: "Failed to load the comments"
            }

            isLoading = false
        }
    }

    LaunchedEffect(messageId, accountId) {
        reload()
    }

    fun react(message: ChatMessage, option: MessageReactionOption) {
        val current = session ?: return

        val existing = reactions[message.messageId].orEmpty()
        val chosen = existing.any { reaction ->
            reaction.isChosen && reaction.matches(option)
        }

        reactions[message.messageId] = existing.toggled(option, added = !chosen)

        // Comments live in the discussion chat, so the reaction has to be
        // addressed there; using the channel id never reached them.
        val reactionChatId = thread?.chatId ?: providerDialogId

        scope.launch {
            val result = if (chosen) {
                current.removeMessageReaction(
                    providerDialogId = reactionChatId,
                    messageId = message.messageId,
                    emoji = option.emoji,
                    customEmojiId = option.customEmojiId
                )
            } else {
                current.addMessageReaction(
                    providerDialogId = reactionChatId,
                    messageId = message.messageId,
                    emoji = option.emoji,
                    customEmojiId = option.customEmojiId
                )
            }

            result.onFailure {
                reactions[message.messageId] = existing
                error = it.message ?: "Failed to update the reaction"
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Comments") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = arrow_back_icon,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .padding(contentPadding)
                .fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when {
                    isLoading && thread == null -> Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        LoadingContent(
                            modifier = Modifier.fillMaxWidth(),
                            text = "Loading comments…"
                        )
                    }

                    thread == null -> Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            modifier = Modifier.size(40.dp),
                            imageVector = chat_bubble_icon,
                            tint = MaterialTheme.colorScheme.secondary,
                            contentDescription = null
                        )

                        Text(
                            text = error ?: "Comments unavailable",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )

                        TextButton(onClick = ::reload) {
                            Text("Try again")
                        }
                    }

                    else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                        post?.let { root ->
                            item(key = "post") {
                                PostHeader(
                                    message = root,
                                    onOpenProfile = onOpenProfile
                                )
                            }
                        }

                        item(key = "divider") {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer
                            )
                        }

                        if (thread?.messages.isNullOrEmpty()) {
                            item(key = "empty") {
                                Text(
                                    modifier = Modifier.padding(16.dp),
                                    color = MaterialTheme.colorScheme.secondary,
                                    text = "No comments yet."
                                )
                            }
                        }

                        items(
                            items = commentRows,
                            key = ChatMessage::rowId
                        ) { message ->
                            CommentMessageRow(
                                message = message,
                                reactions = reactions[message.messageId]
                                    ?: message.reactions,
                                quickReactions = settings.reactionBar,
                                onOpenProfile = onOpenProfile,
                                onReact = { option -> react(message, option) }
                            )
                        }
                    }
                }
            }

            error?.let { message ->
                if (thread != null) {
                    Text(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    modifier = Modifier.weight(1f),
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("Write a comment…") },
                    maxLines = 4,
                    enabled = !isSending
                )

                IconButton(
                    enabled = input.isNotBlank() && !isSending && session != null,
                    onClick = {
                        val current = session ?: return@IconButton
                        val text = input.trim()
                        if (text.isEmpty()) return@IconButton

                        val targetChat = thread?.chatId ?: providerDialogId

                        scope.launch {
                            isSending = true
                            error = null

                            current.sendMessageToThread(
                                threadChatId = targetChat,
                                // The discussion chat roots comments under its
                                // own message id, which is not the channel
                                // post's id.
                                rootMessageId = thread?.messageThreadId
                                    ?.takeIf { it != 0L }
                                    ?: messageId,
                                text = text
                            ).onSuccess {
                                input = ""
                                reload()
                            }.onFailure { failure ->
                                error = failure.message ?: "Failed to send the comment"
                            }

                            isSending = false
                        }
                    }
                ) {
                    if (isSending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = send_icon,
                            contentDescription = "Send comment"
                        )
                    }
                }
            }
        }
    }
}

/** The channel post above its discussion. */
@Composable
private fun PostHeader(
    message: ChatMessage,
    onOpenProfile: (Long) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AvatarImage(
                modifier = Modifier.size(28.dp),
                avatar = message.senderAvatar
                    ?: Avatar.fromName(message.senderName ?: "Channel")
            )

            Text(
                modifier = Modifier.clickable(
                    onClickLabel = "Open profile",
                    onClick = { onOpenProfile(message.senderId) }
                ),
                fontWeight = FontWeight.Bold,
                text = message.senderName ?: "Channel"
            )
        }

        if (message.text.isNotBlank()) {
            Text(
                text = message.text,
                style = MaterialTheme.typography.bodyLarge
            )
        }
    }
}

@Composable
private fun CommentMessageRow(
    message: ChatMessage,
    reactions: List<MessageReactionInfo>,
    quickReactions: List<ReactionPreference>,
    onOpenProfile: (Long) -> Unit,
    onReact: (MessageReactionOption) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AvatarImage(
                modifier = Modifier
                    .size(28.dp)
                    .clickable(
                        onClickLabel = "Open profile",
                        onClick = { onOpenProfile(message.senderId) }
                    ),
                avatar = message.senderAvatar
                    ?: Avatar.fromName(message.senderName ?: "Unknown")
            )

            Text(
                modifier = Modifier.clickable(
                    onClickLabel = "Open profile",
                    onClick = { onOpenProfile(message.senderId) }
                ),
                fontWeight = FontWeight.Bold,
                text = message.senderName ?: "Unknown"
            )

            if (message.timestamp > 0) {
                Text(
                    color = MaterialTheme.colorScheme.secondary,
                    style = MaterialTheme.typography.labelSmall,
                    text = formatTime(message.timestamp)
                )
            }
        }

        Text(
            modifier = Modifier.padding(start = 36.dp),
            text = message.text.ifBlank {
                message.media?.fileName ?: "Attachment"
            }
        )

        Row(
            modifier = Modifier
                .padding(start = 36.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            reactions.forEach { reaction ->
                ReactionChip(
                    reaction = reaction,
                    onClick = {
                        onReact(
                            MessageReactionOption(
                                emoji = reaction.emoji,
                                customEmojiId = reaction.customEmojiId
                            )
                        )
                    }
                )
            }

            if (quickReactions.isNotEmpty()) {
                var menuOpen by remember { mutableStateOf(false) }

                Box {
                    IconButton(
                        modifier = Modifier.size(24.dp),
                        onClick = { menuOpen = true }
                    ) {
                        Icon(
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.secondary,
                            imageVector = mood_icon,
                            contentDescription = "React"
                        )
                    }

                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false }
                    ) {
                        quickReactions.forEach { preference ->
                            DropdownMenuItem(
                                text = { Text(preference.emoji.ifBlank { "Custom emoji" }) },
                                onClick = {
                                    menuOpen = false
                                    onReact(
                                        MessageReactionOption(
                                            emoji = preference.emoji,
                                            customEmojiId = preference.customEmojiId
                                        )
                                    )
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
private fun ReactionChip(
    reaction: MessageReactionInfo,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.padding(top = 2.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (reaction.isChosen) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                style = MaterialTheme.typography.labelMedium,
                text = if (reaction.emoji.isBlank()) "❤" else reaction.emoji
            )

            Text(
                style = MaterialTheme.typography.labelSmall,
                color = if (reaction.isChosen) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.secondary
                },
                text = reaction.count.toString()
            )
        }
    }
}

private fun MessageReactionInfo.matches(option: MessageReactionOption): Boolean =
    if (option.customEmojiId != null) {
        customEmojiId == option.customEmojiId
    } else {
        customEmojiId == null && emoji == option.emoji
    }

/** Adds or removes one reaction locally, keeping the chosen flag of the rest. */
private fun List<MessageReactionInfo>.toggled(
    option: MessageReactionOption,
    added: Boolean
): List<MessageReactionInfo> {
    val index = indexOfFirst { reaction -> reaction.matches(option) }

    if (!added) {
        if (index < 0) return this

        val current = this[index]
        val count = current.count - 1

        if (count <= 0) {
            return filterIndexed { itemIndex, _ -> itemIndex != index }
        }

        return mapIndexed { itemIndex, reaction ->
            if (itemIndex == index) {
                reaction.copy(count = count, isChosen = false)
            } else {
                reaction
            }
        }
    }

    if (index < 0) {
        return this + MessageReactionInfo(
            emoji = option.emoji,
            customEmojiId = option.customEmojiId,
            count = 1,
            isChosen = true
        )
    }

    return mapIndexed { itemIndex, reaction ->
        if (itemIndex == index) {
            reaction.copy(count = reaction.count + 1, isChosen = true)
        } else {
            reaction
        }
    }
}

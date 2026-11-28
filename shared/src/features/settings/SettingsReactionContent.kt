package com.mrboomdev.scrollix.features.settings

import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.emoji.EmojiCatalog
import com.mrboomdev.scrollix.data.model.MessageReactionInfo
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.DefaultReactionBar
import com.mrboomdev.scrollix.data.storage.ReactionCatalogEmojis
import com.mrboomdev.scrollix.data.storage.ReactionPreference
import com.mrboomdev.scrollix.features.dialog.message.ReactionGlyph
import com.mrboomdev.scrollix.ui.components.AppModal
import com.mrboomdev.scrollix.ui.components.EmojiPicker
import com.mrboomdev.scrollix.ui.components.ReorderDialog
import com.mrboomdev.scrollix.ui.components.ReorderItem
import com.mrboomdev.scrollix.ui.icons.push_pin_icon
import com.mrboomdev.scrollix.ui.icons.touch_app_icon

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** System reactions offered as a picker in settings. */
internal val ReactionCatalog = ReactionCatalogEmojis

/**
 * The reaction bar is one client-side list: system emoji and custom emoji from
 * packs, in any order. There is no server-side preference behind it, so the
 * whole editor reads and writes [AppSettings.reactionBar].
 */
@Composable
internal fun ReactionBarEditor() {
    val settings by AppSettingsStore.state.collectAsState()
    val accountState by ApiManager.accountState.collectAsState()
    val accountId = accountState.activeAccountId ?: accountState.accounts.firstOrNull()?.id
    val session = remember(accountId) { accountId?.let { id -> ApiManager.session(id) } }

    var systemPickerOpen by remember { mutableStateOf(false) }
    var customPickerOpen by remember { mutableStateOf(false) }
    var reorderOpen by remember { mutableStateOf(false) }

    SettingsSectionTitle(icon = push_pin_icon, title = "Reaction bar")

    Text(
        text = "Reactions shown above a message's action menu, in this order. " +
            "The first five are shown directly; the rest stay in the full picker. " +
            "Custom emoji from your packs can be mixed in.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        settings.reactionBar.forEach { preference ->
            OutlinedButton(
                onClick = {
                    AppSettingsStore.update { current ->
                        current.copy(
                            reactionBar = current.reactionBar.filterNot { entry ->
                                entry.key == preference.key
                            }
                        )
                    }
                }
            ) {
                ReactionPreferenceGlyph(preference = preference, session = session)
                Text("  ✕", color = MaterialTheme.colorScheme.secondary)
            }
        }
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(onClick = { systemPickerOpen = true }) {
            Text("Add emoji")
        }

        Button(
            enabled = session != null,
            onClick = { customPickerOpen = true }
        ) {
            Text("Add custom")
        }

        TextButton(onClick = { reorderOpen = true }) {
            Text("Reorder")
        }

        if (settings.reactionBar.map { it.key } != DefaultReactionBar.map { it.key }) {
            TextButton(
                onClick = {
                    AppSettingsStore.update { it.copy(reactionBar = DefaultReactionBar) }
                }
            ) {
                Text("Reset")
            }
        }
    }

    if (systemPickerOpen) {
        ReactionCatalogDialog(
            selected = settings.reactionBar.mapTo(mutableSetOf()) { it.key },
            onToggle = { emoji ->
                AppSettingsStore.update { current ->
                    val key = ReactionPreference(emoji = emoji).key

                    current.copy(
                        reactionBar = if (current.reactionBar.any { it.key == key }) {
                            current.reactionBar.filterNot { it.key == key }
                        } else {
                            current.reactionBar + ReactionPreference(emoji = emoji)
                        }
                    )
                }
            },
            onDismiss = { systemPickerOpen = false }
        )
    }

    if (customPickerOpen && session != null) {
        AppModal(
            title = "Add custom reaction",
            onDismissRequest = { customPickerOpen = false }
        ) {
            EmojiPicker(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp),
                session = session,
                onEmojiSelected = { emoji ->
                    AppSettingsStore.update { current ->
                        current.copy(reactionBar = current.reactionBar + ReactionPreference(emoji))
                    }
                    customPickerOpen = false
                },
                onCustomEmojiSelected = { emojiId, fallback ->
                    AppSettingsStore.update { current ->
                        current.copy(
                            reactionBar = current.reactionBar + ReactionPreference(
                                emoji = fallback,
                                customEmojiId = emojiId
                            )
                        )
                    }
                    customPickerOpen = false
                },
                onStickerSelected = { customPickerOpen = false },
                onAnimationSelected = { customPickerOpen = false }
            )
        }
    }

    if (reorderOpen) {
        ReorderDialog(
            title = "Reorder reactions",
            items = settings.reactionBar.map { preference ->
                ReorderItem(
                    key = preference.key,
                    title = preference.emoji.ifBlank { "Custom emoji" }
                )
            },
            onDismiss = { reorderOpen = false },
            onConfirm = { order ->
                val byKey = settings.reactionBar.associateBy { preference -> preference.key }

                AppSettingsStore.update { current ->
                    current.copy(
                        reactionBar = order.mapNotNull { key -> byKey[key] }
                    )
                }

                reorderOpen = false
            }
        )
    }
}

/** A system reaction grid; tapping an entry adds or removes it from the bar. */
@Composable
internal fun ReactionCatalogDialog(
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        onDismissRequest = onDismiss,
        title = { Text("System reactions") },
        text = {
            LazyVerticalGrid(
                modifier = Modifier.height(360.dp),
                columns = GridCells.Adaptive(40.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(ReactionCatalog) { emoji ->
                    val isSelected = ReactionPreference(emoji).key in selected

                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(
                                if (isSelected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
                                } else {
                                    Color.Transparent
                                }
                            )
                            .clickable { onToggle(emoji) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(text = emoji, fontSize = 20.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}

@Composable
internal fun DoubleTapReactionEditor() {
    val settings by AppSettingsStore.state.collectAsState()
    val accountState by ApiManager.accountState.collectAsState()
    val accountId = accountState.activeAccountId ?: accountState.accounts.firstOrNull()?.id
    val session = remember(accountId) { accountId?.let { id -> ApiManager.session(id) } }
    var customPickerOpen by remember { mutableStateOf(false) }

    SettingsSectionTitle(icon = touch_app_icon, title = "Double-tap reaction")

    Text(
        text = "Sent when a message is double-tapped. Without an explicit choice " +
            "the first reaction of the bar is used. When the chosen reaction is not " +
            "available in a chat, the first available fallback below is sent instead.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )

    val current = settings.doubleTapReaction
    val shown = current ?: settings.reactionBar.firstOrNull()

    Text(
        text = shown?.emoji?.ifBlank { "Custom emoji" } ?: "Default",
        style = MaterialTheme.typography.titleMedium
    )

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        settings.reactionBar.forEach { preference ->
            val selected = current?.key == preference.key

            OutlinedButton(
                onClick = {
                    AppSettingsStore.update { it.copy(doubleTapReaction = preference) }
                }
            ) {
                ReactionPreferenceGlyph(
                    preference = preference,
                    session = session,
                    tint = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
            }
        }

        if (current != null) {
            TextButton(
                onClick = {
                    AppSettingsStore.update { it.copy(doubleTapReaction = null) }
                }
            ) {
                Text("First of the bar")
            }
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { customPickerOpen = true }, enabled = session != null) {
            Text("Add custom reaction")
        }
    }

    Text(
        modifier = Modifier.fillMaxWidth(),
        text = "Fallbacks",
        style = MaterialTheme.typography.titleSmall
    )

    Text(
        text = "Tried in this order when the chosen reaction is not available.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        ReactionCatalog.forEach { emoji ->
            val selected = emoji in settings.doubleTapFallbacks

            OutlinedButton(
                onClick = {
                    AppSettingsStore.update { settingsNow ->
                        val updated = if (emoji in settingsNow.doubleTapFallbacks) {
                            settingsNow.doubleTapFallbacks - emoji
                        } else {
                            settingsNow.doubleTapFallbacks + emoji
                        }

                        // Keep at least one fallback so a double tap always sends.
                        if (updated.isEmpty()) settingsNow else {
                            settingsNow.copy(doubleTapFallbacks = updated)
                        }
                    }
                }
            ) {
                Text(
                    text = emoji,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
            }
        }
    }

    if (customPickerOpen && session != null) {
        AppModal(
            title = "Double-tap reaction",
            onDismissRequest = { customPickerOpen = false }
        ) {
            EmojiPicker(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp),
                session = session,
                onEmojiSelected = { emoji ->
                    val preference = ReactionPreference(emoji)

                    AppSettingsStore.update { current ->
                        current.copy(
                            reactionBar = current.reactionBar + preference,
                            doubleTapReaction = preference
                        )
                    }

                    customPickerOpen = false
                },
                onCustomEmojiSelected = { emojiId, fallback ->
                    val preference = ReactionPreference(
                        emoji = fallback,
                        customEmojiId = emojiId
                    )

                    AppSettingsStore.update { current ->
                        current.copy(
                            reactionBar = current.reactionBar + preference,
                            doubleTapReaction = preference
                        )
                    }

                    customPickerOpen = false
                },
                onStickerSelected = { customPickerOpen = false },
                onAnimationSelected = { customPickerOpen = false }
            )
        }
    }
}

/** The tabs offered as the chat list's default tab. */
internal val HomeTabOptions = listOf(
    "all" to "All",
    "direct" to "DM",
    "groups" to "Groups",
    "channels" to "Channels",
    "bots" to "Bots"
)

/**
 * Hides system emoji from the picker. This is a local preference: nothing is
 * written to the provider.
 */
@Composable
internal fun SystemEmojiDialog(
    disabled: Set<String>,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        onDismissRequest = onDismiss,
        title = { Text("System emoji") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Tap an emoji to hide it from the picker.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )

                LazyVerticalGrid(
                    modifier = Modifier.height(360.dp),
                    columns = GridCells.Adaptive(40.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    EmojiCatalog.forEach { category ->
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                modifier = Modifier.padding(top = 6.dp),
                                text = category.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }

                        items(category.emojis) { emoji ->
                            val isDisabled = emoji in disabled

                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        if (isDisabled) {
                                            MaterialTheme.colorScheme.surfaceContainerHigh
                                        } else {
                                            Color.Transparent
                                        }
                                    )
                                    .clickable { onToggle(emoji) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = emoji,
                                    fontSize = 20.sp,
                                    modifier = Modifier.alpha(if (isDisabled) 0.3f else 1f)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}

/** Draws one reaction of the bar, including an animated custom emoji. */
@Composable
private fun ReactionPreferenceGlyph(
    preference: ReactionPreference,
    session: com.mrboomdev.scrollix.data.provider.AccountSession?,
    tint: Color = MaterialTheme.colorScheme.onSurface
) {
    val customEmojiId = preference.customEmojiId

    if (customEmojiId != null) {
        ReactionGlyph(
            reaction = MessageReactionInfo(
                emoji = preference.emoji,
                count = 0,
                customEmojiId = customEmojiId
            ),
            data = emptyMap(),
            color = tint,
            session = session
        )
    } else {
        Text(
            text = preference.emoji,
            fontSize = 18.sp,
            color = tint
        )
    }
}

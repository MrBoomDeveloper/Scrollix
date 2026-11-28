package com.mrboomdev.scrollix.features.settings

import com.mrboomdev.scrollix.data.emoji.EmojiCatalog
import com.mrboomdev.scrollix.data.storage.AppSettingsStore

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mrboomdev.scrollix.ui.icons.push_pin_icon
import com.mrboomdev.scrollix.ui.icons.touch_app_icon

/**
 * The reaction bar is one client-side list; the settings row only shows a
 * preview and opens the full screen where it is edited.
 */
@Composable
internal fun ReactionBarEditor(onOpen: () -> Unit) {
    val settings by AppSettingsStore.state.collectAsState()
    val packs = rememberReactionPacks()

    SettingsSectionTitle(icon = push_pin_icon, title = "Reaction bar")

    Text(
        text = "Reactions shown above a message's action menu, in this order. " +
            "The first five are shown directly; the rest stay in the full picker. " +
            "Custom emoji from your packs can be mixed in.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )

    if (settings.reactionBar.isEmpty()) {
        Text(
            text = "No reactions yet.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.secondary
        )
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            settings.reactionBar.take(10).forEach { preference ->
                ReactionPreferenceGlyph(preference = preference, packs = packs)
            }

            if (settings.reactionBar.size > 10) {
                Text(
                    text = "+${settings.reactionBar.size - 10}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }
    }

    SettingsNavRow(
        icon = push_pin_icon,
        title = "Choose reactions",
        subtitle = "${settings.reactionBar.size} in the bar",
        selected = false,
        onClick = onOpen
    )
}

/**
 * The double-tap reaction has its own screen; nothing is edited on the section
 * itself.
 */
@Composable
internal fun DoubleTapReactionEditor(onOpen: () -> Unit) {
    val settings by AppSettingsStore.state.collectAsState()
    val packs = rememberReactionPacks()

    SettingsSectionTitle(icon = touch_app_icon, title = "Double-tap reaction")

    Text(
        text = "Sent when a message is double-tapped. Without an explicit choice " +
            "the first reaction of the bar is used. When the chosen reaction is " +
            "not available in a chat, the first available fallback is sent instead.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )

    val shown = settings.doubleTapReaction ?: settings.reactionBar.firstOrNull()

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (shown != null) {
            ReactionPreferenceGlyph(preference = shown, packs = packs)
        }

        Column {
            Text(
                text = shown?.emoji?.ifBlank { "Custom emoji" }
                    ?: "Every reaction unavailable",
                style = MaterialTheme.typography.titleMedium
            )

            Text(
                text = if (settings.doubleTapReaction == null) {
                    "First reaction of the bar"
                } else {
                    "Chosen reaction"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )
        }
    }

    Text(
        text = "Fallbacks: " + settings.doubleTapFallbacks.joinToString(" "),
        style = MaterialTheme.typography.bodyMedium
    )

    SettingsNavRow(
        icon = touch_app_icon,
        title = "Choose double-tap reaction",
        subtitle = "Reaction and fallbacks",
        selected = false,
        onClick = onOpen
    )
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
internal fun SystemEmojiScreen() {
    val settings by AppSettingsStore.state.collectAsState()

    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            text = "Tap an emoji to hide it from the picker.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )

        LazyVerticalGrid(
            modifier = Modifier.fillMaxWidth().weight(1f),
            columns = GridCells.Adaptive(44.dp),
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
                    val isDisabled = emoji in settings.disabledEmojis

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
                            .clickable {
                                AppSettingsStore.update { current ->
                                    val disabled = if (emoji in current.disabledEmojis) {
                                        current.disabledEmojis - emoji
                                    } else {
                                        current.disabledEmojis + emoji
                                    }

                                    current.copy(disabledEmojis = disabled)
                                }
                            },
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
}

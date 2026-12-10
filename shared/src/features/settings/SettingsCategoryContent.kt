package com.mrboomdev.scrollix.features.settings

import com.mrboomdev.scrollix.data.storage.AppSettings
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.ui.icons.account_circle_icon
import com.mrboomdev.scrollix.ui.icons.bug_report_icon
import com.mrboomdev.scrollix.ui.icons.chat_bubble_icon
import com.mrboomdev.scrollix.ui.icons.gif_box_icon
import com.mrboomdev.scrollix.ui.icons.history_icon
import com.mrboomdev.scrollix.ui.icons.home_icon
import com.mrboomdev.scrollix.ui.icons.image_icon
import com.mrboomdev.scrollix.ui.icons.merge_icon
import com.mrboomdev.scrollix.ui.icons.mood_icon
import com.mrboomdev.scrollix.ui.icons.palette_icon
import com.mrboomdev.scrollix.ui.icons.tab_icon
import com.mrboomdev.scrollix.ui.icons.videocam_icon
import com.mrboomdev.scrollix.ui.icons.view_list_icon

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.delay
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.time.Duration.Companion.milliseconds

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsCategoryContent(
    modifier: Modifier = Modifier,
    category: SettingsCategory,
    settings: AppSettings,
    onOpenScreen: (SettingsSubScreen) -> Unit,
    onOpenDiagnostics: () -> Unit,
    highlightTitle: String? = null,
    onHighlightDismiss: () -> Unit = {}
) {
    val scrollState = rememberScrollState()
    val rowOffsets = remember { mutableMapOf<String, Int>() }

    // A search result opens this section with the row title it matched. Rows
    // register their offset while composing, so the section scrolls to that
    // row and tints it briefly instead of dropping the user at the top.
    LaunchedEffect(category, highlightTitle) {
        if (highlightTitle == null) return@LaunchedEffect

        withFrameNanos { }

        val offset = rowOffsets.entries
            .filter { (title, _) -> title.matchesSettingsQuery(highlightTitle) }
            .maxByOrNull { (title, _) -> title.length }
            ?.value

        if (offset != null) {
            scrollState.animateScrollTo((offset - 24).coerceAtLeast(0))
        }

        delay(2_500L.milliseconds)
        onHighlightDismiss()
    }

    CompositionLocalProvider(
        LocalSettingsHighlightTitle provides highlightTitle,
        LocalSettingsRowOffsets provides rowOffsets
    ) {
    Column(
        modifier = modifier.verticalScroll(scrollState),
        // Rows used to butt against each other, which made section titles touch
        // progress bars and cache chips. One rhythm keeps every settings page
        // readable without each row inventing its own padding.
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        LargeFlexibleTopAppBar(
            // The hosting screen already pads the whole route out of the
            // system bars; letting the app bar add them again would double the
            // gap and leave the back row above the status bar.
            windowInsets = WindowInsets(0, 0, 0, 0),
            title = {
                Text(category.title)
            }
        )

        when (category) {
            SettingsCategory.ChatList -> {
                // The preview and the change/reset actions live on their own
                // screen, which keeps this section a plain list.
                SettingsNavRow(
                    icon = image_icon,
                    title = "Chat wallpaper",
                    subtitle = if (settings.hasCustomWallpaper) {
                        "Custom image"
                    } else {
                        "Default image"
                    },
                    selected = false,
                    onClick = { onOpenScreen(SettingsSubScreen.Wallpaper) }
                )

                SettingsNavRow(
                    icon = account_circle_icon,
                    title = "Avatar shape",
                    subtitle = "${settings.avatarCornerPercent}% corner rounding",
                    selected = false,
                    onClick = { onOpenScreen(SettingsSubScreen.AvatarShape) }
                )

                SettingsNavRow(
                    icon = palette_icon,
                    title = "Accent color",
                    subtitle = settings.accentColor.label,
                    selected = false,
                    onClick = { onOpenScreen(SettingsSubScreen.AccentColor) }
                )

                SettingsNavRow(
                    icon = gif_box_icon,
                    title = "Sticker size",
                    subtitle = "${(settings.stickerScale * 100).toInt()}% of the default size",
                    selected = false,
                    onClick = { onOpenScreen(SettingsSubScreen.StickerSize) }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)

                SettingsSwitch(
                    icon = tab_icon,
                    title = "Show the \"All\" tab",
                    description = "Add a chip that displays every chat at once.",
                    checked = settings.showAllChatsTab,
                    onCheckedChange = { value ->
                        AppSettingsStore.update { it.copy(showAllChatsTab = value) }
                    }
                )

                SettingsSwitch(
                    icon = view_list_icon,
                    title = "Single row filters",
                    description = "Lay out folder chips in one scrollable row.",
                    checked = settings.singleRowFilters,
                    onCheckedChange = { value ->
                        AppSettingsStore.update { it.copy(singleRowFilters = value) }
                    }
                )

                SettingsSwitch(
                    icon = chat_bubble_icon,
                    title = "Large chat rows",
                    description = "Show the last message on two lines and draw " +
                        "a slightly larger avatar in the chat list.",
                    checked = settings.largeChatRows,
                    onCheckedChange = { value ->
                        AppSettingsStore.update { it.copy(largeChatRows = value) }
                    }
                )

                SettingsSwitch(
                    icon = merge_icon,
                    title = "Merge duplicate chats",
                    description = "Show the same chat from several accounts as one " +
                        "row with all account avatars and pick the account on tap.",
                    checked = settings.mergeDuplicateDialogs,
                    onCheckedChange = { value ->
                        AppSettingsStore.update { it.copy(mergeDuplicateDialogs = value) }
                    }
                )

                SettingsNavRow(
                    icon = merge_icon,
                    title = "Reorder sticker packs",
                    subtitle = "Order packs of every account in one list",
                    selected = false,
                    onClick = { onOpenScreen(SettingsSubScreen.StickerPacks) }
                )

                SettingsNavRow(
                    icon = mood_icon,
                    title = "Reorder emoji packs",
                    subtitle = "Order packs of every account in one list",
                    selected = false,
                    onClick = { onOpenScreen(SettingsSubScreen.EmojiPacks) }
                )

                SettingsNavRow(
                    icon = videocam_icon,
                    title = "Circle video message camera",
                    subtitle = settings.circleVideoCamera.label,
                    selected = false,
                    onClick = { onOpenScreen(SettingsSubScreen.CircleCamera) }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)

                SettingsSwitch(
                    icon = history_icon,
                    title = "Recent emoji and stickers",
                    description = "Show recently used emoji and stickers at the top of the picker.",
                    checked = settings.showRecentStickersAndEmojis,
                    onCheckedChange = { value ->
                        AppSettingsStore.update {
                            it.copy(showRecentStickersAndEmojis = value)
                        }
                    }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)

                SettingsSwitch(
                    icon = mood_icon,
                    title = "System emoji",
                    description = "Show the standard emoji categories in the picker.",
                    checked = settings.showSystemEmojis,
                    onCheckedChange = { value ->
                        AppSettingsStore.update { it.copy(showSystemEmojis = value) }
                    }
                )

                SettingsNavRow(
                    icon = mood_icon,
                    title = "Choose emoji",
                    subtitle = if (settings.disabledEmojis.isEmpty()) {
                        "Hide emoji from the picker"
                    } else {
                        "${settings.disabledEmojis.size} hidden"
                    },
                    selected = false,
                    onClick = {
                        if (settings.showSystemEmojis) {
                            onOpenScreen(SettingsSubScreen.SystemEmoji)
                        }
                    }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)

                ReactionBarEditor(
                    onOpen = { onOpenScreen(SettingsSubScreen.ReactionBar) }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)

                DoubleTapReactionEditor(
                    onOpen = { onOpenScreen(SettingsSubScreen.DoubleTapReaction) }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)

                SettingsSectionTitle(icon = home_icon, title = "Default home tab")

                Text(
                    text = "The tab selected when the chat list opens.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HomeTabOptions.forEach { (key, label) ->
                        if (settings.defaultHomeTab == key) {
                            Button(onClick = {}) {
                                Text(label)
                            }
                        } else {
                            TextButton(
                                onClick = {
                                    AppSettingsStore.update { current ->
                                        current.copy(defaultHomeTab = key)
                                    }
                                }
                            ) {
                                Text(label)
                            }
                        }
                    }
                }
            }

            SettingsCategory.Backup -> SettingsBackupContent()

            SettingsCategory.Data -> SettingsDataUsageContent()

            SettingsCategory.Notifications -> SettingsBackgroundContent()

            SettingsCategory.Storage -> SettingsStorageContent()

            SettingsCategory.Diagnostics -> {
                Text(
                    text = "Scrollix records recent warnings and errors in memory so a bug " +
                        "report can include them. Nothing is uploaded automatically.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary
                )

                SettingsSwitch(
                    icon = bug_report_icon,
                    title = "Save crash reports",
                    description = "When Scrollix crashes, a report with the last log lines " +
                        "is saved on this device. Nothing is uploaded automatically.",
                    checked = settings.crashReportsEnabled,
                    onCheckedChange = { enabled ->
                        AppSettingsStore.update { current ->
                            current.copy(crashReportsEnabled = enabled)
                        }
                    }
                )

                Button(onClick = onOpenDiagnostics) {
                    Text("Open diagnostics")
                }

                Text(
                    text = "The log is kept in memory and a rotating copy is saved " +
                        "on this device. Nothing is uploaded automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            SettingsCategory.About -> SettingsAboutContent()
        }
    }
    }
}

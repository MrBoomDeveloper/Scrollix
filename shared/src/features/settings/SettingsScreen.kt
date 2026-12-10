package com.mrboomdev.scrollix.features.settings

import com.mrboomdev.scrollix.data.model.NotificationScope
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.storage.readFileBytes
import com.mrboomdev.scrollix.isDesktopPlatform
import com.mrboomdev.scrollix.isTwoPaneLayout
import com.mrboomdev.scrollix.platform.PlatformBackHandler
import com.mrboomdev.scrollix.platform.files.rememberFilePicker
import com.mrboomdev.scrollix.ui.icons.arrow_back_icon
import com.mrboomdev.scrollix.ui.icons.data_usage_icon
import com.mrboomdev.scrollix.ui.icons.backup_icon
import com.mrboomdev.scrollix.ui.icons.bug_report_icon
import com.mrboomdev.scrollix.ui.icons.campaign_icon
import com.mrboomdev.scrollix.ui.icons.chat_bubble_icon
import com.mrboomdev.scrollix.ui.icons.close_icon
import com.mrboomdev.scrollix.ui.icons.devices_icon
import com.mrboomdev.scrollix.ui.icons.visibility_icon
import com.mrboomdev.scrollix.ui.icons.group_icon
import com.mrboomdev.scrollix.ui.icons.info_icon
import com.mrboomdev.scrollix.ui.icons.notifications_icon
import com.mrboomdev.scrollix.ui.icons.search_icon
import com.mrboomdev.scrollix.ui.icons.storage_icon

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults.verticalAlignment
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mrboomdev.scrollix.ui.icons.palette_icon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A settings section. [keywords] name things the section owns that its title
 * does not say, so a category-level hit still works for a broad word.
 */
internal enum class SettingsCategory(
    val title: String,
    val description: String,
    val keywords: List<String>
) {
    ChatList(
        "Appearance",
        "How app feels",
        listOf(
            "wallpaper", "filters", "tabs", "merge duplicate chats",
            "sticker packs", "emoji packs", "recent emoji", "system emoji",
            "quick reactions"
        )
    ),
    Data(
        "Data and network",
        "Traffic on this device and data saver",
        listOf(
            "data saver", "traffic", "auto-play", "compression", "network",
            "nsfw", "adult", "explore", "blur"
        )
    ),
    Notifications(
        "Notifications",
        "Background alerts and startup",
        listOf("background", "notifications", "autostart", "battery", "service")
    ),
    Storage(
        "Storage",
        "Cached data and disk usage",
        listOf("cache", "media cache limit", "clear cache", "keep media", "disk usage")
    ),
    Backup(
        "Backup",
        "Export or import your settings",
        listOf("export", "import", "restore", "settings file")
    ),
    // Sessions, privacy, notifications and per-account data live on the
    // account's own management screen (Accounts → Manage), not here.
    About(
        "About",
        "Application information",
        listOf("version", "licenses", "source code", "github", "edition")
    ),
    Diagnostics(
        "Diagnostics",
        "Debug log and environment details",
        listOf("log", "crash reports", "protocol dumps", "errors", "environment")
    )
}

/**
 * One searchable setting inside a section. The index covers every row of every
 * section, including rows of screens that have not been opened in this session,
 * so the search field can find a single switch instead of only its section.
 */
internal data class SettingsEntry(
    val category: SettingsCategory,
    val title: String,
    val keywords: List<String> = emptyList(),
    /** The row only exists on desktop; Android must not offer it. */
    val desktopOnly: Boolean = false,
    /** The row only exists on Android; desktop must not offer it. */
    val androidOnly: Boolean = false
) {
    fun isAvailable(desktop: Boolean): Boolean {
        return when {
            desktopOnly -> desktop
            androidOnly -> !desktop
            else -> true
        }
    }
}

internal val SettingsEntries: List<SettingsEntry> = listOf(
    // Chat list
    SettingsEntry(SettingsCategory.ChatList, "Chat wallpaper", listOf("wallpaper", "background", "chat background")),
    SettingsEntry(SettingsCategory.ChatList, "Avatar shape", listOf("avatar", "photo", "corner", "rounding", "circle", "square")),
    SettingsEntry(
        SettingsCategory.ChatList,
        "Accent color",
        listOf("theme", "accent", "color", "palette", "purple", "pink", "green", "red", "yellow")
    ),
    SettingsEntry(SettingsCategory.ChatList, "Sticker size", listOf("sticker", "gif", "animation", "scale", "size")),
    SettingsEntry(SettingsCategory.ChatList, "Show the \"All\" tab", listOf("tabs", "chips")),
    SettingsEntry(SettingsCategory.ChatList, "Single row filters", listOf("tabs", "folders", "chips")),
    SettingsEntry(SettingsCategory.ChatList, "Merge duplicate chats", listOf("duplicates", "accounts")),
    SettingsEntry(SettingsCategory.ChatList, "Recent emoji and stickers", listOf("recent")),
    SettingsEntry(SettingsCategory.ChatList, "System emoji", listOf("emoji", "picker")),
    SettingsEntry(SettingsCategory.ChatList, "Choose emoji", listOf("disabled emoji", "hide emoji")),
    SettingsEntry(
        SettingsCategory.ChatList,
        "Reaction bar",
        listOf("reactions", "action menu", "quick reactions", "pinned reactions", "custom emoji", "order")
    ),
    SettingsEntry(SettingsCategory.ChatList, "Double-tap reaction", listOf("reaction", "gesture", "fallback")),
    SettingsEntry(SettingsCategory.ChatList, "Default home tab", listOf("tabs", "start")),
    SettingsEntry(SettingsCategory.ChatList, "Reorder sticker packs", listOf("stickers", "order")),
    SettingsEntry(SettingsCategory.ChatList, "Reorder emoji packs", listOf("emoji", "order")),
    SettingsEntry(
        SettingsCategory.ChatList,
        "Circle video message camera",
        listOf("video note", "circle", "camera", "front", "back", "selfie")
    ),

    // Backup
    SettingsEntry(SettingsCategory.Backup, "Export settings", listOf("backup", "save", "file")),
    SettingsEntry(SettingsCategory.Backup, "Import settings", listOf("restore", "backup", "file")),

    // Data and network. These are local switches, so they live here instead of
    // on an account and never touch the provider.
    SettingsEntry(
        SettingsCategory.Data,
        "Auto-play GIFs and animated stickers",
        listOf("gif", "stickers", "autoplay", "data saver")
    ),
    SettingsEntry(
        SettingsCategory.Data,
        "Auto-play round video notes",
        listOf("video note", "autoplay", "data saver")
    ),
    SettingsEntry(
        SettingsCategory.Data,
        "Auto-play videos and GIFs in Explore",
        listOf("explore", "feed", "video", "gif", "autoplay", "data saver")
    ),
    SettingsEntry(
        SettingsCategory.Data,
        "Blur adult media in Explore",
        listOf("nsfw", "adult", "blur", "spoiler", "explore")
    ),
    SettingsEntry(
        SettingsCategory.Data,
        "Compress photos",
        listOf("compression", "quality", "size")
    ),

    // Notifications. These are local background-process switches, not the
    // server-side account settings under Accounts → Manage.
    SettingsEntry(
        SettingsCategory.Notifications,
        "Background notifications",
        listOf("background", "notifications", "connection", "service")
    ),
    SettingsEntry(
        SettingsCategory.Notifications,
        "Background service",
        listOf("foreground", "service", "always on", "connection")
    ),
    SettingsEntry(
        SettingsCategory.Notifications,
        "Notification permission",
        listOf("permission", "post notifications", "system", "notify-send", "daemon")
    ),
    SettingsEntry(
        SettingsCategory.Notifications,
        "Battery optimization",
        listOf("battery", "doze", "exemption", "autostart", "oem"),
        androidOnly = true
    ),
    SettingsEntry(
        SettingsCategory.Notifications,
        "Restart watchdog",
        listOf("restart", "watchdog", "alarm", "service", "background", "swipe"),
        androidOnly = true
    ),
    SettingsEntry(
        SettingsCategory.Notifications,
        "Autostart",
        listOf("autostart", "oem", "miui", "hyperos", "xiaomi", "huawei", "samsung"),
        androidOnly = true
    ),
    SettingsEntry(
        SettingsCategory.Notifications,
        "Start at login",
        listOf("autostart", "login", "startup", "linux", "desktop"),
        desktopOnly = true
    ),
    SettingsEntry(
        SettingsCategory.Notifications,
        "Tray icon",
        listOf("tray", "appindicator", "gnome", "window"),
        desktopOnly = true
    ),
    SettingsEntry(
        SettingsCategory.Notifications,
        "Background troubleshooting",
        listOf("force stop", "oem", "tray", "gnome", "limitations")
    ),

    // Storage
    SettingsEntry(SettingsCategory.Storage, "Media cache limit", listOf("cache", "size", "limit", "budget")),
    SettingsEntry(SettingsCategory.Storage, "Keep media", listOf("keep media", "kept chats", "protection")),
    SettingsEntry(SettingsCategory.Storage, "Clear cache", listOf("clear", "delete", "disk usage")),
    SettingsEntry(SettingsCategory.Storage, "Clear all", listOf("clear", "delete", "everything")),

    // Diagnostics
    SettingsEntry(SettingsCategory.Diagnostics, "Save crash reports", listOf("crash", "report", "errors")),
    SettingsEntry(SettingsCategory.Diagnostics, "Open diagnostics", listOf("log", "debug", "protocol dumps")),
    SettingsEntry(SettingsCategory.Diagnostics, "Protocol dumps", listOf("log", "debug", "network")),

    // About
    SettingsEntry(SettingsCategory.About, "Version", listOf("build", "edition")),
    SettingsEntry(SettingsCategory.About, "Source code", listOf("github", "repository", "licenses")),
    SettingsEntry(SettingsCategory.About, "Storage profile", listOf("diagnostics", "test server"))
)

/**
 * Finds the rows matching a query. Every whitespace-separated token has to occur
 * in the row title, its keywords or its section, so a second word narrows the
 * result instead of widening it. A section whose own title matches but has no
 * matching row is returned as a single result, so "storage" still finds the
 * section. An empty query returns nothing: the category list is shown instead.
 */
internal fun searchSettings(
    query: String,
    entries: List<SettingsEntry> = SettingsEntries,
    desktop: Boolean = isDesktopPlatform()
): List<SettingsEntry> {
    val tokens = query.trim().lowercase()
        .split(Regex("\\s+"))
        .filter { token -> token.isNotEmpty() }

    if (tokens.isEmpty()) return emptyList()

    fun String.containsAllTokens() = tokens.all { token -> lowercase().contains(token) }

    val rows = entries.filter { entry -> entry.isAvailable(desktop) }.filter { entry ->
        val haystack = buildString {
            append(entry.title)

            entry.keywords.forEach { keyword ->
                append(' ')
                append(keyword)
            }
        }

        haystack.containsAllTokens()
    }

    val covered = rows.mapTo(mutableSetOf()) { entry -> entry.category }

    val sections = SettingsCategory.entries
        .filter { category -> category !in covered }
        .filter { category ->
            // Rows carry the descriptions, so the fallback only needs the
            // section's own title and keywords here.
            val haystack = buildString {
                append(category.title)

                category.keywords.forEach { keyword ->
                    append(' ')
                    append(keyword)
                }
            }

            haystack.containsAllTokens()
        }
        .map { category -> SettingsEntry(category, category.title) }

    // Rows keep the order of the index, which is grouped by section already.
    return rows + sections
}

@Composable
internal fun SettingsScreen(
    onBack: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    viewModel: SettingsScreenViewModel = viewModel { SettingsScreenViewModel() }
) {
    val isTwoPane = isTwoPaneLayout()
    val settings by AppSettingsStore.state.collectAsState()
    val scope = rememberCoroutineScope()
    val categoryQuery = viewModel.categoryQuery
    val highlightTitle = viewModel.highlightTitle
    val filePicker = rememberFilePicker(
        onImagesPicked = { picked ->
            picked.firstOrNull()?.let { file ->
                scope.launch {
                    val bytes = withContext(Dispatchers.IO) {
                        readFileBytes(file.path)
                    }

                    if (bytes != null) {
                        AppSettingsStore.saveWallpaper(bytes)
                    }
                }
            }
        },
        onFilesPicked = {}
    )

    if (isTwoPane) {
        // rememberSaveable keeps the open section across navigation and
        // activity recreation; the enum itself is stored by name so the value
        // is a plain string.
        val selected = viewModel.selectedCategory

        Row(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                    )
                )
        ) {
            SettingsCategories(
                modifier = Modifier
                    .width(280.dp)
                    .fillMaxHeight(),
                onBack = onBack,
                selected = selected,
                query = categoryQuery,
                onQueryChange = { viewModel.updateQuery(it) },
                onSelect = { category, entry -> viewModel.openCategory(category, entry) }
            )

            VerticalDivider(color = MaterialTheme.colorScheme.surfaceContainer)

            val screen = viewModel.currentScreen

            if (screen != null) {
                // A settings screen opens in the right pane and keeps the
                // section list on the left.
                SettingsSubScreenHost(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    screen = screen,
                    onBack = { viewModel.closeScreen() },
                    onPickWallpaper = { filePicker.pickImages() }
                )
            } else {
                SettingsCategoryContent(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    category = selected,
                    settings = settings,
                    highlightTitle = highlightTitle,
                    onHighlightDismiss = { viewModel.clearHighlight() },
                    onOpenScreen = { screen -> viewModel.openScreen(screen) },
                    onOpenDiagnostics = onOpenDiagnostics
                )
            }
        }

        return
    }

    val category = viewModel.openedCategory
    val screen = viewModel.currentScreen

    // System back closes the pushed screen, then the category, before it
    // leaves Settings, the same way the in-screen arrow does.
    // PlatformBackHandler is Android-only; on desktop Escape pops the route.
    PlatformBackHandler(enabled = category != null) {
        if (screen != null) viewModel.closeScreen() else viewModel.closeCategory()
    }

    if (category == null) {
        SettingsCategories(
            modifier = Modifier.fillMaxSize(),
            onBack = onBack,
            selected = null,
            query = categoryQuery,
            onQueryChange = { viewModel.updateQuery(it) },
            onSelect = { category, entry -> viewModel.openCategory(category, entry) }
        )
    } else if (screen != null) {
        SettingsSubScreenHost(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                    )
                ),
            screen = screen,
            onBack = { viewModel.closeScreen() },
            onPickWallpaper = { filePicker.pickImages() }
        )
    } else {
        Column(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(
                        WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                    )
                )
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { viewModel.closeCategory() }) {
                    Icon(
                        imageVector = arrow_back_icon,
                        contentDescription = "Back"
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)

            SettingsCategoryContent(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                category = category,
                settings = settings,
                highlightTitle = highlightTitle,
                onHighlightDismiss = { viewModel.clearHighlight() },
                onOpenScreen = { screen -> viewModel.openScreen(screen) },
                onOpenDiagnostics = onOpenDiagnostics
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsCategories(
    modifier: Modifier = Modifier,
    onBack: () -> Unit = {},
    selected: SettingsCategory?,
    query: String,
    onQueryChange: (String) -> Unit,
    onSelect: (SettingsCategory, SettingsEntry?) -> Unit
) {
    val searchBarState = rememberSearchBarState()
    val searchBarInputState = rememberTextFieldState(query)

    // The field is the only writer of the query. Writing the query back into
    // the field as well would drop a character the reader typed while the
    // screen was still one frame behind.
    LaunchedEffect(searchBarInputState.text) {
        val text = searchBarInputState.text.toString()
        if (text != query) onQueryChange(text)
    }

    Column(modifier.verticalScroll(rememberScrollState())) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Settings is a pushed route, so it needs its own way back on
            // layouts where the navigation bar is not shown.
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = arrow_back_icon,
                    contentDescription = "Back"
                )
            }

            Text(
                modifier = Modifier.padding(start = 4.dp, end = 16.dp),
                text = "Settings",
                style = MaterialTheme.typography.titleLarge
            )
        }

        SearchBar(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            state = searchBarState,
            colors = SearchBarDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                inputFieldColors = TextFieldDefaults.colors(
                    unfocusedLeadingIconColor = MaterialTheme.colorScheme.secondary,
                    unfocusedTextColor = MaterialTheme.colorScheme.secondary
                )
            ),
            inputField = {
                SearchBarDefaults.InputField(
                    textFieldState = searchBarInputState,
                    searchBarState = searchBarState,
                    onSearch = { value -> onQueryChange(value) },
                    leadingIcon = {
                        Icon(
                            imageVector = search_icon,
                            contentDescription = null
                        )
                    },
                    placeholder = { Text("Search settings") },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    searchBarInputState.setTextAndPlaceCursorAtEnd("")
                                }
                            ) {
                                Icon(
                                    imageVector = close_icon,
                                    contentDescription = "Clear search"
                                )
                            }
                        }
                    }
                )
            }
        )

        if (query.isBlank()) {
            SettingsCategory.entries.forEach { category ->
                SettingsNavRow(
                    icon = category.icon,
                    title = category.title,
                    subtitle = category.description,
                    selected = selected == category,
                    onClick = { onSelect(category, null) }
                )
            }
        } else {
            // A query searches every row of every section, including sections
            // that were never opened, so a specific switch can be found by name.
            val results = searchSettings(query)

            if (results.isEmpty()) {
                Text(
                    modifier = Modifier.padding(16.dp),
                    text = "No settings match \"$query\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            results.forEach { entry ->
                SettingsNavRow(
                    icon = entry.category.icon,
                    title = entry.title,
                    subtitle = entry.category.title,
                    selected = false,
                    onClick = { onSelect(entry.category, entry) }
                )
            }
        }
    }
}

@Composable
internal fun SettingsNavRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp),
        shape = MaterialTheme.shapes.large,
        
        color = if (selected) {
            MaterialTheme.colorScheme.primary
        } else Color.Transparent,
        
        onClick = onClick
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(
                        if(selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    modifier = Modifier.size(22.dp),
                    imageVector = icon,
                    tint = if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    contentDescription = null
                )
            }

            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium
                )

                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if(selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else MaterialTheme.colorScheme.secondary
                )
            }
        }
    }
}

internal val SettingsCategory.icon: ImageVector
    get() = when (this) {
        SettingsCategory.ChatList -> palette_icon
        SettingsCategory.Backup -> backup_icon
        SettingsCategory.Data -> data_usage_icon
        SettingsCategory.Notifications -> notifications_icon
        SettingsCategory.Storage -> storage_icon
        SettingsCategory.Diagnostics -> bug_report_icon
        SettingsCategory.About -> info_icon
    }

internal val NotificationScope.icon: ImageVector
    get() = when (this) {
        NotificationScope.PrivateChats -> chat_bubble_icon
        NotificationScope.Groups -> group_icon
        NotificationScope.Channels -> campaign_icon
    }

/** Section heading with the icon of the setting it introduces. */
@Composable
internal fun SettingsSectionTitle(icon: ImageVector, title: String) {
    Row(
        modifier = Modifier.settingsAnchor(title),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            modifier = Modifier.size(20.dp),
            imageVector = icon,
            tint = MaterialTheme.colorScheme.primary,
            contentDescription = null
        )

        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium
        )
    }
}

@Composable
internal fun SettingsSwitch(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    
    Surface(
        modifier = Modifier.padding(horizontal = 8.dp),
        shape = MaterialTheme.shapes.large,
        onClick = { onCheckedChange(!checked) },
        interactionSource = interactionSource
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .settingsAnchor(title)
                .padding(horizontal = 6.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (icon != null) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        modifier = Modifier.size(22.dp),
                        imageVector = icon,
                        tint = MaterialTheme.colorScheme.primary,
                        contentDescription = null
                    )
                }
            }

            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge
                )

                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                interactionSource = interactionSource
            )
        }
    }
}

package com.mrboomdev.scrollix.features.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

/**
 * A settings screen opened from a section row. Each one is a real screen, not
 * a dialog, so it gets the two-pane treatment and its own back entry.
 */
internal enum class SettingsSubScreen(val title: String) {
    Wallpaper("Chat wallpaper"),
    ReactionBar("Reaction bar"),
    DoubleTapReaction("Double-tap reaction"),
    SystemEmoji("System emoji"),
    StickerPacks("Sticker packs"),
    EmojiPacks("Emoji packs"),
    CircleCamera("Circle video message camera"),
    AvatarShape("Avatar shape"),
    AccentColor("Accent color"),
    StickerSize("Sticker size")
}

/**
 * Owns the settings navigation: the search query, the highlighted row of a
 * search result, the open section and the screens pushed on top of it, for
 * both the one-pane and two-pane layouts. The settings values themselves live
 * in [AppSettingsStore].
 */
internal class SettingsScreenViewModel : ViewModel() {
    var screenStack by mutableStateOf<List<String>>(emptyList())
        private set

    val currentScreen: SettingsSubScreen?
        get() = screenStack.lastOrNull()?.let { name ->
            SettingsSubScreen.entries.firstOrNull { screen -> screen.name == name }
        }

    fun openScreen(screen: SettingsSubScreen) {
        screenStack = screenStack + screen.name
    }

    fun closeScreen() {
        screenStack = screenStack.dropLast(1)
    }

    var categoryQuery by mutableStateOf("")
        private set

    var highlightTitle by mutableStateOf<String?>(null)
        private set

    var selectedCategoryName by mutableStateOf(SettingsCategory.ChatList.name)
        private set

    var openedCategoryName by mutableStateOf("")
        private set

    val selectedCategory: SettingsCategory
        get() = SettingsCategory.entries
            .firstOrNull { category -> category.name == selectedCategoryName }
            ?: SettingsCategory.ChatList

    val openedCategory: SettingsCategory?
        get() = SettingsCategory.entries.firstOrNull { it.name == openedCategoryName }

    fun updateQuery(value: String) {
        categoryQuery = value
    }

    /** A search result carries the row to highlight after the section opens. */
    fun openCategory(category: SettingsCategory, entry: SettingsEntry?) {
        selectedCategoryName = category.name
        openedCategoryName = category.name
        highlightTitle = entry?.title
        screenStack = emptyList()
    }

    fun closeCategory() {
        openedCategoryName = ""
        screenStack = emptyList()
    }

    fun clearHighlight() {
        highlightTitle = null
    }
}

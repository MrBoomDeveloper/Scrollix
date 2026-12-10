package com.mrboomdev.scrollix.data.storage

import com.mrboomdev.scrollix.data.workspaces.HomeWorkspaceId
import com.mrboomdev.scrollix.data.workspaces.Workspace
import com.mrboomdev.scrollix.data.workspaces.defaultWorkspaces
import com.mrboomdev.scrollix.data.workspaces.normalizeWorkspaces
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * System emoji every provider accepts as a reaction. The reaction bar starts
 * with all of them: a fresh install never has to pick anything.
 */
val ReactionCatalogEmojis = listOf(
    "👍", "❤️", "🔥", "🎉", "😁", "😂", "🥰", "😍", "🤩", "😎",
    "🤔", "😮", "😢", "😡", "🙏", "👏", "💯", "✅", "❌", "⭐",
    "👀", "🤝", "💔", "🍾", "🤯", "😴", "🌚", "🤡", "🗿", "❤️‍🔥"
)

/**
 * Reactions used by a double tap when the chosen one is not sendable in the
 * chat; the first available entry wins. Kept short and client-side.
 */
val DefaultDoubleTapFallbacks = listOf("👍", "❤️", "🔥", "🎉", "😁", "😢")

/** 0 disables the media cache limit. */
const val UnlimitedMediaCacheBytes: Long = 0L

/** Default budget for cached stickers, custom emoji and avatars. */
const val DefaultMediaCacheLimitBytes: Long = 512L * 1024 * 1024

/** Presets offered in Settings; each value is in megabytes. */
val MediaCacheLimitOptionsMb = listOf(128L, 256L, 512L, 1024L, 2048L)

/**
 * A reaction that can be either a Unicode emoji or a custom emoji sticker.
 * Stored in settings so pinned reactions and the double-tap reaction survive
 * restarts and are included in settings backups.
 */
@Serializable
data class ReactionPreference(
    val emoji: String = "",
    val customEmojiId: Long? = null
) {
    val key: String
        get() = customEmojiId?.let { id -> "custom:$id" } ?: "emoji:$emoji"
}

/**
 * The default bar: a short set every provider shares. The full catalog is one
 * tap away in the picker; putting all of it in the bar would bury the custom
 * reactions the user adds.
 */
val DefaultReactionBar: List<ReactionPreference> = ReactionCatalogEmojis
    .take(8)
    .map { emoji -> ReactionPreference(emoji = emoji) }

/**
 * The single app-wide accent. The palette is generated from [seedArgb] by the
 * material-color-utilities port, so every color role stays readable and the
 * AMOLED surfaces are laid over the result by the theme.
 */
@Serializable
enum class AccentColor(val label: String, val seedArgb: Long) {
    Purple("Purple", 0xFF6750A4),
    Pink("Pink", 0xFFE91E63),
    Green("Green", 0xFF2E7D32),
    Red("Red", 0xFFB3261E),
    Yellow("Yellow", 0xFFF9A825)
}

/** One locally merged group of chats, independent of the auto-merge switch. */
/** Which camera a circle video message starts with. */
@Serializable
enum class CircleVideoCamera(
    val label: String,
    val description: String
) {
    Ask(
        "Ask before recording",
        "Choose the front or back camera each time a circle starts."
    ),
    Back(
        "Back camera",
        "Start every circle with the rear camera."
    ),
    Front(
        "Front camera",
        "Start every circle with the selfie camera."
    )
}

@Serializable
data class MergedChatGroup(
    /** Local dialog keys of every copy that belongs to this group. */
    val members: List<String> = emptyList(),
    /**
     * Stable identity of the group. Older files did not store one, so the
     * default is derived from the members; that keeps two different groups
     * apart and lets a group survive a member being removed from it.
     */
    val id: String = members.sorted().joinToString("|")
)

/** Stable key of one account's copy of a chat in the local merge settings. */
fun mergedChatKey(accountId: String, providerDialogId: String): String =
    "$accountId:$providerDialogId"

@Serializable
data class AppSettings(
    /**
     * The one reaction bar, edited on this device: system emoji and custom
     * emoji from packs mixed in any order. The message menu shows its first
     * entries, so the order is the whole configuration.
     */
    val reactionBar: List<ReactionPreference> = DefaultReactionBar,
    /**
     * Kept only so a settings file written by an older build decodes; the
     * migration folds both lists into [reactionBar] and clears them.
     */
    val quickReactions: List<String> = emptyList(),
    val pinnedCustomReactions: List<ReactionPreference> = emptyList(),
    /** Reaction sent by double tapping a message; null means the first of the bar. */
    val doubleTapReaction: ReactionPreference? = null,
    /**
     * System reactions tried in order when the chosen double-tap reaction is
     * not available in a chat.
     */
    val doubleTapFallbacks: List<String> = DefaultDoubleTapFallbacks,
    /**
     * Target language of the chat translator as a bare code ("ru"). Null
     * follows the device language, so a stale choice never survives a system
     * language change.
     */
    val translationLanguage: String? = null,
    /** Accent used by the whole app; the AMOLED surfaces stay on top of it. */
    val accentColor: AccentColor = AccentColor.Purple,
    val defaultHomeTab: String = "direct",
    /** Settings schema version, used to apply one-time default changes. */
    val settingsVersion: Int = 0,
    /**
     * Order of sticker packs shown in the picker. Packs of every account share
     * one list: the picker shows all of them, so the order cannot belong to a
     * single account.
     */
    val stickerPackOrder: List<Long> = emptyList(),
    /** Order of custom-emoji packs, shared by every account like stickers. */
    val emojiPackOrder: List<Long> = emptyList(),
    /** Only read to migrate files written before the order became global. */
    val stickerPackOrders: Map<String, List<Long>> = emptyMap(),
    val emojiPackOrders: Map<String, List<Long>> = emptyMap(),
    val showAllChatsTab: Boolean = false,
    val singleRowFilters: Boolean = false,
    /**
     * Chat list rows with a two-line last-message preview and a slightly
     * larger avatar. Off keeps the compact single-line row.
     */
    val largeChatRows: Boolean = true,
    /**
     * Collapses a chat that several accounts share into one row with the
     * account avatars in a column. Off by default: merging hides the separate
     * account copies, so it is an explicit choice.
     */
    val mergeDuplicateDialogs: Boolean = false,
    /**
     * Chats the user merged by hand. Unlike [mergeDuplicateDialogs], these
     * groups are explicit and survive the auto-merge switch.
     */
    val customMergedChats: List<MergedChatGroup> = emptyList(),
    /** Copies the user removed from a merge, so they stay separate forever. */
    val separatedMergedChats: Set<String> = emptySet(),
    /**
     * Locally pinned chats in display order, keyed by
     * [mergedChatKey]. Pins are this install's choice and are never written
     * to the provider; a chat pinned elsewhere is not pinned here.
     */
    val pinnedChats: List<String> = emptyList(),
    /**
     * Chat-list scopes. Home is always first and cannot be deleted; account
     * workspaces mirror one account live; the rest receive chats explicitly.
     */
    val workspaces: List<Workspace> = defaultWorkspaces(),
    /**
     * Explicit memberships of normal workspaces, keyed by
     * `accountId:providerDialogId`. A missing key is Home.
     */
    val dialogWorkspaces: Map<String, String> = emptyMap(),
    /** The workspace restored on launch; always resolves to an existing one. */
    val activeWorkspaceId: String = HomeWorkspaceId,
    /** Last topic opened in each forum, keyed by account and chat. */
    val forumTopicSelection: Map<String, Long> = emptyMap(),
    /** Camera a circle video message starts with on this device. */
    val circleVideoCamera: CircleVideoCamera = CircleVideoCamera.Ask,
    /**
     * Corner rounding of every avatar as a percentage of its smaller side:
     * 0 is a square and 50 is a circle. Relative, so one choice fits the
     * 40 dp rows and the 96 dp profile picture alike.
     */
    val avatarCornerPercent: Int = 17,
    /**
     * Size of stickers and animated GIFs in chats, as a multiplier of their
     * default size. The artwork keeps its own aspect ratio.
     */
    val stickerScale: Float = 1f,
    val showRecentStickersAndEmojis: Boolean = true,
    val showSystemEmojis: Boolean = true,
    val disabledEmojis: Set<String> = emptySet(),
    val hasCustomWallpaper: Boolean = false,
    val wallpaperUpdatedAt: Long = 0,
    val emojiPickerTab: Int = 0,
    /**
     * Budget for the media cache (stickers, custom emoji, avatars). Oldest
     * entries are evicted when it is exceeded. [UnlimitedMediaCacheBytes]
     * disables the budget.
     */
    val mediaCacheLimitBytes: Long = DefaultMediaCacheLimitBytes,
    /**
     * Local data-saver policy: what the app may load without a tap. This is
     * deliberately not a provider setting, so each install controls it.
     */
    val dataSaving: DataSavingSettings = DataSavingSettings(),
    /**
     * Play videos and GIFs of an Explore card without opening the viewer. Off
     * stops every inline player; the card still opens the media on a tap.
     */
    val autoplayFeedMedia: Boolean = true,
    /**
     * Opt-in: blur media of an adult Explore post until it is tapped. Off by
     * default, so such posts are drawn like any other card.
     */
    val blurNsfwMedia: Boolean = false,
    /**
     * Telegram compresses photos on its servers when they are sent as photos.
     * With this off, a picked photo is sent as a document instead, which keeps
     * the original bytes; the switch is a per-install choice.
     */
    val compressPhotos: Boolean = true,
    /**
     * Opt-in: write a crash report with recent log lines to this device when
     * the process crashes. Reports are never uploaded automatically.
     */
    val crashReportsEnabled: Boolean = false,
    /**
     * Opt-in: record redacted provider protocol frames in the diagnostics log.
     * Off by default because frames can contain message text and identifiers.
     */
    val protocolDumpsEnabled: Boolean = false,
    /**
     * Chats whose cached media is exempt from the media cache limit, keyed by
     * [keepMediaKey]. Only media referenced by the chat's cached messages is
     * protected; pages that are no longer cached can still be evicted.
     */
    val keepMediaDialogIds: Set<String> = emptySet(),
    /**
     * Whether the existing desktop process should be started at login. Defaults
     * to on so a freshly installed build keeps receiving notifications; the
     * Notifications settings section can turn it off. Ignored on Android.
     */
    val startAtLogin: Boolean = true,
    /**
     * Whether the user was prompted for battery optimization exemption on Android.
     */
    val batteryOptimizationPrompted: Boolean = false,
    /**
     * The first-run screen was shown and dismissed. Existing installs never see
     * it: they already have accounts, so the screen is skipped regardless.
     */
    val onboardingCompleted: Boolean = false,
    /**
     * The user was already asked once whether Scrollix should handle
     * Telegram links instead of the system browser.
     */
    val linkHandlerPrompted: Boolean = false
)

/** Stable settings key for a chat's keep-media flag. */
fun keepMediaKey(accountId: String, providerDialogId: String): String =
    "$accountId:$providerDialogId"

internal const val CurrentSettingsVersion = 4

/**
 * Upgrades settings written by an older build. Pure so every migration step is
 * covered by tests and can be applied to imported backups as well.
 */
internal fun migrateSettings(settings: AppSettings): AppSettings {
    // A file written by a newer build is never rewritten, but a current file
    // still passes through normalization so a hand-edited or restored backup
    // is repaired instead of crashing the workspace list.
    if (settings.settingsVersion > CurrentSettingsVersion) return settings

    var migrated = settings

    if (migrated.settingsVersion < 1) {
        // Older files stored "all" as the implicit default. Preserve explicit
        // choices of the other tabs while moving the untouched default to DM.
        migrated = migrated.copy(
            defaultHomeTab = if (migrated.defaultHomeTab == "all") {
                "direct"
            } else {
                migrated.defaultHomeTab
            }
        )
    }

    if (migrated.settingsVersion < 2) {
        // The separate quick and pinned lists became one ordered bar.
        val legacy = migrated.quickReactions.map { emoji ->
            ReactionPreference(emoji = emoji)
        } + migrated.pinnedCustomReactions

        migrated = migrated.copy(
            reactionBar = legacy.takeIf { list -> list.isNotEmpty() } ?: migrated.reactionBar,
            quickReactions = emptyList(),
            pinnedCustomReactions = emptyList()
        )
    }

    if (migrated.settingsVersion < 3) {
        // Pack order was per account; the picker now shows every account's
        // packs in one list, so the order is one list too.
        migrated = migrated.copy(
            stickerPackOrder = migrated.stickerPackOrders.values
                .flatten()
                .distinct(),
            emojiPackOrder = migrated.emojiPackOrders.values
                .flatten()
                .distinct(),
            stickerPackOrders = emptyMap(),
            emojiPackOrders = emptyMap()
        )
    }

    if (migrated.settingsVersion < 4) {
        // Workspaces are new. Home catches every existing chat and old builds
        // simply had no explicit memberships.
        migrated = migrated.copy(
            workspaces = migrated.workspaces.takeIf { list -> list.isNotEmpty() }
                ?: defaultWorkspaces(),
            dialogWorkspaces = migrated.dialogWorkspaces,
            activeWorkspaceId = HomeWorkspaceId
        )
    }

    migrated = normalizeWorkspaces(migrated)

    return migrated.copy(settingsVersion = CurrentSettingsVersion)
}

object AppSettingsStore {
    private const val FILE_NAME = SettingsFileName
    private const val WALLPAPER_FILE = "wallpaper.img"

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    private val storage by lazy { createPlatformStorage() }

    private val _state = MutableStateFlow(read())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    fun saveWallpaper(bytes: ByteArray) {
        runCatching { storage.writeBytes(WALLPAPER_FILE, bytes) }
        update {
            it.copy(
                hasCustomWallpaper = true,
                wallpaperUpdatedAt = currentTimeMillis()
            )
        }
    }

    fun removeWallpaper() {
        runCatching { storage.delete(WALLPAPER_FILE) }
        update {
            it.copy(
                hasCustomWallpaper = false,
                wallpaperUpdatedAt = currentTimeMillis()
            )
        }
    }

    fun readWallpaper(): ByteArray? {
        return runCatching { storage.readBytes(WALLPAPER_FILE) }.getOrNull()
    }

    /** Serializes the current settings so they can be written into a backup. */
    fun exportJson(): String {
        return json.encodeToString(AppSettings.serializer(), _state.value)
    }

    /** Reads a backup without writing anything, so the UI can show its changes. */
    internal fun previewImport(text: String): SettingsImportPreview {
        return previewSettingsBackup(json, text, _state.value)
    }

    /** Writes settings the user already saw in a preview. */
    internal fun applyImport(settings: AppSettings) {
        // Wallpapers aren't part of the backup file, so only claim one when
        // this device actually has it.
        update {
            settings.copy(
                hasCustomWallpaper = settings.hasCustomWallpaper && readWallpaper() != null
            )
        }
    }

    /**
     * Applies settings from a backup, returning false when it can't be read or
     * comes from a newer build.
     */
    fun importJson(text: String): Boolean {
        val preview = previewImport(text)
        if (preview !is SettingsImportPreview.Ready) return false
        applyImport(preview.settings)
        return true
    }

    fun update(transform: (AppSettings) -> AppSettings) {
        val updated = transform(_state.value)
        _state.value = updated

        runCatching {
            storage.writeText(
                FILE_NAME,
                json.encodeToString(AppSettings.serializer(), updated)
            )
        }
    }

    private fun read(): AppSettings {
        val defaults = AppSettings().copy(settingsVersion = CurrentSettingsVersion)

        val text = runCatching { storage.readText(FILE_NAME) }.getOrNull()
            ?: return defaults

        val decoded = runCatching {
            json.decodeFromString(AppSettings.serializer(), text)
        }

        if (decoded.isFailure) {
            // Do not let the next save overwrite settings the user might still
            // want; keep a copy and start from defaults instead.
            StorageIntegrity.quarantine(
                storage = storage,
                fileName = FILE_NAME,
                content = text,
                reason = decoded.exceptionOrNull()?.message ?: "unreadable settings"
            )
            return defaults
        }

        val settings = decoded.getOrThrow()
        val migrated = migrateSettings(settings)
        if (migrated == settings) return settings

        runCatching {
            storage.writeText(FILE_NAME, json.encodeToString(AppSettings.serializer(), migrated))
        }

        return migrated
    }
}
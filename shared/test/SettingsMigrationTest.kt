package com.mrboomdev.scrollix.data.storage

import com.mrboomdev.scrollix.data.workspaces.HomeWorkspaceId
import com.mrboomdev.scrollix.data.workspaces.Workspace
import com.mrboomdev.scrollix.data.workspaces.WorkspaceType
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsMigrationTest {
    @Test
    fun `the legacy all tab becomes direct messages`() {
        val migrated = migrateSettings(AppSettings(defaultHomeTab = "all"))

        assertEquals("direct", migrated.defaultHomeTab)
        assertEquals(CurrentSettingsVersion, migrated.settingsVersion)
    }

    @Test
    fun `an explicitly chosen tab is preserved`() {
        val migrated = migrateSettings(AppSettings(defaultHomeTab = "groups"))

        assertEquals("groups", migrated.defaultHomeTab)
        assertEquals(CurrentSettingsVersion, migrated.settingsVersion)
    }

    @Test
    fun `current settings are returned unchanged`() {
        val current = AppSettings(
            defaultHomeTab = "all",
            settingsVersion = CurrentSettingsVersion
        )

        assertEquals(current, migrateSettings(current))
    }

    @Test
    fun `a file without a version decodes and upgrades`() {
        val legacy = Json { ignoreUnknownKeys = true }
            .decodeFromString<AppSettings>("""{"defaultHomeTab":"all"}""")

        assertEquals(0, legacy.settingsVersion)

        val migrated = migrateSettings(legacy)

        assertEquals("direct", migrated.defaultHomeTab)
        assertEquals(CurrentSettingsVersion, migrated.settingsVersion)
    }

    @Test
    fun `a legacy quick and pinned list becomes one reaction bar`() {
        val legacy = AppSettings(
            quickReactions = listOf("\uD83D\uDC4D", "\uD83D\uDD25"),
            pinnedCustomReactions = listOf(
                ReactionPreference(emoji = "\uD83D\uDC31", customEmojiId = 42L)
            ),
            settingsVersion = 1
        )

        val migrated = migrateSettings(legacy)

        assertEquals(
            listOf("emoji:\uD83D\uDC4D", "emoji:\uD83D\uDD25", "custom:42"),
            migrated.reactionBar.map { preference -> preference.key }
        )
        assertTrue(migrated.quickReactions.isEmpty())
        assertTrue(migrated.pinnedCustomReactions.isEmpty())
    }

    @Test
    fun `a file without reaction choices keeps the default bar`() {
        val migrated = migrateSettings(AppSettings(settingsVersion = 0))

        assertEquals(DefaultReactionBar, migrated.reactionBar)
        assertEquals(CurrentSettingsVersion, migrated.settingsVersion)
    }

    @Test
    fun `a version three file gains Home and keeps its chats there`() {
        val legacy = Json { ignoreUnknownKeys = true }
            .decodeFromString<AppSettings>("""{"settingsVersion":3,"defaultHomeTab":"groups"}""")

        val migrated = migrateSettings(legacy)

        assertEquals(CurrentSettingsVersion, migrated.settingsVersion)
        assertEquals(HomeWorkspaceId, migrated.workspaces.first().id)
        assertEquals(HomeWorkspaceId, migrated.activeWorkspaceId)
        assertTrue(migrated.dialogWorkspaces.isEmpty())
    }

    @Test
    fun `a restored current file is normalized instead of trusted`() {
        val current = AppSettings(
            settingsVersion = CurrentSettingsVersion,
            workspaces = listOf(
                Workspace(id = "work", name = "Work"),
                Workspace(
                    id = "a",
                    name = "A",
                    type = WorkspaceType.Account,
                    accountId = "tg1"
                ),
                Workspace(
                    id = "b",
                    name = "B",
                    type = WorkspaceType.Account,
                    accountId = "tg1"
                )
            ),
            dialogWorkspaces = mapOf("tg1:1" to "missing"),
            activeWorkspaceId = "missing"
        )

        val migrated = migrateSettings(current)

        assertEquals(HomeWorkspaceId, migrated.workspaces.first().id)
        assertEquals(listOf("work", "a"), migrated.workspaces.drop(1).map { it.id })
        assertEquals(HomeWorkspaceId, migrated.activeWorkspaceId)
        assertTrue(migrated.dialogWorkspaces.isEmpty())
    }

    @Test
    fun `an old file starts the desktop process at login`() {
        val legacy = Json { ignoreUnknownKeys = true }
            .decodeFromString<AppSettings>("""{"defaultHomeTab":"direct"}""")

        assertTrue(legacy.startAtLogin)
    }
}

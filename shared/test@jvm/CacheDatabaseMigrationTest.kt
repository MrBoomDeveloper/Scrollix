package com.mrboomdev.scrollix.data.cache

import androidx.room3.Room
import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Schema export is enabled, so Room itself creates the database from the
 * committed schema and validates that [ScrollixCacheDatabase] still matches it.
 * A future schema bump must add a migration test here before the version
 * changes, or this suite fails on the version/identity check.
 *
 * Version 2 replaced the serialized payload columns with typed rows. The cache
 * is rebuildable, so the upgrade is deliberately destructive; the last test
 * opens a version 1 database and checks that its rows are not read as v2 rows.
 */
class CacheDatabaseMigrationTest {
    @Test
    fun `exported schema version matches the database version`() {
        val schemaFile = databaseSchemaDirectory().resolve("$CacheDatabaseVersion.json")
        val schema = Json.parseToJsonElement(schemaFile.readText()).jsonObject
        val database = schema["database"]?.jsonObject

        assertEquals(CacheDatabaseVersion, database?.get("version")?.jsonPrimitive?.int)
        assertTrue(database?.get("identityHash")?.jsonPrimitive?.content?.isNotBlank() == true)
    }

    @Test
    fun `the current schema stores dialogs and messages in typed tables`() = runBlocking {
        val databasePath = Files.createTempFile("scrollix-cache-test", ".db")
        Files.deleteIfExists(databasePath)

        val helper = MigrationTestHelper(
            schemaDirectoryPath = schemaDirectory(),
            databasePath = databasePath,
            driver = BundledSQLiteDriver(),
            databaseClass = ScrollixCacheDatabase::class
        )

        val connection = helper.createDatabase(CacheDatabaseVersion)

        try {
            connection.execSQL(
                """
                INSERT INTO cached_dialogs (
                    accountId, providerDialogId, providerId, identityProviderId,
                    identityRemoteId, kind, title, isVerified, hasMainWebApp,
                    isForum, preview, draftText, lastMessageIsOutgoing,
                    lastMessageIsRead, timestamp, unreadCount, unreadMentionCount,
                    unreadReactionCount, canManageChat, isPublic, slowModeSeconds,
                    messageAutoDeleteTime, pendingJoinRequestCount,
                    canBeDeletedForAllUsers, canSendMessages, canPinMessages,
                    canDeleteMessages, isPinned, isMarkedAsUnread, isSavedMessages,
                    sortOrder, hasWallpaper, wallpaperGradientAngle,
                    wallpaperIsPattern, wallpaperIntensity, wallpaperDarkThemeDimming
                ) VALUES (
                    'account', '1', 'telegram', 'telegram', '1', 'Direct', 'Alice',
                    0, 0, 0, 'hi', '', 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1,
                    0, 0, 0, 0, 0, 0, 0, 0, 100, 0
                )
                """.trimIndent()
            )
            connection.execSQL(
                "INSERT INTO cached_dialog_folder_ids (accountId, providerDialogId, folderId) " +
                    "VALUES ('account', '1', 2)"
            )
            connection.execSQL(
                """
                INSERT INTO cached_messages (
                    accountId, providerDialogId, messageId, providerId, senderId,
                    text, timestamp, editDate, autoDeleteAt, isOutgoing, isService,
                    messageThreadId, replyCount, canOpenComments, viewCount,
                    shareCount, canBeDeleted, canBeDeletedForEveryone,
                    canBeForwarded, sendState, isRead
                ) VALUES (
                    'account', '1', 5, 'telegram', 2, 'hello', 10, 0, 0, 0, 0, 0, 0,
                    0, 0, 0, 1, 1, 1, 'Sent', 0
                )
                """.trimIndent()
            )
            connection.execSQL(
                """
                INSERT INTO cached_message_media (
                    accountId, providerDialogId, messageId, role, ownerPosition,
                    position, kind, size, width, height, durationSeconds,
                    stickerFormat, needsRepainting, isSpoiler
                ) VALUES (
                    'account', '1', 5, 'primary', 0, 0, 'Photo', 0, 0, 0, 0,
                    'Webp', 0, 0
                )
                """.trimIndent()
            )

            connection.prepare("SELECT COUNT(*) FROM cached_dialogs").use { statement ->
                assertTrue(statement.step())
                assertEquals(1L, statement.getLong(0))
            }

            connection.prepare("SELECT COUNT(*) FROM cached_messages").use { statement ->
                assertTrue(statement.step())
                assertEquals(1L, statement.getLong(0))
            }

            connection.prepare("SELECT COUNT(*) FROM cached_message_media").use { statement ->
                assertTrue(statement.step())
                assertEquals(1L, statement.getLong(0))
            }

            connection.prepare("PRAGMA table_info(cached_dialogs)").use { statement ->
                val columns = mutableListOf<String>()

                while (statement.step()) {
                    columns += statement.getText(1)
                }

                assertTrue("payload" !in columns)
                assertTrue("title" in columns)
            }
        } finally {
            connection.close()
            Files.deleteIfExists(databasePath)
        }
    }

    @Test
    fun `a version 1 database is dropped instead of decoded`() = runBlocking {
        val databasePath = Files.createTempFile("scrollix-cache-v1-test", ".db")
        Files.deleteIfExists(databasePath)

        val helper = MigrationTestHelper(
            schemaDirectoryPath = schemaDirectory(),
            databasePath = databasePath,
            driver = BundledSQLiteDriver(),
            databaseClass = ScrollixCacheDatabase::class
        )

        val legacyConnection = helper.createDatabase(1)

        try {
            legacyConnection.execSQL(
                "INSERT INTO cached_dialogs (accountId, payload, updatedAt) " +
                    "VALUES ('account', '{}', 1)"
            )
            legacyConnection.execSQL(
                "INSERT INTO cached_messages (accountId, providerDialogId, payload, updatedAt) " +
                    "VALUES ('account', '1', '[]', 1)"
            )
        } finally {
            legacyConnection.close()
        }

        val database = Room.databaseBuilder<ScrollixCacheDatabase>(
            name = databasePath.toAbsolutePath().toString()
        )
            .setDriver(BundledSQLiteDriver())
            .fallbackToDestructiveMigrationFrom(dropAllTables = true, 1)
            .build()

        try {
            assertEquals(emptyList(), database.cacheDao().dialogs("account"))
            assertEquals(emptyList(), database.cacheDao().messages("account", "1"))
        } finally {
            database.close()
            Files.deleteIfExists(databasePath)
        }
    }

    private fun schemaDirectory(): Path {
        val candidates = listOf(
            Path.of("schemas"),
            Path.of("shared", "schemas"),
            Path.of(System.getProperty("user.dir"), "shared", "schemas")
        )

        return candidates.firstOrNull { candidate -> candidate.exists() }
            ?: error("Exported Room schemas were not found. Build the shared module first.")
    }

    private fun databaseSchemaDirectory(): Path {
        return schemaDirectory().resolve(
            "com.mrboomdev.scrollix.data.cache.ScrollixCacheDatabase"
        )
    }
}

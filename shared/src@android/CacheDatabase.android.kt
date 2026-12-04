package com.mrboomdev.scrollix.data.cache

import com.mrboomdev.scrollix.data.storage.AndroidAppContext
import com.mrboomdev.scrollix.data.storage.createPlatformStorage

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver

internal actual fun createCacheDatabase(): ScrollixCacheDatabase {
    val storage = createPlatformStorage()

    // SQLite can't create the database file inside a missing directory.
    storage.ensureDirectory("cache")

    return Room.databaseBuilder<ScrollixCacheDatabase>(
        context = AndroidAppContext.context,
        name = storage.absolutePath("cache/scrollix-cache.db")
    )
        .setDriver(BundledSQLiteDriver())
        // Version 1 stored dialogs and messages as serialized payloads. The
        // cache is rebuildable, so an upgrade drops those rows instead of
        // reading them; future bumps must add a real migration here.
        .fallbackToDestructiveMigrationFrom(dropAllTables = true, 1)
        .build()
}

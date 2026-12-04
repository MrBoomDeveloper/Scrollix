package com.mrboomdev.scrollix.data.cache

import androidx.room3.ConstructedBy
import androidx.room3.Database
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor

/**
 * Schema version of the cache database. Bumping it requires an explicit Room
 * migration or a deliberate destructive fallback in every platform builder;
 * the cache is rebuildable, but losing it on upgrade must be a decision, not
 * a side effect. Version 2 replaced the serialized dialog and message payloads
 * with typed rows and child tables.
 */
internal const val CacheDatabaseVersion = 2

@Database(
    entities = [
        CachedDialogsEntity::class,
        CachedDialogFolderIdEntity::class,
        CachedDialogFolderPositionEntity::class,
        CachedDialogWallpaperColorEntity::class,
        CachedMessagesEntity::class,
        CachedMessageIdEntity::class,
        CachedMediaEntity::class,
        CachedMediaQualityEntity::class,
        CachedCustomEmojiEntity::class,
        CachedTextFormatEntity::class,
        CachedPollEntity::class,
        CachedPollOptionEntity::class,
        CachedPollCorrectOptionEntity::class,
        CachedChecklistEntity::class,
        CachedChecklistTaskEntity::class,
        CachedGiftEntity::class,
        CachedInvoiceEntity::class,
        CachedSchedulingEntity::class,
        CachedRichBlockEntity::class,
        CachedRichSpanEntity::class,
        CachedLinkPreviewEntity::class,
        CachedLocationEntity::class,
        CachedReplyEntity::class,
        CachedMessageButtonEntity::class,
        CachedReplyKeyboardEntity::class,
        CachedReplyKeyboardButtonEntity::class,
        CachedReactionEntity::class,
        CachedReactionIdEntity::class,
        CachedReactionAvatarEntity::class,
        CachedReactionReactorEntity::class
    ],
    version = CacheDatabaseVersion,
    exportSchema = true
)
@ConstructedBy(ScrollixCacheDatabaseConstructor::class)
internal abstract class ScrollixCacheDatabase : RoomDatabase() {
    abstract fun cacheDao(): CacheDao
}

@Suppress("KotlinNoActualForExpect")
internal expect object ScrollixCacheDatabaseConstructor :
    RoomDatabaseConstructor<ScrollixCacheDatabase> {
    override fun initialize(): ScrollixCacheDatabase
}

internal expect fun createCacheDatabase(): ScrollixCacheDatabase

/** One database per process, shared by every account through the account column. */
internal object CacheDatabaseProvider {
    val database: ScrollixCacheDatabase by lazy { createCacheDatabase() }
}

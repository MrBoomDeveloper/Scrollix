package com.mrboomdev.scrollix.data.cache

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query

/** One cached chat window and the size of its message rows. */
internal data class CachedMessageSize(
    val accountId: String,
    val providerDialogId: String,
    val sizeBytes: Long
)

/**
 * Every read returns plain rows; the cache store assembles them into models.
 * Child tables are keyed by the same account/dialog/message triple as their
 * parent, so a chat window is replaced without touching other chats.
 */
@Dao
internal abstract class CacheDao {
    @Query("SELECT * FROM cached_dialogs WHERE accountId = :accountId")
    abstract suspend fun dialogs(accountId: String): List<CachedDialogsEntity>

    @Query("SELECT * FROM cached_dialog_folder_ids WHERE accountId = :accountId")
    abstract suspend fun dialogFolderIds(accountId: String): List<CachedDialogFolderIdEntity>

    @Query("SELECT * FROM cached_dialog_folder_positions WHERE accountId = :accountId")
    abstract suspend fun dialogFolderPositions(accountId: String): List<CachedDialogFolderPositionEntity>

    @Query("SELECT * FROM cached_dialog_wallpaper_colors WHERE accountId = :accountId")
    abstract suspend fun dialogWallpaperColors(accountId: String): List<CachedDialogWallpaperColorEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putDialogs(entities: List<CachedDialogsEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putDialogFolderIds(entities: List<CachedDialogFolderIdEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putDialogFolderPositions(entities: List<CachedDialogFolderPositionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putDialogWallpaperColors(entities: List<CachedDialogWallpaperColorEntity>)

    @Query("DELETE FROM cached_dialogs WHERE accountId = :accountId")
    abstract suspend fun deleteDialogs(accountId: String)

    @Query("DELETE FROM cached_dialog_folder_ids WHERE accountId = :accountId")
    abstract suspend fun deleteDialogFolderIds(accountId: String)

    @Query("DELETE FROM cached_dialog_folder_positions WHERE accountId = :accountId")
    abstract suspend fun deleteDialogFolderPositions(accountId: String)

    @Query("DELETE FROM cached_dialog_wallpaper_colors WHERE accountId = :accountId")
    abstract suspend fun deleteDialogWallpaperColors(accountId: String)

    @Query("DELETE FROM cached_dialogs")
    abstract suspend fun clearDialogs()

    @Query("DELETE FROM cached_dialog_folder_ids")
    abstract suspend fun clearDialogFolderIds()

    @Query("DELETE FROM cached_dialog_folder_positions")
    abstract suspend fun clearDialogFolderPositions()

    @Query("DELETE FROM cached_dialog_wallpaper_colors")
    abstract suspend fun clearDialogWallpaperColors()

    @Query(
        "SELECT COALESCE(SUM(" +
            "LENGTH(title) + LENGTH(preview) + LENGTH(draftText) + " +
            "LENGTH(COALESCE(statusText, '')) + LENGTH(COALESCE(phoneNumber, '')) + " +
            "LENGTH(COALESCE(username, ''))" +
            "), 0) FROM cached_dialogs"
    )
    abstract suspend fun dialogsSize(): Long

    @Query("SELECT * FROM cached_messages WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun messages(accountId: String, providerDialogId: String): List<CachedMessagesEntity>

    @Query("SELECT * FROM cached_message_ids WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun messageIds(accountId: String, providerDialogId: String): List<CachedMessageIdEntity>

    @Query("SELECT * FROM cached_message_media WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun media(accountId: String, providerDialogId: String): List<CachedMediaEntity>

    @Query("SELECT * FROM cached_media_qualities WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun mediaQualities(accountId: String, providerDialogId: String): List<CachedMediaQualityEntity>

    @Query("SELECT * FROM cached_custom_emojis WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun customEmojis(accountId: String, providerDialogId: String): List<CachedCustomEmojiEntity>

    @Query("SELECT * FROM cached_text_formats WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun textFormats(accountId: String, providerDialogId: String): List<CachedTextFormatEntity>

    @Query("SELECT * FROM cached_message_polls WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun polls(accountId: String, providerDialogId: String): List<CachedPollEntity>

    @Query("SELECT * FROM cached_poll_options WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun pollOptions(accountId: String, providerDialogId: String): List<CachedPollOptionEntity>

    @Query("SELECT * FROM cached_poll_correct_options WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun pollCorrectOptions(accountId: String, providerDialogId: String): List<CachedPollCorrectOptionEntity>

    @Query("SELECT * FROM cached_checklists WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun checklists(accountId: String, providerDialogId: String): List<CachedChecklistEntity>

    @Query("SELECT * FROM cached_checklist_tasks WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun checklistTasks(accountId: String, providerDialogId: String): List<CachedChecklistTaskEntity>

    @Query("SELECT * FROM cached_message_gifts WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun gifts(accountId: String, providerDialogId: String): List<CachedGiftEntity>

    @Query("SELECT * FROM cached_message_invoices WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun invoices(accountId: String, providerDialogId: String): List<CachedInvoiceEntity>

    @Query("SELECT * FROM cached_message_scheduling WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun schedulings(accountId: String, providerDialogId: String): List<CachedSchedulingEntity>

    @Query("SELECT * FROM cached_rich_blocks WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun richBlocks(accountId: String, providerDialogId: String): List<CachedRichBlockEntity>

    @Query("SELECT * FROM cached_rich_spans WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun richSpans(accountId: String, providerDialogId: String): List<CachedRichSpanEntity>

    @Query("SELECT * FROM cached_link_previews WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun linkPreviews(accountId: String, providerDialogId: String): List<CachedLinkPreviewEntity>

    @Query("SELECT * FROM cached_message_locations WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun locations(accountId: String, providerDialogId: String): List<CachedLocationEntity>

    @Query("SELECT * FROM cached_message_replies WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun replies(accountId: String, providerDialogId: String): List<CachedReplyEntity>

    @Query("SELECT * FROM cached_message_buttons WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun buttons(accountId: String, providerDialogId: String): List<CachedMessageButtonEntity>

    @Query("SELECT * FROM cached_reply_keyboards WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun replyKeyboards(accountId: String, providerDialogId: String): List<CachedReplyKeyboardEntity>

    @Query(
        "SELECT * FROM cached_reply_keyboard_buttons " +
            "WHERE accountId = :accountId AND providerDialogId = :providerDialogId"
    )
    abstract suspend fun replyKeyboardButtons(accountId: String, providerDialogId: String):
        List<CachedReplyKeyboardButtonEntity>

    @Query("SELECT * FROM cached_message_reactions WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun reactions(accountId: String, providerDialogId: String): List<CachedReactionEntity>

    @Query("SELECT * FROM cached_reaction_ids WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun reactionIds(accountId: String, providerDialogId: String): List<CachedReactionIdEntity>

    @Query("SELECT * FROM cached_reaction_avatars WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun reactionAvatars(accountId: String, providerDialogId: String): List<CachedReactionAvatarEntity>

    @Query("SELECT * FROM cached_reaction_reactors WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun reactionReactors(accountId: String, providerDialogId: String): List<CachedReactionReactorEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putMessages(entities: List<CachedMessagesEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putMessageIds(entities: List<CachedMessageIdEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putMedia(entities: List<CachedMediaEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putMediaQualities(entities: List<CachedMediaQualityEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putCustomEmojis(entities: List<CachedCustomEmojiEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putTextFormats(entities: List<CachedTextFormatEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putPolls(entities: List<CachedPollEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putPollOptions(entities: List<CachedPollOptionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putPollCorrectOptions(entities: List<CachedPollCorrectOptionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putChecklists(entities: List<CachedChecklistEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putChecklistTasks(entities: List<CachedChecklistTaskEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putGifts(entities: List<CachedGiftEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putInvoices(entities: List<CachedInvoiceEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putSchedulings(entities: List<CachedSchedulingEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putRichBlocks(entities: List<CachedRichBlockEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putRichSpans(entities: List<CachedRichSpanEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putLinkPreviews(entities: List<CachedLinkPreviewEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putLocations(entities: List<CachedLocationEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putReplies(entities: List<CachedReplyEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putButtons(entities: List<CachedMessageButtonEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putReplyKeyboards(entities: List<CachedReplyKeyboardEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putReplyKeyboardButtons(entities: List<CachedReplyKeyboardButtonEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putReactions(entities: List<CachedReactionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putReactionIds(entities: List<CachedReactionIdEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putReactionAvatars(entities: List<CachedReactionAvatarEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun putReactionReactors(entities: List<CachedReactionReactorEntity>)

    @Query("DELETE FROM cached_messages WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteMessages(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_messages WHERE accountId = :accountId")
    abstract suspend fun deleteMessages(accountId: String)

    @Query("DELETE FROM cached_message_ids WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteMessageIds(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_message_media WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteMedia(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_media_qualities WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteMediaQualities(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_custom_emojis WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteCustomEmojis(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_text_formats WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteTextFormats(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_message_polls WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deletePolls(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_poll_options WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deletePollOptions(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_poll_correct_options WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deletePollCorrectOptions(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_checklists WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteChecklists(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_checklist_tasks WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteChecklistTasks(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_message_gifts WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteGifts(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_message_invoices WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteInvoices(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_message_scheduling WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteSchedulings(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_rich_blocks WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteRichBlocks(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_rich_spans WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteRichSpans(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_link_previews WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteLinkPreviews(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_message_locations WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteLocations(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_message_replies WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteReplies(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_message_buttons WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteButtons(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_reply_keyboards WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteReplyKeyboards(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_reply_keyboard_buttons WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteReplyKeyboardButtons(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_message_reactions WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteReactions(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_reaction_ids WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteReactionIds(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_reaction_avatars WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteReactionAvatars(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_reaction_reactors WHERE accountId = :accountId AND providerDialogId = :providerDialogId")
    abstract suspend fun deleteReactionReactors(accountId: String, providerDialogId: String)

    @Query("DELETE FROM cached_message_ids WHERE accountId = :accountId")
    abstract suspend fun deleteMessageIdsByAccount(accountId: String)

    @Query("DELETE FROM cached_message_media WHERE accountId = :accountId")
    abstract suspend fun deleteMediaByAccount(accountId: String)

    @Query("DELETE FROM cached_media_qualities WHERE accountId = :accountId")
    abstract suspend fun deleteMediaQualitiesByAccount(accountId: String)

    @Query("DELETE FROM cached_custom_emojis WHERE accountId = :accountId")
    abstract suspend fun deleteCustomEmojisByAccount(accountId: String)

    @Query("DELETE FROM cached_text_formats WHERE accountId = :accountId")
    abstract suspend fun deleteTextFormatsByAccount(accountId: String)

    @Query("DELETE FROM cached_message_polls WHERE accountId = :accountId")
    abstract suspend fun deletePollsByAccount(accountId: String)

    @Query("DELETE FROM cached_poll_options WHERE accountId = :accountId")
    abstract suspend fun deletePollOptionsByAccount(accountId: String)

    @Query("DELETE FROM cached_poll_correct_options WHERE accountId = :accountId")
    abstract suspend fun deletePollCorrectOptionsByAccount(accountId: String)

    @Query("DELETE FROM cached_checklists WHERE accountId = :accountId")
    abstract suspend fun deleteChecklistsByAccount(accountId: String)

    @Query("DELETE FROM cached_checklist_tasks WHERE accountId = :accountId")
    abstract suspend fun deleteChecklistTasksByAccount(accountId: String)

    @Query("DELETE FROM cached_message_gifts WHERE accountId = :accountId")
    abstract suspend fun deleteGiftsByAccount(accountId: String)

    @Query("DELETE FROM cached_message_invoices WHERE accountId = :accountId")
    abstract suspend fun deleteInvoicesByAccount(accountId: String)

    @Query("DELETE FROM cached_message_scheduling WHERE accountId = :accountId")
    abstract suspend fun deleteSchedulingsByAccount(accountId: String)

    @Query("DELETE FROM cached_rich_blocks WHERE accountId = :accountId")
    abstract suspend fun deleteRichBlocksByAccount(accountId: String)

    @Query("DELETE FROM cached_rich_spans WHERE accountId = :accountId")
    abstract suspend fun deleteRichSpansByAccount(accountId: String)

    @Query("DELETE FROM cached_link_previews WHERE accountId = :accountId")
    abstract suspend fun deleteLinkPreviewsByAccount(accountId: String)

    @Query("DELETE FROM cached_message_locations WHERE accountId = :accountId")
    abstract suspend fun deleteLocationsByAccount(accountId: String)

    @Query("DELETE FROM cached_message_replies WHERE accountId = :accountId")
    abstract suspend fun deleteRepliesByAccount(accountId: String)

    @Query("DELETE FROM cached_message_buttons WHERE accountId = :accountId")
    abstract suspend fun deleteButtonsByAccount(accountId: String)

    @Query("DELETE FROM cached_reply_keyboards WHERE accountId = :accountId")
    abstract suspend fun deleteReplyKeyboardsByAccount(accountId: String)

    @Query("DELETE FROM cached_reply_keyboard_buttons WHERE accountId = :accountId")
    abstract suspend fun deleteReplyKeyboardButtonsByAccount(accountId: String)

    @Query("DELETE FROM cached_message_reactions WHERE accountId = :accountId")
    abstract suspend fun deleteReactionsByAccount(accountId: String)

    @Query("DELETE FROM cached_reaction_ids WHERE accountId = :accountId")
    abstract suspend fun deleteReactionIdsByAccount(accountId: String)

    @Query("DELETE FROM cached_reaction_avatars WHERE accountId = :accountId")
    abstract suspend fun deleteReactionAvatarsByAccount(accountId: String)

    @Query("DELETE FROM cached_reaction_reactors WHERE accountId = :accountId")
    abstract suspend fun deleteReactionReactorsByAccount(accountId: String)

    @Query("DELETE FROM cached_messages")
    abstract suspend fun clearMessages()

    @Query("DELETE FROM cached_message_ids")
    abstract suspend fun clearMessageIds()

    @Query("DELETE FROM cached_message_media")
    abstract suspend fun clearMedia()

    @Query("DELETE FROM cached_media_qualities")
    abstract suspend fun clearMediaQualities()

    @Query("DELETE FROM cached_custom_emojis")
    abstract suspend fun clearCustomEmojis()

    @Query("DELETE FROM cached_text_formats")
    abstract suspend fun clearTextFormats()

    @Query("DELETE FROM cached_message_polls")
    abstract suspend fun clearPolls()

    @Query("DELETE FROM cached_poll_options")
    abstract suspend fun clearPollOptions()

    @Query("DELETE FROM cached_poll_correct_options")
    abstract suspend fun clearPollCorrectOptions()

    @Query("DELETE FROM cached_checklists")
    abstract suspend fun clearChecklists()

    @Query("DELETE FROM cached_checklist_tasks")
    abstract suspend fun clearChecklistTasks()

    @Query("DELETE FROM cached_message_gifts")
    abstract suspend fun clearGifts()

    @Query("DELETE FROM cached_message_invoices")
    abstract suspend fun clearInvoices()

    @Query("DELETE FROM cached_message_scheduling")
    abstract suspend fun clearSchedulings()

    @Query("DELETE FROM cached_rich_blocks")
    abstract suspend fun clearRichBlocks()

    @Query("DELETE FROM cached_rich_spans")
    abstract suspend fun clearRichSpans()

    @Query("DELETE FROM cached_link_previews")
    abstract suspend fun clearLinkPreviews()

    @Query("DELETE FROM cached_message_locations")
    abstract suspend fun clearLocations()

    @Query("DELETE FROM cached_message_replies")
    abstract suspend fun clearReplies()

    @Query("DELETE FROM cached_message_buttons")
    abstract suspend fun clearButtons()

    @Query("DELETE FROM cached_reply_keyboards")
    abstract suspend fun clearReplyKeyboards()

    @Query("DELETE FROM cached_reply_keyboard_buttons")
    abstract suspend fun clearReplyKeyboardButtons()

    @Query("DELETE FROM cached_message_reactions")
    abstract suspend fun clearReactions()

    @Query("DELETE FROM cached_reaction_ids")
    abstract suspend fun clearReactionIds()

    @Query("DELETE FROM cached_reaction_avatars")
    abstract suspend fun clearReactionAvatars()

    @Query("DELETE FROM cached_reaction_reactors")
    abstract suspend fun clearReactionReactors()

    @Query(
        "SELECT COALESCE(SUM(" +
            "LENGTH(text) + LENGTH(COALESCE(senderName, '')) + " +
            "LENGTH(COALESCE(forwardedFromName, ''))" +
            "), 0) FROM cached_messages"
    )
    abstract suspend fun messagesSize(): Long

    @Query(
        "SELECT accountId, providerDialogId, " +
            "SUM(LENGTH(text) + LENGTH(COALESCE(senderName, '')) + " +
            "LENGTH(COALESCE(forwardedFromName, ''))) AS sizeBytes " +
            "FROM cached_messages GROUP BY accountId, providerDialogId"
    )
    abstract suspend fun messageSizes(): List<CachedMessageSize>
}

package com.mrboomdev.scrollix.data.model

import androidx.compose.runtime.Stable

enum class StickerPackKind {
    Sticker,
    CustomEmoji
}

/**
 * A sticker pack installed on the account. Items are loaded lazily.
 * [thumbnailFileId] points to the pack's featured sticker preview, so the
 * picker can show it without loading the whole set.
 */
@Stable
data class StickerPack(
    val id: Long,
    val title: String,
    val isInstalled: Boolean = true,
    val thumbnailFileId: Int? = null
)
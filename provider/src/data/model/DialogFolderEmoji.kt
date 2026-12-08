package com.mrboomdev.scrollix.data.model

import androidx.compose.runtime.Stable
import kotlinx.serialization.Serializable

@Stable
@Serializable
data class DialogFolderEmoji(
    val customEmojiId: Long,
    val offset: Int,
    val length: Int,
    val fallback: String,
    val needsRepainting: Boolean = false,
    val format: DialogFolderEmojiFormat = DialogFolderEmojiFormat.Unknown,
    val thumbnail: ByteArray? = null,
    val data: ByteArray? = null
)

@Serializable
enum class DialogFolderEmojiFormat {
    Tgs,
    Webp,
    Webm,
    Unknown
}
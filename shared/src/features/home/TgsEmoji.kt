package com.mrboomdev.scrollix.features.home

import com.mrboomdev.scrollix.data.media.gunzip
import com.mrboomdev.scrollix.data.model.DialogFolderEmoji

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.Dp

@Composable
internal fun TgsFolderEmoji(
    emoji: DialogFolderEmoji,
    size: Dp,
    color: Color,
    colorFilter: ColorFilter?,
    contentModifier: Modifier? = null,
    showFallback: Boolean = true
) {
    val data = emoji.data

    if (data == null) {
        StaticFolderEmoji(emoji, size, color, colorFilter, contentModifier, showFallback)
        return
    }

    val json = gunzip(data)?.decodeToString() ?: run {
        StaticFolderEmoji(emoji, size, color, colorFilter, contentModifier, showFallback)
        return
    }

    TgsAnimatedImage(
        json = json,
        modifier = contentModifier ?: Modifier.size(size),
        tint = if (emoji.needsRepainting) color else null
    )
}

/**
 * A decoded TGS JSON. Android needs the native Lottie view: Compottie's Common
 * renderer silently dropped some Telegram stickers on that target, while the
 * desktop keeps Compottie/Skia.
 */
@Composable
internal expect fun TgsAnimatedImage(
    json: String,
    modifier: Modifier,
    tint: Color? = null
)

package com.mrboomdev.scrollix.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Material Symbols `thumb_up` (filled).
 *
 * Generated from
 * `symbols/web/thumb_up/materialsymbolsoutlined/thumb_up_fill1_24px.svg`
 * in <https://github.com/google/material-design-icons>. Symbols paths are
 * authored in a `0 -960 960 960` viewport, so the group lifts them back onto
 * the canvas that Compose expects.
 */
@Suppress("CheckReturnValue")
internal val like_icon_filled: ImageVector by lazy {
    ImageVector.Builder(
        name = "thumb_up_filled",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 960f,
        viewportHeight = 960f
    ).apply {
        addGroup(translationY = 960f)

        addPath(
            pathData = addPathNodes(
                "M720-120H320v-520l280-280 50 50q7 7 11.5 19t4.5 23v14l-44 174h218" +
                    "q32 0 56 24t24 56v80q0 7-1.5 15t-4.5 15L794-168q-9 20-30 34t-44 14Z" +
                    "M240-640v520H80v-520h160Z"
            ),
            fill = SolidColor(Color.Black)
        )

        clearGroup()
    }.build()
}

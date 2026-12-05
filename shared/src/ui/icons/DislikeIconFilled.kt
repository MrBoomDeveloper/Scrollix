package com.mrboomdev.scrollix.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Material Symbols `thumb_down` (filled).
 *
 * Generated from
 * `symbols/web/thumb_down/materialsymbolsoutlined/thumb_down_fill1_24px.svg`
 * in <https://github.com/google/material-design-icons>. Symbols paths are
 * authored in a `0 -960 960 960` viewport, so the group lifts them back onto
 * the canvas that Compose expects.
 */
@Suppress("CheckReturnValue")
internal val dislike_icon_filled: ImageVector by lazy {
    ImageVector.Builder(
        name = "thumb_down_filled",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 960f,
        viewportHeight = 960f
    ).apply {
        addGroup(translationY = 960f)

        addPath(
            pathData = addPathNodes(
                "M240-840h400v520L360-40l-50-50q-7-7-11.5-19t-4.5-23v-14l44-174H120" +
                    "q-32 0-56-24t-24-56v-80q0-7 1.5-15t4.5-15l120-282q9-20 30-34t44-14Z" +
                    "m480 520v-520h160v520H720Z"
            ),
            fill = SolidColor(Color.Black)
        )

        clearGroup()
    }.build()
}

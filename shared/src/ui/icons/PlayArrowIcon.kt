package com.mrboomdev.scrollix.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Material Symbols `play_arrow` (outlined).
 *
 * Generated from
 * `symbols/web/play_arrow/materialsymbolsoutlined/play_arrow_24px.svg`
 * in <https://github.com/google/material-design-icons>. Symbols paths are
 * authored in a `0 -960 960 960` viewport, so the group lifts them back onto
 * the canvas that Compose expects.
 */
@Suppress("CheckReturnValue")
internal val play_arrow_icon: ImageVector by lazy {
    ImageVector.Builder(
        name = "play_arrow",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 960f,
        viewportHeight = 960f
    ).apply {
        addGroup(translationY = 960f)

        addPath(
            pathData = addPathNodes(
                "M320-200v-560l440 280-440 280Z" +
                    "m80-280Zm0 134 210-134-210-134v268Z"
            ),
            fill = SolidColor(Color.Black)
        )

        clearGroup()
    }.build()
}

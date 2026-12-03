package com.mrboomdev.scrollix.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Material Symbols `pause` (outlined).
 *
 * Generated from
 * `symbols/web/pause/materialsymbolsoutlined/pause_24px.svg`
 * in <https://github.com/google/material-design-icons>. Symbols paths are
 * authored in a `0 -960 960 960` viewport, so the group lifts them back onto
 * the canvas that Compose expects.
 */
@Suppress("CheckReturnValue")
internal val pause_icon: ImageVector by lazy {
    ImageVector.Builder(
        name = "pause",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 960f,
        viewportHeight = 960f
    ).apply {
        addGroup(translationY = 960f)

        addPath(
            pathData = addPathNodes(
                "M520-200v-560h240v560H520Z" +
                    "m-320 0v-560h240v560H200Z" +
                    "m400-80h80v-400h-80v400Z" +
                    "m-320 0h80v-400h-80v400Z" +
                    "m0-400v400-400Z" +
                    "m320 0v400-400Z"
            ),
            fill = SolidColor(Color.Black)
        )

        clearGroup()
    }.build()
}

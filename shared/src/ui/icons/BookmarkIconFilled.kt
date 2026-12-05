package com.mrboomdev.scrollix.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Material Symbols `bookmark` (filled).
 *
 * Generated from
 * `symbols/web/bookmark/materialsymbolsoutlined/bookmark_fill1_24px.svg`
 * in <https://github.com/google/material-design-icons>. Symbols paths are
 * authored in a `0 -960 960 960` viewport, so the group lifts them back onto
 * the canvas that Compose expects.
 */
@Suppress("CheckReturnValue")
internal val bookmark_icon_filled: ImageVector by lazy {
    ImageVector.Builder(
        name = "bookmark_filled",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 960f,
        viewportHeight = 960f
    ).apply {
        addGroup(translationY = 960f)

        addPath(
            pathData = addPathNodes(
                "M200-120v-640q0-33 23.5-56.5T280-840h400q33 0 56.5 23.5T760-760v640" +
                    "L480-240 200-120Z"
            ),
            fill = SolidColor(Color.Black)
        )

        clearGroup()
    }.build()
}

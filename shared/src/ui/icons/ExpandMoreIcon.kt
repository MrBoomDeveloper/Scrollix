package com.mrboomdev.scrollix.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Material Symbols `expand_more` (outlined).
 *
 * Generated from
 * `symbols/web/expand_more/materialsymbolsoutlined/expand_more_24px.svg`
 * in <https://github.com/google/material-design-icons>. Symbols paths are
 * authored in a `0 -960 960 960` viewport, so the group lifts them back onto
 * the canvas that Compose expects.
 */
@Suppress("CheckReturnValue")
internal val expand_more_icon: ImageVector by lazy {
    ImageVector.Builder(
        name = "expand_more",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 960f,
        viewportHeight = 960f
    ).apply {
        addGroup(translationY = 960f)

        addPath(
            pathData = addPathNodes("M480-345 240-585l56-56 184 184 184-184 56 56-240 240Z"),
            fill = SolidColor(Color.Black)
        )

        clearGroup()
    }.build()
}

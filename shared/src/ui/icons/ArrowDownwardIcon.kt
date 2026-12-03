package com.mrboomdev.scrollix.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Material Symbols `arrow_downward` (outlined).
 *
 * Generated from
 * `symbols/web/arrow_downward/materialsymbolsoutlined/arrow_downward_24px.svg`
 * in <https://github.com/google/material-design-icons>. Symbols paths are
 * authored in a `0 -960 960 960` viewport, so the group lifts them back onto
 * the canvas that Compose expects.
 */
@Suppress("CheckReturnValue")
internal val arrow_downward_icon: ImageVector by lazy {
    ImageVector.Builder(
        name = "arrow_downward",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 960f,
        viewportHeight = 960f
    ).apply {
        addGroup(translationY = 960f)

        addPath(
            pathData = addPathNodes(
                "M440-800v487L216-537l-56 57 320 320 320-320-56-57-224 224v-487h-80Z"
            ),
            fill = SolidColor(Color.Black)
        )

        clearGroup()
    }.build()
}

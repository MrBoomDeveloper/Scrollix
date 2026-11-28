package com.mrboomdev.scrollix.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Material Symbols `shield` (outlined).
 *
 * Generated from
 * `symbols/web/shield/materialsymbolsoutlined/shield_24px.svg`
 * in <https://github.com/google/material-design-icons>. Symbols paths are
 * authored in a `0 -960 960 960` viewport, so the group lifts them back onto
 * the canvas that Compose expects.
 */
@Suppress("CheckReturnValue")
internal val shield_icon: ImageVector by lazy {
    ImageVector.Builder(
        name = "shield",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 960f,
        viewportHeight = 960f
    ).apply {
        addGroup(translationY = 960f)

        addPath(
            pathData = addPathNodes(
                "M480-80q-139-35-229.5-159.5T160-516v-244l320-120 320 120v244q0 " +
                    "152-90.5 276.5T480-80Zm0-84q104-33 172-132t68-220v-189l-240-90-" +
                    "240 90v189q0 121 68 220t172 132Zm0-316Z"
            ),
            fill = SolidColor(Color.Black)
        )

        clearGroup()
    }.build()
}

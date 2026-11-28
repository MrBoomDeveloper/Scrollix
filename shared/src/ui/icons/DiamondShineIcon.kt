package com.mrboomdev.scrollix.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Material Symbols `diamond_shine` (outlined).
 *
 * Generated from
 * `symbols/web/diamond_shine/materialsymbolsoutlined/diamond_shine_24px.svg`
 * in <https://github.com/google/material-design-icons>. Symbols paths are
 * authored in a `0 -960 960 960` viewport, so the group lifts them back onto
 * the canvas that Compose expects.
 */
@Suppress("CheckReturnValue")
internal val diamond_shine_icon: ImageVector by lazy {
    ImageVector.Builder(
        name = "diamond_shine",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 960f,
        viewportHeight = 960f
    ).apply {
        addGroup(translationY = 960f)

        addPath(
            pathData = addPathNodes(
                "M480-80 120-436l200-244h320l200 244L480-80Z" +
                    "M183-680l-85-85 57-56 85 85-57 56Z" +
                    "m257-80v-120h80v120h-80Z" +
                    "m335 80-57-57 85-85 57 57-85 85Z" +
                    "M480-192l210-208H270l210 208Z" +
                    "M358-600l-99 120h442l-99-120H358Z"
            ),
            fill = SolidColor(Color.Black)
        )

        clearGroup()
    }.build()
}

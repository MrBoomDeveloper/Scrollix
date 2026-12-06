package com.mrboomdev.scrollix.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Material Symbols `logout` (outlined).
 *
 * Generated from
 * `symbols/web/logout/materialsymbolsoutlined/logout_24px.svg`
 * in <https://github.com/google/material-design-icons>. Symbols paths are
 * authored in a `0 -960 960 960` viewport, so the group lifts them back onto
 * the canvas that Compose expects.
 */
@Suppress("CheckReturnValue")
internal val logout_icon: ImageVector by lazy {
    ImageVector.Builder(
        name = "logout",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 960f,
        viewportHeight = 960f
    ).apply {
        addGroup(translationY = 960f)

        addPath(
            pathData = addPathNodes(
                "M200-120q-33 0-56.5-23.5T120-200v-560q0-33 23.5-56.5T200-840h280v80H200v560h280v80H200Z" +
                    "m440-160-55-58 102-102H360v-80h327L585-622l55-58 200 200-200 200Z"
            ),
            fill = SolidColor(Color.Black)
        )

        clearGroup()
    }.build()
}

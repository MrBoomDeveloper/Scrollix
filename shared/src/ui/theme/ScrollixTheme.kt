package com.mrboomdev.scrollix.ui.theme

import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.rememberDynamicColorScheme
import com.mrboomdev.scrollix.data.storage.AppSettingsStore

/**
 * The app theme. The palette is generated from the accent chosen in Settings,
 * then the AMOLED surfaces are written over it: the app is always pure black
 * outside bubbles, whatever the accent is.
 */
@Composable
fun ScrollixTheme(content: @Composable () -> Unit) {
    val settings by AppSettingsStore.state.collectAsState()

    val accentSeed = Color(settings.accentColor.seedArgb)

    val colorScheme = rememberDynamicColorScheme(
        seedColor = accentSeed,
        // Expressive rotates the secondary palette to the opposite hue. The
        // app uses secondary for the same branded accents as primary, so it
        // has to stay in the accent's hue family rather than become, say, a
        // green tint on a pink theme.
        secondary = accentSeed,
        isDark = true,
        isAmoled = true,
        style = PaletteStyle.Expressive,
        specVersion = ColorSpec.SpecVersion.SPEC_2025,
        modifyColorScheme = { generated ->
            generated.copy(
                background = Color.Black,
                surface = Color.Black,
                surfaceContainer = Color(0xFF050505),
                surfaceContainerHigh = Color(0xFF151515),
                surfaceContainerHighest = Color(0xFF202020)
            )
        }
    )

    MaterialExpressiveTheme(
        content = content,
        typography = scrollixTypography(),
        colorScheme = colorScheme
    )
}

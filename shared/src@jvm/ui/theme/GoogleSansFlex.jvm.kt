package com.mrboomdev.scrollix.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.mrboomdev.scrollix.resources.Res
import com.mrboomdev.scrollix.resources.google_sans_flex_bold
import com.mrboomdev.scrollix.resources.google_sans_flex_medium
import com.mrboomdev.scrollix.resources.google_sans_flex_regular
import org.jetbrains.compose.resources.Font

/**
 * The desktop renderer resolves a face by family and style, so a variable file
 * would always draw its default instance. The three static instances carry the
 * weight inside the file, which is what this platform can actually select.
 */
@Composable
internal actual fun googleSansFlexFamily(): FontFamily = FontFamily(
    Font(
        resource = Res.font.google_sans_flex_regular,
        weight = FontWeight.Normal,
        style = FontStyle.Normal
    ),
    Font(
        resource = Res.font.google_sans_flex_medium,
        weight = FontWeight.Medium,
        style = FontStyle.Normal
    ),
    Font(
        resource = Res.font.google_sans_flex_bold,
        weight = FontWeight.Bold,
        style = FontStyle.Normal
    )
)

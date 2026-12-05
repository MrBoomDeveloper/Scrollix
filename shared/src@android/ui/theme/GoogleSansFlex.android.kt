package com.mrboomdev.scrollix.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import com.mrboomdev.scrollix.resources.Res
import com.mrboomdev.scrollix.resources.google_sans_flex
import org.jetbrains.compose.resources.Font

/**
 * The variable font, declared once per weight.
 *
 * Every entry points at the same file: the platform instantiates the `wght`
 * axis for the weight a text style asks for, so thin through black are all the
 * real shapes of the family instead of three files and synthetic in-betweens.
 */
@Composable
internal actual fun googleSansFlexFamily(): FontFamily = FontFamily(
    weighted(FontWeight.Thin),
    weighted(FontWeight.ExtraLight),
    weighted(FontWeight.Light),
    weighted(FontWeight.Normal),
    weighted(FontWeight.Medium),
    weighted(FontWeight.SemiBold),
    weighted(FontWeight.Bold),
    weighted(FontWeight.ExtraBold),
    weighted(FontWeight.Black)
)

@Composable
private fun weighted(weight: FontWeight) = Font(
    resource = Res.font.google_sans_flex,
    weight = weight,
    style = FontStyle.Normal
)

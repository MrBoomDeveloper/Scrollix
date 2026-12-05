package com.mrboomdev.scrollix.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontFamily

/**
 * The family every text style of the app uses.
 *
 * Android loads the variable Google Sans Flex file, so each weight between 100
 * and 900 is a real instance of the font rather than three static files plus
 * whatever the renderer synthesizes between them. The desktop renderer picks a
 * face by family and weight and does not instance the `wght` axis of a variable
 * file, so it keeps the static instances, where the weight is part of the file.
 */
@Composable
internal expect fun googleSansFlexFamily(): FontFamily

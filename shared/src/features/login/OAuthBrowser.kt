package com.mrboomdev.scrollix.features.login

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Embedded browser for a provider's sign-in page.
 *
 * The page is kept inside the app so its result can be read without
 * registering a custom URL scheme with the operating system. A provider that
 * answers with a redirect recognizes it by [redirectUri] or any of
 * [redirectUriAlternatives]; one that signs in through a session cookie takes
 * it from [onCookies], which is reported after every page load.
 */
@Composable
expect fun OAuthBrowser(
    url: String,
    redirectUri: String,
    redirectUriAlternatives: List<String>,
    onRedirect: (String) -> Unit,
    onError: (String) -> Unit,
    onCookies: (Map<String, String>) -> Unit = {},
    modifier: Modifier = Modifier
)

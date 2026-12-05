package com.mrboomdev.scrollix.features.login

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Embedded browser for a provider's OAuth authorization page.
 *
 * The page is kept inside the app so the redirect can be read without
 * registering a custom URL scheme with the operating system. The provider's
 * callback URL is recognized by [redirectUri], which must be the exact value
 * sent in the authorization request.
 */
@Composable
expect fun OAuthBrowser(
    url: String,
    redirectUri: String,
    onRedirect: (String) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier
)

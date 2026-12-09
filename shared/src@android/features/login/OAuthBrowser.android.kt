package com.mrboomdev.scrollix.features.login

import android.annotation.SuppressLint
import android.graphics.Color
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.util.concurrent.atomic.AtomicBoolean

@Composable
actual fun OAuthBrowser(
    url: String,
    redirectUri: String,
    redirectUriAlternatives: List<String>,
    onRedirect: (String) -> Unit,
    onError: (String) -> Unit,
    onCookies: (Map<String, String>) -> Unit,
    modifier: Modifier
) {
    val latestOnRedirect by rememberUpdatedState(onRedirect)
    val latestOnError by rememberUpdatedState(onError)
    val latestOnCookies by rememberUpdatedState(onCookies)
    val redirectPrefixes = remember(redirectUri, redirectUriAlternatives) {
        (listOf(redirectUri) + redirectUriAlternatives).filter { prefix -> prefix.isNotBlank() }
    }
    val delivered = remember(url, redirectPrefixes) { AtomicBoolean(false) }

    key(url, redirectPrefixes) {
        AndroidView(
            modifier = modifier
                .fillMaxWidth()
                .height(480.dp)
                .clip(RoundedCornerShape(16.dp)),
            factory = { context ->
                WebView(context).apply {
                    @SuppressLint("SetJavaScriptEnabled")
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.setSupportMultipleWindows(false)

                    // VK ID signs in across id.vk.ru and vk.com and serves a
                    // captcha to a browser it identifies as an embedded one.
                    // A regular Chrome mobile UA and third-party cookies keep
                    // the normal web flow instead of the robot check.
                    settings.userAgentString = OAuthUserAgent
                    CookieManager.getInstance()
                        .setAcceptThirdPartyCookies(this, true)

                    setBackgroundColor(Color.TRANSPARENT)

                    webViewClient = object : WebViewClient() {
                        private fun redirect(target: String?): Boolean {
                            if (target.isNullOrBlank()) return false
                            if (redirectPrefixes.none { prefix -> target.startsWith(prefix) }) return false
                            if (!delivered.compareAndSet(false, true)) return true

                            latestOnRedirect(target)
                            return true
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean = redirect(request?.url?.toString())

                        @Deprecated("Deprecated in Java")
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            url: String?
                        ): Boolean = redirect(url)

                        override fun onPageStarted(
                            view: WebView?,
                            url: String?,
                            favicon: android.graphics.Bitmap?
                        ) {
                            if (redirect(url)) {
                                view?.stopLoading()
                            }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            deliverCookies(url, latestOnCookies)
                        }

                        // A single-page sign-in can finish without a new
                        // document, so its cookie only shows up here.
                        override fun doUpdateVisitedHistory(
                            view: WebView?,
                            url: String?,
                            isReload: Boolean
                        ) {
                            super.doUpdateVisitedHistory(view, url, isReload)

                            // VK and Reddit both finish some sign-ins with a
                            // fragment-only change, which creates no new
                            // document and never reaches onPageStarted.
                            if (redirect(url)) {
                                view?.stopLoading()
                                return
                            }

                            deliverCookies(url, latestOnCookies)
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?
                        ) {
                            super.onReceivedError(view, request, error)

                            if (request?.isForMainFrame == true && !delivered.get()) {
                                latestOnError(
                                    error?.description?.toString()
                                        ?: "The Reddit sign-in page could not be loaded"
                                )
                            }
                        }
                    }

                    loadUrl(url)
                }
            }
        )
    }
}

/** A regular Chrome mobile UA; VK shows captchas to the default WebView one. */
private const val OAuthUserAgent =
    "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

/** Reports the cookies of a loaded page, which is what a web sign-in leaves behind. */
private fun deliverCookies(
    url: String?,
    onCookies: (Map<String, String>) -> Unit
) {
    if (url.isNullOrBlank()) return

    val cookies = readBrowserCookies(url)
    if (cookies.isNotEmpty()) onCookies(cookies)
}

/** Every cookie the browser holds for [url]. */
private fun readBrowserCookies(url: String): Map<String, String> {
    val header = runCatching { CookieManager.getInstance().getCookie(url) }
        .getOrNull()
        ?: return emptyMap()

    return header.split(';').mapNotNull { part ->
        val separator = part.indexOf('=')
        if (separator <= 0) return@mapNotNull null

        part.substring(0, separator).trim() to part.substring(separator + 1).trim()
    }.toMap()
}

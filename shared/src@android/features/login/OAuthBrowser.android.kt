package com.mrboomdev.scrollix.features.login

import android.annotation.SuppressLint
import android.graphics.Color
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
    onRedirect: (String) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier
) {
    val latestOnRedirect by rememberUpdatedState(onRedirect)
    val latestOnError by rememberUpdatedState(onError)
    val delivered = remember(url, redirectUri) { AtomicBoolean(false) }

    key(url, redirectUri) {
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
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.setSupportMultipleWindows(false)
                    setBackgroundColor(Color.TRANSPARENT)

                    webViewClient = object : WebViewClient() {
                        private fun redirect(target: String?): Boolean {
                            if (target.isNullOrBlank()) return false
                            if (redirectUri.isBlank()) return false
                            if (!target.startsWith(redirectUri)) return false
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

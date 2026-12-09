package com.mrboomdev.scrollix.features.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.datlag.kcef.KCEF
import dev.datlag.kcef.KCEFBrowser
import dev.datlag.kcef.KCEFClient
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.browser.CefRendering
import org.cef.callback.CefCookieVisitor
import org.cef.handler.CefDisplayHandlerAdapter
import org.cef.handler.CefLoadHandler
import org.cef.handler.CefLoadHandlerAdapter
import org.cef.handler.CefRequestHandlerAdapter
import org.cef.misc.BoolRef
import org.cef.network.CefCookie
import org.cef.network.CefCookieManager
import org.cef.network.CefRequest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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
    var initializing by remember(url) { mutableStateOf(!EmbeddedBrowser.isReady) }
    var initError by remember(url) { mutableStateOf<String?>(null) }

    LaunchedEffect(url) {
        if (EmbeddedBrowser.isReady) return@LaunchedEffect

        initializing = true
        runCatching { EmbeddedBrowser.ensure() }
            .onSuccess { initializing = false }
            .onFailure { exception ->
                initializing = false
                initError = exception.message ?: "The sign-in browser could not start"
                latestOnError(initError!!)
            }
    }

    if (initializing) {
        Card(modifier = modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    style = MaterialTheme.typography.titleSmall,
                    text = "Preparing the sign-in browser"
                )
                Text(
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                    text = "The first sign-in downloads an embedded Chromium runtime once."
                )
                CircularProgressIndicator()
            }
        }
        return
    }

    initError?.let { message ->
        Card(modifier = modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    style = MaterialTheme.typography.titleSmall,
                    text = "Sign-in browser unavailable"
                )
                Text(
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    text = message
                )
            }
        }
        return
    }

    key(url, redirectPrefixes) {
        val delivered = remember(url, redirectPrefixes) { AtomicBoolean(false) }
        val session = remember(url, redirectPrefixes) {
            runCatching {
                createOAuthBrowser(
                    url = url,
                    redirectPrefixes = redirectPrefixes,
                    delivered = delivered,
                    onRedirect = { target -> latestOnRedirect(target) },
                    onError = { message -> latestOnError(message) },
                    onCookies = { cookies -> latestOnCookies(cookies) }
                )
            }.getOrNull()
        }

        DisposableEffect(session) {
            onDispose { session?.dispose() }
        }

        if (session == null) {
            Card(modifier = modifier.fillMaxWidth()) {
                Text(
                    modifier = Modifier.padding(16.dp),
                    text = "The Reddit sign-in page could not be created.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        } else {
            SwingPanel(
                factory = { session.browser.uiComponent },
                modifier = modifier
                    .fillMaxWidth()
                    .height(480.dp)
                    .clip(RoundedCornerShape(16.dp))
            )
        }
    }
}

private class OAuthBrowserSession(
    private val client: KCEFClient,
    val browser: KCEFBrowser
) {
    fun dispose() {
        runCatching { browser.dispose() }
        runCatching { client.dispose() }
    }
}

private fun createOAuthBrowser(
    url: String,
    redirectPrefixes: List<String>,
    delivered: AtomicBoolean,
    onRedirect: (String) -> Unit,
    onError: (String) -> Unit,
    onCookies: (Map<String, String>) -> Unit
): OAuthBrowserSession {
    val client = KCEF.newClientBlocking()

    // Filled once the browser exists. A fragment-only callback may not reach
    // any navigation hook with its fragment, and the page itself is the last
    // place the full address can be read from.
    var browserRef: KCEFBrowser? = null

    /**
     * Reports the callback once, whichever navigation carried it. A provider
     * can finish with a fragment-only change (`blank.html#access_token=...`),
     * which creates no new document: `onBeforeBrowse` never sees it and the
     * browser would sit on the blank callback page forever.
     */
    fun redirect(target: String?): Boolean {
        if (target.isNullOrBlank() || redirectPrefixes.isEmpty()) return false
        if (redirectPrefixes.none { prefix -> target.startsWith(prefix) }) return false

        // A bare callback address carries no result; its fragment was dropped
        // before this hook saw it. `onLoadEnd` reads the live page address
        // instead, so reporting the bare URL here would lose the token.
        if (redirectPrefixes.any { prefix -> prefix == target }) return false

        if (!delivered.compareAndSet(false, true)) return true

        onRedirect(target)
        return true
    }

    client.addDisplayHandler(
        object : CefDisplayHandlerAdapter() {
            override fun onAddressChange(
                browser: CefBrowser?,
                frame: CefFrame?,
                url: String?
            ) {
                if (frame?.isMain != false) redirect(url ?: browser?.url)
            }
        }
    )

    client.addLoadHandler(
        object : CefLoadHandlerAdapter() {
            /**
             * visitUrlCookies answers on CEF's own thread, so the read must
             * not block the one that reported the navigation.
             */
            fun deliverCookies(frame: CefFrame?, fallbackUrl: String?) {
                val target = frame?.takeIf { it.isMain }?.url ?: fallbackUrl ?: return

                Thread {
                    val cookies = readBrowserCookies(target)
                    if (cookies.isNotEmpty()) onCookies(cookies)
                }.apply { isDaemon = true }.start()
            }

            override fun onLoadStart(
                browser: CefBrowser?,
                frame: CefFrame?,
                transitionType: CefRequest.TransitionType?
            ) {
                if (frame?.isMain == true) redirect(frame.url ?: browser?.url)
            }

            override fun onLoadEnd(
                browser: CefBrowser?,
                frame: CefFrame?,
                httpStatusCode: Int
            ) {
                if (frame?.isMain == true) {
                    val target = frame.url ?: browser?.url

                    // The callback may arrive with only its bare address here
                    // while the token sits in the page's fragment. Read the
                    // live address then, because that is where the token lives.
                    if (target != null && redirectPrefixes.any { prefix -> prefix == target }) {
                        runCatching {
                            browserRef?.evaluateJavaScript("location.href") { result ->
                                val href = result?.trim()?.trim('"')
                                redirect(href?.takeIf { it.isNotBlank() } ?: target)
                            }
                        }
                    } else {
                        redirect(target)
                    }
                }

                deliverCookies(frame, null)
            }

            override fun onLoadError(
                browser: CefBrowser?,
                frame: CefFrame?,
                errorCode: CefLoadHandler.ErrorCode?,
                errorText: String?,
                failedUrl: String?
            ) {
                if (frame?.isMain != true || delivered.get()) return

                // Chromium may reject a custom scheme before onBeforeBrowse
                // can cancel it; the failed URL is still the OAuth callback.
                if (redirect(failedUrl)) return

                onError(
                    errorText?.takeIf { message -> message.isNotBlank() }
                        ?: "The Reddit sign-in page could not be loaded"
                )
            }
        }
    )

    client.addRequestHandler(
        object : CefRequestHandlerAdapter() {
            override fun onBeforeBrowse(
                browser: CefBrowser?,
                frame: CefFrame?,
                request: CefRequest?,
                userGesture: Boolean,
                isRedirect: Boolean
            ): Boolean {
                if (frame?.isMain == true && redirect(request?.url)) return true

                return false
            }
        }
    )

    val browser = client.createBrowser(url, CefRendering.DEFAULT, false)
    browserRef = browser
    return OAuthBrowserSession(client, browser)
}

/** Every cookie the browser holds for [url], which is what a web sign-in leaves. */
private fun readBrowserCookies(url: String): Map<String, String> {
    val manager = runCatching { CefCookieManager.getGlobalManager() }
        .getOrNull()
        ?: return emptyMap()

    val cookies = LinkedHashMap<String, String>()
    val finished = CountDownLatch(1)

    val visited = runCatching {
        manager.visitUrlCookies(
            url,
            true,
            object : CefCookieVisitor {
                override fun visit(
                    cookie: CefCookie?,
                    count: Int,
                    total: Int,
                    delete: BoolRef?
                ): Boolean {
                    if (cookie != null) cookies[cookie.name] = cookie.value
                    if (total <= 0 || count >= total - 1) finished.countDown()
                    return true
                }
            }
        )
    }.getOrDefault(false)

    // An empty answer means the visitor was never called, so waiting for it
    // would only block for the timeout.
    if (!visited) return cookies
    finished.await(2, TimeUnit.SECONDS)

    return cookies
}

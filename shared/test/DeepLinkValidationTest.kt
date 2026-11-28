package com.mrboomdev.scrollix

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DeepLinkValidationTest {
    @Test
    fun `telegram links are recognised by scheme and by host`() {
        assertEquals(DeepLinkKind.Telegram, validateDeepLink("tg://resolve?domain=durov")?.kind)
        assertEquals(DeepLinkKind.Telegram, validateDeepLink("https://t.me/durov")?.kind)
        assertEquals(DeepLinkKind.Telegram, validateDeepLink("https://telegram.me/durov")?.kind)
        assertEquals(DeepLinkKind.Telegram, validateDeepLink("HTTPS://T.ME/durov")?.kind)
        assertEquals(DeepLinkKind.Telegram, validateDeepLink("https://t.me./durov")?.kind)
    }

    @Test
    fun `plain web links stay web links`() {
        assertEquals(DeepLinkKind.Web, validateDeepLink("https://example.com/a?b=c")?.kind)
        assertEquals(DeepLinkKind.Web, validateDeepLink("http://example.com")?.kind)
    }

    @Test
    fun `a telegram host hidden in a path or query is not a telegram link`() {
        // `contains("t.me/")` used to accept all of these and hand them to the
        // provider as if they were Telegram links.
        assertEquals(
            DeepLinkKind.Web,
            validateDeepLink("https://example.com/?next=https://t.me/durov")?.kind
        )
        assertEquals(
            DeepLinkKind.Web,
            validateDeepLink("https://evil.example/t.me/durov")?.kind
        )
        assertEquals(
            DeepLinkKind.Web,
            validateDeepLink("https://t.me@evil.example/durov")?.kind
        )
        assertEquals(
            DeepLinkKind.Web,
            validateDeepLink("https://evil.example#t.me/durov")?.kind
        )
    }

    @Test
    fun `other schemes are refused`() {
        assertNull(validateDeepLink("javascript:alert(1)"))
        assertNull(validateDeepLink("data:text/html,<script>alert(1)</script>"))
        assertNull(validateDeepLink("intent://scan/#Intent;scheme=zxing;end"))
        assertNull(validateDeepLink("file:///etc/passwd"))
        assertNull(validateDeepLink("mailto:someone@example.com"))
        assertNull(validateDeepLink("t.me/durov"))
        assertNull(validateDeepLink(""))
    }

    @Test
    fun `whitespace and control characters are refused`() {
        assertNull(validateDeepLink("https://t.me/durov\ntg://resolve"))
        assertNull(validateDeepLink("https://t.me/du rov"))
        assertNull(validateDeepLink("https://t.me/durov\u0000"))
    }

    @Test
    fun `a scheme without a host is refused`() {
        assertNull(validateDeepLink("https://"))
        assertNull(validateDeepLink("tg://"))
        assertNull(validateDeepLink("tg:///durov"))
    }

    @Test
    fun `an oversized link is refused`() {
        val long = "https://t.me/" + "a".repeat(4096)
        assertNull(validateDeepLink(long))
    }

    @Test
    fun `the accepted url keeps its original text`() {
        val url = "https://t.me/durov?ref=abc"
        assertEquals(url, validateDeepLink("  $url  ")?.url)
    }
}

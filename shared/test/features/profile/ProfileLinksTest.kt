package com.mrboomdev.scrollix.features.profile

import kotlin.test.Test
import kotlin.test.assertEquals

class ProfileLinksTest {
    @Test
    fun `the host is shown without the scheme and the www prefix`() {
        assertEquals(
            "yandex.ru",
            linkHost("https://yandex.ru/maps/213/moscow/?ll=37.6")
        )
        assertEquals(
            "github.com",
            linkHost("https://www.github.com/sinkaroid/cabul")
        )
    }

    @Test
    fun `a query or a fragment never leaks into the host`() {
        assertEquals("t.me", linkHost("https://t.me/scrollix?start=1"))
        assertEquals("example.com", linkHost("http://example.com#section"))
    }

    @Test
    fun `a host without a scheme is kept as is`() {
        assertEquals("example.com", linkHost("example.com/path"))
    }
}

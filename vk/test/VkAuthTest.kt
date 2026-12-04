package com.mrboomdev.scrollix.data.vk

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VkAuthTest {
    @Test
    fun normalizesRussianPhoneNumbers() {
        assertEquals("+79001234567", normalizeVkLogin("8 (900) 123-45-67"))
        assertEquals("+79001234567", normalizeVkLogin("+7 900 123 45 67"))
        assertEquals("+79001234567", normalizeVkLogin("9001234567"))
        assertEquals("+79001234567", normalizeVkLogin(" 7 900 123 45 67 "))
    }

    @Test
    fun keepsEmailsAndEmptyLogins() {
        assertEquals("user@example.com", normalizeVkLogin(" user@example.com "))
        assertEquals("", normalizeVkLogin(""))
    }

    @Test
    fun reactionIdsRoundTrip() {
        assertEquals("❤️", vkReactionEmoji(1))
        assertEquals(4, vkReactionId("👍"))
        assertEquals(vkReactionId("❤️"), vkReactionId("❤"))
        assertEquals(null, vkReactionId("🦄"))
        assertEquals(null, vkReactionEmoji(999))
    }

    @Test
    fun reactionOptionsFollowTheAssetOrderWhenKnown() {
        assertEquals(listOf("👍"), vkReactionOptions(listOf(4, 999)).map { it.emoji })
        assertTrue(vkReactionOptions().size >= 16)
    }

    @Test
    fun linkAttachmentKeepsItsCardText() {
        val link = Json.parseToJsonElement(
            """{"url":"https://example.com/a","caption":"example.com",
               "title":"Example","description":"A page"}"""
        ).jsonObject

        val preview = mapLinkPreview(link)
        assertEquals("https://example.com/a", preview?.url)
        assertEquals("example.com", preview?.siteName)
        assertEquals("Example", preview?.title)
        assertEquals("A page", preview?.description)
        assertNull(mapLinkPreview(Json.parseToJsonElement("{}").jsonObject))
    }

    @Test
    fun onlyVkHostsCountAsVkMedia() {
        assertTrue(isVkMediaUrl("https://sun9-1.userapi.com/sticker.png"))
        assertTrue(isVkMediaUrl("https://vk.com/images/stickers/1.png"))
        assertTrue(!isVkMediaUrl("https://cdn.telegram.org/sticker.webp"))
        assertTrue(!isVkMediaUrl(null))
    }
}

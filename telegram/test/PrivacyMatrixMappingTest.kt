package com.mrboomdev.scrollix.data.api

import com.mrboomdev.scrollix.data.model.ChatPrivacyKey
import com.mrboomdev.scrollix.data.model.PrivacyValue
import dev.g000sha256.tdl.dto.UserPrivacySettingAllowChatInvites
import dev.g000sha256.tdl.dto.UserPrivacySettingRuleAllowAll
import dev.g000sha256.tdl.dto.UserPrivacySettingRuleAllowUsers
import dev.g000sha256.tdl.dto.UserPrivacySettingRuleRestrictAll
import dev.g000sha256.tdl.dto.UserPrivacySettingShowLinkInForwardedMessages
import dev.g000sha256.tdl.dto.UserPrivacySettingShowPhoneNumber
import dev.g000sha256.tdl.dto.UserPrivacySettingShowProfilePhoto
import dev.g000sha256.tdl.dto.UserPrivacySettingShowStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * The privacy matrix must write each rule to its own Telegram setting and keep
 * the exceptions another client added; both are easy to break silently.
 */
class PrivacyMatrixMappingTest {
    @Test
    fun `every key maps to its own telegram setting`() {
        assertIs<UserPrivacySettingShowStatus>(
            privacySettingFor(ChatPrivacyKey.LastSeen)
        )
        assertIs<UserPrivacySettingShowProfilePhoto>(
            privacySettingFor(ChatPrivacyKey.ProfilePhoto)
        )
        assertIs<UserPrivacySettingShowPhoneNumber>(
            privacySettingFor(ChatPrivacyKey.PhoneNumber)
        )
        assertIs<UserPrivacySettingShowLinkInForwardedMessages>(
            privacySettingFor(ChatPrivacyKey.ForwardedMessages)
        )
        assertIs<UserPrivacySettingAllowChatInvites>(
            privacySettingFor(ChatPrivacyKey.GroupsAndChannels)
        )
    }

    @Test
    fun `no two keys share a setting`() {
        // A mapping mistake that points two keys at one setting would write one
        // rule over the other without any error.
        val classes = ChatPrivacyKey.entries.map { key -> privacySettingFor(key)::class }
        assertEquals(classes.size, classes.distinct().size)
    }

    @Test
    fun `narrower exceptions do not widen the base level`() {
        assertEquals(
            PrivacyValue.Nobody,
            privacyValueOf(listOf(UserPrivacySettingRuleAllowUsers(longArrayOf(5L))))
        )

        assertEquals(
            PrivacyValue.Everybody,
            privacyValueOf(
                listOf(
                    UserPrivacySettingRuleAllowAll(),
                    UserPrivacySettingRuleAllowUsers(longArrayOf(5L))
                )
            )
        )
    }

    @Test
    fun `every level survives a write and read round trip`() {
        PrivacyValue.entries.forEach { value ->
            assertEquals(
                value,
                privacyValueOf(privacyRulesFor(value).rules.toList())
            )
        }
    }

    @Test
    fun `a write keeps per-user exceptions in front of the new base`() {
        val exception = UserPrivacySettingRuleAllowUsers(longArrayOf(3L, 4L))

        ChatPrivacyKey.entries.forEach { key ->
            val rules = privacyRulesFor(
                value = PrivacyValue.Nobody,
                existing = listOf(exception, UserPrivacySettingRuleAllowAll())
            ).rules.toList()

            assertEquals(2, rules.size, "unexpected rule count for $key")
            assertEquals(exception, rules.first(), "exception moved for $key")
            assertTrue(rules.last() is UserPrivacySettingRuleRestrictAll, "base rule for $key")
        }
    }
}

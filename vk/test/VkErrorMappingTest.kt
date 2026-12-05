package com.mrboomdev.scrollix.data.vk.network

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import com.mrboomdev.scrollix.data.model.SessionErrorCode
import com.mrboomdev.scrollix.data.model.SessionException
import com.mrboomdev.scrollix.data.vk.describeVkSignInError
import com.mrboomdev.scrollix.data.vk.isVkPasswordFloodControl

class VkErrorMappingTest {
    @Test
    fun `auth codes map to unauthorized`() {
        assertEquals(
            SessionErrorCode.Unauthorized,
            VkApiException(5, "User authorization failed").code
        )
        assertEquals(
            SessionErrorCode.Unauthorized,
            VkApiException(28, "Application authorization failed").code
        )
    }

    @Test
    fun `flood codes are retryable`() {
        val exception = VkApiException(9, "Too many requests per second")

        assertEquals(SessionErrorCode.FloodWait, exception.code)
        assertTrue(exception.retryable)
        assertTrue(exception.isFlood)
    }

    @Test
    fun `not found codes cover deleted users and invalid ids`() {
        assertEquals(
            SessionErrorCode.NotFound,
            VkApiException(113, "Invalid user id").code
        )
        assertEquals(
            SessionErrorCode.NotFound,
            VkApiException(18, "User was deleted or banned").code
        )
    }

    @Test
    fun `transport failures are network errors`() {
        val exception = VkApiException(-1, "VK did not answer messages.send")

        assertTrue(exception is SessionException)
        assertEquals(SessionErrorCode.Network, exception.code)
        assertTrue(exception.retryable)
    }

    @Test
    fun `internal server errors stay retryable`() {
        val exception = VkApiException(10, "Internal server error")

        assertTrue(exception.retryable)
        assertTrue(exception.isRetryable)
    }

    @Test
    fun `unsupported features use the shared unsupported code`() {
        assertEquals(SessionErrorCode.Unsupported, vkUnsupported("Polls").code)
    }

    @Test
    fun `flood controlled sign-in names the block instead of vk text`() {
        assertEquals(
            "VK blocked password sign-in after too many attempts. Wait a few hours, " +
                "or sign in with an access token instead.",
            describeVkSignInError(
                error = "9;Flood control",
                description = "Det har gjorts för många försök att logga in på det " +
                    "här kontot med lösenord.",
                errorType = "password_bruteforce_attempt"
            )
        )
    }

    @Test
    fun `flood control is told apart from wrong credentials`() {
        assertTrue(isVkPasswordFloodControl("9;Flood control", "password_bruteforce_attempt"))
        assertTrue(isVkPasswordFloodControl("9;Flood control"))
        assertFalse(isVkPasswordFloodControl("invalid_grant"))
    }

    @Test
    fun `wrong credentials are named without vk description`() {
        assertEquals(
            "VK rejected the phone number or the password",
            describeVkSignInError("invalid_grant", "Invalid username or password")
        )
    }

    @Test
    fun `unknown sign-in errors keep the vk description`() {
        assertEquals(
            "Account is temporarily frozen",
            describeVkSignInError("unknown_error", "Account is temporarily frozen")
        )
    }
}

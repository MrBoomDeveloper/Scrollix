package com.mrboomdev.scrollix.data.api

import dev.g000sha256.tdl.dto.PasswordState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The password state is mapped into what the screen may show. The password and
 * the recovery address themselves are never part of it.
 */
class PasswordStateMappingTest {
    @Test
    fun `an enabled password keeps its hint and recovery email flag`() {
        val state = passwordStateOf(
            PasswordState(true, "my cat", true, false, null, "", 0)
        )

        assertTrue(state.isEnabled)
        assertEquals("my cat", state.hint)
        assertTrue(state.hasRecoveryEmail)
        assertFalse(state.hasPendingReset)
    }

    @Test
    fun `a disabled password reads as off`() {
        val state = passwordStateOf(
            PasswordState(false, "", false, false, null, "", 0)
        )

        assertFalse(state.isEnabled)
        assertEquals("", state.hint)
        assertFalse(state.hasRecoveryEmail)
    }

    @Test
    fun `a pending reset is reported`() {
        val state = passwordStateOf(
            PasswordState(true, "", false, false, null, "", 1_700_000_000)
        )

        assertTrue(state.hasPendingReset)
    }
}

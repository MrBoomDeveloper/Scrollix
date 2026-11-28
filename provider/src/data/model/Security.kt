package com.mrboomdev.scrollix.data.model

/**
 * Server-side two-step verification of an account. The password itself never
 * leaves the provider and is never stored by the app; only what the account
 * screen has to show is read back.
 */
data class TwoStepVerificationState(
    val isEnabled: Boolean = false,
    /** Hint the provider shows when the password is asked for. */
    val hint: String = "",
    /** The account has a recovery email the provider can send a code to. */
    val hasRecoveryEmail: Boolean = false,
    /** A password reset was requested and is waiting for its cooldown. */
    val hasPendingReset: Boolean = false
)

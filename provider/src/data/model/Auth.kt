package com.mrboomdev.scrollix.data.model

import androidx.compose.runtime.Stable

sealed interface AuthState {
    data object Initializing : AuthState
    data object Ready : AuthState
    data class Challenge(val challenge: AuthChallenge) : AuthState
    data class Error(val message: String) : AuthState
    data object Closed : AuthState
}

@Stable
data class AuthChallenge(
    val id: String,
    val title: String,
    val description: String? = null,
    val fields: List<AuthField> = emptyList(),
    val actions: List<AuthAction> = emptyList(),
    val error: String? = null,
    val isSubmitting: Boolean = false,
    val qrLink: String? = null,
    /**
     * Seconds the provider wants the user to wait before another code can be
     * requested. Null means the provider has no opinion and the screen falls
     * back to its own cooldown. Zero means a resend is allowed right away.
     */
    val resendAfterSeconds: Int? = null,
    /**
     * Link of a provider captcha that has to be solved before the next step.
     * The solved token is passed to [AccountSession.submitAuth] under
     * [AuthCaptchaValueId].
     */
    val captchaUrl: String? = null,
    /**
     * Picture of an image captcha, already fetched by the provider.
     *
     * A captcha picture is usually bound to the sign-in session that asked for
     * it, so opening its link in a browser gets a refusal instead of the image.
     * The provider downloads it and the screen renders it as it is.
     */
    val captchaImage: ByteArray? = null,
    /**
     * Authorization page of a browser-based OAuth login. The screen embeds it
     * and watches for [oauthRedirectUri] instead of handing it to an external
     * browser, so the callback needs no custom scheme registration.
     */
    val oauthUrl: String? = null,
    /** Prefix of the redirect URL the embedded browser waits for. */
    val oauthRedirectUri: String? = null,
    /**
     * Other callback prefixes the same provider may use. VK ID redirects to
     * both `oauth.vk.com` and `oauth.vk.ru` depending on the flow, and a
     * missed host left the browser sitting on the blank callback page.
     */
    val oauthRedirectAlternatives: List<String> = emptyList()
)

/** Value key used by `submitAuth` for a solved [AuthChallenge.captchaUrl]. */
const val AuthCaptchaValueId = "captcha"

data class AuthField(
    val id: String,
    val label: String,
    val type: AuthFieldType,
    val placeholder: String? = null,
    /** Pre-filled value the user may still replace before submitting. */
    val value: String? = null,
    /** Optional fields, such as a two-factor code, may be submitted empty. */
    val required: Boolean = true
)

enum class AuthFieldType {
    Text,
    Phone,
    Code,
    Password,
    Email,
    FirstName,
    LastName
}

sealed interface AuthAction {
    data object Submit : AuthAction
    data object ResendCode : AuthAction
    data object RecoverPassword : AuthAction
    data object UseQrCode : AuthAction

    /** Switches a provider that accepts credentials to its browser sign-in. */
    data object UseBrowser : AuthAction

    /** Fetches a fresh [AuthChallenge.captchaUrl] after the previous one failed. */
    data object RefreshCaptcha : AuthAction

    /**
     * Reopens the step before this one, such as returning from the code to the
     * phone number. The provider drops whatever the abandoned step held, so the
     * earlier step is submitted cleanly.
     */
    data object Back : AuthAction

    data class OpenUrl(val url: String) : AuthAction

    /** Continues without signing in, when the provider allows a guest mode. */
    data object ContinueAnonymously : AuthAction
}
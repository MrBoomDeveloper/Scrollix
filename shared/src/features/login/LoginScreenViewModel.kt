package com.mrboomdev.scrollix.features.login

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.diagnostics.AppLog
import com.mrboomdev.scrollix.data.model.AuthAction
import com.mrboomdev.scrollix.data.model.AuthCaptchaValueId
import com.mrboomdev.scrollix.data.model.AuthChallenge
import com.mrboomdev.scrollix.data.model.AuthFieldType
import com.mrboomdev.scrollix.data.model.AuthState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Delay before the code can be requested again. */
internal const val CodeResendDelaySeconds = 60

/**
 * Owns the sign-in form: the current challenge, typed field values, the
 * in-flight action, the captcha error and the resend cooldown. The session is
 * resolved once, so the screen only renders the state.
 */
internal class LoginScreenViewModel(accountId: String) : ViewModel() {
    private val session = ApiManager.session(accountId)

    val authState: StateFlow<AuthState> = session?.authState
        ?: MutableStateFlow<AuthState>(AuthState.Error("Account not found"))

    var challenge by mutableStateOf<AuthChallenge?>(null)
        private set

    var values by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    var pendingAction by mutableStateOf<AuthAction?>(null)
        private set

    var captchaError by mutableStateOf<String?>(null)
        private set

    var resendCooldown by mutableStateOf(0)
        private set

    private var cooldownJob: Job? = null

    /** Challenge ids in the order they were shown, so back can undo one. */
    private val steps = mutableStateListOf<String>()

    val hasSession: Boolean
        get() = session != null

    /** True while the form has a step behind the current one. */
    val canGoBack: Boolean
        get() = steps.size > 1

    /**
     * Telegram blocks repeated code requests for a while, so the cooldown comes
     * from the server (`codeInfo.timeout`) when it is known.
     */
    val resendDelay: Int
        get() = challenge?.resendAfterSeconds ?: CodeResendDelaySeconds

    val isBusy: Boolean
        get() = challenge?.isSubmitting == true || pendingAction != null

    val canSubmit: Boolean
        get() = challenge?.fields?.let { fields ->
            fields.isNotEmpty() && fields.all { field ->
                !field.required ||
                    field.type == AuthFieldType.LastName ||
                    values[field.id].orEmpty().isNotBlank()
            }
        } ?: false

    init {
        viewModelScope.launch {
            authState.collect { state -> onAuthState(state) }
        }
    }

    fun updateValue(fieldId: String, value: String) {
        values = values + (fieldId to value)
    }

    fun submit() {
        if (session == null) return

        viewModelScope.launch {
            session.submitAuth(values)
        }
    }

    fun performAction(action: AuthAction) {
        if (session == null || pendingAction != null) return

        viewModelScope.launch {
            pendingAction = action

            try {
                session.performAuthAction(action)
            } finally {
                pendingAction = null
            }
        }
    }

    fun resendCode(action: AuthAction) {
        resendCooldown = CodeResendDelaySeconds
        performAction(action)
    }

    /** Hands an OAuth callback URL to the provider that opened the browser. */
    fun completeOAuth(url: String) {
        val activeSession = session ?: return

        viewModelScope.launch {
            val handled = activeSession.handleAuthRedirect(url)

            if (!handled) {
                AppLog.warning("auth", "OAuth redirect ${url.substringBefore('#')} was not handled")
                captchaError = "The sign-in page returned no access token. " +
                    "Try again, or sign in with a token."
            }
        }
    }

    /**
     * Cookies the embedded sign-in page holds. Reddit turns its session
     * cookie into an API token, so the browser has to hand them over.
     */
    fun completeBrowserSignIn(cookies: Map<String, String>) {
        val activeSession = session ?: return
        if (cookies.isEmpty()) return

        viewModelScope.launch {
            activeSession.handleAuthCookies(cookies)
        }
    }

    fun submitCaptcha(token: String) {
        if (session == null || isBusy) return

        viewModelScope.launch {
            session.submitAuth(mapOf(AuthCaptchaValueId to token))
        }
    }

    /**
     * Back of the screen: one step inside the form, and only from its first
     * step out of the sign-in. Leaving from the code step used to cancel the
     * whole account, which threw away a typed phone number.
     */
    fun handleBack(onExit: () -> Unit) {
        val active = session

        if (active == null || !canGoBack) {
            onExit()
            return
        }

        viewModelScope.launch {
            active.performAuthAction(AuthAction.Back)
        }
    }

    fun reportCaptchaError(message: String) {
        captchaError = message
    }

    fun clearCaptchaError() {
        captchaError = null
    }

    private fun onAuthState(state: AuthState) {
        val next = (state as? AuthState.Challenge)?.challenge
        val isNewChallenge = next?.id != challenge?.id

        challenge = next

        if (isNewChallenge) {
            trackStep(next)
            values = next?.fields?.associate { field -> field.id to field.value.orEmpty() }
                ?: emptyMap()
            pendingAction = null
            captchaError = null
            startCooldown(next)
        }
    }

    /**
     * Remembers which step is shown.
     *
     * A step that is already the one before the current one is the answer to
     * [AuthAction.Back], so the history is unwound instead of growing again.
     */
    private fun trackStep(challenge: AuthChallenge?) {
        val id = challenge?.id ?: return
        if (steps.lastOrNull() == id) return

        if (steps.size >= 2 && steps[steps.size - 2] == id) {
            steps.removeAt(steps.lastIndex)
            return
        }

        steps += id
    }

    private fun startCooldown(challenge: AuthChallenge?) {
        cooldownJob?.cancel()

        val delaySeconds = challenge?.resendAfterSeconds ?: CodeResendDelaySeconds
        resendCooldown = if (challenge?.id == "code" || challenge?.id == "email_code") {
            delaySeconds
        } else {
            0
        }

        if (resendCooldown <= 0) return

        cooldownJob = viewModelScope.launch {
            while (resendCooldown > 0) {
                delay(1_000)
                resendCooldown--
            }
        }
    }
}

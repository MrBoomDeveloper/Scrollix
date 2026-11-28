package com.mrboomdev.scrollix.data.api

import com.mrboomdev.scrollix.data.model.TwoStepVerificationState
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.PasswordState
import kotlinx.coroutines.CancellationException

/**
 * Maps the provider's password state. TDLib never returns the password or the
 * recovery address itself, only whether they exist, so the screen can show the
 * state but never leaks a secret.
 */
internal fun passwordStateOf(state: PasswordState): TwoStepVerificationState {
    return TwoStepVerificationState(
        isEnabled = state.hasPassword,
        hint = state.passwordHint,
        hasRecoveryEmail = state.hasRecoveryEmailAddress,
        hasPendingReset = state.pendingResetDate > 0
    )
}

internal suspend fun TelegramSession.loadTwoStepVerificationImpl(): Result<TwoStepVerificationState> {
    return try {
        when (val result = client.getPasswordState()) {
            is TdlResult.Success -> Result.success(passwordStateOf(result.result))
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.setTwoStepPasswordImpl(
    currentPassword: String,
    newPassword: String,
    hint: String,
    recoveryEmail: String?
): Result<Unit> {
    if (newPassword.isBlank()) {
        return Result.failure(IllegalArgumentException("The password is empty"))
    }

    return try {
        when (
            val result = client.setPassword(
                oldPassword = currentPassword,
                newPassword = newPassword,
                newHint = hint,
                setRecoveryEmailAddress = recoveryEmail != null,
                newRecoveryEmailAddress = recoveryEmail.orEmpty()
            )
        ) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

internal suspend fun TelegramSession.removeTwoStepPasswordImpl(
    currentPassword: String
): Result<Unit> {
    return try {
        // An empty new password is how TDLib turns the protection off; the
        // recovery email is left untouched.
        when (
            val result = client.setPassword(
                oldPassword = currentPassword,
                newPassword = "",
                newHint = "",
                setRecoveryEmailAddress = false,
                newRecoveryEmailAddress = ""
            )
        ) {
            is TdlResult.Success -> Result.success(Unit)
            is TdlResult.Failure -> Result.failure(result.toSessionException())
        }
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: Exception) {
        Result.failure(exception)
    }
}

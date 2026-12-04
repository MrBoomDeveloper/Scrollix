package com.mrboomdev.scrollix.features.settings

import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.TwoStepVerificationState
import com.mrboomdev.scrollix.ui.components.dialog.ConfirmDeleteDialog
import com.mrboomdev.scrollix.ui.icons.visibility_icon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Two-step verification of an account: the password, its hint and the recovery
 * email. Everything lives on the provider; the app never stores or shows the
 * password, and the hint is only read back to remind the user of it.
 */
@Composable
internal fun SettingsTwoStepContent(accountId: String) {
    val session = remember(accountId) { ApiManager.session(accountId) }

    // A provider without a password never shows the block at all.
    if (session?.supportsTwoStepVerification != true) return

    val scope = rememberCoroutineScope()

    var state by remember(accountId) { mutableStateOf<TwoStepVerificationState?>(null) }
    var isLoading by remember(accountId) { mutableStateOf(true) }
    var busy by remember(accountId) { mutableStateOf(false) }
    var error by remember(accountId) { mutableStateOf<String?>(null) }
    var refreshKey by remember(accountId) { mutableStateOf(0) }
    var confirmDisable by remember(accountId) { mutableStateOf(false) }

    var currentPassword by remember(accountId) { mutableStateOf("") }
    var newPassword by remember(accountId) { mutableStateOf("") }
    var hint by remember(accountId) { mutableStateOf("") }
    var recoveryEmail by remember(accountId) { mutableStateOf("") }

    LaunchedEffect(accountId, refreshKey) {
        isLoading = true
        error = null

        session.loadTwoStepVerification()
            .onSuccess { loaded -> state = loaded }
            .onFailure { failure ->
                state = null
                error = failure.message ?: "Could not read the two-step verification state."
            }

        isLoading = false
    }

    fun clearFields() {
        currentPassword = ""
        newPassword = ""
        hint = ""
        recoveryEmail = ""
    }

    fun save() {
        if (busy) return

        if (newPassword.isBlank()) {
            error = "Enter a new password."
            return
        }

        busy = true
        error = null

        scope.launch {
            session.setTwoStepPassword(
                currentPassword = currentPassword,
                newPassword = newPassword,
                hint = hint,
                recoveryEmail = recoveryEmail.takeIf { value -> value.isNotBlank() }
            )
                .onSuccess {
                    clearFields()
                    refreshKey++
                }
                .onFailure { failure ->
                    error = failure.message ?: "Could not save the password."
                }

            busy = false
        }
    }

    fun disable() {
        if (busy) return

        if (currentPassword.isBlank()) {
            error = "Enter the current password."
            return
        }

        busy = true
        error = null

        scope.launch {
            session.removeTwoStepPassword(currentPassword)
                .onSuccess {
                    clearFields()
                    refreshKey++
                }
                .onFailure { failure ->
                    error = failure.message ?: "Could not turn two-step verification off."
                }

            busy = false
        }
    }

    val loaded = state
    val isEnabled = loaded?.isEnabled == true

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SettingsSectionTitle(icon = visibility_icon, title = "Two-step verification")

        when {
            isLoading -> Text(
                text = "Loading the server state...",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )

            loaded == null -> Text(
                text = "Two-step verification is unavailable for this account.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )

            else -> {
                Text(
                    text = if (isEnabled) {
                        "On. A password is asked for when a new device signs in."
                    } else {
                        "Off. Turning it on protects the account with an extra password."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )

                if (isEnabled) {
                    if (loaded.hint.isNotBlank()) {
                        Text(
                            text = "Hint: ${loaded.hint}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }

                    Text(
                        text = if (loaded.hasRecoveryEmail) {
                            "A recovery email is set."
                        } else {
                            "No recovery email: without the password the account cannot be recovered."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )

                    if (loaded.hasPendingReset) {
                        Text(
                            text = "A password reset was requested and is waiting for its cooldown.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                if (isEnabled) {
                    OutlinedTextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = currentPassword,
                        onValueChange = { currentPassword = it },
                        label = { Text("Current password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                }

                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = newPassword,
                    onValueChange = { newPassword = it },
                    label = { Text(if (isEnabled) "New password" else "Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation()
                )

                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = hint,
                    onValueChange = { hint = it },
                    label = { Text("Hint (optional)") },
                    singleLine = true
                )

                OutlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = recoveryEmail,
                    onValueChange = { recoveryEmail = it },
                    label = { Text("Recovery email (optional)") },
                    singleLine = true
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !busy,
                        onClick = ::save
                    ) {
                        Text(if (isEnabled) "Change password" else "Turn on")
                    }

                    if (isEnabled) {
                        TextButton(
                            enabled = !busy,
                            onClick = { confirmDisable = true }
                        ) {
                            Text(
                                text = "Turn off",
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }

        error?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        if (busy) {
            CircularProgressIndicator(modifier = Modifier.padding(top = 4.dp))
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)
    }

    if (confirmDisable) {
        ConfirmDeleteDialog(
            title = "Turn off two-step verification?",
            message = "The password stops protecting this account, and a new device " +
                "will not be asked for it. The current password is required.",
            confirmLabel = "Turn off",
            onConfirm = { disable() },
            onDismiss = { confirmDisable = false }
        )
    }
}

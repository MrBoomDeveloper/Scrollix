package com.mrboomdev.scrollix.features.settings

import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.AuthState
import com.mrboomdev.scrollix.data.model.ChatPrivacyKey
import com.mrboomdev.scrollix.data.model.PrivacyValue
import com.mrboomdev.scrollix.data.provider.AccountSession

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Server-side privacy rules of an account: who may see the profile photo, the
 * phone number, forwarded messages, adds to groups and read receipts, plus the
 * last seen time. Every change is written to the provider, so it applies to
 * every device signed in to the account; nothing here is stored locally.
 *
 * A provider that does not back a rule contributes no row at all.
 */
@Composable
internal fun SettingsPrivacyContent(accountId: String? = null) {
    val accountState by ApiManager.accountState.collectAsState()
    val sessionStates by ApiManager.sessionStates.collectAsState()
    val accounts = accountState.accounts.filter { account ->
        (accountId == null || account.id == accountId) &&
            sessionStates[account.id] is AuthState.Ready
    }

    Text(
        text = "These settings are stored on the provider's servers and apply to " +
            "every device signed in to the account.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )

    if (accounts.isEmpty()) {
        Text(
            text = "Sign in to an account to change its privacy settings.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.secondary
        )
        return
    }

    accounts.forEach { account ->
        AccountPrivacySettings(account.id, account.displayName)
    }
}

@Composable
private fun AccountPrivacySettings(accountId: String, displayName: String) {
    val session = remember(accountId) { ApiManager.session(accountId) }
    val scope = rememberCoroutineScope()

    val keys = privacyKeysFor(session)

    if (keys.isEmpty()) return

    // One map keeps the whole matrix in step: a rule is reloaded only for the
    // account it belongs to, and a slow provider never blocks the other rows.
    val values = remember(accountId) { mutableStateMapOf<ChatPrivacyKey, PrivacyValue>() }
    val busy = remember(accountId) { mutableStateMapOf<ChatPrivacyKey, Boolean>() }
    val errors = remember(accountId) { mutableStateMapOf<ChatPrivacyKey, String>() }

    LaunchedEffect(accountId, session) {
        val currentSession = session ?: return@LaunchedEffect

        keys.forEach { key ->
            currentSession.loadChatPrivacy(key)
                .onSuccess { value -> values[key] = value }
                .onFailure { failure ->
                    errors[key] = failure.message ?: "Failed to read this setting"
                }
        }
    }

    fun select(key: ChatPrivacyKey, value: PrivacyValue) {
        val currentSession = session ?: return
        if (busy[key] == true || values[key] == value) return

        busy[key] = true
        errors.remove(key)

        scope.launch {
            currentSession.setChatPrivacy(key, value)
                .onSuccess { values[key] = value }
                .onFailure { failure ->
                    errors[key] = failure.message ?: "Failed to change this setting"
                }

            busy[key] = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = displayName,
            style = MaterialTheme.typography.titleMedium
        )

        keys.forEach { key ->
            PrivacyRuleRow(
                key = key,
                value = values[key],
                isBusy = busy[key] == true,
                error = errors[key],
                onSelect = { value -> select(key, value) }
            )
        }
    }
}

/** The rules this provider can actually edit, in the order they are shown. */
private fun privacyKeysFor(session: AccountSession?): List<ChatPrivacyKey> {
    if (session == null) return emptyList()

    return when {
        // A provider with the full matrix owns the last-seen row too.
        session.supportsChatPrivacy -> ChatPrivacyKey.entries

        // Older providers only expose the last seen rule.
        session.supportsLastSeenPrivacy -> listOf(ChatPrivacyKey.LastSeen)

        else -> emptyList()
    }
}

@Composable
private fun PrivacyRuleRow(
    key: ChatPrivacyKey,
    value: PrivacyValue?,
    isBusy: Boolean,
    error: String?,
    onSelect: (PrivacyValue) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            // One anchor per rule, so a search for "Profile photo" scrolls to
            // that rule instead of the top of the account block.
            .settingsAnchor(key.title)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = key.title,
            style = MaterialTheme.typography.bodyMedium
        )

        Text(
            text = key.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            PrivacyValue.entries.forEach { option ->
                if (option == value) {
                    Button(onClick = {}) {
                        Text(option.title)
                    }
                } else {
                    TextButton(
                        enabled = !isBusy && value != null,
                        onClick = { onSelect(option) }
                    ) {
                        Text(option.title)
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

        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)
    }
}

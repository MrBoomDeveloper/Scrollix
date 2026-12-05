package com.mrboomdev.scrollix.features.accounts

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.provider.AccountChoice
import com.mrboomdev.scrollix.data.provider.AccountPreferencesSession
import com.mrboomdev.scrollix.data.provider.AccountToggle
import com.mrboomdev.scrollix.features.settings.SettingsRowGroup
import kotlinx.coroutines.launch

/**
 * The preferences the provider keeps for this account.
 *
 * Unlike the app settings, these live on the server: a switch changed here
 * applies on every other device the reader signs in to, which is why the editor
 * sits under the account and not under App Settings.
 */
@Composable
internal fun AccountPreferencesContent(accountId: String) {
    val session = remember(accountId) {
        ApiManager.session(accountId) as? AccountPreferencesSession
    }

    if (session == null || !session.supportsAccountPreferences) {
        Text(
            modifier = Modifier.padding(4.dp),
            text = "This account keeps no preferences on its server.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.secondary
        )

        return
    }

    val scope = rememberCoroutineScope()

    var toggles by remember(accountId) { mutableStateOf<List<AccountToggle>>(emptyList()) }
    var choices by remember(accountId) { mutableStateOf<List<AccountChoice>>(emptyList()) }
    var isLoading by remember(accountId) { mutableStateOf(true) }
    var busyId by remember(accountId) { mutableStateOf<String?>(null) }
    var error by remember(accountId) { mutableStateOf<String?>(null) }

    LaunchedEffect(accountId) {
        val loaded = session.loadAccountPreferences()
        val loadedChoices = session.loadAccountChoices()

        toggles = loaded.getOrDefault(emptyList())
        choices = loadedChoices.getOrDefault(emptyList())
        error = loaded.exceptionOrNull()?.message ?: loadedChoices.exceptionOrNull()?.message
        isLoading = false
    }

    Text(
        modifier = Modifier.padding(4.dp),
        text = "Stored by the provider and applied to every device signed in to " +
            "this account.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.secondary
    )

    if (isLoading) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(18.dp),
                strokeWidth = 2.dp
            )

            Text(
                text = "Loading preferences…",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.secondary
            )
        }

        return
    }

    SettingsRowGroup(title = "Preferences") {
        Column {
            toggles.forEachIndexed { index, toggle ->
                if (index > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = toggle.title,
                            style = MaterialTheme.typography.bodyLarge
                        )

                        toggle.description?.takeIf { it.isNotBlank() }?.let { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    Switch(
                        checked = toggle.value,
                        enabled = busyId != toggle.id,
                        onCheckedChange = { enabled ->
                            // The switch moves first and goes back if the
                            // provider refuses the change.
                            toggles = toggles.map { existing ->
                                if (existing.id == toggle.id) {
                                    existing.copy(value = enabled)
                                } else {
                                    existing
                                }
                            }

                            busyId = toggle.id
                            error = null

                            scope.launch {
                                session.setAccountPreference(toggle.id, enabled)
                                    .onFailure { cause ->
                                        toggles = toggles.map { existing ->
                                            if (existing.id == toggle.id) {
                                                existing.copy(value = toggle.value)
                                            } else {
                                                existing
                                            }
                                        }

                                        error = cause.message
                                    }

                                busyId = null
                            }
                        }
                    )
                }
            }
        }
    }

    choices.forEach { choice ->
        SettingsRowGroup(title = choice.title) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                choice.options.forEach { option ->
                    FilterChip(
                        selected = option.id == choice.selected,
                        enabled = busyId != choice.id,
                        onClick = {
                            if (option.id == choice.selected) return@FilterChip

                            choices = choices.map { existing ->
                                if (existing.id == choice.id) {
                                    existing.copy(selected = option.id)
                                } else {
                                    existing
                                }
                            }

                            busyId = choice.id
                            error = null

                            scope.launch {
                                session.setAccountChoice(choice.id, option.id)
                                    .onFailure { cause ->
                                        choices = choices.map { existing ->
                                            if (existing.id == choice.id) {
                                                existing.copy(selected = choice.selected)
                                            } else {
                                                existing
                                            }
                                        }

                                        error = cause.message
                                    }

                                busyId = null
                            }
                        },
                        label = { Text(option.label) }
                    )
                }
            }
        }
    }

    error?.let { message ->
        Text(
            modifier = Modifier.padding(4.dp),
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
}

package com.mrboomdev.scrollix.features.accounts

import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.provider.ProviderRegistry
import com.mrboomdev.scrollix.ui.icons.ProviderLogoIcon
import com.mrboomdev.scrollix.ui.icons.arrow_back_icon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Chooses which messenger a new account belongs to.
 *
 * This is a screen rather than a dialog over the account list: picking a
 * provider starts a sign-in that takes several steps of its own, so the choice
 * gets a page that back leaves cleanly instead of a modal stacked on top of the
 * accounts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddAccountScreen(
    onBack: () -> Unit,
    onAccountCreated: (String) -> Unit
) {
    val scope = rememberCoroutineScope()

    var addingProvider by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val providers = remember { ProviderRegistry.all() }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = arrow_back_icon,
                            contentDescription = "Back"
                        )
                    }
                },
                title = { Text("Add account") }
            )
        }
    ) { contentPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                top = 8.dp,
                bottom = 24.dp
            ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "intro") {
                Text(
                    modifier = Modifier.padding(horizontal = 4.dp),
                    text = "Choose the messenger you want to sign in to. " +
                        "Each one keeps its own account, chats and settings.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            items(
                items = providers,
                key = { provider -> provider.id }
            ) { provider ->
                val isAdding = addingProvider == provider.id

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    enabled = addingProvider == null,
                    onClick = {
                        if (addingProvider != null) return@Surface

                        addingProvider = provider.id
                        error = null

                        scope.launch {
                            runCatching { ApiManager.addAccount(provider.id) }
                                .onSuccess { accountId ->
                                    addingProvider = null
                                    onAccountCreated(accountId)
                                }
                                .onFailure { failure ->
                                    addingProvider = null
                                    error = failure.message ?: "Could not start sign-in"
                                }
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ProviderLogoIcon(
                            providerId = provider.id,
                            size = 24.dp
                        )

                        Column(Modifier.weight(1f)) {
                            Text(
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                text = provider.displayName,
                                style = MaterialTheme.typography.titleSmall
                            )

                            Text(
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                text = if (isAdding) {
                                    "Starting sign-in…"
                                } else {
                                    "Sign in to your ${provider.displayName} account"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }

                        if (isAdding) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                        }
                    }
                }
            }

            error?.let { message ->
                item(key = "error") {
                    Text(
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                        text = message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

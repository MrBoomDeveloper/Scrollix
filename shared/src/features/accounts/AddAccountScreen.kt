package com.mrboomdev.scrollix.features.accounts

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.AccountRecord
import com.mrboomdev.scrollix.data.provider.MessengerProvider
import com.mrboomdev.scrollix.data.provider.ProviderCapabilities
import com.mrboomdev.scrollix.data.provider.ProviderRegistry
import com.mrboomdev.scrollix.data.storage.PlatformStorage
import com.mrboomdev.scrollix.ui.icons.ProviderLogoIcon
import com.mrboomdev.scrollix.ui.icons.arrow_back_icon
import com.mrboomdev.scrollix.ui.theme.ScrollixPreviewTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Chooses which messenger a new account belongs to.
 *
 * This is a screen rather than a dialog over the account list: picking a
 * provider starts a sign-in that takes several steps of its own, so the choice
 * gets a page that back leaves cleanly instead of a modal stacked on top of the
 * accounts.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AddAccountScreen(
    onBack: () -> Unit,
    onAccountCreated: (String) -> Unit,
	providers: List<MessengerProvider> = remember { ProviderRegistry.all() }
) {
    val scope = rememberCoroutineScope()
    var addingProvider by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            LargeFlexibleTopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = arrow_back_icon,
                            contentDescription = "Back"
                        )
                    }
                },
                title = { Text("Add accounts") }
            )
        }
    ) { contentPadding ->
		LazyVerticalGrid(
			modifier = Modifier
				.fillMaxSize()
				.padding(contentPadding),

			columns = GridCells.Adaptive(104.dp),

			contentPadding = PaddingValues(
				start = 12.dp,
				end = 12.dp,
				top = 8.dp,
				bottom = 24.dp
			),

			verticalArrangement = Arrangement.spacedBy(8.dp),
			horizontalArrangement = Arrangement.spacedBy(8.dp)
		) {
			item(
				key = "intro",
				contentType = "intro",
				span = { GridItemSpan(maxLineSpan) }
			) {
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
					shape = RoundedCornerShape(8.dp),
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
					Column(
						modifier = Modifier.padding(vertical = 16.dp),
						horizontalAlignment = Alignment.CenterHorizontally,
					) {
						ProviderLogoIcon(
							providerId = provider.id,
							size = 28.dp
						)

						Text(
							overflow = TextOverflow.Ellipsis,
							text = provider.displayName,
							style = MaterialTheme.typography.titleSmall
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

@Composable
@Preview(showBackground = true)
private fun AddAccountScreenPreview() {
	ScrollixPreviewTheme {
		AddAccountScreen(
			onBack = {},
			onAccountCreated = {},
			providers = remember {
				List(15) { index ->
					object : MessengerProvider {
						override val id = index.toString()
						override val displayName = "Provider $index"
						override val capabilities: ProviderCapabilities
							get() = throw NotImplementedError()

						override fun createSession(
							account: AccountRecord,
							storage: PlatformStorage,
							scope: CoroutineScope
						) = throw NotImplementedError()
					}
				}
			}
		)
	}
}
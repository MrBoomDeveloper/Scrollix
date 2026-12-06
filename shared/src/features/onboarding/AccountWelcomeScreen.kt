package com.mrboomdev.scrollix.features.onboarding

import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.ui.components.AvatarImage
import com.mrboomdev.scrollix.ui.icons.ProviderLogoIcon

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * The card that closes a first-run sign-in: who just signed in, and the two
 * ways forward — another account, or the chat list.
 */
@Composable
internal fun AccountWelcomeScreen(
    accountId: String,
    onAddAnother: () -> Unit,
    onFinish: () -> Unit
) {
    val accountState by ApiManager.accountState.collectAsState()
    val account = remember(accountState.accounts, accountId) {
        accountState.accounts.firstOrNull { candidate -> candidate.id == accountId }
    }

    val name = account?.displayName.orEmpty()
    val username = account?.nickname?.takeIf { it.isNotBlank() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
                )
            )
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AvatarImage(
            modifier = Modifier.size(96.dp),
            avatar = account?.avatar ?: name.takeIf { it.isNotBlank() }?.let { Avatar.fromName(it) }
        )

        Spacer(Modifier.height(4.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            account?.let { signedIn ->
                ProviderLogoIcon(
                    providerId = signedIn.providerId,
                    size = 22.dp
                )
            }

            Text(
                text = if (name.isBlank()) "Welcome back" else "Welcome back, $name",
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center
            )
        }

        username?.let { nick ->
            Text(
                text = "@$nick",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.secondary
            )
        }

        Spacer(Modifier.height(20.dp))

        Button(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth(),
            onClick = onAddAnother
        ) {
            Text("Add another account")
        }

        OutlinedButton(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .fillMaxWidth(),
            onClick = onFinish
        ) {
            Text("Finish")
        }
    }
}

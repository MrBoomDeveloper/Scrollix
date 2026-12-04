package com.mrboomdev.scrollix.features.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.BlockedUser
import com.mrboomdev.scrollix.ui.components.AvatarImage
import com.mrboomdev.scrollix.ui.icons.block_icon
import kotlinx.coroutines.launch

/**
 * The account's server-side block list. Blocked people cannot message the
 * account or see its activity; unblocking here lifts the restriction on every
 * signed-in device, because the list lives on the provider.
 */
@Composable
internal fun SettingsBlockedUsersContent(accountId: String) {
    val session = remember(accountId) { ApiManager.session(accountId) }

    // A provider that cannot list blocked users shows no block at all.
    if (session?.supportsBlockedUsers != true) return

    val scope = rememberCoroutineScope()

    var users by remember(accountId) { mutableStateOf<List<BlockedUser>?>(null) }
    var error by remember(accountId) { mutableStateOf<String?>(null) }
    var busyId by remember(accountId) { mutableStateOf<Long?>(null) }
    var refreshKey by remember(accountId) { mutableStateOf(0) }

    LaunchedEffect(accountId, refreshKey) {
        users = null
        error = null

        session.loadBlockedUsers()
            .onSuccess { loaded -> users = loaded }
            .onFailure { failure ->
                users = emptyList()
                error = failure.message ?: "Could not load the blocked users."
            }
    }

    fun unblock(user: BlockedUser) {
        if (busyId != null) return

        busyId = user.userId
        error = null

        scope.launch {
            session.setUserBlocked(user.userId, false)
                .onSuccess { refreshKey++ }
                .onFailure { failure ->
                    error = failure.message ?: "Could not unblock this user."
                }

            busyId = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SettingsSectionTitle(icon = block_icon, title = "Blocked users")

        Text(
            text = "Blocked people cannot send you messages or see your activity.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.secondary
        )

        when {
            users == null -> Text(
                text = "Loading the server list...",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )

            users.isNullOrEmpty() -> Text(
                text = "Nobody is blocked.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.secondary
            )

            else -> users.orEmpty().forEach { user ->
                BlockedUserRow(
                    user = user,
                    isBusy = busyId == user.userId,
                    onUnblock = { unblock(user) }
                )
            }
        }

        error?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        if (busyId != null) {
            CircularProgressIndicator(modifier = Modifier.padding(top = 4.dp))
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainer)
    }
}

@Composable
private fun BlockedUserRow(
    user: BlockedUser,
    isBusy: Boolean,
    onUnblock: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AvatarImage(
            modifier = Modifier.size(36.dp),
            avatar = user.avatar
        )

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = user.displayName,
                style = MaterialTheme.typography.bodyLarge
            )

            user.username?.takeIf { it.isNotBlank() }?.let { username ->
                Text(
                    text = "@${username.removePrefix("@")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }

        TextButton(
            enabled = !isBusy,
            onClick = onUnblock
        ) {
            Text("Unblock")
        }
    }
}
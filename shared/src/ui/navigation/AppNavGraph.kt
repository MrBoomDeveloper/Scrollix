package com.mrboomdev.scrollix.ui.navigation

import com.mrboomdev.scrollix.DialogRecordingState
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.features.notifications.NotificationCenterScreen
import com.mrboomdev.scrollix.features.onboarding.OnboardingScreen
import com.mrboomdev.scrollix.features.accounts.AccountManageScreen
import com.mrboomdev.scrollix.features.accounts.AddAccountScreen
import com.mrboomdev.scrollix.features.onboarding.AccountWelcomeScreen
import com.mrboomdev.scrollix.features.chat.ChatManageScreen
import com.mrboomdev.scrollix.features.chat.ChatMembersScreen
import com.mrboomdev.scrollix.features.chat.ChatRecentActionsScreen
import com.mrboomdev.scrollix.features.chat.CreateChatScreen
import com.mrboomdev.scrollix.features.accounts.AccountsScreen
import com.mrboomdev.scrollix.features.diagnostics.DiagnosticsScreen
import com.mrboomdev.scrollix.features.dialog.ChannelCommentsScreen
import com.mrboomdev.scrollix.features.dialog.DialogScreen
import com.mrboomdev.scrollix.features.drafts.DraftsScreen
import com.mrboomdev.scrollix.features.explore.ExploreScreen
import com.mrboomdev.scrollix.features.explore.ExploreScreenViewModel
import com.mrboomdev.scrollix.features.explore.FeedCommentsScreen
import com.mrboomdev.scrollix.features.explore.FeedProfileScreen
import com.mrboomdev.scrollix.data.model.FeedTarget
import com.mrboomdev.scrollix.data.workspaces.activateWorkspaceForDialog
import com.mrboomdev.scrollix.features.home.HomeScreen
import com.mrboomdev.scrollix.features.login.LoginScreen
import com.mrboomdev.scrollix.features.profile.ProfileScreen
import com.mrboomdev.scrollix.features.search.SearchScreen
import com.mrboomdev.scrollix.features.settings.SettingsScreen
import com.mrboomdev.scrollix.ui.currentAdaptiveLayoutInfo

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
internal fun rememberAppEntryProvider(
    backStack: NavBackStack<NavKey>,
    selectedDialog: State<Route.Dialog?>,
    onSelectDialog: (Route.Dialog?) -> Unit,
    onScanQr: () -> Unit,
    /**
     * Hoisted out of the route: the Explore entry leaves the composition when
     * another bottom-bar tab is picked, and its feed and scroll must survive
     * that.
     */
    exploreViewModel: ExploreScreenViewModel = viewModel { ExploreScreenViewModel() }
): (NavKey) -> NavEntry<NavKey> {
    return entryProvider {
        // The home entry is the list pane of the Navigation 3 list/detail
        // scene. On a wide window the Dialog entry below becomes the detail
        // pane; on a phone the same entry fills the screen. The strategy
        // itself decides whether a scene is possible, so there is no custom
        // wide-layout branching left here.
        entry<Route.Home>(
            metadata = ListDetailSceneStrategy.listPane(
                detailPlaceholder = { NoDialogSelected() }
            )
        ) {
            val selected = backStack.lastOrNull() as? Route.Dialog

            HomeScreen(
                onOpenAccountsScreen = {
                    backStack += Route.Accounts
                },
                onOpenSettingsScreen = {
                    backStack += Route.Settings
                },
                onOpenDraftsScreen = {
                    if (backStack.lastOrNull() != Route.Drafts) {
                        backStack += Route.Drafts
                    }
                },
                onScanQr = onScanQr,
                onOpenNotifications = {
                    backStack += Route.Notifications
                },
                onCreateChat = {
                    ApiManager.accountState.value.activeAccountId?.let { id ->
                        backStack += Route.CreateChat(id)
                    }
                },
                onOpenDialog = { entry ->
                    backStack.openDialog(
                        Route.Dialog(
                            accountId = entry.account.id,
                            providerDialogId = entry.dialog.providerDialogId
                        )
                    )
                },
                selectedDialogAccountId = selected?.accountId,
                selectedDialogProviderDialogId = selected?.providerDialogId
            )
        }

        entry<Route.Explore> {
            ExploreScreen(
                viewModel = exploreViewModel,
                onOpenComments = { accountId, postId ->
                    backStack += Route.FeedComments(
                        accountId = accountId,
                        postId = postId
                    )
                },
                onOpenCommunity = { accountId, community ->
                    backStack.pushIfNew(Route.FeedCommunity(accountId, community))
                },
                onOpenUser = { accountId, username ->
                    backStack.pushIfNew(Route.FeedUser(accountId, username))
                },
                onManageAccounts = {
                    backStack += Route.Accounts
                }
            )
        }

        entry<Route.FeedCommunity> { route ->
            FeedProfileScreen(
                accountId = route.accountId,
                target = FeedTarget.Community,
                targetId = route.community,
                title = route.title ?: "r/${route.community}",
                onBack = { backStack.removeLastOrNull() },
                onOpenComments = { accountId, postId ->
                    backStack += Route.FeedComments(accountId, postId)
                },
                onOpenCommunity = { accountId, community ->
                    backStack.pushIfNew(Route.FeedCommunity(accountId, community))
                },
                onOpenUser = { accountId, username ->
                    backStack.pushIfNew(Route.FeedUser(accountId, username))
                }
            )
        }

        entry<Route.FeedUser> { route ->
            FeedProfileScreen(
                accountId = route.accountId,
                target = FeedTarget.User,
                targetId = route.username,
                title = route.title ?: "u/${route.username}",
                onBack = { backStack.removeLastOrNull() },
                onOpenComments = { accountId, postId ->
                    backStack += Route.FeedComments(accountId, postId)
                },
                onOpenCommunity = { accountId, community ->
                    backStack.pushIfNew(Route.FeedCommunity(accountId, community))
                },
                onOpenUser = { accountId, username ->
                    backStack.pushIfNew(Route.FeedUser(accountId, username))
                }
            )
        }

        entry<Route.ChannelComments> { route ->
            ChannelCommentsScreen(
                accountId = route.accountId,
                providerDialogId = route.providerDialogId,
                messageId = route.messageId,
                onBack = { backStack.removeLastOrNull() },
                onOpenProfile = { userId ->
                    backStack += Route.Profile(
                        accountId = route.accountId,
                        providerDialogId = route.providerDialogId,
                        userId = userId
                    )
                }
            )
        }

        entry<Route.FeedComments> { route ->
            FeedCommentsScreen(
                accountId = route.accountId,
                postId = route.postId,
                onBack = {
                    backStack.removeLastOrNull()
                },
                onOpenCommunity = { accountId, community ->
                    backStack.pushIfNew(Route.FeedCommunity(accountId, community))
                },
                onOpenUser = { accountId, username ->
                    backStack.pushIfNew(Route.FeedUser(accountId, username))
                }
            )
        }

        entry<Route.Accounts> {
            AccountsScreen(
                onBack = {
                    backStack.removeLastOrNull()
                },
                onAddAccount = {
                    backStack += Route.AddAccount
                },
                onOpenLogin = { accountId ->
                    backStack += Route.Login(accountId)
                },
                onOpenOwnProfile = { accountId ->
                    backStack += Route.OwnProfile(accountId)
                },
                onManageAccount = { accountId ->
                    backStack += Route.AccountManage(accountId)
                }
            )
        }

        entry<Route.AddAccount> {
            AddAccountScreen(
                onBack = {
                    backStack.removeLastOrNull()
                },
                onAccountCreated = { accountId ->
                    // The choice is spent once a provider is picked: back from
                    // the sign-in returns to whatever opened this screen.
                    backStack.removeLastOrNull()
                    backStack += Route.Login(accountId)
                }
            )
        }

        entry<Route.AccountManage> { route ->
            AccountManageScreen(
                accountId = route.accountId,
                onBack = {
                    backStack.removeLastOrNull()
                },
                onOpenOwnProfile = { accountId ->
                    backStack += Route.OwnProfile(accountId)
                }
            )
        }

        entry<Route.OwnProfile> { route ->
            ProfileScreen(
                accountId = route.accountId,
                providerDialogId = "",
                ownAccount = true,
                onMessage = {},
                onBack = {
                    backStack.removeLastOrNull()
                }
            )
        }

        entry<Route.Dialog>(
            metadata = ListDetailSceneStrategy.detailPane()
        ) { route ->
            DialogScreen(
                accountId = route.accountId,
                providerDialogId = route.providerDialogId,
                initialMessageId = route.messageId,
                onOpenProfile = {
                    backStack += Route.Profile(
                        accountId = route.accountId,
                        providerDialogId = route.providerDialogId
                    )
                },
                onOpenUserProfile = { userId ->
                    backStack += Route.Profile(
                        accountId = route.accountId,
                        providerDialogId = route.providerDialogId,
                        userId = userId
                    )
                },
                onOpenHashtag = { hashtag -> backStack += Route.Search(hashtag) },
                onOpenComments = { messageId ->
                    backStack += Route.ChannelComments(
                        accountId = route.accountId,
                        providerDialogId = route.providerDialogId,
                        messageId = messageId
                    )
                },
                onManageChat = {
                    backStack += Route.ChatManage(
                        accountId = route.accountId,
                        providerDialogId = route.providerDialogId
                    )
                },
                onOpenDialog = { providerDialogId ->
                    activateWorkspaceForDialog(route.accountId, providerDialogId)
                    backStack += Route.Dialog(
                        accountId = route.accountId,
                        providerDialogId = providerDialogId
                    )
                },
                onBack = {
                    if (!DialogRecordingState.isActive) {
                        backStack.removeLastOrNull()
                    }
                }
            )
        }

        entry<Route.CreateChat> { route ->
            CreateChatScreen(
                accountId = route.accountId,
                onBack = { backStack.removeLastOrNull() },
                onCreated = { providerDialogId ->
                    activateWorkspaceForDialog(route.accountId, providerDialogId)
                    backStack -= route
                    backStack += Route.Dialog(
                        accountId = route.accountId,
                        providerDialogId = providerDialogId
                    )
                }
            )
        }

        entry<Route.ChatManage> { route ->
            ChatManageScreen(
                accountId = route.accountId,
                providerDialogId = route.providerDialogId,
                onBack = { backStack.removeLastOrNull() },
                onOpenRecentActions = {
                    backStack += Route.ChatRecentActions(
                        accountId = route.accountId,
                        providerDialogId = route.providerDialogId
                    )
                },
                onOpenChat = { providerDialogId ->
                    activateWorkspaceForDialog(route.accountId, providerDialogId)
                    backStack += Route.Dialog(
                        accountId = route.accountId,
                        providerDialogId = providerDialogId
                    )
                }
            )
        }

        entry<Route.ChatRecentActions> { route ->
            ChatRecentActionsScreen(
                accountId = route.accountId,
                providerDialogId = route.providerDialogId,
                onBack = { backStack.removeLastOrNull() }
            )
        }

        entry<Route.Search> { route ->
            val isTwoPane = currentAdaptiveLayoutInfo().isTwoPane
            val currentSelection by selectedDialog

            SearchScreen(
                initialQuery = route.query,
                onBack = {
                    backStack.removeLastOrNull()
                },
                onOpenDialog = { accountId, providerDialogId, messageId ->
                    activateWorkspaceForDialog(accountId, providerDialogId)

                    val target = Route.Dialog(
                        accountId = accountId,
                        providerDialogId = providerDialogId,
                        messageId = messageId
                    )

                    // On a wide layout Search already shows its own chat pane;
                    // keep the Search tab open and update the shared selection
                    // instead of stacking a Dialog route over it.
                    if (isTwoPane) {
                        onSelectDialog(target)
                    } else {
                        backStack += target
                    }
                },
                selectedDialogAccountId = currentSelection?.accountId,
                selectedDialogProviderDialogId = currentSelection?.providerDialogId,
                selectedDialogMessageId = currentSelection?.messageId,
                onSelectDialog = { accountId, providerDialogId, messageId ->
                    activateWorkspaceForDialog(accountId, providerDialogId)

                    onSelectDialog(
                        Route.Dialog(
                            accountId = accountId,
                            providerDialogId = providerDialogId,
                            messageId = messageId
                        )
                    )
                },
                onOpenProfile = { accountId, providerDialogId ->
                    backStack += Route.Profile(
                        accountId = accountId,
                        providerDialogId = providerDialogId
                    )
                },
                onOpenUserProfile = { accountId, providerDialogId, userId ->
                    backStack += Route.Profile(
                        accountId = accountId,
                        providerDialogId = providerDialogId,
                        userId = userId
                    )
                }
            )
        }

        entry<Route.Drafts> {
            val isTwoPane = currentAdaptiveLayoutInfo().isTwoPane

            DraftsScreen(
                onBack = {
                    backStack.removeLastOrNull()
                },
                onOpenDialog = { accountId, providerDialogId ->
                    activateWorkspaceForDialog(accountId, providerDialogId)

                    val target = Route.Dialog(
                        accountId = accountId,
                        providerDialogId = providerDialogId
                    )

                    // On a wide layout the chat is shown in the detail pane, so
                    // the home list stays behind it; on a phone the chat is
                    // pushed on top and Back returns to the draft list.
                    if (isTwoPane) {
                        onSelectDialog(target)
                        backStack.clear()
                        backStack.add(Route.Home)
                    } else {
                        backStack += target
                    }
                }
            )
        }

        entry<Route.Onboarding> {
            OnboardingScreen(
                onAddAccount = {
                    backStack += Route.AddAccount
                }
			)
        }

        entry<Route.Welcome> { route ->
            AccountWelcomeScreen(
                accountId = route.accountId,
                onAddAnother = {
                    backStack += Route.AddAccount
                },
                onFinish = {
                    AppSettingsStore.update { settings ->
                        settings.copy(onboardingCompleted = true)
                    }

                    backStack.finishOnboarding()
                }
            )
        }

        entry<Route.Notifications> {
            NotificationCenterScreen(
                onBack = { backStack.removeLastOrNull() },
                onOpenDialog = { entry ->
                    backStack.openDialog(
                        Route.Dialog(
                            accountId = entry.account.id,
                            providerDialogId = entry.dialog.providerDialogId
                        )
                    )
                }
            )
        }

        entry<Route.Settings> {
            SettingsScreen(
                onBack = {
                    backStack.removeLastOrNull()
                },
                onOpenDiagnostics = { backStack += Route.Diagnostics },
            )
        }

        entry<Route.Diagnostics> {
            DiagnosticsScreen(
                onBack = {
                    backStack.removeLastOrNull()
                }
            )
        }

        entry<Route.Profile> { route ->
            val isTwoPane = currentAdaptiveLayoutInfo().isTwoPane

            // Opening a chat from a profile – the message button, a personal
            // channel or a group in common – lands in the chat itself, so the
            // profile of that chat is never pushed on top of itself.
            val openChat: (String) -> Unit = { targetDialogId ->
                activateWorkspaceForDialog(route.accountId, targetDialogId)

                val target = Route.Dialog(
                    accountId = route.accountId,
                    providerDialogId = targetDialogId
                )

                backStack.removeLastOrNull()

                if (isTwoPane) {
                    backStack.clear()
                    backStack.add(Route.Home)
                    backStack.add(target)
                } else if (backStack.lastOrNull() != target) {
                    backStack += target
                }
            }

            ProfileScreen(
                accountId = route.accountId,
                providerDialogId = route.providerDialogId,
                userId = route.userId,
                onMessage = openChat,
                onOpenMessage = { messageId ->
                    activateWorkspaceForDialog(route.accountId, route.providerDialogId)

                    val target = Route.Dialog(
                        accountId = route.accountId,
                        providerDialogId = route.providerDialogId,
                        messageId = messageId
                    )

                    // The chat this profile was opened from is still below
                    // it. Dropping the profile has to reveal that chat and
                    // jump inside it; pushing a second copy of the same
                    // screen looked like leaving the dialog and coming back.
                    backStack.removeLastOrNull()

                    val behind = backStack.lastOrNull() as? Route.Dialog

                    if (
                        behind != null &&
                        behind.accountId == target.accountId &&
                        behind.providerDialogId == target.providerDialogId
                    ) {
                        backStack.removeLastOrNull()
                    }

                    if (isTwoPane) {
                        onSelectDialog(target)
                        backStack.clear()
                        backStack.add(Route.Home)
                    } else if (backStack.lastOrNull() != target) {
                        backStack += target
                    }
                },
                onOpenChat = openChat,
                onManageChat = {
                    backStack += Route.ChatManage(
                        accountId = route.accountId,
                        providerDialogId = route.providerDialogId
                    )
                },
                onOpenMembers = {
                    backStack += Route.ChatMembers(
                        accountId = route.accountId,
                        providerDialogId = route.providerDialogId
                    )
                },
                onBack = {
                    backStack.removeLastOrNull()
                }
            )
        }

        entry<Route.ChatMembers> { route ->
            ChatMembersScreen(
                accountId = route.accountId,
                providerDialogId = route.providerDialogId,
                onBack = { backStack.removeLastOrNull() },
                onOpenProfile = { userId ->
                    backStack += Route.Profile(
                        accountId = route.accountId,
                        providerDialogId = route.providerDialogId,
                        userId = userId
                    )
                }
            )
        }

        entry<Route.Login> { route ->
            val scope = rememberCoroutineScope()

            LoginScreen(
                accountId = route.accountId,
                onBack = {
                    scope.launch {
                        ApiManager.cancelPendingAccount(route.accountId)
                        backStack.remove(route)
                    }
                },
                onDone = {
                    backStack.remove(route)

                    // A first-run sign-in ends on the welcome card instead of
                    // dropping the reader into an empty chat list. Adding
                    // another account replaces the earlier card.
                    if (!AppSettingsStore.state.value.onboardingCompleted) {
                        backStack.removeAll { entry -> entry is Route.Welcome }
                        backStack += Route.Welcome(route.accountId)
                    }
                }
            )
        }
    }
}

/** Drops the first-run chain, leaving the chat list on top. */
private fun NavBackStack<NavKey>.finishOnboarding() {
    removeAll { route ->
        route is Route.Welcome || route is Route.Onboarding ||
            route is Route.AddAccount || route is Route.Login
    }

    if (isEmpty()) add(Route.Home)
}

/** Pushes a profile unless it is already the screen on top. */
private fun NavBackStack<NavKey>.pushIfNew(route: Route) {
    if (lastOrNull() == route) return

    add(route)
}

private fun androidx.navigation3.runtime.NavBackStack<NavKey>.openDialog(
    route: Route.Dialog
) {
    activateWorkspaceForDialog(route.accountId, route.providerDialogId)

    val current = lastOrNull()

    if (current is Route.Dialog) {
        if (
            current.accountId == route.accountId &&
            current.providerDialogId == route.providerDialogId &&
            current.messageId == route.messageId
        ) {
            return
        }

        // Keep one detail entry in the back stack; selecting another chat
        // swaps the detail pane instead of stacking histories.
        removeLastOrNull()
    }

    add(route)
}

@Composable
private fun NoDialogSelected() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
    ) {
        Text(
            text = "Select a dialog",
            style = MaterialTheme.typography.titleMedium
        )

        Text(
            text = "Choose a chat from the list to start messaging.",
            color = MaterialTheme.colorScheme.secondary,
            style = MaterialTheme.typography.bodyMedium
        )
    }
}
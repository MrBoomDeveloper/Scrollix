package com.mrboomdev.scrollix

import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import androidx.savedstate.serialization.SavedStateConfiguration
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.diagnostics.AppLog
import com.mrboomdev.scrollix.data.model.AuthState
import com.mrboomdev.scrollix.data.notifications.VisibleChatTracker
import com.mrboomdev.scrollix.data.provider.TelegramLinkTarget
import com.mrboomdev.scrollix.data.storage.AppSettingsStore
import com.mrboomdev.scrollix.data.workspaces.activateWorkspaceForDialog
import com.mrboomdev.scrollix.features.dialog.bots.WebAppLinkDialog
import com.mrboomdev.scrollix.features.home.adjacentDialogEntry
import com.mrboomdev.scrollix.features.home.firstUnreadEntry
import com.mrboomdev.scrollix.features.share.ShareTargetOverlay
import com.mrboomdev.scrollix.platform.DismissKeyboardBackHandler
import com.mrboomdev.scrollix.platform.PlatformBackHandler
import com.mrboomdev.scrollix.ui.AdaptiveLayoutSize
import com.mrboomdev.scrollix.ui.components.ConfigureCoilImageLoader
import com.mrboomdev.scrollix.ui.components.FullscreenMediaViewerHost
import com.mrboomdev.scrollix.ui.components.MediaViewer
import com.mrboomdev.scrollix.ui.components.dialog.QrScannerDialog
import com.mrboomdev.scrollix.ui.components.dialog.ShortcutCheatSheetDialog
import com.mrboomdev.scrollix.ui.components.dialog.StickerSetDialog
import com.mrboomdev.scrollix.ui.components.dialog.StickerSetTarget
import com.mrboomdev.scrollix.ui.currentAdaptiveLayoutInfo
import com.mrboomdev.scrollix.ui.icons.*
import com.mrboomdev.scrollix.ui.navigation.Route
import com.mrboomdev.scrollix.ui.navigation.TabReselect
import com.mrboomdev.scrollix.ui.navigation.rememberAppEntryProvider
import com.mrboomdev.scrollix.ui.notice.AppNotice
import com.mrboomdev.scrollix.ui.notice.AppNoticeHost
import com.mrboomdev.scrollix.ui.notice.NoticeCenter
import com.mrboomdev.scrollix.ui.rememberMotionTokens
import com.mrboomdev.scrollix.ui.theme.ScrollixTheme
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import li.songe.morph.compose.AnimatedMorphIcon
import org.jetbrains.compose.reload.DevelopmentEntryPoint

/** Keeps the wide-layout chat pane selection across navigation and recreation. */
private val SelectedDialogSaver = listSaver<Route.Dialog?, Any>(
    save = { dialog ->
        if (dialog == null) {
            emptyList()
        } else {
            listOf(dialog.accountId, dialog.providerDialogId, dialog.messageId ?: -1L)
        }
    },
    restore = { saved ->
        if (saved.isEmpty()) {
            null
        } else {
            Route.Dialog(
                accountId = saved[0] as String,
                providerDialogId = saved[1] as String,
                messageId = (saved[2] as Long).takeIf { it >= 0 }
            )
        }
    }
)

private data class AppNavTab(
    val isActive: Boolean,
    val icon: ImageVector,
    val title: String,
    val onClick: () -> Unit
)

/** Each bottom-bar tab owns a back stack that survives switching tabs. */
private enum class AppTab { Home, Explore, Search, Accounts }

@OptIn(ExperimentalSerializationApi::class, ExperimentalMaterial3AdaptiveApi::class)
@Composable
@Preview
@DevelopmentEntryPoint
fun App() {
    ConfigureCoilImageLoader()

    val layoutInfo = currentAdaptiveLayoutInfo()
    val useRail = layoutInfo.size >= AdaptiveLayoutSize.EXPANDED
    
    val savedStateConfiguration = remember {
        SavedStateConfiguration {
            serializersModule = SerializersModule {
                polymorphic(NavKey::class) {
                    subclassesOfSealed<Route>()
                }
            }
        }
    }

    val homeStack = rememberNavBackStack(savedStateConfiguration, Route.Home)
    val exploreStack = rememberNavBackStack(savedStateConfiguration, Route.Explore)
    val searchStack = rememberNavBackStack(savedStateConfiguration, Route.Search())
    val accountsStack = rememberNavBackStack(savedStateConfiguration, Route.Accounts)
    var currentTab by rememberSaveable { mutableStateOf(AppTab.Home) }
    val backStack = when (currentTab) {
        AppTab.Home -> homeStack
        AppTab.Explore -> exploreStack
        AppTab.Search -> searchStack
        AppTab.Accounts -> accountsStack
    }
    
    LaunchedEffect(Unit) {
        ApiManager.init()
    }
    
    // Saving this keeps the open chat when Settings or Search cover the home
    // pane, and across activity recreation.
    val selectedDialog = rememberSaveable(stateSaver = SelectedDialogSaver) {
        mutableStateOf<Route.Dialog?>(null)
    }
    var showQrScanner by remember { mutableStateOf(false) }
    var showShortcuts by remember { mutableStateOf(false) }
    val accountState by ApiManager.accountState.collectAsState()
    val sessionStates by ApiManager.sessionStates.collectAsState()
    val pendingDeepLink by DeepLinkHandler.pending.collectAsState()
    val pendingChatOpen by ChatOpenHandler.pending.collectAsState()
    val backRequests by BackNavigation.requests.collectAsState()
    val shortcutRequests by KeyboardShortcuts.requests.collectAsState()
    val isRecording by DialogRecordingState.isRecording.collectAsState()
    val currentRoute = backStack.lastOrNull()

    // The background notifier needs to know which conversation is actually
    // visible. In a two-pane layout the chat stays open while another route
    // (settings, search) covers the list pane.
    val openChat = (currentRoute as? Route.Dialog) ?: selectedDialog.value

    LaunchedEffect(openChat?.accountId, openChat?.providerDialogId) {
        if (openChat == null) {
            VisibleChatTracker.clearChat()
        } else {
            VisibleChatTracker.setChat(
                accountId = openChat.accountId,
                providerDialogId = openChat.providerDialogId
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose { VisibleChatTracker.clearChat() }
    }

    val uriHandler = LocalUriHandler.current
    val snackbarHostState = remember { SnackbarHostState() }
    val motion = rememberMotionTokens()
    val settings by AppSettingsStore.state.collectAsState()
    var showBatteryDialog by remember { mutableStateOf(false) }
    var showLinkHandlerDialog by remember { mutableStateOf(false) }

    LaunchedEffect(accountState.accounts) {
        if (accountState.accounts.isNotEmpty() && !settings.batteryOptimizationPrompted) {
            if (!isIgnoringBatteryOptimizations()) {
                showBatteryDialog = true
            }
            AppSettingsStore.update { it.copy(batteryOptimizationPrompted = true) }
        }
    }

    // Ask once, after the first account is ready, whether Telegram links
    // should open here. Android only offers this through the system "Open by
    // default" screen; the preference is recorded so it never nags again.
    LaunchedEffect(accountState.accounts, settings.linkHandlerPrompted) {
        if (settings.linkHandlerPrompted) return@LaunchedEffect
        if (accountState.accounts.isEmpty()) return@LaunchedEffect
        if (!supportsAppLinkHandlerSettings()) return@LaunchedEffect

        showLinkHandlerDialog = true
        AppSettingsStore.update { it.copy(linkHandlerPrompted = true) }
    }

    if (showLinkHandlerDialog) {
        AlertDialog(
            onDismissRequest = { showLinkHandlerDialog = false },
            title = { Text("Open Telegram links in Scrollix?") },
            text = {
                Text(
                    "Android may open t.me links in the browser. Allow Scrollix " +
                        "to handle them so a link opens the chat here instead. " +
                        "If t.me is not listed in the next screen, add it with " +
                        "\"Add link\". You can change this later in the system app settings."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLinkHandlerDialog = false
                        openAppLinkHandlerSettings()
                    }
                ) {
                    Text("Open settings")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLinkHandlerDialog = false }) {
                    Text("Not now")
                }
            }
        )
    }

    if (showBatteryDialog) {
        AlertDialog(
            onDismissRequest = { showBatteryDialog = false },
            title = { Text("Keep notifications running") },
            text = {
                Text(
                    "Android stops background apps to save battery. Without " +
                        "this exemption Scrollix cannot restart its connection " +
                        "service after you swipe the app away, so new messages " +
                        "stop arriving until you open it again. Allow " +
                        "unrestricted battery use to keep the connection alive."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    requestIgnoreBatteryOptimizations()
                    showBatteryDialog = false
                }) { Text("Allow") }
            },
            dismissButton = {
                TextButton(onClick = { showBatteryDialog = false }) { Text("Later") }
            }
        )
    }


    // Material separates the panes with a horizontal spacer by default, which
    // reads as a hole between the chat list and the open chat on a wide window.
    val windowAdaptiveInfo = currentWindowAdaptiveInfoV2()
    val paneScaffoldDirective = remember(windowAdaptiveInfo) {
        calculatePaneScaffoldDirective(windowAdaptiveInfo)
            .copy(horizontalPartitionSpacerSize = 0.dp)
    }

    val listDetailStrategy = rememberListDetailSceneStrategy<NavKey>(
        directive = paneScaffoldDirective
    )
    var stickerSetOverlay by remember {
        mutableStateOf<Pair<String, StickerSetTarget>?>(null)
    }

    // A mini app opened from a t.me link instead of a chat button.
    var webAppOverlay by remember {
        mutableStateOf<Pair<String, TelegramLinkTarget.WebApp>?>(null)
    }

    // First run: nothing is blocked. The onboarding route is only pushed when
    // there is no account and the user has not dismissed it yet; existing
    // installs already have accounts, so they never see it.
    val initialDialogsReady by ApiManager.initialDialogsReady.collectAsState()

    LaunchedEffect(
        initialDialogsReady,
        accountState.accounts,
        settings.onboardingCompleted,
        currentRoute
    ) {
        if (!initialDialogsReady) return@LaunchedEffect
        if (settings.onboardingCompleted) return@LaunchedEffect
        if (accountState.accounts.isNotEmpty()) return@LaunchedEffect
        // Everything the first run itself pushes counts as being in it: the
        // greeting must not stack behind the provider list.
        if (
            currentRoute is Route.Login ||
            currentRoute is Route.Onboarding ||
            currentRoute is Route.AddAccount ||
            currentRoute is Route.Welcome
        ) {
            return@LaunchedEffect
        }

        currentTab = AppTab.Home

        if (homeStack.none { route -> route is Route.Onboarding }) {
            homeStack += Route.Onboarding
        }
    }

    // The onboarding route is pushed once, during the first frames. If it was
    // pushed before the settings file or the account list had been read, it stayed
    // on top of working accounts and the app looked like a fresh install with no
    // way back to the chats. Drop it as soon as a finished onboarding or an
    // account exists: whichever of the two arrived last wins.
    LaunchedEffect(accountState.accounts.isNotEmpty(), settings.onboardingCompleted) {
        if (accountState.accounts.isEmpty() && !settings.onboardingCompleted) {
            return@LaunchedEffect
        }

        homeStack.removeAll { route -> route is Route.Onboarding }
    }

    LaunchedEffect(pendingChatOpen, accountState.accounts) {
        val request = pendingChatOpen ?: return@LaunchedEffect

        // Accounts load asynchronously; keep the request until its account is
        // known instead of navigating to a chat that has no session yet.
        if (accountState.accounts.none { it.id == request.accountId }) {
            return@LaunchedEffect
        }

        ChatOpenHandler.consume()
        activateWorkspaceForDialog(request.accountId, request.providerDialogId)
        selectedDialog.value = null
        currentTab = AppTab.Home
        homeStack += Route.Dialog(
            accountId = request.accountId,
            providerDialogId = request.providerDialogId
        )
    }

    LaunchedEffect(
        pendingDeepLink?.id,
        accountState.accounts,
        accountState.activeAccountId,
        sessionStates
    ) {
        val request = pendingDeepLink ?: return@LaunchedEffect
        val accounts = accountState.accounts
        if (accounts.isEmpty()) return@LaunchedEffect

        // Prefer the active account, but try every ready session: shared code
        // must not hard-code the Telegram provider. The provider is picked
        // from the link itself, so a VK link is never sent to a Telegram
        // session.
        val ordered = buildList {
            val activeId = accountState.activeAccountId
            if (activeId != null) {
                accounts.firstOrNull { account -> account.id == activeId }?.let(::add)
            }
            accounts.forEach { account ->
                if (account.id != activeId) add(account)
            }
        }

        var resolvedAccountId: String? = null
        var resolvedTarget: TelegramLinkTarget? = null
        var lastError: String? = null

        // A vk.com or max.ru link is resolved by a session of that provider,
        // never by Telegram, so it opens the profile inside the app. A session
        // that cannot resolve it leaves the link for the browser fallback.
        val providerLinkId = when (DeepLinkHandler.kindOf(request.url)) {
            DeepLinkKind.Vk -> "vk"
            DeepLinkKind.Max -> "max"
            else -> null
        }

        if (providerLinkId != null) {
            for (account in ordered) {
                if (account.providerId != providerLinkId) continue

                val session = ApiManager.session(account.id) ?: continue
                if (sessionStates[account.id] !is AuthState.Ready) continue

                session.resolveProviderLink(request.url)
                    .onSuccess { dialogId ->
                        resolvedAccountId = account.id
                        resolvedTarget = TelegramLinkTarget.Dialog(dialogId)
                    }
                    .onFailure { failure ->
                        lastError = failure.message
                    }

                if (resolvedTarget != null) break
            }
        } else {
            for (account in ordered) {
                val session = ApiManager.session(account.id) ?: continue
                if (sessionStates[account.id] !is AuthState.Ready) continue

                session.resolveTelegramLinkTarget(request.url)
                    .onSuccess { target ->
                        resolvedAccountId = account.id
                        resolvedTarget = target
                    }
                    .onFailure { failure ->
                        lastError = failure.message
                    }

                if (resolvedTarget != null) break
            }
        }

        if (resolvedTarget == null) {
            // Keep the link pending while authentication is still running.
            val anyReady = ordered.any { account ->
                sessionStates[account.id] is AuthState.Ready
            }
            if (!anyReady) return@LaunchedEffect

            DeepLinkHandler.consume()

            // The app could not handle the link; hand it to the system
            // browser instead of dropping it. The guard stops a loop when
            // Scrollix itself is the default handler for the same URL.
            val openedInBrowser = DeepLinkHandler.allowBrowserFallback(request.url) &&
                runCatching { uriHandler.openUri(request.url) }.isSuccess

            if (!openedInBrowser) {
                AppLog.warning(
                    "deeplink",
                    "Could not open ${request.url}: ${lastError ?: "unknown error"}"
                )

                NoticeCenter.error(lastError ?: "This link could not be opened")
            }

            return@LaunchedEffect
        }

        val target = resolvedTarget
        val accountId = resolvedAccountId ?: return@LaunchedEffect

        DeepLinkHandler.consume()

        when (target) {
            is TelegramLinkTarget.Dialog -> {
                activateWorkspaceForDialog(accountId, target.providerDialogId)
                selectedDialog.value = null
                currentTab = AppTab.Home
                homeStack += Route.Dialog(
                    accountId = accountId,
                    providerDialogId = target.providerDialogId,
                    messageId = target.messageId
                )
            }

            is TelegramLinkTarget.StickerSet -> {
                stickerSetOverlay = accountId to StickerSetTarget.ByName(
                    name = target.name,
                    kind = target.kind
                )
            }

            is TelegramLinkTarget.WebApp -> {
                webAppOverlay = accountId to target
            }

            is TelegramLinkTarget.ChatFolder -> {
                NoticeCenter.post(
                    AppNotice(message = "Folder \"${target.title}\" was added")
                )
            }
        }
    }
    
    // Desktop Escape (published by the entry point) behaves like a back
    // press: overlays close first, then the navigation stack pops.
    LaunchedEffect(backRequests, isRecording) {
        if (backRequests == 0L) return@LaunchedEffect

        // A recording must not be abandoned through the navigation stack;
        // DialogScreen consumes the same back press on mobile.
        if (isRecording) return@LaunchedEffect

        when {
            showShortcuts -> showShortcuts = false
            MediaViewer.isShowing -> MediaViewer.close()
            webAppOverlay != null -> webAppOverlay = null
            stickerSetOverlay != null -> stickerSetOverlay = null
            showQrScanner -> showQrScanner = false

            // Back on the first-run screen means "not now": the flag is set
            // so the screen does not immediately reappear on the next frame.
            backStack.lastOrNull() == Route.Onboarding -> {
                AppSettingsStore.update { settings ->
                    settings.copy(onboardingCompleted = true)
                }

                backStack.removeLastOrNull()
            }

            // Leaving the welcome card through Back finishes the first run,
            // exactly like its Finish button.
            backStack.lastOrNull() is Route.Welcome -> {
                AppSettingsStore.update { settings ->
                    settings.copy(onboardingCompleted = true)
                }

                backStack.clear()
                backStack.add(Route.Home)
            }

            backStack.size > 1 -> backStack.removeAt(backStack.lastIndex)
            selectedDialog.value != null -> selectedDialog.value = null
            currentTab != AppTab.Home -> currentTab = AppTab.Home
        }
    }

    // Desktop keyboard commands. Login owns the whole window, so shortcuts must
    // not stack a route on top of it, and a recording owns the back gesture too.
    LaunchedEffect(shortcutRequests, isRecording, currentRoute) {
        val request = shortcutRequests ?: return@LaunchedEffect
        if (isRecording) return@LaunchedEffect
        if (currentRoute is Route.Login) return@LaunchedEffect

        // The cheat sheet is modal; navigation keys must not act behind it.
        if (showShortcuts) return@LaunchedEffect

        KeyboardShortcuts.consume()

        when (request.shortcut) {
            AppShortcut.Search -> {
                currentTab = AppTab.Search

                if (searchStack.lastOrNull() != Route.Search()) {
                    searchStack.add(Route.Search())
                }
            }

            AppShortcut.Settings -> {
                if (backStack.lastOrNull() != Route.Settings) {
                    backStack.add(Route.Settings)
                }
            }

            AppShortcut.ShortcutCheatSheet -> showShortcuts = true

            AppShortcut.NextChat,
            AppShortcut.PreviousChat,
            AppShortcut.JumpToUnread -> {
                val entries = ApiManager.dialogs.value
                val current = backStack.lastOrNull() as? Route.Dialog
                    ?: selectedDialog.value

                // The aggregated list is already sorted the way the chat list
                // is displayed, so the keyboard moves through what the user sees.
                val target = when (request.shortcut) {
                    AppShortcut.JumpToUnread -> firstUnreadEntry(entries)

                    else -> adjacentDialogEntry(
                        entries = entries,
                        currentAccountId = current?.accountId,
                        currentProviderDialogId = current?.providerDialogId,
                        step = if (request.shortcut == AppShortcut.NextChat) 1 else -1
                    )
                }

                if (target == null) {
                    if (request.shortcut == AppShortcut.JumpToUnread) {
                        NoticeCenter.post(
                            com.mrboomdev.scrollix.ui.notice.AppNotice("No unread chats")
                        )
                    }
                } else {
                    activateWorkspaceForDialog(
                        target.account.id,
                        target.dialog.providerDialogId
                    )

                    val route = Route.Dialog(
                        accountId = target.account.id,
                        providerDialogId = target.dialog.providerDialogId
                    )

                    // Replace the open conversation instead of stacking one
                    // history entry per key press.
                    if (homeStack.lastOrNull() is Route.Dialog) {
                        homeStack.removeLastOrNull()
                    }

                    selectedDialog.value = null
                    currentTab = AppTab.Home
                    homeStack.add(route)
                }
            }
        }
    }

    val showNavigation = remember(currentRoute, layoutInfo.isTwoPane) {
        if(!layoutInfo.isTwoPane && currentRoute is Route.Dialog) {
            return@remember false
        }

        currentRoute !is Route.Login
    }

    // A profile is a nested screen with its own back button, so the compact
    // bottom bar only added noise there. The rail stays: on a wide window it
    // is the main navigation, not part of the screen.
    val showBottomNavigation = showNavigation && !(
			currentRoute is Route.Profile || 
					currentRoute is Route.OwnProfile || 
					currentRoute is Route.Dialog
			)
    
    val tabs = remember(currentTab) {
        listOf(
            AppNavTab(
                isActive = currentTab == AppTab.Home,
                icon = if(currentTab == AppTab.Home) home_icon_filled else home_icon,
                title = "Home",
                onClick = {
                    if (!isRecording) {
                        if (currentTab == AppTab.Home) {
                            if (homeStack.size > 1) {
                                homeStack.removeLastOrNull()
                            } else {
                                TabReselect.requestHome()
                            }
                        } else {
                            currentTab = AppTab.Home
                        }
                    }
                }
            ),

            AppNavTab(
                isActive = currentTab == AppTab.Explore,
                icon = if(currentTab == AppTab.Explore) explore_icon_filled else explore_icon,
                title = "Explore",
                onClick = {
                    if (!isRecording) {
                        if (currentTab == AppTab.Explore) {
                            if (exploreStack.size > 1) {
                                exploreStack.removeLastOrNull()
                            } else {
                                TabReselect.requestExplore()
                            }
                        } else {
                            currentTab = AppTab.Explore
                        }
                    }
                }
            ),

            AppNavTab(
                isActive = currentTab == AppTab.Search,
                icon = search_icon,
                title = "Search",
                onClick = {
                    if (!isRecording) {
                        if (currentTab == AppTab.Search) {
                            if (searchStack.size > 1) {
                                searchStack.removeLastOrNull()
                            } else {
                                TabReselect.requestSearch()
                            }
                        } else {
                            currentTab = AppTab.Search
                        }
                    }
                }
            ),

            AppNavTab(
                isActive = currentTab == AppTab.Accounts,
                icon = if(currentTab == AppTab.Accounts) account_circle_icon_filled else account_circle_icon,
                title = "Accounts",
                onClick = {
                    if (!isRecording) {
                        if (currentTab == AppTab.Accounts) {
                            if (accountsStack.size > 1) {
                                accountsStack.removeLastOrNull()
                            } else {
                                TabReselect.requestAccounts()
                            }
                        } else {
                            currentTab = AppTab.Accounts
                        }
                    }
                }
            )
        )
    }
	
	ScrollixTheme {
		Surface(
			modifier = Modifier.fillMaxSize(),
			color = MaterialTheme.colorScheme.background
		) {
			Box(Modifier.fillMaxSize()) {
				Row {
					AnimatedVisibility(showNavigation && useRail) {
						Row {
							NavigationRail(
								containerColor = MaterialTheme.colorScheme.background,
								header = {
									Icon(
										modifier = Modifier
											.padding(vertical = 6.dp)
											.alpha(0f),
										tint = MaterialTheme.colorScheme.secondary,
										imageVector = menu_icon,
										contentDescription = null
									)
								}
							) {
								tabs.forEach { tab ->
									NavigationRailItem(
										selected = tab.isActive,
										onClick = tab.onClick,

										colors = NavigationRailItemDefaults.colors(
											indicatorColor = MaterialTheme.colorScheme.primary,
											selectedIconColor = MaterialTheme.colorScheme.onPrimary,
											selectedTextColor = MaterialTheme.colorScheme.primary,
											unselectedTextColor = MaterialTheme.colorScheme.secondary,
											unselectedIconColor = MaterialTheme.colorScheme.secondary
										),

										icon = {
											AnimatedMorphIcon(
												tint = LocalContentColor.current,
												imageVector = tab.icon,
												contentDescription = null,
												animationSpec = tween(250)
											)
										},

										label = {
											Text(
												text = tab.title
											)
										}
									)
								}
							}

							VerticalDivider(
								color = MaterialTheme.colorScheme.surfaceContainer
							)
						}
					}

					Column(Modifier.fillMaxSize()) {
						// Android back on a tab root returns to Home instead of
						// leaving the app; NavDisplay owns deeper pops.
						PlatformBackHandler(
							enabled = backStack.size == 1 &&
								!isRecording &&
								(currentTab != AppTab.Home || selectedDialog.value != null)
						) {
							if (selectedDialog.value != null) {
								selectedDialog.value = null
							} else {
								currentTab = AppTab.Home
							}
						}

						NavDisplay(
							modifier = Modifier.weight(1f),
							backStack = backStack,
							sceneStrategies = listOf(listDetailStrategy),

							entryProvider = rememberAppEntryProvider(
								backStack = backStack,
								selectedDialog = selectedDialog,
								onSelectDialog = {
									if (!DialogRecordingState.isActive) {
										selectedDialog.value = it
									}
								},
								onScanQr = { showQrScanner = true }
							),

							transitionSpec = {
								if (useRail || motion.reduceMotion) {
									return@NavDisplay ContentTransform(
										fadeIn(motion.fade),
										fadeOut(motion.fade)
									)
								}

								ContentTransform(
									fadeIn() + scaleIn(animationSpec = spring(stiffness = Spring.StiffnessHigh), initialScale = 1.1f) + slideIn(motion.spatial) { IntOffset(it.width, 0) },
									fadeOut() + slideOut(motion.spatial) { IntOffset(-it.width, 0) }
								)
							},

							popTransitionSpec = {
								if (useRail || motion.reduceMotion) {
									return@NavDisplay ContentTransform(
										fadeIn(motion.fade),
										fadeOut(motion.fade)
									)
								}

								ContentTransform(
									fadeIn() + slideIn(motion.gentleSpatial) { IntOffset(-it.width, 0) } + scaleIn(initialScale = 0.95f),
									fadeOut() + slideOut(motion.gentleSpatial) { IntOffset(it.width, 0) }
								)
							},

							predictivePopTransitionSpec = {
								if (useRail || motion.reduceMotion) {
									return@NavDisplay ContentTransform(
										fadeIn(motion.fade),
										fadeOut(motion.fade)
									)
								}

								ContentTransform(
									fadeIn() + slideIn(motion.spatial) { IntOffset(-it.width, 0) } + scaleIn(initialScale = 0.95f),
									fadeOut() + slideOut(motion.spatial) { IntOffset(it.width, 0) }
								)
							},

							entryDecorators = listOf(
								rememberViewModelStoreNavEntryDecorator(),
								rememberSaveableStateHolderNavEntryDecorator()
							)
						)

						// Composed after the navigation host on purpose: it registers
						// last, so an open keyboard takes the gesture instead of the
						// screen closing under it.
						DismissKeyboardBackHandler()

						AnimatedVisibility(showBottomNavigation && !useRail) {
							ShortNavigationBar(
								containerColor = MaterialTheme.colorScheme.background
							) {
								tabs.forEach { tab ->
									ShortNavigationBarItem(
										selected = tab.isActive,
										onClick = tab.onClick,
										
										iconPosition = if(layoutInfo.size >= AdaptiveLayoutSize.MEDIUM) {
											NavigationItemIconPosition.Start
										} else NavigationItemIconPosition.Top,

										colors = ShortNavigationBarItemDefaults.colors(
											selectedIndicatorColor = MaterialTheme.colorScheme.primary,
											selectedIconColor = MaterialTheme.colorScheme.onPrimary,
											unselectedTextColor = MaterialTheme.colorScheme.secondary,
											unselectedIconColor = MaterialTheme.colorScheme.secondary,
                                            selectedTextColorTopIconPosition = MaterialTheme.colorScheme.primary,
                                            selectedTextColorStartIconPosition = MaterialTheme.colorScheme.onPrimary
										),

										icon = {
											Icon(
												imageVector = tab.icon,
												contentDescription = null
											)
										},

										label = {
											Text(
												text = tab.title,
												fontWeight = if(layoutInfo.size >= AdaptiveLayoutSize.MEDIUM && tab.isActive) {
													FontWeight.SemiBold
												} else null
											)
										}
									)
								}
							}
						}
					}
				}

				// One viewer for chat media, Explore media and profile avatars.
				FullscreenMediaViewerHost()

				ShareTargetOverlay()

				stickerSetOverlay?.let { (accountId, target) ->
					ApiManager.session(accountId)?.let { stickerSession ->
						StickerSetDialog(
							target = target,
							session = stickerSession,
							onDismiss = { stickerSetOverlay = null }
						)
					}
				}

				webAppOverlay?.let { (accountId, target) ->
					WebAppLinkDialog(
						session = ApiManager.session(accountId),
						title = target.title,
						url = target.url,
						onDismiss = { webAppOverlay = null }
					)
				}

				if (showQrScanner) {
					// Only accounts that can actually approve a QR login are
					// offered; a MAX session used to be picked first and the
					// scan failed there even though a Telegram account existed.
					val qrSessions = remember(accountState.accounts) {
						accountState.accounts
							.mapNotNull { account -> ApiManager.session(account.id) }
							.filter { session -> session.supportsQrLogin }
					}

					QrScannerDialog(
						sessions = qrSessions,
						onDismiss = { showQrScanner = false }
					)
				}

				if (showShortcuts) {
					ShortcutCheatSheetDialog(onDismiss = { showShortcuts = false })
				}

				AppNoticeHost(
					hostState = snackbarHostState,
					modifier = Modifier.align(Alignment.BottomCenter)
				)
			}
		}
	}
}
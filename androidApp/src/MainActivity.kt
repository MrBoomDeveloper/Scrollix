package com.mrboomdev.scrollix

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.platform.PlatformTextSelectionToolbar
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    // Raised by the location picker through `requestLocationPermission`; the
    // answer is handed back to the suspend call that asked for it.
    private var pendingLocationPermission: CompletableDeferred<Boolean>? = null

    private val processLifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            setAppNotificationsForeground(true)
        }

        override fun onStop(owner: LifecycleOwner) {
            setAppNotificationsForeground(false)
        }
    }

    private val locationPermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        pendingLocationPermission?.complete(results.values.any { granted -> granted })
        pendingLocationPermission = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)

        // Hold the splash until the cached chat list is on screen; the network
        // sync continues afterwards, so a cold start never flashes an empty
        // list and does not wait for a full dialog download either.
        splash.setKeepOnScreenCondition { !ApiManager.initialDialogsReady.value }

        ApiManager.init()
        enableEdgeToEdge()

        // A visible activity is the one state where Android always allows a
        // foreground service, so the connection service starts here rather than
        // from the Application, which also runs for background wake-ups.
        ScrollixNotificationService.start(this, scheduleFallback = false)

        requestLocationPermission = { askForLocationPermission() }
        requestNotificationPermission()
        handleIntent(intent)

        ProcessLifecycleOwner.get().lifecycle.addObserver(processLifecycleObserver)

        setContent {
            // Our own selection menu replaces the OEM floating toolbar, which
            // hides Cut and Select all behind its overflow.
            PlatformTextSelectionToolbar {
                App()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onDestroy() {
        ProcessLifecycleOwner.get().lifecycle.removeObserver(processLifecycleObserver)
        requestLocationPermission = null
        super.onDestroy()
    }

    /**
     * Shows the system prompt for the location permission. Called from the
     * picker through the shared entry point, so background code never asks.
     */
    private suspend fun askForLocationPermission(): Boolean {
        val granted = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

        if (granted) return true

        val answer = CompletableDeferred<Boolean>()
        pendingLocationPermission = answer

        withContext(Dispatchers.Main) {
            locationPermission.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }

        return answer.await()
    }

    private fun handleIntent(intent: Intent?) {
        // A share payload is imported into the cache on a background thread and
        // then opens the chat picker, so this does not block the first frame.
        if (ShareIntentHandler.isShareIntent(intent)) {
            ShareIntentHandler.publish(intent)
        }

        DeepLinkHandler.publish(intent?.data?.toString())
        ChatOpenHandler.publish(
            accountId = intent?.getStringExtra(NotificationExtras.AccountId),
            providerDialogId = intent?.getStringExtra(NotificationExtras.ProviderDialogId)
        )
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return

        val granted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

        if (!granted) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    App()
}

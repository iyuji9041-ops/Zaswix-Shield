package com.zaswix.shield

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zaswix.shield.data.network.NetworkTrackerRegistrar
import com.zaswix.shield.service.FirewallNotificationHelper
import com.zaswix.shield.ui.LaunchNotificationAction
import com.zaswix.shield.ui.NetGuardApp

/**
 * Main entry Activity configuring edge-to-edge rendering and launching the Zaswix Shield Compose UI.
 */
class MainActivity : ComponentActivity() {

    private var pendingLaunchAction by mutableStateOf<LaunchNotificationAction?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NetworkTrackerRegistrar.registerAndSeed(this)
        handleNotificationIntent(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
        )
        setContent {
            NetGuardApp(
                launchAction = pendingLaunchAction,
                onConsumeLaunchAction = { pendingLaunchAction = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        if (intent == null) return
        when {
            intent.getBooleanExtra(FirewallNotificationHelper.EXTRA_START_FIREWALL, false) -> {
                intent.removeExtra(FirewallNotificationHelper.EXTRA_START_FIREWALL)
                pendingLaunchAction = LaunchNotificationAction.START_FIREWALL
            }
            intent.getBooleanExtra(FirewallNotificationHelper.EXTRA_OPEN_APPS_TAB, false) -> {
                intent.removeExtra(FirewallNotificationHelper.EXTRA_OPEN_APPS_TAB)
                pendingLaunchAction = LaunchNotificationAction.OPEN_APPS_TAB
            }
        }
    }
}

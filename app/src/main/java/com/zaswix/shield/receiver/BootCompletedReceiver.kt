package com.zaswix.shield.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.zaswix.shield.data.firewall.FirewallStateStore
import com.zaswix.shield.data.network.NetworkTrackerRegistrar
import com.zaswix.shield.data.network.NetworkUsageTracker
import com.zaswix.shield.service.FirewallNotificationHelper
import com.zaswix.shield.service.LocalFirewallVpnService
import com.zaswix.shield.worker.QuotaCheckScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * Re-registers the 15-minute periodic quota verification worker and restores the local
 * firewall service after device reboot or app update when previously enabled.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        val appContext = context.applicationContext

        if (action == Intent.ACTION_SHUTDOWN || action == ACTION_QUICKBOOT_POWEROFF) {
            val pendingResult = goAsync()
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                try {
                    NetworkUsageTracker.checkpoint(appContext)
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        QuotaCheckScheduler.schedulePeriodicCheck(appContext)
        // Network callback registrations vanish on reboot/update, so renew them here.
        NetworkTrackerRegistrar.registerAndSeed(appContext)

        // Use goAsync() with a bounded 2s timeout on IO so DataStore reads complete safely
        // without blocking the main BroadcastReceiver thread or hitting ANR timeouts.
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            // Tracks whether the user had the firewall on and whether we reached a decision, so a
            // failure after that point is reported instead of silently leaving a stale "enabled" flag.
            var wasEnabled = false
            var handled = false
            try {
                withTimeout(DATASTORE_READ_TIMEOUT_MS) {
                    val stateStore = FirewallStateStore(appContext)
                    val prefs = stateStore.state.first()
                    if (!prefs.firewallEnabled) return@withTimeout
                    wasEnabled = true

                    val consentIntent = runCatching { VpnService.prepare(appContext) }.getOrNull()
                    if (consentIntent == null) {
                        val started = LocalFirewallVpnService.start(appContext)
                        if (!started) {
                            stateStore.setFirewallEnabled(false)
                            FirewallNotificationHelper.showRebootOffNotification(appContext)
                        }
                    } else {
                        // VPN consent is missing after reboot/update; clear flag and notify user.
                        stateStore.setFirewallEnabled(false)
                        FirewallNotificationHelper.showRebootOffNotification(appContext)
                    }
                    handled = true
                }
            } catch (_: Exception) {
                // Guard against DataStore/timeout errors during early boot. If the firewall WAS on
                // and we never reached a decision, tell the user instead of failing silently.
                if (wasEnabled && !handled) {
                    runCatching {
                        FirewallStateStore(appContext).setFirewallEnabled(false)
                        FirewallNotificationHelper.showRebootOffNotification(appContext)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        // Early-boot DataStore reads can be slow; goAsync() allows far more than the old 2 s.
        const val DATASTORE_READ_TIMEOUT_MS = 8_000L
        const val ACTION_QUICKBOOT_POWEROFF = "android.intent.action.QUICKBOOT_POWEROFF"
    }
}

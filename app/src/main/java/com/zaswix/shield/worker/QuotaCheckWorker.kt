package com.zaswix.shield.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.zaswix.shield.data.firewall.FirewallStateStore
import com.zaswix.shield.data.firewall.currentLocalDayKey
import com.zaswix.shield.data.network.NetworkTrackerRegistrar
import com.zaswix.shield.data.network.NetworkUsageTracker
import com.zaswix.shield.data.stats.ByteFormatters
import com.zaswix.shield.data.stats.NetworkStatsRepository
import com.zaswix.shield.service.FirewallNotificationHelper
import com.zaswix.shield.service.LocalFirewallVpnService
import com.zaswix.shield.service.QuotaAlertMode
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

/**
 * Periodic WorkManager task executing every 15 minutes to compare today's total Mobile Data
 * transfer against the user's configured daily threshold.
 *
 * Android 12+ compliance:
 * Never calls startForegroundService() from a background worker. When a quota breach occurs,
 * writes quotaBreachActive = true (so an already-running VPN immediately blocks quota_block_packages)
 * and posts a high-priority notification with an Activity tap action ("Enable firewall now").
 */
class QuotaCheckWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        // Keep the per-network usage log fresh (catches e.g. 4G -> 5G switches) and renew the callback.
        runCatching {
            NetworkTrackerRegistrar.register(applicationContext)
            NetworkUsageTracker.onNetworkMaybeChanged(applicationContext)
        }

        val stateStore = FirewallStateStore(applicationContext)
        val statsRepository = NetworkStatsRepository(applicationContext)
        val todayKey = currentLocalDayKey()

        // Always clear stale quota breach flags from prior local days on midnight rollover.
        stateStore.clearStaleQuotaBreach(todayKey)

        if (!statsRepository.hasUsageStatsPermission()) {
            return Result.success()
        }

        val prefs = stateStore.state.first()
        val todayMobileBytes = statsRepository.queryTodayMobileBytes()
        val quotaBytes = prefs.dailyQuotaBytes

        if (todayMobileBytes < quotaBytes) {
            if (prefs.quotaBreachActive) {
                stateStore.setQuotaBreachActive(active = false, dayKey = "")
            }
            return Result.success()
        }

        val usedFormatted = ByteFormatters.formatBytes(todayMobileBytes)
        val limitFormatted = ByteFormatters.formatMb(prefs.dailyQuotaMb)

        if (!prefs.autoBlockOnQuotaBreach) {
            if (prefs.quotaBreachActive) {
                stateStore.setQuotaBreachActive(active = false, dayKey = "")
            }
            if (prefs.lastQuotaAlertDayKey != todayKey) {
                FirewallNotificationHelper.showQuotaBreachedNotification(
                    context = applicationContext,
                    usedFormatted = usedFormatted,
                    limitFormatted = limitFormatted,
                    mode = QuotaAlertMode.PASSIVE_REVIEW,
                )
                stateStore.markQuotaAlertSent(todayKey)
            }
            return Result.success()
        }

        // Auto-block is ON, but user has not selected any apps to block on quota breach.
        if (prefs.quotaBlockPackages.isEmpty()) {
            if (prefs.quotaBreachActive) {
                stateStore.setQuotaBreachActive(active = false, dayKey = "")
            }
            if (prefs.lastQuotaAlertDayKey != todayKey) {
                FirewallNotificationHelper.showQuotaBreachedNotification(
                    context = applicationContext,
                    usedFormatted = usedFormatted,
                    limitFormatted = limitFormatted,
                    mode = QuotaAlertMode.CHOOSE_QUOTA_APPS,
                )
                stateStore.markQuotaAlertSent(todayKey)
            }
            return Result.success()
        }

        // Mark breach active so a running VPN immediately merges quotaBlockPackages into the TUN.
        if (!prefs.isQuotaBreachCurrentlyActive(todayKey)) {
            stateStore.setQuotaBreachActive(active = true, dayKey = todayKey)
        }

        if (prefs.lastQuotaAlertDayKey != todayKey) {
            val alertMode = if (LocalFirewallVpnService.isRunning.value) {
                QuotaAlertMode.AUTO_ACTIVE
            } else {
                // Do not call startForegroundService from background; let user tap to start in foreground.
                QuotaAlertMode.PROMPT_ENABLE_FIREWALL
            }
            FirewallNotificationHelper.showQuotaBreachedNotification(
                context = applicationContext,
                usedFormatted = usedFormatted,
                limitFormatted = limitFormatted,
                mode = alertMode,
            )
            stateStore.markQuotaAlertSent(todayKey)
        }

        return Result.success()
    }
}

/**
 * Helper to enqueue the 15-minute periodic quota verification work uniquely.
 */
object QuotaCheckScheduler {

    private const val UNIQUE_WORK_NAME = "zaswix_shield_periodic_quota_check"

    fun schedulePeriodicCheck(context: Context) {
        val request = PeriodicWorkRequestBuilder<QuotaCheckWorker>(
            repeatInterval = 15L,
            repeatIntervalTimeUnit = TimeUnit.MINUTES,
        ).build()

        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }
}

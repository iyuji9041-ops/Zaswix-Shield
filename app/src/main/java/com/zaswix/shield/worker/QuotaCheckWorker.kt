package com.zaswix.shield.worker

import android.content.Context
import android.net.VpnService
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * Periodic WorkManager task executing every 15 minutes to compare today's total Mobile Data
 * transfer against the user's configured daily threshold.
 *
 * Breach handling:
 * Writes quotaBreachActive = true (so an already-running VPN immediately blocks quota_block_packages).
 * If the VPN is not running, makes a best-effort background start (Android 12+ may refuse it; the
 * refusal is handled) and only falls back to the "Enable firewall now" notification when it fails.
 *
 * Precision: the 15-minute periodic tick is the safety net. When usage gets close to the cap and no
 * VPN service is alive to watch it, short chained one-time checks tighten the window.
 */
class QuotaCheckWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val isFollowUp = inputData.getBoolean(QuotaCheckScheduler.KEY_FOLLOW_UP, false)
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
            // Quota enforcement is impossible without Usage Access. Tell the user once a day
            // instead of failing silently (only when they actually armed quota auto-block).
            val early = stateStore.state.first()
            if (early.autoBlockOnQuotaBreach &&
                early.quotaBlockPackages.isNotEmpty() &&
                early.lastUsageWarnDayKey != todayKey
            ) {
                FirewallNotificationHelper.showUsageAccessMissingNotification(applicationContext)
                stateStore.markUsageAccessWarned(todayKey)
            }
            return Result.success()
        }

        val prefs = stateStore.state.first()
        val todayMobileBytes = statsRepository.queryTodayMobileBytes()
        val quotaBytes = prefs.dailyQuotaBytes

        if (todayMobileBytes < quotaBytes) {
            if (prefs.quotaBreachActive) {
                stateStore.setQuotaBreachActive(active = false, dayKey = "")
            }
            // Close to the cap with nobody watching live: check again soon instead of in 15 min.
            // (A running VPN service watches by itself, so no follow-up is needed then.)
            val watchNeeded = prefs.autoBlockOnQuotaBreach &&
                prefs.quotaBlockPackages.isNotEmpty() &&
                !LocalFirewallVpnService.isRunning.value
            if (watchNeeded) {
                val ratio = todayMobileBytes.toDouble() / quotaBytes.toDouble()
                val delayMinutes = when {
                    ratio >= 0.90 -> 1L
                    ratio >= 0.80 -> 2L
                    ratio >= 0.60 -> 5L
                    else -> 0L
                }
                if (delayMinutes > 0L) {
                    QuotaCheckScheduler.scheduleFollowUp(
                        context = applicationContext,
                        delayMinutes = delayMinutes,
                        chainedFromFollowUp = isFollowUp,
                    )
                }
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

        // Best-effort background start. Android 12+ often refuses a foreground-service start from
        // the background; start() reports that cleanly (no crash). Only try when VPN consent is
        // already granted, otherwise there is nothing the system will let us do silently.
        if (!LocalFirewallVpnService.isRunning.value) {
            val consentReady = runCatching { VpnService.prepare(applicationContext) == null }
                .getOrDefault(false)
            if (consentReady) {
                val requested = LocalFirewallVpnService.start(applicationContext)
                if (requested) {
                    // Give the service a moment to establish the tunnel so the alert is truthful.
                    var waitedMs = 0L
                    while (!LocalFirewallVpnService.isRunning.value && waitedMs < 3_000L) {
                        delay(250L)
                        waitedMs += 250L
                    }
                }
                if (!LocalFirewallVpnService.isRunning.value) {
                    // Refused or failed: do not leave a stale error banner for the next app open.
                    LocalFirewallVpnService.clearVpnError()
                }
            }
        }

        if (prefs.lastQuotaAlertDayKey != todayKey) {
            val alertMode = if (LocalFirewallVpnService.isRunning.value) {
                QuotaAlertMode.AUTO_ACTIVE
            } else {
                // Background start was not possible; let the user tap to start in the foreground.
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
    private const val UNIQUE_FOLLOW_UP_NAME = "zaswix_shield_quota_follow_up"
    internal const val KEY_FOLLOW_UP = "follow_up"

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

    /**
     * Enqueues a short-delay one-time quota check. A periodic tick uses KEEP so it never piles up
     * duplicates; a follow-up scheduling its successor uses APPEND_OR_REPLACE so it never cancels
     * itself while running.
     */
    fun scheduleFollowUp(context: Context, delayMinutes: Long, chainedFromFollowUp: Boolean) {
        val request = OneTimeWorkRequestBuilder<QuotaCheckWorker>()
            .setInitialDelay(delayMinutes, TimeUnit.MINUTES)
            .setInputData(Data.Builder().putBoolean(KEY_FOLLOW_UP, true).build())
            .build()
        val policy = if (chainedFromFollowUp) {
            ExistingWorkPolicy.APPEND_OR_REPLACE
        } else {
            ExistingWorkPolicy.KEEP
        }
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(UNIQUE_FOLLOW_UP_NAME, policy, request)
    }
}

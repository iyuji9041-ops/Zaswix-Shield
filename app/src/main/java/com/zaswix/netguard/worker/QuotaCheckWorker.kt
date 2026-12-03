package com.zaswix.netguard.worker

import android.content.Context
import android.net.VpnService
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.zaswix.netguard.data.firewall.FirewallStateStore
import com.zaswix.netguard.data.stats.ByteFormatters
import com.zaswix.netguard.data.stats.NetworkStatsRepository
import com.zaswix.netguard.service.FirewallNotificationHelper
import com.zaswix.netguard.service.LocalFirewallVpnService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

/**
 * Periodic WorkManager task executing every 15 minutes to compare today's total Mobile Data
 * transfer against the user's configured daily threshold.
 *
 * If the cap is breached:
 * 1. Automatically starts [LocalFirewallVpnService] when auto-block is enabled and VPN consent
 *    has already been granted by the user.
 * 2. Emits a high-priority Material 3 notification alert once per calendar day.
 */
class QuotaCheckWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val stateStore = FirewallStateStore(applicationContext)
        val statsRepository = NetworkStatsRepository(applicationContext)

        if (!statsRepository.hasUsageStatsPermission()) {
            return Result.success()
        }

        val prefs = stateStore.state.first()
        val todayMobileBytes = statsRepository.queryTodayMobileBytes()
        val quotaBytes = prefs.dailyQuotaBytes

        if (todayMobileBytes < quotaBytes) {
            return Result.success()
        }

        var firewallActivated = LocalFirewallVpnService.isRunning.value

        // Only auto-start the local VPN if user previously granted VpnService consent.
        if (prefs.autoBlockOnQuotaBreach && !firewallActivated) {
            val vpnConsentIntent = runCatching { VpnService.prepare(applicationContext) }.getOrNull()
            if (vpnConsentIntent == null) {
                runCatching {
                    stateStore.setFirewallEnabled(true)
                    LocalFirewallVpnService.start(applicationContext)
                    firewallActivated = true
                }
            }
        }

        val todayKey = currentDayKey()
        if (prefs.lastQuotaAlertDayKey != todayKey) {
            FirewallNotificationHelper.showQuotaBreachedNotification(
                context = applicationContext,
                usedFormatted = ByteFormatters.formatBytes(todayMobileBytes),
                limitFormatted = ByteFormatters.formatMb(prefs.dailyQuotaMb),
                autoFirewallEnabled = firewallActivated && prefs.autoBlockOnQuotaBreach,
            )
            stateStore.markQuotaAlertSent(todayKey)
        }

        return Result.success()
    }

    private fun currentDayKey(): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return formatter.format(Date())
    }
}

/**
 * Helper to enqueue the 15-minute periodic quota verification work uniquely.
 */
object QuotaCheckScheduler {

    private const val UNIQUE_WORK_NAME = "netguard_periodic_quota_check"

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

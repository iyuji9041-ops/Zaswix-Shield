package com.zaswix.shield.data.stats

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import android.os.Process
import android.os.RemoteException
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * System-level traffic telemetry repository backed by [NetworkStatsManager].
 *
 * Uses zero background polling — reads kernel-maintained network accounting buckets
 * on demand for Mobile Data and Wi-Fi across Today, 7-Day, and 30-Day windows.
 */
class NetworkStatsRepository(private val context: Context) {

    private val networkStatsManager: NetworkStatsManager? =
        context.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager

    private val packageManager: PackageManager = context.packageManager

    /**
     * Verifies whether PACKAGE_USAGE_STATS has been granted via system Usage Access settings.
     */
    fun hasUsageStatsPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /**
     * Fetches aggregate and per-app Mobile Data and Wi-Fi usage for [interval].
     * Always resolves installed applications even before Usage Access is granted
     * so users can still configure per-app firewall block rules immediately.
     */
    suspend fun fetchUsageSnapshot(
        interval: UsageInterval,
        dayOffset: Int = 0,
    ): NetworkSummarySnapshot =
        withContext(Dispatchers.IO) {
            val hasAccess = hasUsageStatsPermission()
            val (startMillis, endMillis) = interval.timeRangeMillis(dayOffset = dayOffset)

            val mobileByUid = if (hasAccess) {
                queryUidTotals(ConnectivityManager.TYPE_MOBILE, startMillis, endMillis)
            } else {
                emptyMap()
            }

            val wifiByUid = if (hasAccess) {
                queryUidTotals(ConnectivityManager.TYPE_WIFI, startMillis, endMillis)
            } else {
                emptyMap()
            }

            val totalMobile = if (hasAccess) {
                queryDeviceSummary(ConnectivityManager.TYPE_MOBILE, startMillis, endMillis)
                    ?: mobileByUid.values.fold(TrafficBreakdown()) { acc, item -> acc + item }
            } else {
                TrafficBreakdown()
            }

            val totalWifi = if (hasAccess) {
                queryDeviceSummary(ConnectivityManager.TYPE_WIFI, startMillis, endMillis)
                    ?: wifiByUid.values.fold(TrafficBreakdown()) { acc, item -> acc + item }
            } else {
                TrafficBreakdown()
            }

            val installedApps = resolveVisibleApplications()
            val usageItems = installedApps
                .filter { it.packageName != context.packageName }
                .map { appInfo ->
                    val uid = appInfo.uid
                    val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                        (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                    val label = runCatching {
                        packageManager.getApplicationLabel(appInfo).toString().trim()
                    }.getOrNull().takeUnless { it.isNullOrBlank() } ?: appInfo.packageName

                    AppNetworkUsage(
                        packageName = appInfo.packageName,
                        appName = label,
                        uid = uid,
                        isSystemApp = isSystem,
                        mobile = mobileByUid[uid] ?: TrafficBreakdown(),
                        wifi = wifiByUid[uid] ?: TrafficBreakdown(),
                    )
                }
                .distinctBy { it.packageName }
                .sortedWith(
                    compareByDescending<AppNetworkUsage> { it.totalBytes }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.appName }
                )

            NetworkSummarySnapshot(
                interval = interval,
                totalMobile = totalMobile,
                totalWifi = totalWifi,
                apps = usageItems,
                hasUsageAccess = hasAccess,
                capturedAtMillis = endMillis,
            )
        }

    /**
     * Queries exact historical buckets for a single UID via [NetworkStatsManager.queryDetailsForUid].
     */
    suspend fun queryDetailsForUid(
        networkType: Int,
        uid: Int,
        startMillis: Long,
        endMillis: Long,
    ): TrafficBreakdown = withContext(Dispatchers.IO) {
        val manager = networkStatsManager ?: return@withContext TrafficBreakdown()
        if (!hasUsageStatsPermission()) return@withContext TrafficBreakdown()

        var rx = 0L
        var tx = 0L
        val bucket = NetworkStats.Bucket()
        try {
            // Passing null subscriberId on Android 10+ aggregates all active SIM profiles
            // without requiring privileged READ_PRIVILEGED_PHONE_STATE access.
            val stats = manager.queryDetailsForUid(networkType, null, startMillis, endMillis, uid)
            stats.use { cursor ->
                while (cursor.hasNextBucket()) {
                    cursor.getNextBucket(bucket)
                    rx += bucket.rxBytes
                    tx += bucket.txBytes
                }
            }
        } catch (_: SecurityException) {
            return@withContext TrafficBreakdown()
        } catch (_: RemoteException) {
            return@withContext TrafficBreakdown()
        }
        TrafficBreakdown(rxBytes = rx, txBytes = tx)
    }

    /**
     * Fast single-call check for total Mobile Data bytes transferred since local midnight.
     * Used by QuotaCheckWorker every 15 minutes with minimal CPU and memory overhead.
     */
    suspend fun queryTodayMobileBytes(): Long = withContext(Dispatchers.IO) {
        if (!hasUsageStatsPermission()) return@withContext 0L
        val (startMillis, endMillis) = UsageInterval.TODAY.timeRangeMillis()
        val deviceSummary = queryDeviceSummary(ConnectivityManager.TYPE_MOBILE, startMillis, endMillis)
        if (deviceSummary != null) {
            return@withContext deviceSummary.totalBytes
        }
        queryUidTotals(ConnectivityManager.TYPE_MOBILE, startMillis, endMillis)
            .values
            .sumOf { it.totalBytes }
    }

    private fun queryDeviceSummary(
        networkType: Int,
        startMillis: Long,
        endMillis: Long,
    ): TrafficBreakdown? {
        val manager = networkStatsManager ?: return null
        val subId = resolveSubscriberIdIfNeeded(networkType)
        return try {
            @Suppress("DEPRECATION")
            val bucket = manager.querySummaryForDevice(networkType, subId, startMillis, endMillis)
            if (bucket != null) {
                TrafficBreakdown(rxBytes = bucket.rxBytes, txBytes = bucket.txBytes)
            } else {
                null
            }
        } catch (_: SecurityException) {
            null
        } catch (_: RemoteException) {
            null
        }
    }

    private fun queryUidTotals(
        networkType: Int,
        startMillis: Long,
        endMillis: Long,
    ): Map<Int, TrafficBreakdown> {
        val manager = networkStatsManager ?: return emptyMap()
        val totals = HashMap<Int, TrafficBreakdown>(64)
        val bucket = NetworkStats.Bucket()
        val subId = resolveSubscriberIdIfNeeded(networkType)
        try {
            @Suppress("DEPRECATION")
            val stats = manager.querySummary(networkType, subId, startMillis, endMillis)
            stats.use { cursor ->
                while (cursor.hasNextBucket()) {
                    cursor.getNextBucket(bucket)
                    val uid = bucket.uid
                    val existing = totals[uid]
                    totals[uid] = if (existing == null) {
                        TrafficBreakdown(rxBytes = bucket.rxBytes, txBytes = bucket.txBytes)
                    } else {
                        TrafficBreakdown(
                            rxBytes = existing.rxBytes + bucket.rxBytes,
                            txBytes = existing.txBytes + bucket.txBytes,
                        )
                    }
                }
            }
        } catch (_: SecurityException) {
            return emptyMap()
        } catch (_: RemoteException) {
            return emptyMap()
        }
        return totals
    }

    @SuppressLint("MissingPermission", "HardwareIds")
    @Suppress("DEPRECATION")
    private fun resolveSubscriberIdIfNeeded(networkType: Int): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return null
        if (networkType != ConnectivityManager.TYPE_MOBILE) return null
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        return runCatching { telephony?.subscriberId }.getOrNull()
    }

    /**
     * Resolves visible applications using declared manifest <queries> intent filters
     * plus visible installed package records for Google Play policy compliance.
     */
    private fun resolveVisibleApplications(): List<ApplicationInfo> {
        val byPackage = LinkedHashMap<String, ApplicationInfo>()

        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val mainIntent = Intent(Intent.ACTION_MAIN)

        val resolvedActivities = buildList {
            addAll(queryActivitiesCompat(launcherIntent))
            addAll(queryActivitiesCompat(mainIntent))
        }

        for (resolveInfo in resolvedActivities) {
            val appInfo = resolveInfo.activityInfo?.applicationInfo ?: continue
            byPackage.putIfAbsent(appInfo.packageName, appInfo)
        }

        // Merge any additional packages visible to the calling UID (e.g., core system apps)
        runCatching {
            val installed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                packageManager.getInstalledApplications(0)
            }
            for (appInfo in installed) {
                byPackage.putIfAbsent(appInfo.packageName, appInfo)
            }
        }

        return byPackage.values.toList()
    }

    private fun queryActivitiesCompat(intent: Intent) =
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(
                    intent,
                    PackageManager.ResolveInfoFlags.of(0L),
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(intent, 0)
            }
        }.getOrDefault(emptyList())
}

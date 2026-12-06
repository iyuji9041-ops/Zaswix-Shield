package com.zaswix.shield.data.stats

import androidx.annotation.StringRes
import com.zaswix.shield.R
import java.util.Calendar
import java.util.Locale

/**
 * Supported historical intervals for NetworkStatsManager queries.
 */
enum class UsageInterval(@StringRes val labelRes: Int) {
    TODAY(R.string.interval_today),
    LAST_7_DAYS(R.string.interval_7_days),
    LAST_30_DAYS(R.string.interval_30_days);

    /**
     * Returns an inclusive [startMillis, endMillis] window aligned to local midnight.
     * When [this] is [TODAY], [dayOffset] selects Today (0), Yesterday (1), Day Before (2), etc.
     */
    fun timeRangeMillis(
        nowMillis: Long = System.currentTimeMillis(),
        dayOffset: Int = 0,
    ): Pair<Long, Long> {
        if (this == TODAY) {
            return timeRangeForDayOffset(dayOffset = dayOffset, nowMillis = nowMillis)
        }
        val calendar = Calendar.getInstance().apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        when (this) {
            TODAY -> Unit
            LAST_7_DAYS -> calendar.add(Calendar.DAY_OF_YEAR, -6)
            LAST_30_DAYS -> calendar.add(Calendar.DAY_OF_YEAR, -29)
        }
        return calendar.timeInMillis to nowMillis
    }

    companion object {
        const val MAX_DAY_OFFSET = 29

        fun timeRangeForDayOffset(
            dayOffset: Int,
            nowMillis: Long = System.currentTimeMillis(),
        ): Pair<Long, Long> {
            val safeOffset = dayOffset.coerceIn(0, MAX_DAY_OFFSET)
            val cal = Calendar.getInstance().apply {
                timeInMillis = nowMillis
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
                if (safeOffset > 0) add(Calendar.DAY_OF_YEAR, -safeOffset)
            }
            val start = cal.timeInMillis
            val end = if (safeOffset == 0) {
                nowMillis
            } else {
                cal.add(Calendar.DAY_OF_YEAR, 1)
                cal.timeInMillis
            }
            return start to end
        }
    }
}

/**
 * Downlink (Rx) and uplink (Tx) byte totals for a single transport type.
 */
data class TrafficBreakdown(
    val rxBytes: Long = 0L,
    val txBytes: Long = 0L,
) {
    val totalBytes: Long
        get() = rxBytes + txBytes

    operator fun plus(other: TrafficBreakdown): TrafficBreakdown = TrafficBreakdown(
        rxBytes = rxBytes + other.rxBytes,
        txBytes = txBytes + other.txBytes,
    )
}

/**
 * Per-application usage record mapped from UID counters and PackageManager metadata.
 */
data class AppNetworkUsage(
    val packageName: String,
    val appName: String,
    val uid: Int,
    val isSystemApp: Boolean,
    val mobile: TrafficBreakdown,
    val wifi: TrafficBreakdown,
) {
    val totalBytes: Long
        get() = mobile.totalBytes + wifi.totalBytes
}

/**
 * Snapshot of system-wide and per-app network traffic for a selected interval.
 */
data class NetworkSummarySnapshot(
    val interval: UsageInterval,
    val totalMobile: TrafficBreakdown = TrafficBreakdown(),
    val totalWifi: TrafficBreakdown = TrafficBreakdown(),
    val apps: List<AppNetworkUsage> = emptyList(),
    val hasUsageAccess: Boolean = false,
    val capturedAtMillis: Long = System.currentTimeMillis(),
)

/**
 * Allocation-light formatting utilities for byte sizes and packet counters.
 */
object ByteFormatters {
    private const val KB = 1024.0
    private const val MB = KB * 1024.0
    private const val GB = MB * 1024.0

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L).toDouble()
        return when {
            safe >= GB -> String.format(Locale.US, "%.2f GB", safe / GB)
            safe >= MB -> String.format(Locale.US, "%.1f MB", safe / MB)
            safe >= KB -> String.format(Locale.US, "%.0f KB", safe / KB)
            else -> String.format(Locale.US, "%d B", bytes.coerceAtLeast(0L))
        }
    }

    fun formatMb(megabytes: Long): String {
        val safe = megabytes.coerceAtLeast(1L)
        return if (safe >= 1024L) {
            val gb = safe / 1024.0
            if (safe % 1024L == 0L) {
                String.format(Locale.US, "%d GB", safe / 1024L)
            } else {
                String.format(Locale.US, "%.1f GB", gb)
            }
        } else {
            String.format(Locale.US, "%d MB", safe)
        }
    }

    fun formatPacketCount(count: Long): String {
        val safe = count.coerceAtLeast(0L)
        return when {
            safe >= 1_000_000L -> String.format(Locale.US, "%.1fM", safe / 1_000_000.0)
            safe >= 1_000L -> String.format(Locale.US, "%.1fK", safe / 1_000.0)
            else -> safe.toString()
        }
    }
}

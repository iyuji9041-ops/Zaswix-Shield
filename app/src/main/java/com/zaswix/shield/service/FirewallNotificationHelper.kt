package com.zaswix.shield.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.zaswix.shield.MainActivity
import com.zaswix.shield.R

enum class QuotaAlertMode {
    AUTO_ACTIVE,
    PROMPT_ENABLE_FIREWALL,
    CHOOSE_QUOTA_APPS,
    PASSIVE_REVIEW,
}

/**
 * Centralizes Material 3 notification channel registration and notification builders
 * for the local VPN firewall foreground service, daily mobile quota alerts, and reboot notices.
 */
object FirewallNotificationHelper {

    const val CHANNEL_FIREWALL = "zaswix_shield_firewall_service"
    const val CHANNEL_QUOTA = "zaswix_shield_quota_alerts"

    const val NOTIFICATION_ID_FIREWALL = 1001
    const val NOTIFICATION_ID_QUOTA = 1002
    const val NOTIFICATION_ID_REBOOT = 1003
    const val NOTIFICATION_ID_USAGE_MISSING = 1004

    const val EXTRA_START_FIREWALL = "com.zaswix.shield.extra.START_FIREWALL"
    const val EXTRA_OPEN_APPS_TAB = "com.zaswix.shield.extra.OPEN_APPS_TAB"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return

        val firewallChannel = NotificationChannel(
            CHANNEL_FIREWALL,
            context.getString(R.string.notif_channel_firewall_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.notif_channel_firewall_desc)
            setShowBadge(false)
        }

        val quotaChannel = NotificationChannel(
            CHANNEL_QUOTA,
            context.getString(R.string.notif_channel_quota_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.notif_channel_quota_desc)
        }

        manager.createNotificationChannel(firewallChannel)
        manager.createNotificationChannel(quotaChannel)
    }

    fun buildFirewallNotification(
        context: Context,
        blockedAppsCount: Int,
        droppedPackets: Long,
        showVpnConflictNotice: Boolean = false,
        armedAppsCount: Int = 0,
    ): Notification {
        ensureChannels(context)

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(context, LocalFirewallVpnService::class.java).apply {
            action = LocalFirewallVpnService.ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            context,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        // Never claim "Firewall Active" when zero effective apps are selected.
        // Three honest states: actively blocking, armed (quota apps waiting for the daily limit),
        // or truly idle. "Armed" must never read as "no apps selected".
        val title = when {
            blockedAppsCount > 0 -> context.getString(R.string.notif_firewall_title)
            armedAppsCount > 0 -> context.getString(R.string.notif_firewall_armed_title)
            else -> context.getString(R.string.notif_firewall_idle_title)
        }
        val body = when {
            blockedAppsCount > 0 -> context.getString(
                R.string.notif_firewall_body,
                blockedAppsCount,
                droppedPackets,
            )
            armedAppsCount > 0 -> context.getString(
                R.string.notif_firewall_armed_body,
                armedAppsCount,
            )
            else -> context.getString(R.string.firewall_status_idle_no_apps)
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_FIREWALL)
            .setSmallIcon(R.drawable.ic_stat_netguard)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                0,
                context.getString(R.string.notif_firewall_action_stop),
                stopPendingIntent,
            )

        if (showVpnConflictNotice) {
            // One-time notice informing user that Android permits only one active VPN slot.
            builder.setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "$body\n${context.getString(R.string.vpn_single_slot_notice)}",
                ),
            )
        }

        return builder.build()
    }

    fun showQuotaBreachedNotification(
        context: Context,
        usedFormatted: String,
        limitFormatted: String,
        mode: QuotaAlertMode,
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val builder = NotificationCompat.Builder(context, CHANNEL_QUOTA)
            .setSmallIcon(R.drawable.ic_stat_netguard)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)

        when (mode) {
            QuotaAlertMode.CHOOSE_QUOTA_APPS -> {
                val chooseAppsIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_OPEN_APPS_TAB, true)
                }
                val chooseAppsPendingIntent = PendingIntent.getActivity(
                    context,
                    3,
                    chooseAppsIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val body = context.getString(R.string.notif_quota_choose_apps)
                builder
                    .setContentTitle(context.getString(R.string.notif_quota_breached_title))
                    .setContentText(body)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                    .setContentIntent(chooseAppsPendingIntent)
            }

            QuotaAlertMode.PROMPT_ENABLE_FIREWALL -> {
                // Direct Activity PendingIntent avoids Android 12+ background FGS / trampoline blocks.
                val enableIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_START_FIREWALL, true)
                }
                val enablePendingIntent = PendingIntent.getActivity(
                    context,
                    4,
                    enableIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val body = context.getString(
                    R.string.notif_quota_breached_body,
                    usedFormatted,
                    limitFormatted,
                    context.getString(R.string.notif_quota_tap_to_enable),
                )
                builder
                    .setContentTitle(context.getString(R.string.notif_quota_breached_title))
                    .setContentText(body)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                    .setContentIntent(enablePendingIntent)
                    .addAction(
                        0,
                        context.getString(R.string.notif_quota_enable_firewall_action),
                        enablePendingIntent,
                    )
            }

            QuotaAlertMode.AUTO_ACTIVE, QuotaAlertMode.PASSIVE_REVIEW -> {
                val openAppIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val openPendingIntent = PendingIntent.getActivity(
                    context,
                    2,
                    openAppIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                val suffix = if (mode == QuotaAlertMode.AUTO_ACTIVE) {
                    context.getString(R.string.notif_quota_auto_enabled)
                } else {
                    context.getString(R.string.notif_quota_review_apps)
                }
                val body = context.getString(
                    R.string.notif_quota_breached_body,
                    usedFormatted,
                    limitFormatted,
                    suffix,
                )
                builder
                    .setContentTitle(context.getString(R.string.notif_quota_breached_title))
                    .setContentText(body)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                    .setContentIntent(openPendingIntent)
            }
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_QUOTA, builder.build())
        }
    }

    /** Warns (at most once a day, throttled by the caller) that quota checks cannot run. */
    fun showUsageAccessMissingNotification(context: Context) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            6,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val body = context.getString(R.string.notif_usage_missing_body)
        val notification = NotificationCompat.Builder(context, CHANNEL_QUOTA)
            .setSmallIcon(R.drawable.ic_stat_netguard)
            .setContentTitle(context.getString(R.string.notif_usage_missing_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openPendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_USAGE_MISSING, notification)
        }
    }

    fun showRebootOffNotification(context: Context) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val enableIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_START_FIREWALL, true)
        }
        val enablePendingIntent = PendingIntent.getActivity(
            context,
            5,
            enableIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val body = context.getString(R.string.notif_reboot_off_body)
        val notification = NotificationCompat.Builder(context, CHANNEL_QUOTA)
            .setSmallIcon(R.drawable.ic_stat_netguard)
            .setContentTitle(context.getString(R.string.notif_reboot_off_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(enablePendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_REBOOT, notification)
        }
    }

    fun canPostNotifications(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }
}

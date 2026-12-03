package com.zaswix.netguard.service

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
import com.example.MainActivity
import com.example.R

/**
 * Centralizes Material 3 notification channel registration and notification builders
 * for the local VPN firewall foreground service and daily mobile quota alerts.
 */
object FirewallNotificationHelper {

    const val CHANNEL_FIREWALL = "netguard_firewall_service"
    const val CHANNEL_QUOTA = "netguard_quota_alerts"

    const val NOTIFICATION_ID_FIREWALL = 1001
    const val NOTIFICATION_ID_QUOTA = 1002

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

        return NotificationCompat.Builder(context, CHANNEL_FIREWALL)
            .setSmallIcon(R.drawable.ic_stat_netguard)
            .setContentTitle(context.getString(R.string.notif_firewall_title))
            .setContentText(
                context.getString(
                    R.string.notif_firewall_body,
                    blockedAppsCount,
                    droppedPackets,
                ),
            )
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
            .build()
    }

    fun showQuotaBreachedNotification(
        context: Context,
        usedFormatted: String,
        limitFormatted: String,
        autoFirewallEnabled: Boolean,
    ) {
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            2,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val suffix = if (autoFirewallEnabled) {
            context.getString(R.string.notif_quota_auto_enabled)
        } else {
            context.getString(R.string.notif_quota_review_apps)
        }

        val notification = NotificationCompat.Builder(context, CHANNEL_QUOTA)
            .setSmallIcon(R.drawable.ic_stat_netguard)
            .setContentTitle(context.getString(R.string.notif_quota_breached_title))
            .setContentText(
                context.getString(
                    R.string.notif_quota_breached_body,
                    usedFormatted,
                    limitFormatted,
                    suffix,
                ),
            )
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    context.getString(
                        R.string.notif_quota_breached_body,
                        usedFormatted,
                        limitFormatted,
                        suffix,
                    ),
                ),
            )
            .setContentIntent(openPendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_QUOTA, notification)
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

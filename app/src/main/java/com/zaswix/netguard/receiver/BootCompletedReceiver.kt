package com.zaswix.netguard.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.zaswix.netguard.worker.QuotaCheckScheduler

/**
 * Re-registers the 15-minute periodic quota verification worker after device reboot.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) {
            QuotaCheckScheduler.schedulePeriodicCheck(context)
        }
    }
}

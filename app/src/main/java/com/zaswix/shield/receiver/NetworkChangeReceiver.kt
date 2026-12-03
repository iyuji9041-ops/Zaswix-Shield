package com.zaswix.shield.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.zaswix.shield.data.network.NetworkUsageTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Fired by the system whenever a physical network connects, changes or drops.
 * Closes the previous network session and opens a new one (see [NetworkUsageTracker]).
 */
class NetworkChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                NetworkUsageTracker.onNetworkMaybeChanged(app)
            } catch (_: Exception) {
                // Never crash a background broadcast; the next tick will self-heal the state.
            } finally {
                pendingResult.finish()
            }
        }
    }
}

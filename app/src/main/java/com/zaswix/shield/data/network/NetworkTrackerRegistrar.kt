package com.zaswix.shield.data.network

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import com.zaswix.shield.receiver.NetworkChangeReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Registers a PendingIntent-based network callback (Android 8+). Unlike a normal callback, it
 * wakes [NetworkChangeReceiver] even when the app process is dead, so Wi-Fi/4G/5G switches are
 * never missed. Registration is lost on reboot, so it is renewed on boot, app start and every
 * 15-minute worker tick.
 */
object NetworkTrackerRegistrar {

    private const val REQUEST_CODE = 4107

    fun register(context: Context) {
        // Real-time 4G/5G switch detection (no-op without READ_PHONE_STATE / below Android 12).
        CellularGenerationMonitor.ensureRegistered(context)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val app = context.applicationContext
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return

        // Explicit intent + MUTABLE: the system must be able to add network extras to it.
        val intent = Intent(app, NetworkChangeReceiver::class.java)
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags = flags or PendingIntent.FLAG_MUTABLE
        val pendingIntent = PendingIntent.getBroadcast(app, REQUEST_CODE, intent, flags)

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        runCatching { cm.registerNetworkCallback(request, pendingIntent) }
    }

    /** Registers the callback and records the current network on a background thread. */
    fun registerAndSeed(context: Context) {
        val app = context.applicationContext
        register(app)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { NetworkUsageTracker.onNetworkMaybeChanged(app) }
        }
    }
}

package com.zaswix.shield.data.network

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Listens for cellular generation changes (3G / 4G / 5G) so the per-network usage log splits
 * at the real moment of a switch instead of waiting for the 15-minute worker tick.
 *
 * Also exposes the carrier "display" override: 5G NSA reports plain LTE in
 * [TelephonyManager.getDataNetworkType], and only [TelephonyDisplayInfo.getOverrideNetworkType]
 * reveals it is really 5G.
 *
 * Needs READ_PHONE_STATE and Android 12+ (TelephonyCallback). Without either it silently does
 * nothing and the old behaviour (periodic detection, LTE shown as 4G) remains.
 * Only alive while the app process is alive; the periodic worker remains the safety net.
 */
object CellularGenerationMonitor {

    /** Latest [TelephonyDisplayInfo] override (0 = none, 3..5 = 5G NSA / mmWave / advanced). */
    @Volatile
    var overrideNetworkType: Int = 0
        private set

    @Volatile
    private var registered = false

    private var activeCallback: Any? = null

    private val executor: ExecutorService by lazy { Executors.newSingleThreadExecutor() }

    /** Idempotent. Safe to call from Activity, worker, receiver or ViewModel. */
    @Synchronized
    fun ensureRegistered(context: Context) {
        if (registered) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val app = context.applicationContext
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.READ_PHONE_STATE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val base = app.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return
        registerApi31(app, base)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    @SuppressLint("MissingPermission")
    private fun registerApi31(app: Context, base: TelephonyManager) {
        // Dual-SIM: listen to the SIM that actually carries mobile data.
        val dataSubId = SubscriptionManager.getDefaultDataSubscriptionId()
        val telephony = if (dataSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            base.createForSubscriptionId(dataSubId)
        } else {
            base
        }
        val callback = GenerationCallback(app)
        try {
            telephony.registerTelephonyCallback(executor, callback)
            activeCallback = callback // strong reference so it is not collected
            registered = true
        } catch (_: SecurityException) {
            // Permission revoked between check and call; a later ensureRegistered() retries.
        } catch (_: RuntimeException) {
            // Telephony service unavailable (e.g. no SIM / tablet); retry later.
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private class GenerationCallback(private val app: Context) :
        TelephonyCallback(),
        TelephonyCallback.DisplayInfoListener,
        TelephonyCallback.DataConnectionStateListener {

        override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) {
            overrideNetworkType = telephonyDisplayInfo.overrideNetworkType
            refresh()
        }

        override fun onDataConnectionStateChanged(state: Int, networkType: Int) {
            if (state != android.telephony.TelephonyManager.DATA_CONNECTED ||
                (networkType != android.telephony.TelephonyManager.NETWORK_TYPE_LTE &&
                    networkType != 19 && // TelephonyManager.NETWORK_TYPE_LTE_CA
                    networkType != android.telephony.TelephonyManager.NETWORK_TYPE_NR)
            ) {
                overrideNetworkType = 0
            }
            refresh()
        }

        // Runs on the monitor's background executor: closes the old session, opens the new one.
        private fun refresh() {
            runCatching { NetworkUsageTracker.onNetworkMaybeChanged(app) }
        }
    }
}

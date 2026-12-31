package com.zaswix.shield.data.network

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telephony.PhoneStateListener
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
 * Supports:
 * - Android 12+ (API 31+): [TelephonyCallback]
 * - Android 11 (API 30): [PhoneStateListener]
 * - Dual-SIM: tracks the active default data subscription and re-registers when it changes.
 * - Cold start: caches recent override type in [NetworkSessionStore] so wakes don't briefly mislabel 5G NSA as 4G.
 */
object CellularGenerationMonitor {

    /** Max age for reusing a persisted TelephonyDisplayInfo override on cold start. */
    private const val CACHED_OVERRIDE_TTL_MS = 5L * 60L * 1000L

    /** Latest [TelephonyDisplayInfo] override (0 = none, 3..5 = 5G NSA / mmWave / advanced). */
    @Volatile
    var overrideNetworkType: Int = 0
        private set

    @Volatile
    private var hasLiveCallbackEvent = false

    @Volatile
    private var registeredSubId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID

    @Volatile
    private var registeredTelephony: TelephonyManager? = null

    private var activeCallback: Any? = null
    private var activeSubListener: SubscriptionManager.OnSubscriptionsChangedListener? = null
    private var registered = false

    private val executor: ExecutorService by lazy { Executors.newSingleThreadExecutor() }

    /**
     * Returns the live override if received in this process, otherwise falls back to a recent
     * cached override for the same [dataSubId] so cold-starts on 5G NSA don't open "4G" sessions.
     */
    fun resolveOverrideNetworkType(context: Context, dataSubId: Int): Int {
        if (hasLiveCallbackEvent && registeredSubId == dataSubId) {
            return overrideNetworkType
        }
        val cached = NetworkSessionStore(context).readCachedOverride() ?: return overrideNetworkType
        val ageMs = System.currentTimeMillis() - cached.timestampMs
        return if (ageMs in 0L..CACHED_OVERRIDE_TTL_MS &&
            (cached.subId == dataSubId || dataSubId == SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        ) {
            cached.overrideType
        } else {
            overrideNetworkType
        }
    }

    /** Idempotent and dual-SIM aware. Safe to call from Activity, worker, receiver or ViewModel. */
    @Synchronized
    fun ensureRegistered(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val app = context.applicationContext
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.READ_PHONE_STATE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val base = app.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager ?: return
        val dataSubId = runCatching { SubscriptionManager.getDefaultDataSubscriptionId() }
            .getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)

        ensureSubscriptionListenerRegistered(app)

        if (registered && registeredSubId == dataSubId) return
        unregisterTelephonyLocked()

        val telephony = if (dataSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            runCatching { base.createForSubscriptionId(dataSubId) }.getOrDefault(base)
        } else {
            base
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            registerApi31(app, telephony, dataSubId)
        } else {
            registerApi30(app, telephony, dataSubId)
        }
    }

    @Synchronized
    private fun ensureSubscriptionListenerRegistered(app: Context) {
        if (activeSubListener != null) return
        val subMgr = app.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            ?: return
        val listener = object : SubscriptionManager.OnSubscriptionsChangedListener() {
            override fun onSubscriptionsChanged() {
                runCatching {
                    val newDataSubId = SubscriptionManager.getDefaultDataSubscriptionId()
                    if (newDataSubId != registeredSubId) {
                        ensureRegistered(app)
                        NetworkUsageTracker.onNetworkMaybeChanged(app)
                    }
                }
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                subMgr.addOnSubscriptionsChangedListener(executor, listener)
            } else {
                @Suppress("DEPRECATION")
                subMgr.addOnSubscriptionsChangedListener(listener)
            }
            activeSubListener = listener
        } catch (_: SecurityException) {
        } catch (_: RuntimeException) {
        }
    }

    @Synchronized
    private fun unregisterTelephonyLocked() {
        val oldTm = registeredTelephony
        val oldCb = activeCallback
        if (oldTm != null && oldCb != null) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && oldCb is TelephonyCallback) {
                    oldTm.unregisterTelephonyCallback(oldCb)
                } else if (oldCb is PhoneStateListener) {
                    @Suppress("DEPRECATION")
                    oldTm.listen(oldCb, PhoneStateListener.LISTEN_NONE)
                }
            }
        }
        registeredTelephony = null
        activeCallback = null
        registered = false
        hasLiveCallbackEvent = false
        overrideNetworkType = 0
        registeredSubId = SubscriptionManager.INVALID_SUBSCRIPTION_ID
    }

    @RequiresApi(Build.VERSION_CODES.S)
    @SuppressLint("MissingPermission")
    private fun registerApi31(app: Context, telephony: TelephonyManager, dataSubId: Int) {
        val callback = GenerationCallback(app, dataSubId)
        try {
            telephony.registerTelephonyCallback(executor, callback)
            registeredTelephony = telephony
            activeCallback = callback
            registeredSubId = dataSubId
            registered = true
        } catch (_: SecurityException) {
        } catch (_: RuntimeException) {
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun registerApi30(app: Context, telephony: TelephonyManager, dataSubId: Int) {
        // PhoneStateListener requires a Looper; dispatch creation on main looper and work on executor.
        Handler(Looper.getMainLooper()).post {
            synchronized(CellularGenerationMonitor) {
                if (registered && registeredSubId == dataSubId) return@post
                val listener = object : PhoneStateListener() {
                    override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) {
                        val type = telephonyDisplayInfo.overrideNetworkType
                        executor.execute {
                            updateOverride(app, dataSubId, type, fromDisplayInfo = true)
                        }
                    }

                    override fun onDataConnectionStateChanged(state: Int, networkType: Int) {
                        if (shouldResetOverride(state, networkType)) {
                            executor.execute {
                                updateOverride(app, dataSubId, 0, fromDisplayInfo = false)
                            }
                        } else {
                            executor.execute {
                                runCatching { NetworkUsageTracker.onNetworkMaybeChanged(app) }
                            }
                        }
                    }
                }
                try {
                    telephony.listen(
                        listener,
                        PhoneStateListener.LISTEN_DISPLAY_INFO_CHANGED or
                            PhoneStateListener.LISTEN_DATA_CONNECTION_STATE,
                    )
                    registeredTelephony = telephony
                    activeCallback = listener
                    registeredSubId = dataSubId
                    registered = true
                } catch (_: SecurityException) {
                } catch (_: RuntimeException) {
                }
            }
        }
    }

    private fun updateOverride(app: Context, subId: Int, overrideType: Int, fromDisplayInfo: Boolean) {
        overrideNetworkType = overrideType
        if (fromDisplayInfo) {
            hasLiveCallbackEvent = true
        }
        runCatching {
            NetworkSessionStore(app).writeCachedOverride(
                overrideType = overrideType,
                subId = subId,
                timestampMs = System.currentTimeMillis(),
            )
            NetworkUsageTracker.onNetworkMaybeChanged(app)
        }
    }

    private fun shouldResetOverride(state: Int, networkType: Int): Boolean =
        state != TelephonyManager.DATA_CONNECTED ||
            (networkType != TelephonyManager.NETWORK_TYPE_LTE &&
                networkType != 19 && // TelephonyManager.NETWORK_TYPE_LTE_CA
                networkType != TelephonyManager.NETWORK_TYPE_NR)

    @RequiresApi(Build.VERSION_CODES.S)
    private class GenerationCallback(
        private val app: Context,
        private val subId: Int,
    ) : TelephonyCallback(),
        TelephonyCallback.DisplayInfoListener,
        TelephonyCallback.DataConnectionStateListener {

        override fun onDisplayInfoChanged(telephonyDisplayInfo: TelephonyDisplayInfo) {
            updateOverride(
                app = app,
                subId = subId,
                overrideType = telephonyDisplayInfo.overrideNetworkType,
                fromDisplayInfo = true,
            )
        }

        override fun onDataConnectionStateChanged(state: Int, networkType: Int) {
            if (shouldResetOverride(state, networkType)) {
                updateOverride(app = app, subId = subId, overrideType = 0, fromDisplayInfo = false)
            } else {
                runCatching { NetworkUsageTracker.onNetworkMaybeChanged(app) }
            }
        }
    }
}

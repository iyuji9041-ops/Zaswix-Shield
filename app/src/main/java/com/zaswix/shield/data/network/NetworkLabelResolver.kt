package com.zaswix.shield.data.network

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

/**
 * Works out WHICH network the phone is really using right now (Wi-Fi name, or 2G/3G/4G/5G).
 *
 * Optional permissions (the app still works without them, names just become generic):
 *  - ACCESS_FINE_LOCATION  -> Android only reveals the Wi-Fi name (SSID) to apps that hold it.
 *  - READ_PHONE_STATE      -> needed on Android 11+ to read the cellular generation (4G vs 5G).
 */
object NetworkLabelResolver {

    /** True when both optional permissions are granted. */
    fun hasDetailPermissions(context: Context): Boolean =
        granted(context, Manifest.permission.ACCESS_FINE_LOCATION) &&
            granted(context, Manifest.permission.READ_PHONE_STATE)

    /** Returns the active physical network label, or null when offline. */
    fun resolve(context: Context): NetLabel? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null

        // 1. Prefer Android's actual default network if it is a physical (non-VPN) transport.
        val activeCaps = cm.activeNetwork
            ?.let { runCatching { cm.getNetworkCapabilities(it) }.getOrNull() }
            ?.takeIf {
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            }
        if (activeCaps != null) {
            return labelForCapabilities(context, activeCaps)
        }

        // 2. While our local firewall VPN is active, activeNetwork is the VPN itself; inspect
        // all physical (non-VPN) internet networks and prefer validated ones.
        @Suppress("DEPRECATION")
        val networks = runCatching { cm.allNetworks.toList() }.getOrDefault(emptyList())
        val candidates = networks
            .mapNotNull { runCatching { cm.getNetworkCapabilities(it) }.getOrNull() }
            .filter {
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            }
        if (candidates.isEmpty()) return null

        val preferred = candidates
            .filter { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
            .ifEmpty { candidates }

        if (preferred.any { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) }) {
            return NetLabel(NetKind.WIFI, readSsid(context) ?: "Wi-Fi")
        }
        if (preferred.any { it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) }) {
            return NetLabel(NetKind.MOBILE, mobileGeneration(context))
        }
        return NetLabel(NetKind.OTHER, "Other")
    }

    private fun labelForCapabilities(context: Context, caps: NetworkCapabilities): NetLabel =
        when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ->
                NetLabel(NetKind.WIFI, readSsid(context) ?: "Wi-Fi")
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ->
                NetLabel(NetKind.MOBILE, mobileGeneration(context))
            else -> NetLabel(NetKind.OTHER, "Other")
        }

    @Suppress("DEPRECATION")
    private fun readSsid(context: Context): String? {
        if (!granted(context, Manifest.permission.ACCESS_FINE_LOCATION)) return null
        val wifiManager = context.applicationContext
            .getSystemService(Context.WIFI_SERVICE) as? WifiManager ?: return null
        val raw = runCatching { wifiManager.connectionInfo?.ssid }.getOrNull() ?: return null
        val clean = raw.trim().removeSurrounding("\"")
        return clean.takeIf {
            it.isNotBlank() && !it.equals("<unknown ssid>", ignoreCase = true)
        }
    }

    @SuppressLint("MissingPermission", "InlinedApi")
    private fun mobileGeneration(context: Context): String {
        if (!granted(context, Manifest.permission.READ_PHONE_STATE)) return "Mobile"
        val base = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            ?: return "Mobile"
        // Dual-SIM: query the SIM that actually carries mobile data.
        val dataSubId = runCatching { android.telephony.SubscriptionManager.getDefaultDataSubscriptionId() }
            .getOrDefault(android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID)
        val telephony = if (dataSubId != android.telephony.SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            runCatching { base.createForSubscriptionId(dataSubId) }.getOrDefault(base)
        } else {
            base
        }
        val type = try {
            telephony.dataNetworkType
        } catch (_: SecurityException) {
            return "Mobile"
        }
        // 5G NSA reports LTE as the data type; the display-info override tells the real story
        // (3 = NR_NSA, 4 = NR_NSA_MMWAVE, 5 = NR_ADVANCED). Use recent cached override on cold start.
        val override = CellularGenerationMonitor.resolveOverrideNetworkType(context, dataSubId)
        val isNsa5g = (type == 13 || type == 19) && override in 3..5

        // Raw TelephonyManager.NETWORK_TYPE_* values are used so this compiles on every API level.
        return when {
            isNsa5g -> "5G"
            else -> labelForType(type)
        }
    }

    private fun labelForType(type: Int): String {
        return when (type) {
            20 -> "5G" // NR
            13, 19 -> "4G" // LTE, LTE_CA
            3, 5, 6, 8, 9, 10, 12, 14, 15, 17 -> "3G" // UMTS, EVDO, HSPA family, EHRPD, TD-SCDMA
            1, 2, 4, 7, 11, 16 -> "2G" // GPRS, EDGE, CDMA, 1xRTT, iDEN, GSM
            else -> "Mobile"
        }
    }

    private fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}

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

        // Look at ALL physical (non-VPN) networks. While our local firewall VPN is up, the plain
        // "active network" can be the VPN itself, which would hide the real Wi-Fi/mobile transport.
        @Suppress("DEPRECATION")
        val networks = runCatching { cm.allNetworks.toList() }.getOrDefault(emptyList())
        val candidates = networks
            .mapNotNull { runCatching { cm.getNetworkCapabilities(it) }.getOrNull() }
            .filter {
                it.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            }
        if (candidates.isEmpty()) return null

        // Prefer networks Android has validated as having real internet.
        val preferred = candidates
            .filter { it.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
            .ifEmpty { candidates }

        // Android prefers Wi-Fi over cellular when both are connected.
        if (preferred.any { it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) }) {
            return NetLabel(NetKind.WIFI, readSsid(context) ?: "Wi-Fi")
        }
        if (preferred.any { it.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) }) {
            return NetLabel(NetKind.MOBILE, mobileGeneration(context))
        }
        return NetLabel(NetKind.OTHER, "Other")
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
        val telephony = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            ?: return "Mobile"
        val type = try {
            telephony.dataNetworkType
        } catch (_: SecurityException) {
            return "Mobile"
        }
        // 5G NSA reports LTE as the data type; the display-info override tells the real story
        // (3 = NR_NSA, 4 = NR_NSA_MMWAVE, 5 = NR_ADVANCED). Only meaningful on top of LTE.
        val override = CellularGenerationMonitor.overrideNetworkType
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

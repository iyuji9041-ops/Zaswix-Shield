package com.zaswix.shield.data.firewall

import android.content.Context
import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.zaswix.shield.R
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.firewallDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "zaswix_shield_firewall_prefs",
)

/**
 * Network transport filter controlling when blocked apps are routed into the local sinkhole TUN.
 */
enum class BlockNetworkMode(@StringRes val labelRes: Int) {
    BOTH(R.string.network_mode_both),
    MOBILE_ONLY(R.string.network_mode_mobile),
    WIFI_ONLY(R.string.network_mode_wifi);

    companion object {
        fun fromStored(raw: String?): BlockNetworkMode {
            return entries.firstOrNull { it.name == raw } ?: BOTH
        }
    }
}

fun currentLocalDayKey(nowMillis: Long = System.currentTimeMillis()): String {
    val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    return formatter.format(Date(nowMillis))
}

/**
 * Computes milliseconds remaining until the next local midnight (plus a tiny 1s cushion
 * so day-key comparisons are unambiguously on the new calendar day).
 */
fun millisUntilNextLocalMidnight(nowMillis: Long = System.currentTimeMillis()): Long {
    val calendar = Calendar.getInstance().apply {
        timeInMillis = nowMillis
        add(Calendar.DAY_OF_YEAR, 1)
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 1)
        set(Calendar.MILLISECOND, 0)
    }
    return (calendar.timeInMillis - nowMillis).coerceAtLeast(1_000L)
}

/**
 * Immutable snapshot of persisted local firewall rules and daily mobile quota preferences.
 */
data class FirewallPreferences(
    val blockedPackages: Set<String> = emptySet(),
    val quotaBlockPackages: Set<String> = emptySet(),
    val firewallEnabled: Boolean = false,
    val dailyQuotaMb: Long = DEFAULT_DAILY_QUOTA_MB,
    val autoBlockOnQuotaBreach: Boolean = true,
    val quotaBreachActive: Boolean = false,
    val quotaBreachDayKey: String = "",
    val lastQuotaAlertDayKey: String = "",
    val blockNetworkMode: BlockNetworkMode = BlockNetworkMode.BOTH,
    val vpnConflictNoticeDismissed: Boolean = false,
    val vpnConflictNotifShown: Boolean = false,
    val lastUsageWarnDayKey: String = "",
    val selectedThemeId: String = DEFAULT_THEME_ID,
) {
    val dailyQuotaBytes: Long
        get() = dailyQuotaMb.coerceAtLeast(1L) * BYTES_PER_MEGABYTE

    /**
     * Ensures a quota breach from a previous calendar day expires at local midnight
     * even before the next periodic worker run writes back to DataStore.
     */
    fun isQuotaBreachCurrentlyActive(todayKey: String = currentLocalDayKey()): Boolean {
        return quotaBreachActive && autoBlockOnQuotaBreach && quotaBreachDayKey == todayKey
    }

    /**
     * Effective blocklist combines permanent blocks with quota-breach blocks only while
     * a quota breach is active for the current local day.
     */
    fun effectiveBlockedPackages(
        ownPackageName: String? = null,
        todayKey: String = currentLocalDayKey(),
    ): Set<String> {
        val combined = if (isQuotaBreachCurrentlyActive(todayKey)) {
            blockedPackages + quotaBlockPackages
        } else {
            blockedPackages
        }
        return if (ownPackageName != null) {
            combined.filterNotTo(mutableSetOf()) { it == ownPackageName }
        } else {
            combined
        }
    }

    companion object {
        const val DEFAULT_DAILY_QUOTA_MB = 2048L
        const val BYTES_PER_MEGABYTE = 1024L * 1024L
        const val DEFAULT_THEME_ID = "warm-espresso"
    }
}

/**
 * Lightweight Preferences DataStore persisting per-app blocklists, quota-breach rules,
 * network mode filter, and daily quota thresholds.
 */
class FirewallStateStore(context: Context) {

    private val dataStore = context.applicationContext.firewallDataStore

    val state: Flow<FirewallPreferences> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            FirewallPreferences(
                blockedPackages = prefs[KEY_BLOCKED_PACKAGES] ?: emptySet(),
                quotaBlockPackages = prefs[KEY_QUOTA_BLOCK_PACKAGES] ?: emptySet(),
                firewallEnabled = prefs[KEY_FIREWALL_ENABLED] ?: false,
                dailyQuotaMb = (prefs[KEY_DAILY_QUOTA_MB] ?: FirewallPreferences.DEFAULT_DAILY_QUOTA_MB)
                    .coerceAtLeast(10L),
                autoBlockOnQuotaBreach = prefs[KEY_AUTO_BLOCK_ON_BREACH] ?: true,
                quotaBreachActive = prefs[KEY_QUOTA_BREACH_ACTIVE] ?: false,
                quotaBreachDayKey = prefs[KEY_QUOTA_BREACH_DAY] ?: "",
                lastQuotaAlertDayKey = prefs[KEY_LAST_QUOTA_ALERT_DAY] ?: "",
                blockNetworkMode = BlockNetworkMode.fromStored(prefs[KEY_BLOCK_NETWORK_MODE]),
                vpnConflictNoticeDismissed = prefs[KEY_VPN_NOTICE_DISMISSED] ?: false,
                vpnConflictNotifShown = prefs[KEY_VPN_NOTIF_SHOWN] ?: false,
                lastUsageWarnDayKey = prefs[KEY_LAST_USAGE_WARN_DAY] ?: "",
                selectedThemeId = prefs[KEY_SELECTED_THEME_ID] ?: FirewallPreferences.DEFAULT_THEME_ID,
            )
        }

    suspend fun togglePackageBlocked(packageName: String) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_BLOCKED_PACKAGES]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(packageName)) {
                current.remove(packageName)
            }
            prefs[KEY_BLOCKED_PACKAGES] = current
        }
    }

    suspend fun setPackageBlocked(packageName: String, blocked: Boolean) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_BLOCKED_PACKAGES]?.toMutableSet() ?: mutableSetOf()
            if (blocked) {
                current.add(packageName)
            } else {
                current.remove(packageName)
            }
            prefs[KEY_BLOCKED_PACKAGES] = current
        }
    }

    suspend fun clearBlockedPackages() {
        dataStore.edit { prefs ->
            prefs[KEY_BLOCKED_PACKAGES] = emptySet()
        }
    }

    suspend fun toggleQuotaBlockPackage(packageName: String) {
        dataStore.edit { prefs ->
            val current = prefs[KEY_QUOTA_BLOCK_PACKAGES]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(packageName)) {
                current.remove(packageName)
            }
            prefs[KEY_QUOTA_BLOCK_PACKAGES] = current
        }
    }

    suspend fun setFirewallEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_FIREWALL_ENABLED] = enabled
        }
    }

    suspend fun setDailyQuotaMb(quotaMb: Long) {
        val sanitized = quotaMb.coerceIn(10L, 102_400L)
        dataStore.edit { prefs ->
            prefs[KEY_DAILY_QUOTA_MB] = sanitized
            // Reset alert key so a tighter cap can alert promptly
            prefs[KEY_LAST_QUOTA_ALERT_DAY] = ""
        }
    }

    suspend fun setAutoBlockOnQuotaBreach(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_AUTO_BLOCK_ON_BREACH] = enabled
            if (!enabled) {
                // Turning off auto-block immediately ends active quota-based blocking.
                prefs[KEY_QUOTA_BREACH_ACTIVE] = false
                prefs[KEY_QUOTA_BREACH_DAY] = ""
            }
        }
    }

    suspend fun setQuotaBreachActive(active: Boolean, dayKey: String = currentLocalDayKey()) {
        dataStore.edit { prefs ->
            prefs[KEY_QUOTA_BREACH_ACTIVE] = active
            prefs[KEY_QUOTA_BREACH_DAY] = if (active) dayKey else ""
        }
    }

    suspend fun clearStaleQuotaBreach(todayKey: String = currentLocalDayKey()) {
        dataStore.edit { prefs ->
            val active = prefs[KEY_QUOTA_BREACH_ACTIVE] ?: false
            val storedDay = prefs[KEY_QUOTA_BREACH_DAY] ?: ""
            if (active && storedDay != todayKey) {
                prefs[KEY_QUOTA_BREACH_ACTIVE] = false
                prefs[KEY_QUOTA_BREACH_DAY] = ""
            }
        }
    }

    suspend fun markQuotaAlertSent(dayKey: String) {
        dataStore.edit { prefs ->
            prefs[KEY_LAST_QUOTA_ALERT_DAY] = dayKey
        }
    }

    suspend fun setBlockNetworkMode(mode: BlockNetworkMode) {
        dataStore.edit { prefs ->
            prefs[KEY_BLOCK_NETWORK_MODE] = mode.name
        }
    }

    suspend fun dismissVpnConflictNotice() {
        dataStore.edit { prefs ->
            prefs[KEY_VPN_NOTICE_DISMISSED] = true
        }
    }

    suspend fun markUsageAccessWarned(dayKey: String) {
        dataStore.edit { prefs ->
            prefs[KEY_LAST_USAGE_WARN_DAY] = dayKey
        }
    }

    suspend fun markVpnConflictNotifShown() {
        dataStore.edit { prefs ->
            prefs[KEY_VPN_NOTIF_SHOWN] = true
        }
    }

    suspend fun setSelectedThemeId(themeId: String) {
        dataStore.edit { prefs ->
            prefs[KEY_SELECTED_THEME_ID] = themeId
        }
    }

    private companion object {
        val KEY_BLOCKED_PACKAGES = stringSetPreferencesKey("blocked_packages")
        val KEY_QUOTA_BLOCK_PACKAGES = stringSetPreferencesKey("quota_block_packages")
        val KEY_FIREWALL_ENABLED = booleanPreferencesKey("firewall_enabled")
        val KEY_DAILY_QUOTA_MB = longPreferencesKey("daily_quota_mb")
        val KEY_AUTO_BLOCK_ON_BREACH = booleanPreferencesKey("auto_block_on_quota_breach")
        val KEY_QUOTA_BREACH_ACTIVE = booleanPreferencesKey("quota_breach_active")
        val KEY_QUOTA_BREACH_DAY = stringPreferencesKey("quota_breach_day_key")
        val KEY_LAST_QUOTA_ALERT_DAY = stringPreferencesKey("last_quota_alert_day_key")
        val KEY_BLOCK_NETWORK_MODE = stringPreferencesKey("block_network_mode")
        val KEY_VPN_NOTICE_DISMISSED = booleanPreferencesKey("vpn_single_slot_notice_dismissed")
        val KEY_VPN_NOTIF_SHOWN = booleanPreferencesKey("vpn_single_slot_notif_shown")
        val KEY_LAST_USAGE_WARN_DAY = stringPreferencesKey("last_usage_access_warn_day_key")
        val KEY_SELECTED_THEME_ID = stringPreferencesKey("selected_theme_id")
    }
}

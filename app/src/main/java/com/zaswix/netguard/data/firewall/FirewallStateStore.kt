package com.zaswix.netguard.data.firewall

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.firewallDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "netguard_firewall_prefs",
)

/**
 * Immutable snapshot of persisted local firewall rules and daily mobile quota preferences.
 */
data class FirewallPreferences(
    val blockedPackages: Set<String> = emptySet(),
    val firewallEnabled: Boolean = false,
    val dailyQuotaMb: Long = DEFAULT_DAILY_QUOTA_MB,
    val autoBlockOnQuotaBreach: Boolean = true,
    val lastQuotaAlertDayKey: String = "",
) {
    val dailyQuotaBytes: Long
        get() = dailyQuotaMb.coerceAtLeast(1L) * BYTES_PER_MEGABYTE

    companion object {
        const val DEFAULT_DAILY_QUOTA_MB = 1024L
        const val BYTES_PER_MEGABYTE = 1024L * 1024L
    }
}

/**
 * Lightweight Preferences DataStore persisting per-app blocklists and daily quota thresholds.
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
                firewallEnabled = prefs[KEY_FIREWALL_ENABLED] ?: false,
                dailyQuotaMb = (prefs[KEY_DAILY_QUOTA_MB] ?: FirewallPreferences.DEFAULT_DAILY_QUOTA_MB)
                    .coerceAtLeast(10L),
                autoBlockOnQuotaBreach = prefs[KEY_AUTO_BLOCK_ON_BREACH] ?: true,
                lastQuotaAlertDayKey = prefs[KEY_LAST_QUOTA_ALERT_DAY] ?: "",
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
        }
    }

    suspend fun markQuotaAlertSent(dayKey: String) {
        dataStore.edit { prefs ->
            prefs[KEY_LAST_QUOTA_ALERT_DAY] = dayKey
        }
    }

    private companion object {
        val KEY_BLOCKED_PACKAGES = stringSetPreferencesKey("blocked_packages")
        val KEY_FIREWALL_ENABLED = booleanPreferencesKey("firewall_enabled")
        val KEY_DAILY_QUOTA_MB = longPreferencesKey("daily_quota_mb")
        val KEY_AUTO_BLOCK_ON_BREACH = booleanPreferencesKey("auto_block_on_quota_breach")
        val KEY_LAST_QUOTA_ALERT_DAY = stringPreferencesKey("last_quota_alert_day_key")
    }
}

package com.zaswix.shield

import com.zaswix.shield.data.firewall.BlockNetworkMode
import com.zaswix.shield.data.firewall.FirewallPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun effectiveBlockedPackages_mergesQuotaOnlyDuringActiveBreachToday() {
        val prefs = FirewallPreferences(
            blockedPackages = setOf("com.perm.app"),
            quotaBlockPackages = setOf("com.quota.app"),
            autoBlockOnQuotaBreach = true,
            quotaBreachActive = true,
            quotaBreachDayKey = "2026-12-03",
        )

        val activeToday = prefs.effectiveBlockedPackages(todayKey = "2026-12-03")
        assertEquals(setOf("com.perm.app", "com.quota.app"), activeToday)
        assertTrue(prefs.isQuotaBreachCurrentlyActive("2026-12-03"))

        // Next local day: quota breach automatically expires at midnight.
        val nextDay = prefs.effectiveBlockedPackages(todayKey = "2026-12-04")
        assertEquals(setOf("com.perm.app"), nextDay)
        assertFalse(prefs.isQuotaBreachCurrentlyActive("2026-12-04"))
    }

    @Test
    fun blockNetworkMode_defaultsToBothOnUnknownValue() {
        assertEquals(BlockNetworkMode.BOTH, BlockNetworkMode.fromStored(null))
        assertEquals(BlockNetworkMode.BOTH, BlockNetworkMode.fromStored("UNKNOWN"))
        assertEquals(BlockNetworkMode.MOBILE_ONLY, BlockNetworkMode.fromStored("MOBILE_ONLY"))
        assertEquals(BlockNetworkMode.WIFI_ONLY, BlockNetworkMode.fromStored("WIFI_ONLY"))
    }
}

package com.zaswix.shield

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.zaswix.shield.data.network.NetKind
import com.zaswix.shield.data.network.NetLabel
import com.zaswix.shield.data.network.NetworkSessionStore
import com.zaswix.shield.data.network.NetworkUsageTracker
import com.zaswix.shield.data.network.TrafficCounterSource
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NetworkUsageTrackerTest {

    private lateinit var app: Context
    private lateinit var store: NetworkSessionStore

    private class FakeCounterSource : TrafficCounterSource {
        var mobileRx: Long? = 0L
        var mobileTx: Long? = 0L
        var wifiRx: Long? = 0L
        var wifiTx: Long? = 0L
        var historicalMobile: Pair<Long, Long> = 0L to 0L
        var historicalWifi: Pair<Long, Long> = 0L to 0L

        override fun readLiveBytes(kind: NetKind): Pair<Long, Long>? = when (kind) {
            NetKind.MOBILE -> if (mobileRx != null && mobileTx != null) mobileRx!! to mobileTx!! else null
            NetKind.WIFI -> if (wifiRx != null && wifiTx != null) wifiRx!! to wifiTx!! else null
            NetKind.OTHER -> null
        }

        override fun readHistoricalBytes(
            app: Context,
            kind: NetKind,
            startMs: Long,
            endMs: Long,
        ): Pair<Long, Long> = when (kind) {
            NetKind.MOBILE -> historicalMobile
            NetKind.WIFI -> historicalWifi
            NetKind.OTHER -> 0L to 0L
        }
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        store = NetworkSessionStore(app)
        store.writeSessions(emptyList())
        store.writeOpen(null)
    }

    @Test
    fun splits4GAnd5GSessionsUsingExactTrafficStatsDeltas() {
        val counters = FakeCounterSource().apply {
            mobileRx = 1_000_000L
            mobileTx = 200_000L
        }
        val t0 = 1_000L

        // Start on 4G
        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "4G"), t0, counters)

        // Transfer 50 MB rx + 10 MB tx on 4G, then switch to 5G quickly (3 seconds)
        counters.mobileRx = 51_000_000L
        counters.mobileTx = 10_200_000L
        val t1 = t0 + 3_000L
        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "5G"), t1, counters)

        // Transfer 200 MB rx + 25 MB tx on 5G without closing yet
        counters.mobileRx = 251_000_000L
        counters.mobileTx = 35_200_000L
        val t2 = t1 + 10_000L

        val rows = NetworkUsageTracker.usageByLabel(app, store, t0 - 1_000L, t2, counters)
        val byName = rows.associateBy { it.name }

        assertEquals(225_000_000L, byName["5G"]?.totalBytes)
        assertEquals(60_000_000L, byName["4G"]?.totalBytes)
    }

    @Test
    fun handlesRebootCounterResetAndPreservesCheckpointedBytes() {
        val counters = FakeCounterSource().apply {
            mobileRx = 500_000L
            mobileTx = 100_000L
        }
        val t0 = 10_000L
        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "5G"), t0, counters)

        // Transfer +300_000 rx, +50_000 tx and checkpoint (e.g. Worker or Shutdown)
        counters.mobileRx = 800_000L
        counters.mobileTx = 150_000L
        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "5G"), t0 + 5_000L, counters)

        // Reboot occurs: kernel counters reset below old baseline, then move +40_000 rx, +10_000 tx
        counters.mobileRx = 40_000L
        counters.mobileTx = 10_000L
        val t2 = t0 + 60_000L

        val rows = NetworkUsageTracker.usageByLabel(app, store, t0, t2, counters)
        assertEquals(400_000L, rows.single { it.name == "5G" }.totalBytes)
    }

    @Test
    fun splitsOpenSessionAcrossLocalMidnight() {
        val counters = FakeCounterSource().apply {
            mobileRx = 100L
            mobileTx = 50L
        }
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, Calendar.DECEMBER)
            set(Calendar.DAY_OF_MONTH, 5)
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 40)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val tStart = cal.timeInMillis
        val midnight = Calendar.getInstance().apply {
            timeInMillis = tStart
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "4G"), tStart, counters)

        // Pre-midnight checkpoint: +10_000 bytes
        counters.mobileRx = 8_100L
        counters.mobileTx = 2_050L
        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "4G"), midnight - 60_000L, counters)

        // Post-midnight checkpoint: +3_000 bytes
        counters.mobileRx = 10_100L
        counters.mobileTx = 3_050L
        val tAfter = midnight + 300_000L
        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "4G"), tAfter, counters)

        val todayOnly = NetworkUsageTracker.usageByLabel(app, store, midnight, tAfter, counters)
        assertEquals(3_000L, todayOnly.single { it.name == "4G" }.totalBytes)

        val twoDays = NetworkUsageTracker.usageByLabel(app, store, tStart, tAfter, counters)
        assertEquals(13_000L, twoDays.single { it.name == "4G" }.totalBytes)
    }

    @Test
    fun fallsBackToHistoricalWhenTrafficStatsUnsupported() {
        val counters = FakeCounterSource().apply {
            mobileRx = null
            mobileTx = null
            historicalMobile = 12_345L to 678L
        }
        val t0 = 1_000L
        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "4G"), t0, counters)

        val rows = NetworkUsageTracker.usageByLabel(app, store, t0, t0 + 10_000L, counters)
        assertEquals(13_023L, rows.single { it.name == "4G" }.totalBytes)
    }
}

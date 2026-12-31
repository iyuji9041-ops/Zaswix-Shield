package com.zaswix.shield

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.zaswix.shield.data.network.NetKind
import com.zaswix.shield.data.network.NetLabel
import com.zaswix.shield.data.network.NetUsageRow
import com.zaswix.shield.data.network.NetworkSessionStore
import com.zaswix.shield.data.network.NetworkUsageTracker
import com.zaswix.shield.data.network.TrafficCounterSource
import com.zaswix.shield.data.stats.UsageInterval
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        var elapsedMs: Long = 100_000L
        var mobileRx: Long? = 0L
        var mobileTx: Long? = 0L
        var wifiRx: Long? = 0L
        var wifiTx: Long? = 0L
        var historicalMobile: Pair<Long, Long> = 0L to 0L
        var historicalWifi: Pair<Long, Long> = 0L to 0L

        override fun elapsedRealtimeMs(): Long = elapsedMs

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
            elapsedMs = 500_000L
            mobileRx = 500_000L
            mobileTx = 100_000L
        }
        val t0 = 10_000L
        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "5G"), t0, counters)

        // Transfer +300_000 rx, +50_000 tx and checkpoint (e.g. Worker or Shutdown)
        counters.elapsedMs = 505_000L
        counters.mobileRx = 800_000L
        counters.mobileTx = 150_000L
        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "5G"), t0 + 5_000L, counters)

        // True reboot occurs: elapsedRealtime drops below previous checkpoint, counters reset from 0
        counters.elapsedMs = 12_000L
        counters.mobileRx = 40_000L
        counters.mobileTx = 10_000L
        val t2 = t0 + 60_000L

        val rows = NetworkUsageTracker.usageByLabel(app, store, t0, t2, counters)
        assertEquals(400_000L, rows.single { it.name == "5G" }.totalBytes)
    }

    @Test
    fun ignoresNonRebootCounterDipWithoutElapsedReset() {
        val counters = FakeCounterSource().apply {
            elapsedMs = 1_000_000L
            mobileRx = 37_000_000_000L
            mobileTx = 2_000_000_000L
        }
        val t0 = 10_000L
        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "4G"), t0, counters)

        // Real usage: +5_000_000 rx, +1_000_000 tx
        counters.elapsedMs = 1_005_000L
        counters.mobileRx = 37_005_000_000L
        counters.mobileTx = 2_001_000_000L
        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "4G"), t0 + 5_000L, counters)

        // Modem / dual-SIM counter dip WITHOUT reboot (elapsedRealtime keeps moving up):
        // counters temporarily read smaller than baseline (36.5 GB) instead of 37.005 GB.
        counters.elapsedMs = 1_010_000L
        counters.mobileRx = 36_500_000_000L
        counters.mobileTx = 1_900_000_000L
        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "4G"), t0 + 10_000L, counters)

        // Subsequent real usage after dip must resume cleanly from the rebased 36.5 GB / 1.9 GB baseline
        counters.elapsedMs = 1_020_000L
        counters.mobileRx = 36_502_000_000L
        counters.mobileTx = 1_900_500_000L
        val t3 = t0 + 20_000L

        val rows = NetworkUsageTracker.usageByLabel(app, store, t0, t3, counters)
        assertEquals(8_500_000L, rows.single { it.name == "4G" }.totalBytes)
    }

    @Test
    fun clearsLegacyV1CorruptedSpikeOnceOnStoreInit() {
        val rawPrefs = app.getSharedPreferences("shield_net_sessions", Context.MODE_PRIVATE)
        rawPrefs.edit()
            .putInt("schema_version", 1)
            .putString("sessions", """[{"s":1000,"e":2000,"k":"MOBILE","n":"4G","rx":37000000000,"tx":100}]""")
            .putLong("open_start", 3000L)
            .putString("open_kind", "MOBILE")
            .putString("open_name", "4G")
            .putLong("open_acc_rx", 37_000_000_000L)
            .commit()

        val migrated = NetworkSessionStore(app)
        assertTrue(migrated.readSessions().isEmpty())
        assertEquals(null, migrated.readOpen())
        assertEquals(NetworkSessionStore.SCHEMA_VERSION, rawPrefs.getInt("schema_version", 0))
    }

    @Test
    fun calculatesTimeRangeForDayOffsetAajKalParso() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 6, 14, 30, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val now = cal.timeInMillis
        val (todayStart, todayEnd) = UsageInterval.TODAY.timeRangeMillis(nowMillis = now, dayOffset = 0)
        val (kalStart, kalEnd) = UsageInterval.TODAY.timeRangeMillis(nowMillis = now, dayOffset = 1)
        val (parsoStart, parsoEnd) = UsageInterval.TODAY.timeRangeMillis(nowMillis = now, dayOffset = 2)

        assertEquals(now, todayEnd)
        assertEquals(todayStart, kalEnd)
        assertEquals(kalStart, parsoEnd)
        assertEquals(24L * 60L * 60L * 1000L, kalEnd - kalStart)
        assertEquals(24L * 60L * 60L * 1000L, parsoEnd - parsoStart)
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

    @Test
    fun nonRebootCounterDipAndRecoveryDoesNotCreateFakeSpike() {
        val counters = FakeCounterSource().apply {
            elapsedMs = 1_000_000L
            mobileRx = 26_000_000_000L
            mobileTx = 2_000_000_000L
        }
        val t0 = 10_000L
        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "5G"), t0, counters)

        // Transient modem/SIM counter dip WITHOUT reboot: must NOT lower baseline to 6 GB.
        counters.elapsedMs = 1_010_000L
        counters.mobileRx = 6_000_000_000L
        counters.mobileTx = 500_000_000L
        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "5G"), t0 + 10_000L, counters)

        // Counter recovers to 26 GB + 100 KB real traffic.
        counters.elapsedMs = 1_020_000L
        counters.mobileRx = 26_000_080_000L
        counters.mobileTx = 2_000_020_000L
        val t2 = t0 + 20_000L
        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "5G"), t2, counters)

        val rows = NetworkUsageTracker.usageByLabel(app, store, t0, t2, counters)
        assertEquals(100_000L, rows.single { it.name == "5G" }.totalBytes)
    }

    @Test
    fun reconcileWithOsTotalsCapsSpikesAndShowsPreMonitorGap() {
        val osMobile = 1_750_000_000L
        // Case 1: tracked mobile exceeds OS ground truth -> scaled down cleanly <= osMobile.
        val spikedRows = listOf(
            NetUsageRow(NetKind.MOBILE, "5G", 19_000_000_000L),
            NetUsageRow(NetKind.MOBILE, "4G", 1_000_000_000L),
        )
        val capped = NetworkUsageTracker.reconcileWithOsTotals(
            rows = spikedRows,
            osMobileBytes = osMobile,
            osWifiBytes = 0L,
            hasUsageAccess = true,
        )
        assertTrue(capped.sumOf { it.totalBytes } <= osMobile)
        assertTrue(capped.single { it.name == "5G" }.totalBytes > capped.single { it.name == "4G" }.totalBytes)

        // Case 2: OS mobile exceeds tracked mobile -> remainder labeled Mobile (Before Monitor).
        val partialRows = listOf(
            NetUsageRow(NetKind.MOBILE, "4G", 220_000_000L),
        )
        val reconciled = NetworkUsageTracker.reconcileWithOsTotals(
            rows = partialRows,
            osMobileBytes = osMobile,
            osWifiBytes = 0L,
            hasUsageAccess = true,
        )
        assertEquals(220_000_000L, reconciled.single { it.name == "4G" }.totalBytes)
        assertEquals(1_530_000_000L, reconciled.single { it.name == "Mobile (Before Monitor)" }.totalBytes)

        // Case 3: without Usage Access, tracked rows are kept untouched.
        val untouched = NetworkUsageTracker.reconcileWithOsTotals(
            rows = partialRows,
            osMobileBytes = 0L,
            osWifiBytes = 0L,
            hasUsageAccess = false,
        )
        assertEquals(partialRows, untouched)

        // Case 4: OS mobile lagging at 0 must NOT wipe real-time tracked 4G/5G rows.
        val lagKept = NetworkUsageTracker.reconcileWithOsTotals(
            rows = partialRows,
            osMobileBytes = 0L,
            osWifiBytes = 0L,
            hasUsageAccess = true,
        )
        assertEquals(partialRows, lagKept)
    }

    @Test
    fun systemTrafficCounterNeverFakesWifiFromTotalMinusMobile() {
        assertEquals(
            null,
            com.zaswix.shield.data.network.SystemTrafficCounterSource.readLiveBytes(NetKind.WIFI),
        )
        val reboot = NetworkUsageTracker.readSinceRebootTotals(
            object : TrafficCounterSource {
                override fun elapsedRealtimeMs(): Long = 10_000L
                override fun readLiveBytes(kind: NetKind): Pair<Long, Long>? =
                    if (kind == NetKind.MOBILE) 100L to 50L else null
                override fun readHistoricalBytes(
                    app: Context,
                    kind: NetKind,
                    startMs: Long,
                    endMs: Long,
                ): Pair<Long, Long> = 0L to 0L
            },
        )
        assertTrue(reboot.supported)
        assertEquals(false, reboot.wifiSupported)
        assertEquals(150L, reboot.mobileTotalBytes)
    }

    @Test
    fun storeFiltersCorruptedNegativeSessionsAndCachesOverride() {
        val rawPrefs = app.getSharedPreferences("shield_net_sessions", Context.MODE_PRIVATE)
        rawPrefs.edit()
            .putInt("schema_version", NetworkSessionStore.SCHEMA_VERSION)
            .putString(
                "sessions",
                """[
                    {"s":1000,"e":2000,"k":"MOBILE","n":"5G","rx":500,"tx":100},
                    {"s":3000,"e":4000,"k":"MOBILE","n":"5G","rx":-50,"tx":10},
                    {"s":5000,"e":4000,"k":"MOBILE","n":"4G","rx":10,"tx":10}
                ]""",
            )
            .commit()

        val valid = store.readSessions()
        assertEquals(1, valid.size)
        assertEquals(600L, valid.single().totalBytes)

        store.writeCachedOverride(overrideType = 3, subId = 2, timestampMs = 123_456L)
        val cached = store.readCachedOverride()
        assertEquals(3, cached?.overrideType)
        assertEquals(2, cached?.subId)
        assertEquals(123_456L, cached?.timestampMs)
    }

    @Test
    fun splitsLongPreMidnightGapProportionallyInsteadOfDumpingIntoToday() {
        val counters = FakeCounterSource().apply {
            mobileRx = 0L
            mobileTx = 0L
        }
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, Calendar.DECEMBER)
            set(Calendar.DAY_OF_MONTH, 5)
            set(Calendar.HOUR_OF_DAY, 22)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val tStart = cal.timeInMillis // 22:00 (2h before midnight)
        val midnight = Calendar.getInstance().apply {
            timeInMillis = tStart
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val tAfter = midnight + 60L * 60L * 1000L // 01:00 (1h after midnight)

        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "5G"), tStart, counters)

        // 300 MB transferred across 22:00 -> 01:00 (2h yesterday, 1h today) -> ~200 MB yesterday, ~100 MB today
        counters.mobileRx = 300_000_000L
        counters.mobileTx = 0L
        NetworkUsageTracker.updateState(app, store, NetLabel(NetKind.MOBILE, "5G"), tAfter, counters)

        val todayOnly = NetworkUsageTracker.usageByLabel(app, store, midnight, tAfter, counters)
        val yestOnly = NetworkUsageTracker.usageByLabel(app, store, tStart, midnight, counters)
        assertEquals(100_000_000L, todayOnly.single { it.name == "5G" }.totalBytes)
        assertEquals(200_000_000L, yestOnly.single { it.name == "5G" }.totalBytes)
    }
}

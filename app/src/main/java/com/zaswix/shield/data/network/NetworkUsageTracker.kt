package com.zaswix.shield.data.network

import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.TrafficStats
import android.os.SystemClock
import com.zaswix.shield.data.stats.NetworkStatsRepository
import java.util.Calendar

/** Live since-boot kernel byte counters from [TrafficStats] (Mobile combines 4G + 5G). */
data class RebootTrafficTotals(
    val mobileRxBytes: Long = 0L,
    val mobileTxBytes: Long = 0L,
    val wifiRxBytes: Long = 0L,
    val wifiTxBytes: Long = 0L,
    val supported: Boolean = false,
    val wifiSupported: Boolean = false,
) {
    val mobileTotalBytes: Long
        get() = mobileRxBytes + mobileTxBytes

    val wifiTotalBytes: Long
        get() = wifiRxBytes + wifiTxBytes
}

/** Read-only source of live kernel counters and historical NetworkStatsManager fallback. */
internal interface TrafficCounterSource {
    fun elapsedRealtimeMs(): Long
    fun readLiveBytes(kind: NetKind): Pair<Long, Long>?
    fun readHistoricalBytes(app: Context, kind: NetKind, startMs: Long, endMs: Long): Pair<Long, Long>
}

internal object SystemTrafficCounterSource : TrafficCounterSource {
    override fun elapsedRealtimeMs(): Long = SystemClock.elapsedRealtime()

    override fun readLiveBytes(kind: NetKind): Pair<Long, Long>? {
        return when (kind) {
            NetKind.MOBILE -> {
                val mobileRx = TrafficStats.getMobileRxBytes()
                val mobileTx = TrafficStats.getMobileTxBytes()
                if (mobileRx < 0L || mobileTx < 0L) null else mobileRx to mobileTx
            }
            // Android's TrafficStats has no Wi-Fi-only counter: (total - mobile) wrongly includes
            // VPN tun0 traffic, 5G/IPv6 464XLAT mismatches, hotspot/USB/BT tethering, P2P & loopback.
            // Return null so Wi-Fi uses real NetworkStatsManager(TYPE_WIFI) accounting only.
            NetKind.WIFI, NetKind.OTHER -> null
        }
    }

    @Suppress("DEPRECATION")
    override fun readHistoricalBytes(
        app: Context,
        kind: NetKind,
        startMs: Long,
        endMs: Long,
    ): Pair<Long, Long> {
        val type = when (kind) {
            NetKind.WIFI -> ConnectivityManager.TYPE_WIFI
            NetKind.MOBILE -> ConnectivityManager.TYPE_MOBILE
            NetKind.OTHER -> return 0L to 0L
        }
        val repo = NetworkStatsRepository(app)
        if (!repo.hasUsageStatsPermission()) return 0L to 0L
        val manager = app.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager
            ?: return 0L to 0L
        val subId = repo.resolveSubscriberIdIfNeeded(type)
        return try {
            val bucket = manager.querySummaryForDevice(type, subId, startMs, endMs)
            (bucket?.rxBytes ?: 0L) to (bucket?.txBytes ?: 0L)
        } catch (_: Exception) {
            0L to 0L
        }
    }
}

/**
 * Splits data usage by the exact active network (Wi-Fi name, 2G, 3G, 4G, 5G).
 *
 * Uses live kernel [TrafficStats] byte deltas whenever the network changes, on periodic ticks,
 * on shutdown, and on UI refresh so short or frequent 4G <-> 5G transitions are measured to the
 * exact byte instead of relying on Android's coarse hourly NetworkStatsManager buckets.
 * Falls back to NetworkStatsManager only if a device reports TrafficStats.UNSUPPORTED (-1).
 */
object NetworkUsageTracker {

    private const val MIN_SESSION_MS = 1_500L
    private const val MAX_SESSIONS = 1_500
    private const val RETENTION_MS = 45L * 24L * 60L * 60L * 1000L

    /**
     * Call on every network change, periodic worker tick, shutdown, and UI refresh.
     * Flushes the live TrafficStats delta into the open session, handles local midnight rollover,
     * and rotates sessions whenever the active network label changes (e.g. 4G -> 5G).
     */
    @Synchronized
    fun onNetworkMaybeChanged(context: Context) {
        val app = context.applicationContext
        CellularGenerationMonitor.ensureRegistered(app)
        updateState(
            app = app,
            store = NetworkSessionStore(app),
            current = NetworkLabelResolver.resolve(app),
            now = System.currentTimeMillis(),
            counterSource = SystemTrafficCounterSource,
        )
    }

    /** Alias to explicitly checkpoint live TrafficStats deltas before shutdown or refresh. */
    @Synchronized
    fun checkpoint(context: Context) {
        onNetworkMaybeChanged(context)
    }

    internal fun updateState(
        app: Context,
        store: NetworkSessionStore,
        current: NetLabel?,
        now: Long,
        counterSource: TrafficCounterSource,
    ) {
        val open = store.readOpen()

        if (open != null && current != null &&
            open.kind == current.kind && open.name == current.name
        ) {
            flushAndRollMidnightAtomically(app, store, open, now, counterSource)
            return
        }

        if (open != null) {
            val updatedSessions = buildSessionsWithClosed(app, store, open, now, counterSource)
            val nextOpen = current?.let { createOpenSession(now, it.kind, it.name, counterSource) }
            if (updatedSessions != null) {
                store.commitClosedAndOpen(updatedSessions, nextOpen)
            } else {
                store.writeOpen(nextOpen)
            }
            return
        }

        store.writeOpen(
            current?.let { createOpenSession(now, it.kind, it.name, counterSource) },
        )
    }

    /** Usage per network label inside [fromMs, toMs], biggest first. */
    @Synchronized
    fun usageByLabel(context: Context, fromMs: Long, toMs: Long): List<NetUsageRow> {
        val app = context.applicationContext
        return usageByLabel(
            app = app,
            store = NetworkSessionStore(app),
            fromMs = fromMs,
            toMs = toMs,
            counterSource = SystemTrafficCounterSource,
        )
    }

    /** Total Mobile (4G + 5G combined) traffic since the device last rebooted. */
    fun readSinceRebootTotals(): RebootTrafficTotals = readSinceRebootTotals(SystemTrafficCounterSource)

    internal fun readSinceRebootTotals(counterSource: TrafficCounterSource): RebootTrafficTotals {
        val mobile = counterSource.readLiveBytes(NetKind.MOBILE)
        val wifi = counterSource.readLiveBytes(NetKind.WIFI)
        return RebootTrafficTotals(
            mobileRxBytes = mobile?.first?.coerceAtLeast(0L) ?: 0L,
            mobileTxBytes = mobile?.second?.coerceAtLeast(0L) ?: 0L,
            wifiRxBytes = wifi?.first?.coerceAtLeast(0L) ?: 0L,
            wifiTxBytes = wifi?.second?.coerceAtLeast(0L) ?: 0L,
            supported = mobile != null || wifi != null,
            wifiSupported = wifi != null,
        )
    }

    internal fun usageByLabel(
        app: Context,
        store: NetworkSessionStore,
        fromMs: Long,
        toMs: Long,
        counterSource: TrafficCounterSource,
    ): List<NetUsageRow> {
        val totals = LinkedHashMap<Pair<NetKind, String>, Long>()

        for (s in store.readSessions()) {
            if (s.endMs <= fromMs || s.startMs >= toMs) continue
            val duration = (s.endMs - s.startMs).coerceAtLeast(1L)
            val overlap = (minOf(s.endMs, toMs) - maxOf(s.startMs, fromMs)).coerceAtLeast(0L)
            val share = if (overlap >= duration) {
                s.totalBytes
            } else {
                (s.totalBytes.toDouble() * overlap / duration).toLong()
            }
            val key = s.kind to s.name
            totals[key] = (totals[key] ?: 0L) + share
        }

        store.readOpen()?.let { open ->
            val endMs = maxOf(toMs, open.startMs)
            val (rx, tx) = measureOpenBytes(app, open, fromMs, endMs, counterSource)
            if (rx + tx > 0L) {
                val key = open.kind to open.name
                totals[key] = (totals[key] ?: 0L) + rx + tx
            }
        }

        return totals.map { (key, bytes) -> NetUsageRow(key.first, key.second, bytes) }
            .filter { it.totalBytes > 0L }
            .sortedByDescending { it.totalBytes }
    }

    private fun createOpenSession(
        now: Long,
        kind: NetKind,
        name: String,
        counterSource: TrafficCounterSource,
    ): NetworkSessionStore.OpenSession {
        val live = counterSource.readLiveBytes(kind)
        val curElapsed = counterSource.elapsedRealtimeMs()
        return if (live != null) {
            NetworkSessionStore.OpenSession(
                startMs = now,
                kind = kind,
                name = name,
                baseRx = live.first,
                baseTx = live.second,
                accRx = 0L,
                accTx = 0L,
                usesTrafficStats = true,
                lastElapsedMs = curElapsed,
                highRx = live.first,
                highTx = live.second,
                dipAccRx = 0L,
                dipAccTx = 0L,
                lastCheckpointMs = now,
            )
        } else {
            NetworkSessionStore.OpenSession(
                startMs = now,
                kind = kind,
                name = name,
                usesTrafficStats = false,
                lastElapsedMs = curElapsed,
                lastCheckpointMs = now,
            )
        }
    }

    /**
     * Reconciles TrafficStats session splits with OS NetworkStatsManager totals when Usage Access
     * is granted: caps any transport whose tracked total exceeds OS ground-truth (e.g. modem quirks)
     * and optionally appends [unattributedMobileLabel] for mobile data used before monitoring ran.
     */
    internal fun reconcileWithOsTotals(
        rows: List<NetUsageRow>,
        osMobileBytes: Long,
        osWifiBytes: Long,
        hasUsageAccess: Boolean,
        unattributedMobileLabel: String? = "Mobile (Before Monitor)",
    ): List<NetUsageRow> {
        if (!hasUsageAccess) return rows
        val result = ArrayList<NetUsageRow>(rows.size + 1)
        reconcileKind(
            kindRows = rows.filter { it.kind == NetKind.MOBILE },
            osTotal = osMobileBytes.coerceAtLeast(0L),
            kind = NetKind.MOBILE,
            unattributedLabel = unattributedMobileLabel,
            out = result,
        )
        reconcileKind(
            kindRows = rows.filter { it.kind == NetKind.WIFI },
            osTotal = osWifiBytes.coerceAtLeast(0L),
            kind = NetKind.WIFI,
            unattributedLabel = null,
            out = result,
        )
        result.addAll(rows.filter { it.kind == NetKind.OTHER })
        return result.filter { it.totalBytes > 0L }.sortedByDescending { it.totalBytes }
    }

    private fun reconcileKind(
        kindRows: List<NetUsageRow>,
        osTotal: Long,
        kind: NetKind,
        unattributedLabel: String?,
        out: MutableList<NetUsageRow>,
    ) {
        val trackedTotal = kindRows.sumOf { it.totalBytes.coerceAtLeast(0L) }
        // Never wipe real-time TrafficStats rows when OS NetworkStatsManager hasn't flushed yet (osTotal == 0).
        if (osTotal > 0L && trackedTotal > osTotal && trackedTotal > 0L) {
            val scale = osTotal.toDouble() / trackedTotal.toDouble()
            for (row in kindRows) {
                val capped = (row.totalBytes.coerceAtLeast(0L).toDouble() * scale).toLong()
                if (capped > 0L) out.add(row.copy(totalBytes = capped))
            }
            return
        }
        out.addAll(kindRows)
        if (!unattributedLabel.isNullOrBlank()) {
            val gap = osTotal - trackedTotal
            if (gap >= 1024L) {
                out.add(NetUsageRow(kind = kind, name = unattributedLabel, totalBytes = gap))
            }
        }
    }

    private fun flushOpenDelta(
        app: Context,
        open: NetworkSessionStore.OpenSession,
        now: Long,
        counterSource: TrafficCounterSource,
    ): NetworkSessionStore.OpenSession {
        val live = counterSource.readLiveBytes(open.kind) ?: return open
        val curElapsed = counterSource.elapsedRealtimeMs()
        if (!open.usesTrafficStats) {
            // Upgraded from legacy OpenSession without baseline: preserve historical portion cleanly.
            val (histRx, histTx) = counterSource.readHistoricalBytes(app, open.kind, open.startMs, now)
            return open.copy(
                baseRx = live.first,
                baseTx = live.second,
                accRx = open.accRx + histRx.coerceAtLeast(0L),
                accTx = open.accTx + histTx.coerceAtLeast(0L),
                usesTrafficStats = true,
                lastElapsedMs = curElapsed,
                highRx = live.first,
                highTx = live.second,
                dipAccRx = 0L,
                dipAccTx = 0L,
                lastCheckpointMs = now,
            )
        }
        val rebooted = didRebootSince(open, curElapsed)
        val stepRx = advanceCounter(open.baseRx, open.highRx, open.dipAccRx, live.first, rebooted)
        val stepTx = advanceCounter(open.baseTx, open.highTx, open.dipAccTx, live.second, rebooted)
        return open.copy(
            baseRx = stepRx.nextBase,
            baseTx = stepTx.nextBase,
            accRx = open.accRx + stepRx.delta,
            accTx = open.accTx + stepTx.delta,
            lastElapsedMs = curElapsed,
            highRx = stepRx.nextHigh,
            highTx = stepTx.nextHigh,
            dipAccRx = stepRx.nextDipAcc,
            dipAccTx = stepTx.nextDipAcc,
            lastCheckpointMs = maxOf(open.lastCheckpointMs, now),
        )
    }

    private fun flushAndRollMidnightAtomically(
        app: Context,
        store: NetworkSessionStore,
        open: NetworkSessionStore.OpenSession,
        now: Long,
        counterSource: TrafficCounterSource,
    ) {
        val live = counterSource.readLiveBytes(open.kind)
        val curElapsed = counterSource.elapsedRealtimeMs()
        val todayMidnight = startOfLocalDay(now)
        if (open.startMs >= todayMidnight) {
            store.writeOpen(flushOpenDelta(app, open, now, counterSource))
            return
        }

        // Split pre-midnight flushed bytes into a closed session so Today's 4G/5G stays clean.
        if (open.usesTrafficStats && live != null) {
            val rebooted = didRebootSince(open, curElapsed)
            val stepRx = advanceCounter(open.baseRx, open.highRx, open.dipAccRx, live.first, rebooted)
            val stepTx = advanceCounter(open.baseTx, open.highTx, open.dipAccTx, live.second, rebooted)

            val preMidnightGap = (todayMidnight - open.lastCheckpointMs).coerceAtLeast(0L)
            val postMidnightGap = (now - todayMidnight).coerceAtLeast(0L)
            val totalGap = preMidnightGap + postMidnightGap
            // If last checkpoint was long before midnight (e.g. phone slept 22:00 -> 00:15),
            // split the un-checkpointed delta proportionally instead of dumping it all into Today.
            val (yestDeltaRx, todayDeltaRx, yestDeltaTx, todayDeltaTx) = if (
                preMidnightGap > 5L * 60L * 1000L && totalGap > 0L
            ) {
                val yestRatio = (preMidnightGap.toDouble() / totalGap.toDouble()).coerceIn(0.0, 1.0)
                val yRx = (stepRx.delta * yestRatio).toLong()
                val yTx = (stepTx.delta * yestRatio).toLong()
                listOf(yRx, stepRx.delta - yRx, yTx, stepTx.delta - yTx)
            } else {
                listOf(0L, stepRx.delta, 0L, stepTx.delta)
            }

            val closedRx = open.accRx + yestDeltaRx
            val closedTx = open.accTx + yestDeltaTx
            val nextOpen = NetworkSessionStore.OpenSession(
                startMs = todayMidnight,
                kind = open.kind,
                name = open.name,
                baseRx = stepRx.nextBase,
                baseTx = stepTx.nextBase,
                accRx = todayDeltaRx,
                accTx = todayDeltaTx,
                usesTrafficStats = true,
                lastElapsedMs = curElapsed,
                highRx = stepRx.nextHigh,
                highTx = stepTx.nextHigh,
                dipAccRx = stepRx.nextDipAcc,
                dipAccTx = stepTx.nextDipAcc,
                lastCheckpointMs = maxOf(todayMidnight, now),
            )
            if (closedRx > 0L || closedTx > 0L) {
                val updated = buildAppendedSessions(
                    store = store,
                    session = NetSession(
                        startMs = open.startMs,
                        endMs = todayMidnight,
                        kind = open.kind,
                        name = open.name,
                        rxBytes = closedRx,
                        txBytes = closedTx,
                    ),
                    now = now,
                )
                store.commitClosedAndOpen(updated, nextOpen)
            } else {
                store.writeOpen(nextOpen)
            }
            return
        }

        // Fallback when live TrafficStats is unavailable (e.g. Wi-Fi or unsupported device).
        val (histRx, histTx) = counterSource.readHistoricalBytes(app, open.kind, open.startMs, todayMidnight)
        val nextOpen = createOpenSession(todayMidnight, open.kind, open.name, counterSource)
        if (histRx > 0L || histTx > 0L) {
            val updated = buildAppendedSessions(
                store = store,
                session = NetSession(
                    startMs = open.startMs,
                    endMs = todayMidnight,
                    kind = open.kind,
                    name = open.name,
                    rxBytes = histRx,
                    txBytes = histTx,
                ),
                now = now,
            )
            store.commitClosedAndOpen(updated, nextOpen)
        } else {
            store.writeOpen(nextOpen)
        }
    }

    private fun measureOpenBytes(
        app: Context,
        open: NetworkSessionStore.OpenSession,
        fromMs: Long,
        toMs: Long,
        counterSource: TrafficCounterSource,
    ): Pair<Long, Long> {
        if (toMs <= open.startMs || toMs <= fromMs) return 0L to 0L
        val totalRxTx = if (open.usesTrafficStats) {
            val live = counterSource.readLiveBytes(open.kind)
            if (live != null) {
                val curElapsed = counterSource.elapsedRealtimeMs()
                val rebooted = didRebootSince(open, curElapsed)
                val stepRx = advanceCounter(open.baseRx, open.highRx, open.dipAccRx, live.first, rebooted)
                val stepTx = advanceCounter(open.baseTx, open.highTx, open.dipAccTx, live.second, rebooted)
                (open.accRx + stepRx.delta) to (open.accTx + stepTx.delta)
            } else {
                open.accRx to open.accTx
            }
        } else {
            counterSource.readHistoricalBytes(app, open.kind, maxOf(open.startMs, fromMs), toMs)
        }

        if (!open.usesTrafficStats || fromMs <= open.startMs) return totalRxTx

        // Pro-rata share if the queried window started after this open session began.
        val duration = (toMs - open.startMs).coerceAtLeast(1L)
        val overlap = (toMs - fromMs).coerceAtLeast(0L)
        val ratio = (overlap.toDouble() / duration.toDouble()).coerceIn(0.0, 1.0)
        return (totalRxTx.first * ratio).toLong() to (totalRxTx.second * ratio).toLong()
    }

    private fun buildSessionsWithClosed(
        app: Context,
        store: NetworkSessionStore,
        open: NetworkSessionStore.OpenSession,
        endMs: Long,
        counterSource: TrafficCounterSource,
    ): List<NetSession>? {
        val flushed = flushOpenDelta(app, open, endMs, counterSource)
        val (rx, tx) = if (flushed.usesTrafficStats) {
            flushed.accRx to flushed.accTx
        } else {
            if (endMs - open.startMs < MIN_SESSION_MS) return null
            counterSource.readHistoricalBytes(app, open.kind, open.startMs, endMs)
        }

        if (rx + tx <= 0L) return null

        return buildAppendedSessions(
            store = store,
            session = NetSession(open.startMs, endMs, open.kind, open.name, rx, tx),
            now = endMs,
        )
    }

    private fun buildAppendedSessions(
        store: NetworkSessionStore,
        session: NetSession,
        now: Long,
    ): List<NetSession> {
        val cutoff = now - RETENTION_MS
        return (store.readSessions() + session)
            .filter { it.endMs >= cutoff }
            .takeLast(MAX_SESSIONS)
    }

    private fun didRebootSince(
        open: NetworkSessionStore.OpenSession,
        curElapsedMs: Long,
    ): Boolean = open.lastElapsedMs >= 0L && curElapsedMs >= 0L && curElapsedMs < open.lastElapsedMs

    private data class CounterStep(
        val delta: Long,
        val nextBase: Long,
        val nextHigh: Long,
        val nextDipAcc: Long,
    )

    private fun advanceCounter(
        baseline: Long,
        highWatermark: Long,
        dipAcc: Long,
        current: Long,
        rebootDetected: Boolean,
    ): CounterStep {
        if (current < 0L) return CounterStep(0L, baseline, highWatermark, dipAcc)
        if (rebootDetected) {
            return CounterStep(delta = current, nextBase = current, nextHigh = current, nextDipAcc = 0L)
        }
        if (baseline < 0L) {
            return CounterStep(delta = 0L, nextBase = current, nextHigh = current, nextDipAcc = 0L)
        }
        val effectiveHigh = if (highWatermark >= 0L) maxOf(highWatermark, baseline) else baseline
        if (current < baseline) {
            // Non-reboot counter dip (e.g. dual-SIM/VoLTE swap): lower base so post-dip usage
            // can resume cleanly, while keeping effectiveHigh so dip recovery never replays boot bytes.
            return CounterStep(delta = 0L, nextBase = current, nextHigh = effectiveHigh, nextDipAcc = dipAcc)
        }
        if (baseline < effectiveHigh && current >= effectiveHigh) {
            val netDelta = (current - effectiveHigh - dipAcc).coerceAtLeast(0L)
            return CounterStep(delta = netDelta, nextBase = current, nextHigh = current, nextDipAcc = 0L)
        }
        val delta = current - baseline
        return if (baseline < effectiveHigh) {
            CounterStep(
                delta = delta,
                nextBase = current,
                nextHigh = effectiveHigh,
                nextDipAcc = dipAcc + delta,
            )
        } else {
            CounterStep(delta = delta, nextBase = current, nextHigh = current, nextDipAcc = 0L)
        }
    }

    private fun startOfLocalDay(timeMs: Long): Long =
        Calendar.getInstance().apply {
            timeInMillis = timeMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
}

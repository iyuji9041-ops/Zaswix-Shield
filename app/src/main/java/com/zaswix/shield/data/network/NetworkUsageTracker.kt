package com.zaswix.shield.data.network

import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import com.zaswix.shield.data.stats.NetworkStatsRepository

/**
 * Splits data usage by the network it was used on (Wi-Fi name, 4G, 5G ...).
 *
 * How it works: Android only reports totals per transport (Mobile / Wi-Fi). So we log
 * "sessions" - a time window plus which network was active - and, when a session closes, ask
 * NetworkStatsManager how many bytes that transport moved during exactly that window.
 *
 * Accuracy note: the kernel stores traffic in roughly hourly buckets, so a very short session
 * is an estimate. Totals over a day or week stay close to reality.
 */
object NetworkUsageTracker {

    private const val MIN_SESSION_MS = 5_000L
    private const val MAX_SESSIONS = 1_500
    private const val RETENTION_MS = 45L * 24L * 60L * 60L * 1000L

    /**
     * Call on every network change and on periodic ticks. If the active network label differs
     * from the open session, closes the old session (saving its bytes) and opens a new one.
     * Calling it with no change is a cheap no-op.
     */
    @Synchronized
    fun onNetworkMaybeChanged(context: Context) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        val store = NetworkSessionStore(app)
        val current = NetworkLabelResolver.resolve(app)
        val open = store.readOpen()

        if (open != null && current != null &&
            open.kind == current.kind && open.name == current.name
        ) {
            return
        }

        if (open != null) closeSession(app, store, open, now)

        store.writeOpen(
            current?.let { NetworkSessionStore.OpenSession(now, it.kind, it.name) },
        )
    }

    /** Usage per network label inside [fromMs, toMs], biggest first. */
    @Synchronized
    fun usageByLabel(context: Context, fromMs: Long, toMs: Long): List<NetUsageRow> {
        val app = context.applicationContext
        val store = NetworkSessionStore(app)
        val totals = LinkedHashMap<Pair<NetKind, String>, Long>()

        for (s in store.readSessions()) {
            if (s.endMs <= fromMs || s.startMs >= toMs) continue
            val duration = (s.endMs - s.startMs).coerceAtLeast(1L)
            val overlap = (minOf(s.endMs, toMs) - maxOf(s.startMs, fromMs)).coerceAtLeast(0L)
            // A session crossing the window edge (e.g. started before midnight) counts pro-rata.
            val share = if (overlap >= duration) {
                s.totalBytes
            } else {
                (s.totalBytes.toDouble() * overlap / duration).toLong()
            }
            val key = s.kind to s.name
            totals[key] = (totals[key] ?: 0L) + share
        }

        // The still-running session has no stored bytes yet, so measure it live.
        store.readOpen()?.let { open ->
            val start = maxOf(open.startMs, fromMs)
            if (toMs > start) {
                val (rx, tx) = queryBytes(app, open.kind, start, toMs)
                val key = open.kind to open.name
                totals[key] = (totals[key] ?: 0L) + rx + tx
            }
        }

        return totals.map { (key, bytes) -> NetUsageRow(key.first, key.second, bytes) }
            .filter { it.totalBytes > 0L }
            .sortedByDescending { it.totalBytes }
    }

    private fun closeSession(
        app: Context,
        store: NetworkSessionStore,
        open: NetworkSessionStore.OpenSession,
        endMs: Long,
    ) {
        // Ignore flapping blips (e.g. Wi-Fi reconnecting) - they carry no meaningful data.
        if (endMs - open.startMs < MIN_SESSION_MS) return

        val (rx, tx) = queryBytes(app, open.kind, open.startMs, endMs)
        val cutoff = endMs - RETENTION_MS
        val updated = (store.readSessions() +
            NetSession(open.startMs, endMs, open.kind, open.name, rx, tx))
            .filter { it.endMs >= cutoff }
            .takeLast(MAX_SESSIONS)
        store.writeSessions(updated)
    }

    @Suppress("DEPRECATION")
    private fun queryBytes(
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
        // Needs "Usage access"; without it we cannot measure bytes (sessions still log).
        if (!NetworkStatsRepository(app).hasUsageStatsPermission()) return 0L to 0L
        val manager = app.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager
            ?: return 0L to 0L
        return try {
            val bucket = manager.querySummaryForDevice(type, null, startMs, endMs)
            (bucket?.rxBytes ?: 0L) to (bucket?.txBytes ?: 0L)
        } catch (_: Exception) {
            0L to 0L
        }
    }
}

package com.zaswix.shield.data.network

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tiny SharedPreferences-backed log of network sessions.
 *
 * Why SharedPreferences + org.json: the log is read/written from a BroadcastReceiver that may run
 * in a freshly started process, so it must be synchronous, dependency-free and cheap.
 * commit() is used (not apply()) so a receiver that is killed right after finishing never loses a write.
 */
class NetworkSessionStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    init {
        migrateLegacySchemaIfNeeded()
    }

    /** The session that is still running (no end time yet), with TrafficStats delta checkpoints. */
    data class OpenSession(
        val startMs: Long,
        val kind: NetKind,
        val name: String,
        val baseRx: Long = -1L,
        val baseTx: Long = -1L,
        val accRx: Long = 0L,
        val accTx: Long = 0L,
        val usesTrafficStats: Boolean = false,
        val lastElapsedMs: Long = -1L,
    )

    fun readSessions(): List<NetSession> {
        val raw = prefs.getString(KEY_SESSIONS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            val out = ArrayList<NetSession>(array.length())
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                out.add(
                    NetSession(
                        startMs = o.getLong("s"),
                        endMs = o.getLong("e"),
                        kind = NetKind.valueOf(o.getString("k")),
                        name = o.getString("n"),
                        rxBytes = o.getLong("rx"),
                        txBytes = o.getLong("tx"),
                    ),
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    fun writeSessions(sessions: List<NetSession>) {
        val array = JSONArray()
        for (s in sessions) {
            array.put(
                JSONObject()
                    .put("s", s.startMs)
                    .put("e", s.endMs)
                    .put("k", s.kind.name)
                    .put("n", s.name)
                    .put("rx", s.rxBytes)
                    .put("tx", s.txBytes),
            )
        }
        prefs.edit().putString(KEY_SESSIONS, array.toString()).commit()
    }

    fun readOpen(): OpenSession? {
        val start = prefs.getLong(KEY_OPEN_START, -1L)
        if (start < 0L) return null
        val kind = runCatching { NetKind.valueOf(prefs.getString(KEY_OPEN_KIND, "") ?: "") }
            .getOrNull() ?: return null
        val name = prefs.getString(KEY_OPEN_NAME, null) ?: return null
        return OpenSession(
            startMs = start,
            kind = kind,
            name = name,
            baseRx = prefs.getLong(KEY_OPEN_BASE_RX, -1L),
            baseTx = prefs.getLong(KEY_OPEN_BASE_TX, -1L),
            accRx = prefs.getLong(KEY_OPEN_ACC_RX, 0L).coerceAtLeast(0L),
            accTx = prefs.getLong(KEY_OPEN_ACC_TX, 0L).coerceAtLeast(0L),
            usesTrafficStats = prefs.getBoolean(KEY_OPEN_USES_TS, false),
            lastElapsedMs = prefs.getLong(KEY_OPEN_ELAPSED, -1L),
        )
    }

    fun writeOpen(open: OpenSession?) {
        val editor = prefs.edit()
        if (open == null) {
            editor.remove(KEY_OPEN_START)
                .remove(KEY_OPEN_KIND)
                .remove(KEY_OPEN_NAME)
                .remove(KEY_OPEN_BASE_RX)
                .remove(KEY_OPEN_BASE_TX)
                .remove(KEY_OPEN_ACC_RX)
                .remove(KEY_OPEN_ACC_TX)
                .remove(KEY_OPEN_USES_TS)
                .remove(KEY_OPEN_ELAPSED)
        } else {
            editor.putLong(KEY_OPEN_START, open.startMs)
                .putString(KEY_OPEN_KIND, open.kind.name)
                .putString(KEY_OPEN_NAME, open.name)
                .putLong(KEY_OPEN_BASE_RX, open.baseRx)
                .putLong(KEY_OPEN_BASE_TX, open.baseTx)
                .putLong(KEY_OPEN_ACC_RX, open.accRx)
                .putLong(KEY_OPEN_ACC_TX, open.accTx)
                .putBoolean(KEY_OPEN_USES_TS, open.usesTrafficStats)
                .putLong(KEY_OPEN_ELAPSED, open.lastElapsedMs)
        }
        editor.commit()
    }

    /**
     * Schema v1 lacked monotonic uptime verification (`lastElapsedMs`), so non-reboot TrafficStats
     * counter dips could inject cumulative since-boot totals (e.g. 37 GB) into a single day's log.
     * Clear any pre-v2 session data once so v2 starts cleanly with accurate deltas.
     */
    private fun migrateLegacySchemaIfNeeded() {
        val version = prefs.getInt(KEY_SCHEMA_VERSION, 0)
        if (version >= SCHEMA_VERSION) return
        val editor = prefs.edit().putInt(KEY_SCHEMA_VERSION, SCHEMA_VERSION)
        if (prefs.contains(KEY_SESSIONS) || prefs.contains(KEY_OPEN_START)) {
            editor.remove(KEY_SESSIONS)
                .remove(KEY_OPEN_START)
                .remove(KEY_OPEN_KIND)
                .remove(KEY_OPEN_NAME)
                .remove(KEY_OPEN_BASE_RX)
                .remove(KEY_OPEN_BASE_TX)
                .remove(KEY_OPEN_ACC_RX)
                .remove(KEY_OPEN_ACC_TX)
                .remove(KEY_OPEN_USES_TS)
                .remove(KEY_OPEN_ELAPSED)
        }
        editor.commit()
    }

    private companion object {
        const val PREFS_NAME = "shield_net_sessions"
        const val SCHEMA_VERSION = 2
        const val KEY_SCHEMA_VERSION = "schema_version"
        const val KEY_SESSIONS = "sessions"
        const val KEY_OPEN_START = "open_start"
        const val KEY_OPEN_KIND = "open_kind"
        const val KEY_OPEN_NAME = "open_name"
        const val KEY_OPEN_BASE_RX = "open_base_rx"
        const val KEY_OPEN_BASE_TX = "open_base_tx"
        const val KEY_OPEN_ACC_RX = "open_acc_rx"
        const val KEY_OPEN_ACC_TX = "open_acc_tx"
        const val KEY_OPEN_USES_TS = "open_uses_ts"
        const val KEY_OPEN_ELAPSED = "open_elapsed"
    }
}

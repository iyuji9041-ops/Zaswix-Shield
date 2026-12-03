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

    /** The session that is still running (no end time yet). */
    data class OpenSession(val startMs: Long, val kind: NetKind, val name: String)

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
        return OpenSession(start, kind, name)
    }

    fun writeOpen(open: OpenSession?) {
        val editor = prefs.edit()
        if (open == null) {
            editor.remove(KEY_OPEN_START).remove(KEY_OPEN_KIND).remove(KEY_OPEN_NAME)
        } else {
            editor.putLong(KEY_OPEN_START, open.startMs)
                .putString(KEY_OPEN_KIND, open.kind.name)
                .putString(KEY_OPEN_NAME, open.name)
        }
        editor.commit()
    }

    private companion object {
        const val PREFS_NAME = "shield_net_sessions"
        const val KEY_SESSIONS = "sessions"
        const val KEY_OPEN_START = "open_start"
        const val KEY_OPEN_KIND = "open_kind"
        const val KEY_OPEN_NAME = "open_name"
    }
}

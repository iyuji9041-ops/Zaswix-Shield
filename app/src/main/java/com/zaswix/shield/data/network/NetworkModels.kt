package com.zaswix.shield.data.network

/** Physical transport a connection session ran over. */
enum class NetKind { WIFI, MOBILE, OTHER }

/** Human-readable identity of the network currently in use, e.g. MOBILE "5G" or WIFI "HomeWiFi". */
data class NetLabel(val kind: NetKind, val name: String)

/** One closed time window during which a single [NetLabel] was the active network. */
data class NetSession(
    val startMs: Long,
    val endMs: Long,
    val kind: NetKind,
    val name: String,
    val rxBytes: Long,
    val txBytes: Long,
) {
    val totalBytes: Long
        get() = rxBytes + txBytes
}

/** Aggregated usage for one network label over a selected interval. */
data class NetUsageRow(
    val kind: NetKind,
    val name: String,
    val totalBytes: Long,
)

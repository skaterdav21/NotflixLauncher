package com.nuvio.tv.ui.screens.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import java.util.Locale

/** The playback stats lines for parallel connections: how many are in use, then each one's speed and total. */
@OptIn(UnstableApi::class)
internal class ConnectionStats {
    private var meter: ParallelConnectionMeter? = null
    private var lastBytes = emptyList<Long>()
    private var lastAtMs = 0L

    fun sample(current: ParallelConnectionMeter?, nowMs: Long): List<DebugStat> {
        if (current !== meter) {
            meter = current
            lastBytes = emptyList()
            lastAtMs = 0L
        }
        val connections = current?.connections().orEmpty()
        if (current == null || connections.isEmpty()) return emptyList()
        val seconds = if (lastAtMs > 0L) (nowMs - lastAtMs) / 1000.0 else 0.0
        val received = connections.mapIndexed { index, it -> it.bytes - (lastBytes.getOrNull(index) ?: 0L) }
        lastBytes = connections.map { it.bytes }
        lastAtMs = nowMs
        if (seconds <= 0.0) return listOf(DebugStat("parallel", "...", inSection = true))

        // A short range can open and finish between two samples, so one that brought data in counts as used.
        val used = connections.indices.count { connections[it].open || received[it] > 0L }
        fun cell(name: String, bytes: Long, total: Long) = String.format(
            Locale.US, "%s: %5.1f Mbps %6s", name, bytes / seconds * 8.0 / 1_000_000.0, formatTotal(total)
        )
        val cells = connections.take(MAX_CELLS).mapIndexed { index, it ->
            cell(String.format(Locale.US, "%2d", index + 1), received[index], it.bytes)
        }
        val header = "$used in use   set to ${current.configured}"
        return listOf(DebugStat("parallel", header, inSection = true)) +
            cells.chunked(CELLS_PER_LINE).map { DebugStat("", it.joinToString("   "), inSection = true) } +
            listOfNotNull(
                (connections.size - MAX_CELLS).takeIf { it > 0 }?.let { more ->
                    val total = connections.drop(MAX_CELLS).sumOf { it.bytes }
                    DebugStat("", cell("$more more", received.drop(MAX_CELLS).sum(), total), inSection = true)
                }
            )
    }

    private fun formatTotal(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1000.0) String.format(Locale.US, "%.1f GB", mb / 1024.0) else String.format(Locale.US, "%.0f MB", mb)
    }

    private companion object {
        const val CELLS_PER_LINE = 2

        // Performance mode can open dozens; the rest are added up in one line so the panel fits the screen.
        const val MAX_CELLS = 16
    }
}

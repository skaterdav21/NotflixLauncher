package com.nuvio.tv.livetv.sports

import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * The launcher's own sports backend (backend/sports in this repo), asked only when the public files
 * and ESPN couldn't be had. After it fails itself it's left alone for [REST_MS], so an outage
 * doesn't send every request twice. Its free plan has a daily limit, so an answered file isn't asked
 * for again until [restFor] has passed; callers keep their own saved copy meanwhile.
 */
internal class SportsBackend(private val clock: () -> Long = System::currentTimeMillis) {
    private val restUntil = AtomicLong()
    private val answeredAt = ConcurrentHashMap<String, Long>()

    /** [url]'s text; when that fails, the next place that has the same file. The first failure is the one thrown. */
    fun orElse(url: String, get: (String) -> String): String = try {
        get(url)
    } catch (first: IOException) {
        if (url == SportsFeeds.WRESTLING_URL) {
            try { return get(NUVIO_ONE_WRESTLING) } catch (_: IOException) { /* ours is next */ }
        }
        pathFor(url)?.let { ask(it, get) } ?: throw first
    }

    /** ESPN's scoreboards for [days] that the backend has (it keeps yesterday, today and tomorrow). */
    fun scoreboards(leagueId: String, days: List<String>, now: Long, get: (String) -> String): List<String> {
        if (OtherFeeds.handles(SportsCatalog.league(leagueId)?.espnPath)) return emptyList()
        val raw = ask("espn/" + SportsFeeds.safeFileId(leagueId) + ".json", get) ?: return emptyList()
        val all = runCatching { JSONObject(raw).optJSONObject("days") }.getOrNull() ?: return emptyList()
        return days.mapNotNull { day ->
            all.optJSONObject(day)?.takeIf { now - it.optLong("fetchedAt") < OLDEST_MS }?.optString("raw")?.ifBlank { null }
        }
    }

    private fun ask(path: String, get: (String) -> String): String? {
        val now = clock()
        if (now < restUntil.get() || answeredAt[path]?.let { now - it < restFor(path) } == true) return null
        return try {
            get(URL + path).also { answeredAt[path] = now }
        } catch (e: IOException) {
            if (e.message?.startsWith("HTTP 404") == true) answeredAt[path] = now else restUntil.set(clock() + REST_MS)
            null
        }
    }

    companion object {
        const val URL = "https://nuvio-launcher-sports.jamesbrock25.workers.dev/v1/"
        private const val NUVIO_ONE_WRESTLING = SportsFeeds.DATA_URL + "wrestling.json"
        private const val REST_MS = 10 * 60_000L
        private const val OLDEST_MS = 90 * 60_000L
        private val KEPT = Regex("""colors\.json|rugby-live\.json|sportsdb/(index|\d+)\.json""")

        private fun restFor(path: String): Long = when {
            path == "rugby-live.json" -> 3 * 60_000L
            path.startsWith("espn/") -> 15 * 60_000L
            else -> 6 * 3_600_000L
        }

        /** Where the backend has the public file [url], or null when it doesn't keep it. */
        fun pathFor(url: String): String? =
            if (url == SportsFeeds.WRESTLING_URL) "wrestling.json"
            else url.removePrefix(SportsFeeds.DATA_URL).takeIf { it != url && KEPT.matches(it) }
    }
}

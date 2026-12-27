package com.nuvio.tv.livetv.sports

import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import com.nuvio.tv.livetv.data.ForkHttp
import com.nuvio.tv.R

/** A goal, touchdown or basket worth listing on the game page. */
data class ScoringPlay(
    val clock: String, val teamAbbr: String?, val text: String, val awayScore: String?, val homeScore: String?,
    /** Who set it up (TheSportsDB plays): shown as "(assist: …)" in the language on screen. */
    val assist: String? = null,
    /** No assists (HockeyTech plays): shown as "(unassisted)" in the language on screen. */
    val unassisted: Boolean = false,
    /** When [text] is empty: what the play was ("goal" | "score"), shown in the language on screen. */
    val textCode: String? = null
)

/**
 * The free data sources: ESPN's public scoreboard feed (scores, clocks, logos, team colors and
 * US networks; no key) and sporting-events.org (dates of events ESPN doesn't cover).
 */
internal class SportsFeeds(

    internal val http: OkHttpClient = ForkHttp.builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .followRedirects(true)
        .retryOnConnectionFailure(true)
        // Outside the app's VPN: ESPN turns many VPN addresses away (HTTP 403), and scores aren't private.
        .socketFactory(com.nuvio.tv.livetv.data.OutsideVpn.socketFactory)
        // Our builds read the sports files through our own service (see ForkService).
        .addInterceptor(com.nuvio.tv.livetv.data.ForkService.dataInterceptor)
        .build(),
) {

    private val scoreboardRefusals = SportsScoreRefusals()
    internal val spare = SportsBackend()

    internal fun get(url: String, scoreLeague: League? = null): String {
        val req = Request.Builder().url(url)
            .header("Accept", "application/json")
            // No made-up browser name: ESPN's network turns away requests that claim to be Chrome
            // but don't connect like it (HTTP 403 for every league in some countries).
            .build()
        val espnLeague = scoreLeague?.id?.takeIf { req.url.host.endsWith(".espn.com") }
        if (espnLeague != null) {
            scoreboardRefusals.codeFor(espnLeague, SportsScoreProvider.ESPN, System.currentTimeMillis())?.let { code ->
                throw java.io.IOException("HTTP $code")
            }
        }
        http.newCall(req).execute().use { r ->
            if (espnLeague != null) scoreboardRefusals.record(espnLeague, r.code, System.currentTimeMillis())
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            return r.body?.string() ?: throw java.io.IOException("empty answer")
        }
    }

    fun scoreboardRefusal(league: League, now: Long): Int? =
        scoreboardRefusals.codeFor(league.id, SportsScoreProvider.forPath(league.espnPath), now)

    // ------------------------------------------------------------------ ESPN

    /** Raw scoreboard for [league] over the days [fromDay]..[toDay] ("yyyyMMdd", US Eastern days). */
    fun scoreboardRaw(league: League, fromDay: String, toDay: String): String =
        if (OtherFeeds.handles(league.espnPath)) otherScoreboard(league) { read ->
            OtherFeeds.scoreboard(league.espnPath!!, fromDay, toDay, read)
        }
        else get("$ESPN${league.espnPath}/scoreboard?dates=$fromDay-$toDay&limit=1000${league.espnQuery}", league)

    /** One day only (for leagues whose feed won't take a range of days). */
    fun scoreboardDayRaw(league: League, day: String): String =
        if (OtherFeeds.handles(league.espnPath)) otherScoreboard(league) { read ->
            OtherFeeds.scoreboard(league.espnPath!!, day, day, read)
        }
        else get("$ESPN${league.espnPath}/scoreboard?dates=$day&limit=1000${league.espnQuery}", league)

    /** The feed's own pick of days (no date asked for): the last resort. */
    fun scoreboardDefaultRaw(league: League): String =
        if (OtherFeeds.handles(league.espnPath)) otherScoreboard(league) { read ->
            OtherFeeds.scoreboardNow(league.espnPath!!, read)
        }
        else get("$ESPN${league.espnPath}/scoreboard?limit=1000${league.espnQuery}", league)

    private fun otherScoreboard(league: League, read: ((String) -> String) -> String): String {
        val raw = read { get(it, league) }
        // Cricket combines several requests. If there was a refusal and none yielded a game,
        // keep the saved games and try the shared copy instead of publishing an empty scoreboard.
        val refusal = scoreboardRefusal(league, System.currentTimeMillis())
        if (refusal != null && JSONObject(raw).optJSONArray("events")?.length() == 0) {
            throw java.io.IOException("HTTP $refusal")
        }
        return raw
    }

    fun teamsRaw(league: League): String =
        if (OtherFeeds.handles(league.espnPath)) OtherFeeds.teams(league.espnPath!!) { get(it) }
        else get("$ESPN${league.espnPath}/teams?limit=1000")

    /**
     * A team's season from ESPN: results and games to come (US sports), or, for football with
     * [fixtures], the games still to play (without it, the results so far).
     */
    fun teamScheduleRaw(leaguePath: String, teamId: String, fixtures: Boolean): String =
        if (OtherFeeds.handles(leaguePath)) { if (fixtures) "{}" else OtherFeeds.teamSchedule(leaguePath, teamId) { get(it) } }
        else get("$ESPN$leaguePath/teams/$teamId/schedule" + if (fixtures) "?fixture=true" else "")

    fun summary(league: League, espnId: String): List<ScoringPlay> = parseSummary(summaryJson(league, espnId))

    /** A game's whole summary (scoring, stats, leaders, standings, venue…). */
    fun summaryJson(league: League, espnId: String): JSONObject {
        if (!OtherFeeds.espnExtras(league.espnPath)) throw java.io.IOException("no game page for this league")
        if (OtherFeeds.handles(league.espnPath)) return OtherFeeds.summary(league.espnPath!!, espnId) { get(it) }
        return JSONObject(get("$ESPN${league.espnPath}/summary?event=$espnId"))
    }

    /** A league table (ESPN's standings address, see [Standings.espnUrl]). */
    fun standingsRaw(url: String): String {
        // HockeyTech and Minor League Baseball: their own tables, in ESPN's shape.
        val path = Regex("""/sports/(.+?)/standings""").find(url)?.groupValues?.get(1)
        if (OtherFeeds.handles(path)) return OtherFeeds.standings(path!!) { get(it) } ?: throw java.io.IOException("no table")
        return get(url)
    }

    // ------------------------------------------------------------------ sporting-events.org

    fun fixturesRaw(slug: String): String = get("https://sporting-events.org/data/$slug.json")

    /**
     * The wrestling schedule (WWE, AEW…): a file a daily GitHub job makes from TheSportsDB, so
     * the app never asks TheSportsDB itself.
     */
    fun wrestlingRaw(): String = spare.orElse(WRESTLING_URL, ::get)

    /**
     * Every sport from TheSportsDB (the same GitHub job, from its leagues.txt): the leagues and
     * their teams. The sportsdb folder; the older football folder while that's all there is.
     */
    fun footballIndexRaw(): String =
        runCatching { spare.orElse(DATA_URL + "sportsdb/index.json", ::get).also { tsdbFolder = "sportsdb/" } }.getOrElse {
            get(DATA_URL + "football/index.json").also { tsdbFolder = "football/" }
        }

    /** One league's games or events (a few weeks back to the end of the season). */
    fun footballLeagueRaw(tsdbId: String): String {
        val first = tsdbFolder
        return runCatching { spare.orElse(DATA_URL + first + "$tsdbId.json", ::get) }.getOrElse { e ->
            if (e !is java.io.IOException || e.message?.startsWith("HTTP 404") != true) throw e
            val other = if (first == "sportsdb/") "football/" else "sportsdb/"
            get(DATA_URL + other + "$tsdbId.json").also { tsdbFolder = other }
        }
    }

    @Volatile private var tsdbFolder = "sportsdb/"

    /** Every game of the next week with its TV channels by country (TheSportsDB's TV listings, kept by the nuvio-data job). */
    fun tvListingsRaw(): String = get(DATA_URL + "sportsdb/tv.json")

    /** The teams' colours in Nuvio One's files, by ESPN's leagues. */
    fun teamColorsRaw(): String = spare.orElse(DATA_URL + "colors.json", ::get)

    /** The rugby games on now, with the match minute. */
    fun rugbyLiveRaw(): String = spare.orElse(DATA_URL + "rugby-live.json", ::get)

    /** A TheSportsDB game's goals, cards, stats and line-ups (the nuvio-data job writes them). */
    /** The list of teams that have players (kept by the nuvio-data job). */
    fun playersIndexRaw(): String = get(DATA_URL + "players/index.json")

    /** One team's players, by its id in that list. */
    fun playersRaw(teamId: String): String = get(DATA_URL + "players/$teamId.json")

    fun tsdbGameRaw(tsdbEventId: String): String = get(DATA_URL + "sportsdb/games/$tsdbEventId.json")

    /** Any of our own data files by its full address (see [DATA_URL]). */
    fun dataRaw(url: String): String = get(url)

    // ------------------------------------------------------------------ the shared ESPN schedule cache

    /**
     * One league's whole shared-cache file: a daily GitHub job asks ESPN so every TV doesn't have
     * to. Null when the job hasn't reached this league yet, or nuvio-data can't be reached.
     */
    fun espnSharedRaw(leagueId: String): String? = runCatching { get(DATA_URL + "espn/" + safeFileId(leagueId) + ".json") }.getOrNull()

    /**
     * One day's ESPN scoreboard JSON out of a shared-cache file (as [espnSharedRaw] returns), if
     * the shared job has reached that day and it isn't older than [maxAgeMs]. Null otherwise
     * (the day isn't in the file yet, or it's gone stale) — the caller's cue to ask ESPN itself.
     */
    fun espnSharedDay(sharedRaw: String?, day: String, maxAgeMs: Long, now: Long): String? =
        espnSharedDays(sharedRaw, listOf(day), maxAgeMs, now)[day]

    /**
     * Several days out of one shared-cache file, reading the file once. (A file holds about two
     * weeks of a league's raw scoreboards, up to ~2 MB; reading it again for every day wanted
     * made a lot of throwaway memory on every update, enough to fill a small box's memory.)
     * [maxAgeMs] is per day, by its position in [days]; days missing or too old are left out.
     */
    fun espnSharedDays(sharedRaw: String?, days: List<String>, maxAgeMs: Long, now: Long, maxAgeFor: (Int) -> Long = { maxAgeMs }): Map<String, String> {
        if (sharedRaw == null || days.isEmpty()) return emptyMap()
        return runCatching {
            val all = JSONObject(sharedRaw).optJSONObject("days") ?: return emptyMap()
            val out = HashMap<String, String>()
            days.forEachIndexed { i, day ->
                val d = all.optJSONObject(day) ?: return@forEachIndexed
                if (now - d.optLong("fetchedAt", 0L) > maxAgeFor(i)) return@forEachIndexed
                d.optString("raw").ifBlank { null }?.let { out[day] = it }
            }
            out
        }.getOrDefault(emptyMap())
    }

    /**
     * What [espnSharedRead] found: the days' scoreboards, or [unchanged] when it's the same as last
     * time. [problem] says why the shared copy couldn't be had (null when it could).
     */
    class SharedDays(val raws: Map<String, String>, val unchanged: Boolean, val problem: String? = null)

    /** The last full read of a league's shared file, per window ("day" / "week"). */
    private class SharedMemo(val etag: String, val stamps: Map<String, Long>, val days: List<String>)
    private val sharedMemo = java.util.concurrent.ConcurrentHashMap<String, SharedMemo>()

    /**
     * Like [espnSharedDays], but asks GitHub first whether the file has changed since this window
     * last read it. Most rounds it hasn't (the shared job runs far less often than the app looks),
     * and then nothing is downloaded or read at all: [SharedDays.unchanged] is true as long as
     * the same [days] are wanted and all of them are still fresh enough. Otherwise the file is read
     * as before. Null when the file can't be had.
     */
    fun espnSharedRead(leagueId: String, window: String, days: List<String>, now: Long, maxAgeFor: (Int) -> Long): SharedDays? {
        val key = "$window|$leagueId"
        val memo = sharedMemo[key]
        val url = DATA_URL + "espn/" + safeFileId(leagueId) + ".json"
        if (memo != null && memo.days == days &&
            days.withIndex().all { (i, d) -> memo.stamps[d]?.let { now - it <= maxAgeFor(i) } == true }
        ) {
            val notModified = runCatching {
                val req = Request.Builder().url(url)
                    .header("Accept", "application/json")
                    .header("If-None-Match", memo.etag)
                    .build()
                http.newCall(req).execute().use { r -> r.code == 304 }
            }.getOrDefault(false)
            if (notModified) return SharedDays(emptyMap(), unchanged = true)
        }
        return runCatching {
            val req = Request.Builder().url(url).header("Accept", "application/json").build()
            http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) {
                    return@runCatching SharedDays(emptyMap(), false,
                        if (r.code == 404) "this league isn't in the shared copy" else "the shared copy answered HTTP ${r.code}")
                }
                val body = r.body?.string() ?: return@runCatching null
                val all = runCatching { JSONObject(body).optJSONObject("days") }.getOrNull()
                if (all == null) { sharedMemo.remove(key); return@runCatching SharedDays(emptyMap(), false) }
                val stamps = HashMap<String, Long>()
                all.keys().forEach { d -> all.optJSONObject(d)?.let { stamps[d] = it.optLong("fetchedAt", 0L) } }
                val out = HashMap<String, String>()
                days.forEachIndexed { i, day ->
                    val d = all.optJSONObject(day) ?: return@forEachIndexed
                    if (now - d.optLong("fetchedAt", 0L) > maxAgeFor(i)) return@forEachIndexed
                    d.optString("raw").ifBlank { null }?.let { out[day] = it }
                }
                val etag = r.header("ETag")
                // Only remembered when every day wanted was there: otherwise next time reads it again.
                if (etag != null && out.size == days.size) sharedMemo[key] = SharedMemo(etag, stamps, days)
                else sharedMemo.remove(key)
                SharedDays(out, false, if (out.isEmpty()) "the shared copy is out of date" else null)
            }
        }.getOrElse { e ->
            val why = when (e) {
                is java.net.UnknownHostException -> "address not found"
                is java.net.SocketTimeoutException -> "timed out"
                else -> e.message?.take(60)?.ifBlank { null } ?: e.javaClass.simpleName
            }
            SharedDays(emptyMap(), false, "the shared copy couldn't be reached ($why)")
        }
    }

    /** Forget what [espnSharedRead] remembered for this league, so the next read is a full one. */
    fun forgetShared(leagueId: String, window: String) { sharedMemo.remove("$window|$leagueId") }

    // ------------------------------------------------------------------ ready-made score files

    /**
     * nuvio-data's list of its ready-made score files (espn/compact): per league, a fingerprint of
     * its yesterday-to-tomorrow file ("d") and its week-ahead file ("w"), and when each day was
     * last asked of ESPN. [day] and [week] are the days the files cover.
     */
    class CompactIndex(val day: List<String>, val week: List<String>, val leagues: Map<String, Entry>) {
        class Entry(val dayHash: String?, val dayStamps: List<Long>, val weekHash: String?, val weekStamps: List<Long>)
    }

    /** One ready-made file: its games, the league's logo, and the fingerprint of what came. */
    class CompactFile(val games: List<SportsEvent>, val logo: String?, val hash: String)

    /** When the shared score files were found missing (see [compactIndex]); 0 when they're there. */
    @Volatile private var sharedDeadAt = 0L

    /**
     * The shared score files aren't there for this build (a 404 within the last 6 hours): every league
     * is then asked of ESPN directly, without first asking for a file that isn't there (one wasted
     * request per league, every round).
     */
    fun sharedDead(now: Long): Boolean = sharedDeadAt != 0L && now - sharedDeadAt < 6 * 3_600_000L

    @Volatile private var compactIndexKept: CompactIndex? = null
    @Volatile private var compactIndexEtag: String? = null
    @Volatile private var compactIndexAt = 0L

    /**
     * The index, asked again at most every [maxAgeMs] (one small request for every league in a
     * round), and only downloaded when it changed. The last copy when it can't be reached for a
     * little while; null when there is none, or it's old (the caller then reads the old way).
     */
    fun compactIndex(now: Long, maxAgeMs: Long = 60_000L): CompactIndex? {
        if (sharedDead(now)) return null
        val kept = compactIndexKept
        if (kept != null && now - compactIndexAt < maxAgeMs) return kept
        synchronized(this) {
            val again = compactIndexKept
            if (again != null && now - compactIndexAt < maxAgeMs) return again
            val fresh = runCatching {
                val b = Request.Builder().url(DATA_URL + "espn/compact/index.json").header("Accept", "application/json")
                val tag = compactIndexEtag
                if (again != null && tag != null) b.header("If-None-Match", tag)
                http.newCall(b.build()).execute().use { r ->
                    when {
                        r.code == 304 && again != null -> again
                        !r.isSuccessful -> {
                            // A build without the app key reads the public nuvio-data files, which no longer
                            // have the score files (they're served only to keyed builds): don't ask again for a while.
                            if (r.code == 404 && !com.nuvio.tv.livetv.data.ForkService.hasKey) sharedDeadAt = now
                            null
                        }
                        else -> {
                            sharedDeadAt = 0L
                            val parsed = parseCompactIndex(r.body?.string() ?: return@use null)
                            compactIndexEtag = if (parsed != null) r.header("ETag") else null
                            parsed
                        }
                    }
                }
            }.getOrNull()
            if (fresh != null) {
                compactIndexKept = fresh
                compactIndexAt = now
                return fresh
            }
            // Couldn't be had: the last copy is still fine for a few minutes (its stamps say how fresh).
            return again?.takeIf { now - compactIndexAt < 20 * 60_000L }
        }
    }

    /** One league's ready-made file ("day" or "week"); null when it can't be had or read. */
    fun compactFile(leagueId: String, window: String): CompactFile? = runCatching {
        val text = get(DATA_URL + "espn/compact/$window/" + safeFileId(leagueId) + ".json")
        val o = JSONObject(text)
        if (o.optInt("v") != 1) return@runCatching null
        val games = SportsEventCodec.decode(o.optJSONArray("g")?.toString() ?: return@runCatching null) ?: return@runCatching null
        CompactFile(games, o.optString("lg").takeIf { it.startsWith("http") }, compactHash(text))
    }.getOrNull()

    /** The fingerprint nuvio-data gives a ready-made file (the start of its SHA-256). */
    private fun compactHash(text: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)

    private fun parseCompactIndex(text: String): CompactIndex? = runCatching {
        val o = JSONObject(text)
        if (o.optInt("v") != 1) return@runCatching null
        fun days(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.optString(it) }
        fun stamps(a: JSONArray?) = if (a == null) emptyList() else (0 until a.length()).map { a.optLong(it) * 1000 }
        val all = o.optJSONObject("leagues") ?: return@runCatching null
        val map = HashMap<String, CompactIndex.Entry>()
        all.keys().forEach { id ->
            val e = all.optJSONObject(id) ?: return@forEach
            map[id] = CompactIndex.Entry(
                e.optString("d").ifBlank { null }, stamps(e.optJSONArray("ds")),
                e.optString("w").ifBlank { null }, stamps(e.optJSONArray("ws"))
            )
        }
        CompactIndex(days(o.optJSONArray("day")), days(o.optJSONArray("week")), map)
    }.getOrNull()

    companion object {
        internal const val ESPN = "https://site.api.espn.com/apis/site/v2/sports/"
        /** Nuvio One's public sports files: nuvio-data's are only served to builds with NPI's app key. */
        const val DATA_URL = "https://raw.githubusercontent.com/zoga2o3-ops/nuvioone-sports-data/data/"
        const val WRESTLING_URL = "https://raw.githubusercontent.com/homelessbrian/nuvio-data/main/wrestling.json"
        /** An event with a date only counts as over this long after that day began (the day and a late night). */
        internal const val DATE_ONLY_OVER_MS = 30 * 3_600_000L

        /**
         * A league from the nuvio-data files, with its teams (for Pick Your Teams). [tsdbId] is
         * its TheSportsDB id; for one that fills one of the app's own leagues (WWE, MotoGP...)
         * [league] is that league and [alias] is true.
         */
        class TsdbLeague(val league: League, val teams: List<TeamInfo>, val tsdbId: String = league.id.removePrefix("tsdb/"), val alias: Boolean = false)

        /**
         * Colours missing from the data: a steady stand-in per team, from its name. The app knows a
         * colour is one of these by working it out again (TeamColors), so never change them.
         */
        internal val CLUB_COLORS = longArrayOf(
            0xFFB71C1C, 0xFF0D47A1, 0xFF1B5E20, 0xFF4A148C, 0xFFE65100, 0xFF006064,
            0xFF880E4F, 0xFF263238, 0xFF33691E, 0xFF1A237E, 0xFFBF360C, 0xFF3E2723
        )
        private val iso = listOf("yyyy-MM-dd'T'HH:mm'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'")
        // SimpleDateFormat is mutable: reuse the same three patterns only on their own worker.
        internal val isoFormatters = object : ThreadLocal<List<SimpleDateFormat>>() {
            override fun initialValue(): List<SimpleDateFormat> = iso.map { p ->
                SimpleDateFormat(p, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC"); isLenient = false }
            }
        }

        internal fun JSONObject.str(name: String): String? = optString(name, "").takeIf { it.isNotBlank() && it != "null" }

        internal val CLOCK_FIRST = Regex("""^(\d{1,2}:\d{2}(?:\.\d)?)\s*-\s*(.+)$""")
        internal val OFF_STATUS = Regex("POSTPONED|CANCEL|SUSPENDED|FORFEIT|ABANDON")

        /**
         * League logos from the feed (the version made for dark backgrounds when there is one),
         * by league id: shown on the Sports page's game cards.
         */
        /** League logos: the hand-checked ones (see [SportsLeagueLogos]) win over what the feeds send. */
        val leagueLogos: java.util.concurrent.ConcurrentHashMap<String, String> = object : java.util.concurrent.ConcurrentHashMap<String, String>() {
            override fun get(key: String): String? = SportsLeagueLogos.urlFor(key)
                ?: super.get(key)?.takeUnless { SportsLeagueLogos.feedLogoIsGeneric(key, it) }
            override fun containsKey(key: String): Boolean = SportsLeagueLogos.urlFor(key) != null || super.containsKey(key)
        }

        /**
         * Logos for shows with their own branding inside a league ("guide/wwe|nxt" -> NXT's logo),
         * from TheSportsDB by address only, like [leagueLogos].
         */
        val brandLogos = java.util.concurrent.ConcurrentHashMap<String, String>()

        internal val battingInning = Regex("""^(Top|Bot|Bottom)\s+(?:of\s+(?:the\s+)?)?\d+(?:st|nd|rd|th)?$""", RegexOption.IGNORE_CASE)

        internal class RaceSession(val label: String, val start: Long, val state: String, val minutes: Int, val race: Boolean)

        internal val SCORE_WORDS = Regex("""(?i)\b(goal|try|conversion|scored|touchdown)\b""")
        internal val NOT_SCORED = Regex("""(?i)\b(missed|no goal|disallowed|saved|attempt)\b""")
    }
}

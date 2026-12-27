package com.nuvio.tv.alerts

import com.nuvio.tv.livetv.calendar.CalendarEntry
import com.nuvio.tv.livetv.calendar.CalendarKind
import com.nuvio.tv.livetv.model.Reminder
import com.nuvio.tv.livetv.sports.SportsReminder
import java.net.URLEncoder
import java.time.ZoneId
import org.json.JSONArray
import org.json.JSONObject

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE

/** The hour an episode is announced when only its day is known. */
private const val DAY_ONLY_HOUR = 9

/** A notification with a time of its own. It is posted at [atMs], or as soon after as the phone allows, up to [untilMs]. */
data class PlannedAlert(
    val id: String,
    val kind: AlertKind,
    val atMs: Long,
    val untilMs: Long,
    val title: String,
    val text: String,
    /** The nuvio:// link a tap opens. */
    val link: String?,
    /** A later notification with the same tag takes this one's place. */
    val tag: String = id
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("kind", kind.key).put("at", atMs).put("until", untilMs)
        .put("title", title).put("text", text).put("link", link.orEmpty()).put("tag", tag)

    companion object {
        fun fromJson(o: JSONObject): PlannedAlert? {
            val kind = AlertKind.entries.firstOrNull { it.key == o.optString("kind") } ?: return null
            return PlannedAlert(
                o.getString("id"), kind, o.getLong("at"), o.getLong("until"), o.optString("title"), o.optString("text"),
                o.optString("link").ifBlank { null }, o.optString("tag").ifBlank { o.getString("id") }
            )
        }
    }
}

/** What is coming up for one Nuvio profile, kept between checks. */
data class AlertPlan(
    val profile: Int = 0,
    val alerts: List<PlannedAlert> = emptyList(),
    val games: List<WatchedGame> = emptyList()
) {
    fun toJson(): String = JSONObject().put("profile", profile)
        .put("alerts", JSONArray().apply { alerts.forEach { put(it.toJson()) } })
        .put("games", JSONArray().apply { games.forEach { put(it.toJson()) } })
        .toString()

    companion object {
        fun fromJson(raw: String?): AlertPlan = runCatching {
            val o = JSONObject(raw.orEmpty().ifBlank { "{}" })
            fun list(key: String) = o.optJSONArray(key)?.let { a -> List(a.length()) { a.getJSONObject(it) } }.orEmpty()
            AlertPlan(o.optInt("profile"), list("alerts").mapNotNull(PlannedAlert::fromJson), list("games").map(WatchedGame::fromJson))
        }.getOrDefault(AlertPlan())
    }
}

internal object AlertPlanner {
    fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /** When [entry] is out: its air time, or the morning of its day when that's all that is known. */
    fun outAt(entry: CalendarEntry, zone: ZoneId): Long =
        entry.airMs ?: entry.day.atTime(DAY_ONLY_HOUR, 0).atZone(zone).toInstant().toEpochMilli()

    /** The next episodes of the shows whose bell was rung. [text] words "S2 · E5 · Its name". */
    fun episodes(entries: List<CalendarEntry>, zone: ZoneId, text: (String) -> String): List<PlannedAlert> = entries
        .filter { it.kind == CalendarKind.EPISODE && !it.watched }
        .map { e ->
            val at = outAt(e, zone)
            val name = e.episodeTitle?.takeIf { it.isNotBlank() && !e.spoiler }
            PlannedAlert(
                id = "e:${e.contentId}:${e.season}:${e.episode}", kind = AlertKind.EPISODES, atMs = at, untilMs = at + 24 * HOUR,
                title = e.title, text = text(listOfNotNull(e.episodeCode, name).joinToString(" · ")),
                // A show known only to TVmaze has no page to open.
                link = e.contentId.takeIf { it.startsWith("tt") || it.startsWith("tmdb:") }?.let { "nuvio://detail/series/" + encode(it) }
            )
        }.distinctBy { it.id }

    /** "Remind me" on a show in the TV guide: a minute before, as inside Nuvio. */
    fun shows(reminders: List<Reminder>, text: (Reminder) -> String): List<PlannedAlert> = reminders.map { r ->
        PlannedAlert(
            id = "r:${r.channelKey}|${r.startMs}", kind = AlertKind.REMINDERS, atMs = r.startMs - MINUTE, untilMs = r.startMs + 10 * MINUTE,
            title = r.title, text = text(r), link = "nuvio://livetv/channel/" + encode(r.channelKey)
        )
    }

    /** Games a reminder was set for, and the games of the teams followed ([teams]); a game in both is told once. */
    fun games(picked: List<SportsReminder>, teams: List<WatchedGame>, leadMinutes: Int, text: (Long) -> String): List<PlannedAlert> =
        (picked.map { Triple(it.eventId, it.title, it.startMs) } + teams.map { Triple(it.id, it.title, it.startMs) })
            .distinctBy { it.first }
            .map { (id, title, start) ->
                PlannedAlert(
                    id = "g:$id", kind = AlertKind.REMINDERS, atMs = start - leadMinutes.coerceAtLeast(0) * MINUTE, untilMs = start + 10 * MINUTE,
                    title = title, text = text(start), link = "nuvio://livetv/game/" + encode(id)
                )
            }

    /** What should be posted by [now]: wanted, its time come but not gone, not from before notifications were on, not posted yet. */
    fun due(plan: AlertPlan, posted: Set<String>, settings: AlertSettings, now: Long): List<PlannedAlert> = plan.alerts.filter {
        it.atMs <= now && it.untilMs > now && it.atMs >= settings.since && settings.wants(it.kind) && it.id !in posted
    }

    /** The next moment there is something to do, or null. */
    fun nextWake(plan: AlertPlan, posted: Set<String>, settings: AlertSettings, now: Long): Long? {
        val alert = plan.alerts.filter { settings.wants(it.kind) && it.atMs > now && it.id !in posted }.minOfOrNull { it.atMs }
        val score = if (!settings.wants(AlertKind.SCORES)) null else plan.games.filter { it.scores && !it.over(now) }
            .minOfOrNull { if (it.startMs <= now) now + SCORES_EVERY_MS else it.startMs }
        return listOfNotNull(alert, score).minOrNull()
    }

    /** How often a game that is on is looked at while Nuvio is closed. */
    const val SCORES_EVERY_MS = 5 * MINUTE
}

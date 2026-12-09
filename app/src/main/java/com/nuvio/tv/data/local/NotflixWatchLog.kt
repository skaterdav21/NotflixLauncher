package com.nuvio.tv.data.local

import android.content.Context
import android.content.SharedPreferences

/**
 * Viewing log for a future year summary ("Wrapped", promoter 30-11): the real time spent playing each
 * title, per profile and per hour (UTC epoch hour, so the summary can show the local day and time).
 * It stays on this device only; nothing is uploaded and the settings transfer does not include it.
 * shortcut: not synced to the account, so a new device starts a new log; add a server table when Wrapped ships.
 */
object NotflixWatchLog {
    private const val PREFS_NAME = "notflix_watch_log"
    private const val MAX_ENTRIES = 20_000

    private var prefs: SharedPreferences? = null

    fun initialize(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    private fun key(profileId: Int) = "p$profileId"

    fun entries(profileId: Int): List<NotflixWatchLogEntry> =
        NotflixWatchLogFormat.decode(prefs?.getString(key(profileId), null))

    @Synchronized
    fun record(profileId: Int, entry: NotflixWatchLogEntry) {
        val store = prefs ?: return
        if (entry.playedMs < 1_000L || entry.contentId.isBlank()) return
        val merged = NotflixWatchLogFormat.add(entries(profileId), entry, MAX_ENTRIES)
        store.edit().putString(key(profileId), NotflixWatchLogFormat.encode(merged)).apply()
    }

    fun clear(profileId: Int) {
        prefs?.edit()?.remove(key(profileId))?.apply()
    }
}

data class NotflixWatchLogEntry(
    val epochHour: Long,
    val type: String,
    val contentId: String,
    val season: Int?,
    val episode: Int?,
    val playedMs: Long,
    val name: String,
)

/** One line per hour and title: `hour, type, id, season, episode, ms, name`, separated by tabs. */
object NotflixWatchLogFormat {
    private fun clean(text: String) = text.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()

    fun encode(entries: List<NotflixWatchLogEntry>): String = entries.joinToString("\n") { e ->
        listOf(
            e.epochHour.toString(), clean(e.type), clean(e.contentId), e.season?.toString().orEmpty(),
            e.episode?.toString().orEmpty(), e.playedMs.toString(), clean(e.name),
        ).joinToString("\t")
    }

    fun decode(raw: String?): List<NotflixWatchLogEntry> = raw.orEmpty().lineSequence().mapNotNull { line ->
        val parts = line.split('\t')
        if (parts.size < 7) return@mapNotNull null
        NotflixWatchLogEntry(
            epochHour = parts[0].toLongOrNull() ?: return@mapNotNull null,
            type = parts[1],
            contentId = parts[2].ifBlank { return@mapNotNull null },
            season = parts[3].toIntOrNull(),
            episode = parts[4].toIntOrNull(),
            playedMs = parts[5].toLongOrNull() ?: return@mapNotNull null,
            name = parts.drop(6).joinToString(" "),
        )
    }.toList()

    /** Adds to the same hour and title when it is already there; the oldest lines go first past [maxEntries]. */
    fun add(entries: List<NotflixWatchLogEntry>, entry: NotflixWatchLogEntry, maxEntries: Int): List<NotflixWatchLogEntry> {
        val index = entries.indexOfFirst {
            it.epochHour == entry.epochHour && it.type == entry.type && it.contentId == entry.contentId &&
                it.season == entry.season && it.episode == entry.episode
        }
        val merged = if (index < 0) entries + entry else entries.toMutableList().also {
            val old = it[index]
            it[index] = old.copy(playedMs = old.playedMs + entry.playedMs, name = entry.name.ifBlank { old.name })
        }
        return if (merged.size > maxEntries) merged.sortedBy { it.epochHour }.takeLast(maxEntries) else merged
    }
}

/** Real time spent playing, from the player's frequent ticks: pauses, loading gaps and seeks never count. */
class NotflixPlayingClock(private val maxGapMs: Long = 5_000L) {
    private var lastTickAt: Long? = null
    private var pending = 0L

    @Synchronized
    fun tick(playing: Boolean, nowMs: Long) {
        val last = lastTickAt
        if (playing && last != null) {
            val gap = nowMs - last
            if (gap in 1..maxGapMs) pending += gap
        }
        lastTickAt = if (playing) nowMs else null
    }

    @Synchronized
    fun take(): Long = pending.also { pending = 0L }
}

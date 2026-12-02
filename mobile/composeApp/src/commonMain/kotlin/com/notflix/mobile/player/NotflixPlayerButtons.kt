package com.notflix.mobile.player

import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Stable ids of the player buttons, the same as on Notflix TV. "more" is the fixed «More» button. */
enum class NotflixPlayerAction(val id: String) {
    AUDIO_SUBTITLES("audio_subtitles"), EPISODES("episodes"), NEXT_EPISODE("next_episode"), SPEED("speed"),
    SOURCES("sources"), ASPECT("aspect"), STREAM_INFO("stream_info"), CHAPTERS("chapters"),
    SKIP_SEGMENT("skip_segment"), SHARPEN("sharpen"), PARTY("party"), ENGINE("engine"),
    EXTERNAL("external"), REPORT("report"), MORE("more")
}

/**
 * The list of chosen buttons (port of the TV's `NotflixPlayerActions`). A button that makes no sense
 * on the phone is simply not drawn, but it stays in the saved list: the list is shared with the TV.
 */
object NotflixPlayerActions {
    /** Five configurable actions plus the fixed More button. */
    const val MAX_SELECTED = 5
    val configurable = NotflixPlayerAction.entries.filterNot { it == NotflixPlayerAction.MORE }
    val defaults = listOf(
        NotflixPlayerAction.AUDIO_SUBTITLES, NotflixPlayerAction.EPISODES,
        NotflixPlayerAction.NEXT_EPISODE, NotflixPlayerAction.SPEED,
    ).map { it.id }

    /** Buttons with no equivalent on the phone: they stay saved and are not drawn. */
    val notOnPhone = setOf("skip_segment", "sharpen", "party", "engine", "report")

    fun normalize(ids: List<String>): List<String> = ids.distinct()
        .filter { id -> configurable.any { it.id == id } }.take(MAX_SELECTED)

    /** Nothing saved = the defaults; an empty saved list = no buttons (only More). */
    fun decode(raw: String?): List<String> {
        if (raw == null) return defaults
        if (raw.isBlank()) return emptyList()
        return normalize(raw.split(',')).ifEmpty { defaults }
    }

    fun encode(ids: List<String>): String = normalize(ids).joinToString(",")

    fun toggle(ids: List<String>, id: String): List<String> {
        val current = normalize(ids)
        return if (id in current) current - id else normalize(current + id)
    }

    fun move(ids: List<String>, id: String, delta: Int): List<String> {
        val current = normalize(ids).toMutableList()
        val from = current.indexOf(id)
        val to = from + delta.coerceIn(-1, 1)
        if (from >= 0 && to in current.indices) {
            val item = current.removeAt(from)
            current.add(to, item)
        }
        return current
    }

    /**
     * The chosen buttons first, in the chosen order, then the rest (they go behind «More»).
     * [idOf] gives the TV id of an item (null = no TV id, always behind «More»); several items may share
     * an id (subtitles and audio are one TV button) and keep their own order. Returns the items and how
     * many of them are in the row.
     */
    fun <T : Any> arrange(items: List<T>, selected: List<String>, idOf: (T) -> String?): Pair<List<T>, Int> {
        val row = normalize(selected).flatMap { id -> items.filter { idOf(it) == id } }
        val rest = items.filter { item -> row.none { it === item } }
        return (row + rest) to row.size
    }
}

/** Where the list is kept: per profile, key `notflix_player_buttons`, ids separated by commas. */
object NotflixPlayerButtonsRepository {
    const val KEY = "notflix_player_buttons"
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun ids(profileId: Int = ProfileRepository.activeProfileId): List<String> =
        NotflixPlayerActions.decode(runCatching { NotflixProfileStorage.load(profileId, KEY) }.getOrNull())

    fun save(ids: List<String>, profileId: Int = ProfileRepository.activeProfileId) {
        runCatching { NotflixProfileStorage.save(profileId, KEY, NotflixPlayerActions.encode(ids)) }
        notifyChanged()
        com.notflix.mobile.sync.NotflixSettingsSync.localChanged(profileId)
    }

    internal fun notifyChanged() {
        _revision.value++
    }
}

package com.nuvio.tv.ui.screens.discover

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.core.discover.DiscoverEngine
import com.nuvio.tv.core.discover.DiscoverStats
import com.nuvio.tv.core.discover.DiscoverStatsSpan
import com.nuvio.tv.core.discover.DiscoverTasteProgress
import com.nuvio.tv.core.discover.DiscoverTasteRepository
import com.nuvio.tv.core.discover.DiscoverTasteSummary
import com.nuvio.tv.core.discover.discoverGenreLeaveOutIds
import com.nuvio.tv.core.discover.discoverNudge
import com.nuvio.tv.core.discover.discoverStats
import com.nuvio.tv.core.discover.discoverTasteSummary
import com.nuvio.tv.data.local.DiscoverStore
import com.nuvio.tv.domain.model.DiscoverPick
import com.nuvio.tv.domain.model.DiscoverProfile
import com.nuvio.tv.domain.model.DiscoverRating
import com.nuvio.tv.domain.model.DiscoverTitle
import com.nuvio.tv.domain.model.WatchedItem
import com.nuvio.tv.domain.repository.WatchProgressRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import com.nuvio.tv.core.discover.discoverWatchCounts
import com.nuvio.tv.core.discover.discoverWatchScore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val SHAPING_TITLES = 12
private const val TASTE_ROW_SAVE_MS = 1_000L

internal data class TasteRowChoice(val profileId: Int, val row: String)

private val closingSaves = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)

/**
 * Saves a choice once it has rested for [delayMs]. [close] saves one still waiting on [closing], because the
 * screen's own scope is already cancelled by the time the screen is cleared.
 */
internal class TasteRowSaver(
    private val scope: kotlinx.coroutines.CoroutineScope,
    private val closing: kotlinx.coroutines.CoroutineScope,
    private val delayMs: Long,
    private val save: suspend (TasteRowChoice) -> Unit
) {
    var pending: TasteRowChoice? = null
        private set
    private var job: kotlinx.coroutines.Job? = null

    fun choose(choice: TasteRowChoice) {
        pending = choice
        job?.cancel()
        job = scope.launch {
            kotlinx.coroutines.delay(delayMs)
            val waiting = pending ?: return@launch
            pending = null
            save(waiting)
        }
    }

    fun close() {
        val waiting = pending ?: return
        pending = null
        closing.launch { save(waiting) }
    }
}

internal suspend fun saveTasteRow(store: DiscoverStore, choice: TasteRowChoice) {
    store.update(choice.profileId) { if (it.tasteRow == choice.row) it else it.copy(tasteRow = choice.row) }
}

/** A title that counts most towards the picks, shown with the thumb it was given. */
data class DiscoverShapingTitle(val id: String, val type: String, val name: String, val poster: String?, val rating: DiscoverRating?, val backdrop: String? = null)

fun discoverShapingTitles(watched: List<WatchedItem>, profile: DiscoverProfile, backdrops: Map<String, String> = emptyMap(), lookedUp: Map<String, String> = emptyMap()): List<DiscoverShapingTitle> {
    class Ranked(val id: String, val tv: Boolean, val name: String, val poster: String?, val at: Long, val score: Double)
    val watches = discoverWatchCounts(watched)
    val seen = watched.filter { it.contentId.isNotBlank() }.groupBy { it.contentId }.map { (id, items) ->
        val newest = items.maxBy { it.watchedAt }
        Ranked(id, newest.contentType.trim().lowercase() != "movie", newest.title, items.firstNotNullOfOrNull { it.poster }, newest.watchedAt, discoverWatchScore(profile.rating(id), watches.getValue(id)))
    }
    val ratedOnly = profile.ratings.values.filter { it.title.id !in watches }.map {
        Ranked(it.title.id, it.title.type.trim().lowercase() != "movie", it.title.name, null, it.ratedAt, discoverWatchScore(it.rating, 1))
    }
    return (seen + ratedOnly)
        .filter { it.score > 0 }
        .sortedWith(compareByDescending<Ranked> { it.score }.thenByDescending { it.at })
        .mapNotNull { title ->
            val poster = profile.ratings[title.id]?.title?.poster ?: title.poster ?: lookedUp[title.id] ?: backdrops[title.id] ?: return@mapNotNull null
            DiscoverShapingTitle(title.id, if (title.tv) "series" else "movie", title.name, poster, profile.rating(title.id), backdrops[title.id])
        }
        .take(SHAPING_TITLES)
}

data class DiscoverTasteState(
    val profile: DiscoverProfile = DiscoverProfile(),
    val summary: DiscoverTasteSummary = DiscoverTasteSummary(),
    val done: Int = 0,
    val total: Int = 0,
    val titlesUsed: Int = 0,
    val watchedCount: Int = 0,
    val shaping: List<DiscoverShapingTitle> = emptyList(),
    val nudge: DiscoverPick? = null
) {
    val working: Boolean get() = done < total
    val thumbs: Int get() = profile.ratings.size
    val loved: Int get() = profile.ratings.values.count { it.rating == DiscoverRating.LOVE }
    val liked: Int get() = profile.ratings.values.count { it.rating == DiscoverRating.LIKE }
    val notForMe: Int get() = profile.ratings.values.count { it.rating == DiscoverRating.NOT_FOR_ME }
}

@HiltViewModel
class DiscoverTasteViewModel @Inject constructor(
    private val store: DiscoverStore,
    private val engine: DiscoverEngine,
    private val taste: DiscoverTasteRepository,
    private val watchProgress: WatchProgressRepository
) : ViewModel() {
    private val progress = MutableStateFlow(DiscoverTasteProgress(emptyList(), 0, 0))
    private val skipped = MutableStateFlow<Set<String>>(emptySet())
    private val watched = MutableStateFlow<List<WatchedItem>>(emptyList())

    val state: StateFlow<DiscoverTasteState> = combine(store.profile, engine.pool, progress, skipped, watched) { profile, pool, p, skip, items ->
        val distinct = items.filter { it.contentId.isNotBlank() }.distinctBy { it.contentId }
        DiscoverTasteState(
            profile = profile,
            summary = discoverTasteSummary(p.titles, profile.ratings, discoverWatchCounts(items)),
            done = p.done,
            total = p.total,
            titlesUsed = p.titles.size,
            watchedCount = distinct.size,
            shaping = discoverShapingTitles(items, profile, p.titles.mapNotNull { title -> title.backdrop?.let { title.contentId to it } }.toMap(), p.titles.mapNotNull { title -> title.poster?.let { title.contentId to it } }.toMap()),
            nudge = discoverNudge(pool, profile, skip)
        )
    }.flowOn(Dispatchers.Default).conflate().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DiscoverTasteState())

    private val span = MutableStateFlow(DiscoverStatsSpan.ALL)
    val statsSpan: StateFlow<DiscoverStatsSpan> = span

    /** Your Stats, worked out only while that page is open. Null until the first count is done. */
    val stats: StateFlow<DiscoverStats?> = combine(store.profile, progress, watched, span) { profile, p, items, chosen ->
        discoverStats(items, p.titles, profile.ratings, chosen)
    }.flowOn(Dispatchers.Default).conflate().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // The row shows from memory for as long as the page is open: giving way to the store once it was saved showed the
    // old row for a moment, as [state] reads the store a little later. The choice is saved once the viewer has rested on it, not on every move.
    // It is saved for the profile that made it, and still saved if the screen closes before the rest is over.
    private val _rowShown = MutableStateFlow<TasteRowChoice?>(null)
    internal val rowShown: StateFlow<TasteRowChoice?> = _rowShown
    private val rowSaver = TasteRowSaver(viewModelScope, closingSaves, TASTE_ROW_SAVE_MS) { saveTasteRow(store, it) }

    init {
        viewModelScope.launch { engine.refreshIfDue() }
        viewModelScope.launch {
            watched.value = withContext(Dispatchers.Default) { watchProgress.tasteHistory.first() }
            taste.load { progress.value = it }
        }
    }

    fun rate(pick: DiscoverPick, rating: DiscoverRating) {
        viewModelScope.launch { store.setRating(pick.toTitle(), rating) }
    }

    fun setRating(title: DiscoverTitle, rating: DiscoverRating?) {
        viewModelScope.launch { store.setRating(title, rating) }
    }

    fun showRow(row: String) {
        val choice = TasteRowChoice(store.activeProfileId, row)
        _rowShown.value = choice
        rowSaver.choose(choice)
    }

    override fun onCleared() {
        rowSaver.close()
        super.onCleared()
    }

    fun skip(pick: DiscoverPick) {
        skipped.value = skipped.value + pick.key
    }

    fun showSpan(chosen: DiscoverStatsSpan) {
        span.value = chosen
    }

    /** Leaves a genre out of the picks, or lets it back in. */
    fun toggleLeaveOut(genre: Int) {
        val ids = discoverGenreLeaveOutIds(genre)
        viewModelScope.launch {
            store.update { it.copy(leaveOutGenres = if (genre in it.leaveOutGenres) it.leaveOutGenres - ids else it.leaveOutGenres + ids) }
        }
    }

    fun startFresh() {
        viewModelScope.launch {
            store.clearRatings()
            skipped.value = emptySet()
            engine.reset()
            engine.refreshIfDue()
        }
    }

    private fun DiscoverPick.toTitle() = DiscoverTitle("tmdb:$tmdbId", if (tv) "series" else "movie", name, poster)
}

package com.nuvio.tv.music

import com.music.bitchord.data.model.Song
import com.nuvio.tv.music.spotifyweb.SpotifyTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A Spotify playlist's page: this and the playlist's id. */
internal const val SPOTIFY_PAGE_PREFIX = "spotify:playlist:"

/** The video id of a Spotify track whose YouTube Music song is still looked for, and of one that has none. */
private const val PENDING = "sp:"
private const val MISSING = "sp-miss:"

/** A Spotify track without its YouTube Music song (yet): it can't be queued, liked or downloaded. */
internal val Song.isUnmatchedSpotify: Boolean get() = videoId.startsWith(PENDING) || videoId.startsWith(MISSING)

/** A Spotify track YouTube Music has no song for. */
internal val Song.isMissingSpotify: Boolean get() = videoId.startsWith(MISSING)

internal fun SpotifyTrack.toPendingSong() = Song(
    videoId = PENDING + id,
    title = title,
    artist = artist,
    thumbnailUrl = imageUrl,
    durationText = durationMs.takeIf { it > 0 }?.let { "%d:%02d".format(java.util.Locale.ROOT, it / 60_000, it / 1000 % 60) },
    albumName = album
)

internal data class MusicSpotifyPageState(val songs: List<Song> = emptyList(), val loading: Boolean = true, val error: Throwable? = null)

/**
 * One open Spotify playlist, or Liked Songs. Its rows show as soon as Spotify lists them; their YouTube Music songs are
 * looked up from the top down while the page is open. Playing starts with those found, and the rest join the queue as
 * they are, also after the page is closed. Runs on the main thread, as the player does.
 */
internal class MusicSpotifyPage(
    private val scope: CoroutineScope,
    private val finder: Finder,
    private val queue: Queue,
    /** Reads every track, passing on those so far. */
    private val read: suspend (suspend (List<SpotifyTrack>) -> Unit) -> List<SpotifyTrack>
) {
    /** Finds YouTube Music songs ([MusicSpotifyMatcher]). */
    interface Finder {
        /** How long to wait between groups of searches. */
        val pauseMs: Long
        /** The songs of those of [tracks] found before, by Spotify id. */
        suspend fun remembered(tracks: List<SpotifyTrack>): Map<String, Song>
        /** The song for [track], or null when there is none or the search failed. */
        suspend fun find(track: SpotifyTrack): Song?
        /** Writes down what was found since the last time. */
        suspend fun save()
    }

    /** Music's player, as far as a page needs it. */
    interface Queue {
        val songs: List<Song>
        fun play(songs: List<Song>, index: Int)
        fun add(songs: List<Song>)
    }

    private val _state = MutableStateFlow(MusicSpotifyPageState())
    val state: StateFlow<MusicSpotifyPageState> = _state.asStateFlow()

    private var tracks: List<SpotifyTrack> = emptyList()
    /** Rows whose song isn't looked for yet, in the order they will be. */
    private var waiting: List<Int> = emptyList()
    private var closed = false
    /** The last songs given to the queue: while they are in it, it is still this page's. */
    private var queued: List<String>? = null
    private var work: Job? = null

    fun load() {
        work = scope.launch {
            try {
                tracks = read(::show)
                _state.update { it.copy(loading = false) }
                match()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // With songs on the page already, those stay and are matched; the rest is missing.
                if (tracks.isEmpty()) _state.value = MusicSpotifyPageState(loading = false, error = e) else match()
            }
        }
    }

    /** The page is left: stop looking for songs unless its queue is playing. */
    fun close() {
        closed = true
        if (!feeds()) work?.cancel()
    }

    private suspend fun show(soFar: List<SpotifyTrack>) {
        val new = soFar.drop(tracks.size)
        val found = finder.remembered(new)
        waiting = waiting + new.indices.filter { new[it].id !in found }.map { it + tracks.size }
        tracks = soFar
        _state.update { it.copy(songs = it.songs + new.map { t -> found[t.id] ?: t.toPendingSong() }, loading = soFar.isEmpty()) }
    }

    private suspend fun match() {
        var unsaved = 0
        while (waiting.isNotEmpty() && (!closed || feeds())) {
            val rows = waiting.take(MusicSpotifyMatcher.AT_ONCE)
            waiting = waiting.drop(rows.size)
            matchRows(rows)
            unsaved += rows.size
            if (unsaved >= SAVE_EVERY) {
                unsaved = 0
                feed()
                finder.save()
            }
            delay(finder.pauseMs)
        }
        feed()
        finder.save()
    }

    private suspend fun matchRows(rows: List<Int>) {
        val songs = coroutineScope { rows.map { row -> async { row to finder.find(tracks[row]) } }.awaitAll() }
        _state.update { page ->
            page.copy(songs = page.songs.toMutableList().also { list ->
                songs.forEach { (row, song) -> list[row] = song ?: list[row].copy(videoId = MISSING + tracks[row].id) }
            })
        }
    }

    /** Whether the queue is still the one started from this page. */
    private fun feeds(): Boolean = queued?.let { last -> queue.songs.let { songs -> last.all { id -> songs.any { it.videoId == id } } } } == true

    /** Gives the queue the songs found since; ones already in it are left where they are. */
    private fun feed() {
        if (feeds()) queue.add(state.value.songs.filterNot { it.isUnmatchedSpotify })
    }

    /** Starts at [row] (its song is looked for first when it has to be), or at the next one when YouTube Music doesn't have it. */
    suspend fun play(row: Int): Boolean = (row until minOf(row + TRIES, state.value.songs.size)).any { playExactly(it) }

    private suspend fun playExactly(row: Int): Boolean {
        if (state.value.songs[row].isUnmatchedSpotify) {
            waiting = waiting - row
            matchRows(listOf(row))
        }
        val picked = state.value.songs[row]
        if (picked.isUnmatchedSpotify) return false
        // From here down first, then what is above.
        waiting = waiting.filter { it > row } + waiting.filter { it < row }
        start(state.value.songs.filterNot { it.isUnmatchedSpotify }, picked)
        return true
    }

    /** Plays from the top once the songs are listed. */
    suspend fun playAll(): Boolean {
        state.first { it.songs.isNotEmpty() || !it.loading }
        return play(0)
    }

    suspend fun shuffle(): Boolean {
        waiting = waiting.shuffled()
        val row = state.value.songs.indices.shuffled().take(TRIES).firstOrNull { row ->
            if (state.value.songs[row].isUnmatchedSpotify) {
                waiting = waiting - row
                matchRows(listOf(row))
            }
            !state.value.songs[row].isUnmatchedSpotify
        } ?: return false
        val picked = state.value.songs[row]
        start(listOf(picked) + (state.value.songs - picked).filterNot { it.isUnmatchedSpotify }.shuffled(), picked)
        return true
    }

    private fun start(songs: List<Song>, picked: Song) {
        queue.play(songs, songs.indexOf(picked))
        queued = songs.takeLast(QUEUE_MARKS).map { it.videoId }
    }

    private companion object {
        const val SAVE_EVERY = 20
        const val QUEUE_MARKS = 3
        /** How many songs in a row may be missing before Play gives up. */
        const val TRIES = 5
    }
}

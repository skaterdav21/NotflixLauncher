package com.nuvio.tv.music

import android.content.Context
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.sources.TrackMatcher
import com.nuvio.tv.music.spotifyweb.SpotifyTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Finds the YouTube Music song for a Spotify track, and remembers it, so a playlist opened again needs no searches.
 * Slows down when YouTube says it is asked too much.
 */
internal class MusicSpotifyMatcher(private val library: MusicRuntime, private val context: Context) : MusicSpotifyPage.Finder {
    private val json = Json { ignoreUnknownKeys = true }
    private val fileLock = Mutex()
    private var known: MutableMap<String, StoredSong>? = null
    private var changed = false

    /** Longer after YouTube pushed back, then shorter again. */
    @Volatile override var pauseMs = SHORTEST_PAUSE_MS
        private set

    override suspend fun remembered(tracks: List<SpotifyTrack>): Map<String, Song> = withContext(Dispatchers.IO) {
        fileLock.withLock { load().let { known -> tracks.mapNotNull { t -> known[t.id]?.let { t.id to it.toSong() } }.toMap() } }
    }

    override suspend fun find(track: SpotifyTrack): Song? {
        val target = TrackMatcher.Target(track.title, track.artist, track.durationMs.takeIf { it > 0 }?.div(1000), track.album)
        val query = TrackMatcher.queries(target).firstOrNull()?.takeIf { it.isNotBlank() } ?: "${track.title} ${track.artist}".trim()
        val found = search(query) ?: return null
        val match = TrackMatcher.best(found, target) ?: found.firstOrNull { !it.isVideo } ?: found.firstOrNull() ?: return null
        // Spotify's names and cover stay, so a row doesn't change under you when its song is found.
        val song = match.copy(
            title = track.title,
            artist = track.artist.ifBlank { match.artist },
            thumbnailUrl = track.imageUrl ?: match.thumbnailUrl,
            albumName = track.album ?: match.albumName
        )
        if (track.id.isNotBlank()) withContext(Dispatchers.IO) {
            fileLock.withLock { load()[track.id] = song.toStored(); changed = true }
        }
        return song
    }

    private suspend fun search(query: String): List<Song>? {
        repeat(2) { attempt ->
            val answer = withTimeoutOrNull(SEARCH_TIMEOUT_MS) { YtMusicRepository.search(query, SearchFilter.SONGS) } ?: return null
            answer.getOrNull()?.let { rows ->
                pauseMs = (pauseMs * 9 / 10).coerceAtLeast(SHORTEST_PAUSE_MS)
                return rows.mapNotNull { (it as? SearchResult.TopTrack)?.song ?: (it as? SearchResult.Track)?.song }.filter { it.videoId.isNotBlank() }
            }
            if (attempt > 0 || !isTooMuch(answer.exceptionOrNull())) return null
            pauseMs = (pauseMs * 2).coerceAtMost(LONGEST_PAUSE_MS)
            delay(TOO_MUCH_WAIT_MS)
        }
        return null
    }

    private fun isTooMuch(error: Throwable?): Boolean {
        val message = error?.message.orEmpty().lowercase()
        return listOf("403", "429", "automated queries", "unusual traffic", "too many requests", "rate limit", "<html").any { it in message }
    }

    override suspend fun save() = withContext(Dispatchers.IO) {
        fileLock.withLock {
            val songs = known
            if (!changed || songs == null || library.removed) return@withLock
            runCatching { file().writeText(json.encodeToString<Map<String, StoredSong>>(songs)) }
            changed = false
        }
    }

    private fun load(): MutableMap<String, StoredSong> = known ?: (
        runCatching { json.decodeFromString<Map<String, StoredSong>>(file().readText()) }.getOrDefault(emptyMap()).toMutableMap()
    ).also { known = it }

    private fun file() = File(context.filesDir, library.name("music_spotify_songs.json"))

    companion object {
        /** How many searches run at once. */
        const val AT_ONCE = 4
        private const val SHORTEST_PAUSE_MS = 200L
        private const val LONGEST_PAUSE_MS = 4_000L
        private const val SEARCH_TIMEOUT_MS = 8_000L
        private const val TOO_MUCH_WAIT_MS = 20_000L
    }
}

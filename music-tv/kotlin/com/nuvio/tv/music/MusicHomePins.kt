package com.nuvio.tv.music

import android.content.Context
import android.util.Log
import android.widget.Toast
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.radio.RadioPlayback
import com.nuvio.tv.radio.RadioStation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * One thing pinned to Your Music: a song, a radio station, an album or playlist page ([KIND_COLLECTION], by its
 * browse id), an artist (by their channel id) or one of your own playlists ([KIND_PLAYLIST]).
 */
@Serializable
internal data class MusicHomePin(
    val kind: String,
    val id: String,
    val title: String,
    val subtitle: String = "",
    val imageUrl: String? = null,
    /** A song's own details, so it plays without a lookup. */
    val song: StoredSong? = null,
    /** A station's stream. */
    val streamUrl: String? = null
) {
    val key: String get() = "$kind:$id"

    /** It has a page of its songs to open, unlike a song or a station. */
    val hasPage: Boolean get() = kind != KIND_SONG && kind != KIND_STATION

    /** The station a [KIND_STATION] pin stands for. */
    val station: RadioStation? get() = streamUrl?.takeIf { kind == KIND_STATION }?.let { RadioStation(id, title, it, imageUrl) }

    companion object {
        const val KIND_SONG = "song"
        const val KIND_STATION = "station"
        const val KIND_COLLECTION = "collection"
        const val KIND_PLAYLIST = "playlist"
        const val KIND_ARTIST = "artist"

        /** A song or a station playing in Music's player. */
        fun of(song: Song): MusicHomePin = if (RadioStation.isRadio(song)) MusicHomePin(
            KIND_STATION, song.videoId.removePrefix(RadioStation.ID_PREFIX), song.title, song.artist, song.thumbnailUrl, streamUrl = song.localUri
        ) else MusicHomePin(KIND_SONG, song.videoId, song.title, song.artist, song.thumbnailUrl, song.toStored())

        fun of(station: RadioStation): MusicHomePin = of(station.toSong())

        fun of(playlist: StoredPlaylist): MusicHomePin =
            MusicHomePin(KIND_PLAYLIST, playlist.id, playlist.name, "", playlist.songs.firstOrNull()?.thumbnailUrl)

        /** An album, playlist, mix or artist page; null for pages that can't be opened again later. */
        fun of(browseId: String?, title: String, subtitle: String, imageUrl: String?): MusicHomePin? = when {
            browseId.isNullOrBlank() || browseId.startsWith("account:group:") -> null
            browseId.startsWith("UC") -> MusicHomePin(KIND_ARTIST, browseId, title, subtitle, imageUrl)
            isCollectionId(browseId) || browseId.startsWith(SPOTIFY_PAGE_PREFIX) -> MusicHomePin(KIND_COLLECTION, browseId, title, subtitle, imageUrl)
            else -> null
        }
    }
}

/** What's pinned to Your Music (its row on Home and in Music), newest first, for each profile. */
internal object MusicHomePins {
    private const val KEY_PINS = "pins"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _pins = MutableStateFlow<List<MusicHomePin>>(emptyList())
    val pins: StateFlow<List<MusicHomePin>> = _pins.asStateFlow()

    private val prefs = MusicProfilePrefs("nuvio_music_home_pins") { store ->
        _pins.value = runCatching { json.decodeFromString<List<MusicHomePin>>(store.string(KEY_PINS) ?: "[]") }.getOrDefault(emptyList())
    }

    fun init(context: Context) = prefs.init(context)

    fun reload() = prefs.reload()

    fun removeProfile(context: Context, id: Int) = prefs.removeProfile(context, id)

    fun isPinned(pin: MusicHomePin): Boolean = _pins.value.any { it.key == pin.key }

    /** Pins [pin], or unpins it if it's there already, and says which. */
    fun toggle(context: Context, pin: MusicHomePin) {
        init(context)
        val pinned = isPinned(pin)
        _pins.value = if (pinned) _pins.value.filterNot { it.key == pin.key } else listOf(pin) + _pins.value
        prefs.put(KEY_PINS, json.encodeToString(_pins.value))
        Toast.makeText(context, context.getString(if (pinned) R.string.music_pin_removed else R.string.music_pin_added, pin.title), Toast.LENGTH_SHORT).show()
    }

    /** Plays a pin: the song, the station, the album or playlist from the top, or the artist's top songs. */
    fun play(context: Context, pin: MusicHomePin) {
        pin.station?.let { RadioPlayback.play(context, listOf(it), 0); return }
        val app = context.applicationContext
        if (pin.id.startsWith(SPOTIFY_PAGE_PREFIX)) return playSpotify(app, pin)
        scope.launch {
            val songs = try {
                val music = InAppMusic.open(app)
                withContext(Dispatchers.IO) { songsOf(app, music, pin) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                Log.w("MusicHomePins", "couldn't open ${pin.key}", e)
                emptyList()
            }
            if (songs.isEmpty()) Toast.makeText(app, app.getString(R.string.music_pin_open_failed, pin.title), Toast.LENGTH_SHORT).show()
            else InAppMusic.playQueue(app, songs, 0)
        }
    }

    /** Starts with the first song found; the page gives the queue the rest as it finds them. */
    private fun playSpotify(app: Context, pin: MusicHomePin) {
        scope.launch {
            val page = runCatching { InAppMusic.open(app).musicSpotify.open(app, pin.id) }.getOrNull()
            val started = page?.playAll() == true
            page?.close()
            if (!started) Toast.makeText(app, app.getString(R.string.music_pin_open_failed, pin.title), Toast.LENGTH_SHORT).show()
        }
    }

    private suspend fun songsOf(app: Context, music: MusicRuntime, pin: MusicHomePin): List<Song> = when (pin.kind) {
        MusicHomePin.KIND_SONG -> listOfNotNull(pin.song?.toSong())
        MusicHomePin.KIND_PLAYLIST -> {
            music.musicLibrary.init(app)
            music.musicLibrary.playlists.value.firstOrNull { it.id == pin.id }?.songs.orEmpty().map { it.toSong() }
        }
        MusicHomePin.KIND_ARTIST -> YtMusicRepository.artistPage(pin.id).getOrNull()?.songs.orEmpty()
        MusicHomePin.KIND_COLLECTION -> {
            music.musicAccountRepository.init(app)
            musicBrowseSongs(pin.id)
        }
        else -> emptyList()
    }
}

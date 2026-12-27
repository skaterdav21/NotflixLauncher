package com.nuvio.tv.music

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.music.bitchord.data.YtMusicRepository
import com.music.bitchord.data.model.SearchFilter
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Plays what a Music link (docs/LINKS.md) or a spoken "play …" names. Each call opens Music when it is closed, and
 * returns false when nothing was found. Main thread.
 */
@OptIn(UnstableApi::class)
internal object MusicLinks {
    private const val TAG = "MusicLinks"
    private const val NAVIDROME = "navidrome:"
    private val YOUTUBE_VIDEO = Regex("[A-Za-z0-9_-]{11}")
    private val YOUTUBE_LIST = Regex("(VL)?(PL|OLAK5uy_|RD|UU|LL|LM|LRYR)[A-Za-z0-9_-]*")

    suspend fun playPlaylist(context: Context, id: String): Boolean = play(context) { playlist(it, id) }

    suspend fun playSong(context: Context, id: String): Boolean = play(context) { listOfNotNull(song(it, id)) }

    /** A playlist of that name, else the song a search finds first. With no [words], the music you last had on. */
    suspend fun playWords(context: Context, words: String): Boolean {
        if (words.isNotBlank()) return play(context) { playlistNamed(it, words).ifEmpty { listOfNotNull(searched(words)) } }
        val player = InAppMusic.open(context).musicPlayer.also { it.init(context) }
        if (player.state.value.song == null) return play(context) { music -> music.musicLibrary.recents.value.map { it.toSong() } }
        if (!player.isPlayingNow) player.toggle()
        return true
    }

    private suspend fun play(context: Context, find: suspend (MusicRuntime) -> List<Song>): Boolean = try {
        val music = InAppMusic.open(context)
        music.musicPlayer.init(context) // reads the library, the add-ons and the servers
        val songs = withContext(Dispatchers.IO) {
            music.musicAccountRepository.init(context)
            find(music)
        }
        if (songs.isNotEmpty()) InAppMusic.playQueue(context, songs, 0)
        songs.isNotEmpty()
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (e: Exception) {
        Log.w(TAG, "link failed", e)
        false
    }

    private suspend fun playlist(music: MusicRuntime, id: String): List<Song> {
        music.musicLibrary.playlists.value.firstOrNull { it.id == id }?.let { list -> return list.songs.map { it.toSong() } }
        if (id.startsWith(NAVIDROME)) {
            return music.musicNavidrome.playlist(id.removePrefix(NAVIDROME)).getOrNull()?.songs.orEmpty()
        }
        return playlistNamed(music, id).ifEmpty {
            if (!YOUTUBE_LIST.matches(id)) emptyList()
            else YtMusicRepository.allSongs(if (id.startsWith("VL")) id else "VL$id").getOrNull().orEmpty()
        }
    }

    /** The playlist called [name] (or, from an account or a server, with that id): yours in Library first. */
    private fun playlistNamed(music: MusicRuntime, name: String): List<Song> {
        bestNamed(name, music.musicLibrary.playlists.value) { it.name }?.let { list -> return list.songs.map { it.toSong() } }
        if (sameName(name, "liked songs") || sameName(name, "liked")) {
            music.musicLibrary.liked.value.takeIf { it.isNotEmpty() }?.let { liked -> return liked.map { it.toSong() } }
        }
        if (music.musicAccountRepository.isSignedIn()) {
            val lists = music.musicAccountRepository.library().getOrNull()?.playlists.orEmpty()
            (lists.firstOrNull { it.id == name } ?: bestNamed(name, lists) { it.title })
                ?.let { return music.musicAccountRepository.playlistSongs(it.id).getOrNull().orEmpty() }
        }
        val served = music.musicNavidrome.playlists().getOrNull().orEmpty()
        return (served.firstOrNull { it.id == name } ?: bestNamed(name, served) { it.name })
            ?.let { music.musicNavidrome.playlist(it.id).getOrNull()?.songs }.orEmpty()
    }

    private suspend fun song(music: MusicRuntime, id: String): Song? {
        val library = music.musicLibrary
        // One the library knows also keeps its picture and, for a file of yours, where it is.
        (library.liked.value.asSequence() + library.playlists.value.asSequence().flatMap { it.songs } + library.recents.value)
            .firstOrNull { it.videoId == id }?.let { return it.toSong() }
        if (id.startsWith(NAVIDROME)) return music.musicNavidrome.song(id.removePrefix(NAVIDROME)).getOrNull()
        if (id.startsWith(MusicEmbyStore.PREFIX)) return music.musicEmby.song(id.removePrefix(MusicEmbyStore.PREFIX)).getOrNull()
        if (YOUTUBE_VIDEO.matches(id)) YtMusicRepository.trackLinks(id).getOrNull()?.let { return it }
        return searched(id)
    }

    private suspend fun searched(words: String): Song? =
        YtMusicRepository.searchPage(words, SearchFilter.SONGS).getOrNull()?.rows
            ?.firstNotNullOfOrNull { (it as? SearchResult.Track)?.song ?: (it as? SearchResult.TopTrack)?.song }

    /** The one of [all] called [name], ignoring case, spaces and punctuation; else the first with [name] in it. */
    internal fun <T> bestNamed(name: String, all: List<T>, nameOf: (T) -> String): T? {
        val wanted = plain(name).ifEmpty { return all.firstOrNull { nameOf(it).trim() == name.trim() } }
        return all.firstOrNull { plain(nameOf(it)) == wanted } ?: all.firstOrNull { wanted in plain(nameOf(it)) }
    }

    private fun sameName(a: String, b: String) = plain(a) == plain(b)
    private fun plain(name: String) = name.lowercase().filter { it.isLetterOrDigit() }
}

/** Music's part of the app-wide search: your add-ons' songs, then YouTube Music. Empty when neither answers. */
internal suspend fun searchMusic(context: Context, query: String): List<SearchResult> = withContext(Dispatchers.IO) {
    val addons = async {
        withTimeoutOrNull(ADDON_SEARCH_MS) {
            runCatching {
                val registry = InAppMusic.open(context).musicAddonRegistry.also { it.init(context) }
                if (registry.configs.value.none { it.enabled }) emptyList() else registry.search(query)
            }.getOrNull()
        }.orEmpty().map { SearchResult.Track(it.track.toSong(it.config)) }
    }
    val found = YtMusicRepository.searchPage(query, SearchFilter.ALL).getOrNull()?.rows.orEmpty()
    addons.await() + found
}

private const val ADDON_SEARCH_MS = 6_000L

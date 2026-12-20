package com.nuvio.tv.livetv.home

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.music.MusicAccountRepository
import com.nuvio.tv.music.MusicCuratedMix
import com.nuvio.tv.music.MusicCuration
import com.nuvio.tv.music.MusicCurator
import com.nuvio.tv.music.MusicDownloads
import com.nuvio.tv.music.MusicFilters.isYouTubeTrack
import com.nuvio.tv.music.MusicLibrary
import com.nuvio.tv.music.MusicPlayer
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The Music rows Home can show. Each [Feed.source] is one row, read only while a row asks for it. */
object MusicHomeFeed {
    const val PLAYLISTS = "playlists"
    const val RECENT = "recent"
    const val LIKED = "liked"
    const val QUICK_PICKS = "quick_picks"
    const val DAILY_MIXES = "daily_mixes"
    const val ON_REPEAT = "on_repeat"
    const val FORGOTTEN = "forgotten"
    const val DISCOVER = "discover"
    const val DOWNLOADED = "downloaded"
    const val YT_MIXES = "yt_mixes"

    class Feed(val source: String, val icon: ImageVector, @StringRes val title: Int, @StringRes val hint: Int)

    /** In the order the "Add a row" list shows them. */
    val ALL = listOf(
        Feed(PLAYLISTS, Icons.Default.QueueMusic, R.string.home_rows_music_playlists_title, R.string.home_rows_pick_music_hint),
        Feed(RECENT, Icons.Default.History, R.string.home_rows_music_recent_title, R.string.home_rows_pick_music_recent_hint),
        Feed(LIKED, Icons.Default.Favorite, R.string.home_rows_music_liked_title, R.string.home_rows_pick_music_liked_hint),
        Feed(QUICK_PICKS, Icons.Default.Bolt, R.string.home_rows_music_quick_title, R.string.home_rows_pick_music_quick_hint),
        Feed(DAILY_MIXES, Icons.Default.Shuffle, R.string.home_rows_music_mixes_title, R.string.home_rows_pick_music_mixes_hint),
        Feed(ON_REPEAT, Icons.Default.Repeat, R.string.home_rows_music_repeat_title, R.string.home_rows_pick_music_repeat_hint),
        Feed(FORGOTTEN, Icons.Default.Restore, R.string.home_rows_music_forgotten_title, R.string.home_rows_pick_music_forgotten_hint),
        Feed(DISCOVER, Icons.Default.Explore, R.string.home_rows_music_discover_title, R.string.home_rows_pick_music_discover_hint),
        Feed(DOWNLOADED, Icons.Default.Download, R.string.home_rows_music_downloaded_title, R.string.home_rows_pick_music_downloaded_hint),
        Feed(YT_MIXES, Icons.Default.AutoAwesome, R.string.home_rows_music_ytmixes_title, R.string.home_rows_pick_music_ytmixes_hint)
    )

    private fun feed(source: String) = ALL.firstOrNull { it.source == source } ?: ALL.first()

    @StringRes fun titleRes(source: String): Int = feed(source).title
    @StringRes fun hintRes(source: String): Int = feed(source).hint
}

private const val ROW_LIMIT = 30

/** What a song or mix card plays: its card key, then the row's songs and where this card sits in them. */
private val queues = ConcurrentHashMap<String, Pair<List<Song>, Int>>()

/** One Music row's cards (square covers). Empty while there's nothing to show, so the row stays hidden. */
@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun musicRowCards(source: String): List<SavedCard> {
    val context = LocalContext.current.applicationContext
    val cards by produceState(emptyList<SavedCard>(), source) {
        if (source == MusicHomeFeed.DOWNLOADED) {
            // Downloads fill in as the store reads its index, so follow it instead of reading once.
            withContext(Dispatchers.Main) { MusicDownloads.init(context) }
            MusicDownloads.state.collect { state ->
                value = songCards(source, state.completed.map { it.song })
            }
        } else {
            value = withContext(Dispatchers.IO) { loadMusicCards(context, source) }
        }
    }
    return cards
}

private fun loadMusicCards(context: Context, source: String): List<SavedCard> {
    MusicLibrary.init(context)
    return when (source) {
        MusicHomeFeed.PLAYLISTS -> playlistCards(context)
        MusicHomeFeed.YT_MIXES -> ytMixCards(context)
        MusicHomeFeed.DAILY_MIXES -> mixCards(MusicCurator.loadCached(context)?.dailyMixes.orEmpty())
        else -> songCards(source, songsFor(context, source))
    }
}

/** The songs of a track row. Quick Picks to Discover Weekly come from the last picks Music worked out. */
private fun songsFor(context: Context, source: String): List<Song> {
    fun picks(read: (MusicCuration) -> List<Song>?): List<Song>? = MusicCurator.loadCached(context)?.let(read)
    val songs: List<Song>? = when (source) {
        MusicHomeFeed.RECENT -> MusicLibrary.recents.value.map { it.toSong() }
        MusicHomeFeed.LIKED -> MusicLibrary.liked.value.map { it.toSong() }
        MusicHomeFeed.QUICK_PICKS -> picks { it.quickPicks }
        MusicHomeFeed.ON_REPEAT -> picks { it.onRepeat }
        MusicHomeFeed.FORGOTTEN -> picks { it.forgotten }
        MusicHomeFeed.DISCOVER -> picks { it.discoverWeekly?.tracks }
        else -> null
    }
    return songs.orEmpty()
}

private fun art(song: Song): String? =
    song.thumbnailUrl?.takeIf { it.isNotBlank() }
        ?: "https://i.ytimg.com/vi/${song.videoId}/hqdefault.jpg".takeIf { song.isYouTubeTrack() }

private fun squareCard(id: String, name: String, art: String?, by: String?) = SavedCard(
    id = id,
    name = name,
    series = false,
    poster = art,
    wide = art,
    background = art,
    description = by,
    releaseInfo = by,
    shape = PosterShape.SQUARE
)

/** A card per song; OK on one plays the row from that song. */
private fun songCards(source: String, songs: List<Song>): List<SavedCard> {
    val list = songs.filter { it.videoId.isNotBlank() }.distinctBy { it.videoId }.take(ROW_LIMIT)
    return list.mapIndexed { index, song ->
        val key = "$source/${song.videoId}"
        queues[key] = list to index
        squareCard(SavedHomeIds.musicQueue(key), song.title, art(song), song.artist.ifBlank { null })
    }
}

/** A card per Daily Mix; OK plays the mix from its first song. */
private fun mixCards(mixes: List<MusicCuratedMix>): List<SavedCard> =
    mixes.filter { it.tracks.isNotEmpty() }.take(ROW_LIMIT).map { mix ->
        val key = "mix/${mix.id}"
        queues[key] = mix.tracks to 0
        squareCard(
            SavedHomeIds.musicQueue(key),
            mix.name,
            mix.tracks.firstNotNullOfOrNull { art(it) },
            mix.artists.take(3).joinToString(", ").ifBlank { null }
        )
    }

/** Your YouTube Music playlists. Empty when Music isn't signed in. */
private fun playlistCards(context: Context): List<SavedCard> {
    MusicAccountRepository.init(context)
    if (!MusicAccountRepository.isSignedIn()) return emptyList()
    return MusicAccountRepository.library().getOrNull()?.playlists.orEmpty().map { p ->
        squareCard(SavedHomeIds.musicPlaylist(p.id), p.title, p.thumbnailUrl, null)
    }
}

/** The mixes and playlists YouTube Music made for the account (its Music home), each opened as a queue. */
private fun ytMixCards(context: Context): List<SavedCard> {
    MusicAccountRepository.init(context)
    if (!MusicAccountRepository.isSignedIn()) return emptyList()
    return MusicAccountRepository.home().getOrNull().orEmpty()
        .flatMap { it.items }
        .filter { !it.browseId.isNullOrBlank() }
        .distinctBy { it.browseId }
        .take(ROW_LIMIT)
        .mapNotNull { item ->
            val key = item.browseId ?: return@mapNotNull null
            squareCard(SavedHomeIds.musicGroup(key), item.title, item.thumbnailUrl, item.subtitle.ifBlank { null })
        }
}

/** OK on a Music card: starts what it stands for in the background, so the Now Playing card shows it. */
internal fun playMusicCard(context: Context, scope: CoroutineScope, id: String) {
    scope.launch {
        val app = context.applicationContext
        val queued = SavedHomeIds.musicQueueOf(id)?.let { queues[it] }
        val (songs, start) = queued ?: withContext(Dispatchers.IO) {
            MusicAccountRepository.init(app)
            val playlist = SavedHomeIds.musicPlaylistOf(id)
            val group = SavedHomeIds.musicGroupOf(id)
            val loaded = when {
                playlist != null -> MusicAccountRepository.playlistSongs(playlist)
                group != null -> MusicAccountRepository.groupSongs(group)
                else -> null
            }
            loaded?.getOrNull().orEmpty() to 0
        }
        if (songs.isEmpty()) return@launch
        MusicPlayer.init(app)
        MusicPlayer.playQueue(songs, start)
    }
}

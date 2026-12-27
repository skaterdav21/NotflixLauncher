package com.nuvio.tv.livetv.home

import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.model.artworkAt
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.music.InAppMusic
import com.nuvio.tv.music.MusicBackdrop
import com.nuvio.tv.music.MusicCuratedMix
import com.nuvio.tv.music.MusicCuration
import com.nuvio.tv.music.MusicCurator
import com.nuvio.tv.music.MusicFilters.isYouTubeTrack
import com.nuvio.tv.music.MusicHomePin
import com.nuvio.tv.music.MusicHomePins
import com.nuvio.tv.music.MusicItemMenu
import com.nuvio.tv.music.MusicNoteTile
import com.nuvio.tv.music.MusicRuntime
import com.nuvio.tv.radio.RadioGlow
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
    /** Your Music: what's pinned in Music. */
    const val PINS = "pins"
    const val RADIO_FAVORITES = "radio:favorites"
    const val RADIO_RECENT = "radio:recent"
    const val RADIO_POPULAR = "radio:popular"
    /** One of your radio collections, by its id. */
    const val RADIO_COLLECTION = "radio:collection:"
    /** One playlist's songs: made in Music, or on the YouTube Music account, by its id. */
    const val PLAYLIST = "playlist:"
    const val ACCOUNT_PLAYLIST = "account:"
    /** [HomeLiveRow.sort] of a row in a random order. */
    const val SHUFFLED = "random"

    fun isRadio(source: String) = source.startsWith("radio:")
    /** A row of one playlist or collection, which carries that one's name ([HomeLiveRow.label]). */
    fun isNamed(source: String) = source.startsWith(RADIO_COLLECTION) || source.startsWith(PLAYLIST) || source.startsWith(ACCOUNT_PLAYLIST)

    class Feed(val source: String, val icon: ImageVector, @StringRes val title: Int, @StringRes val hint: Int)

    /** In the order the "Add a row" list shows them. */
    val ALL = listOf(
        Feed(PINS, Icons.Default.PushPin, R.string.home_rows_music_pins_title, R.string.home_rows_pick_music_pins_hint),
        Feed(PLAYLISTS, Icons.Default.QueueMusic, R.string.home_rows_music_playlists_title, R.string.home_rows_pick_music_hint),
        Feed(RECENT, Icons.Default.History, R.string.home_rows_music_recent_title, R.string.home_rows_pick_music_recent_hint),
        Feed(LIKED, Icons.Default.Favorite, R.string.home_rows_music_liked_title, R.string.home_rows_pick_music_liked_hint),
        Feed(QUICK_PICKS, Icons.Default.Bolt, R.string.home_rows_music_quick_title, R.string.home_rows_pick_music_quick_hint),
        Feed(DAILY_MIXES, Icons.Default.Shuffle, R.string.home_rows_music_mixes_title, R.string.home_rows_pick_music_mixes_hint),
        Feed(ON_REPEAT, Icons.Default.Repeat, R.string.home_rows_music_repeat_title, R.string.home_rows_pick_music_repeat_hint),
        Feed(FORGOTTEN, Icons.Default.Restore, R.string.home_rows_music_forgotten_title, R.string.home_rows_pick_music_forgotten_hint),
        Feed(DISCOVER, Icons.Default.Explore, R.string.home_rows_music_discover_title, R.string.home_rows_pick_music_discover_hint),
        Feed(DOWNLOADED, Icons.Default.Download, R.string.home_rows_music_downloaded_title, R.string.home_rows_pick_music_downloaded_hint),
        Feed(YT_MIXES, Icons.Default.AutoAwesome, R.string.home_rows_music_ytmixes_title, R.string.home_rows_pick_music_ytmixes_hint),
        Feed(RADIO_FAVORITES, Icons.Default.Radio, R.string.home_rows_radio_favorites_title, R.string.home_rows_pick_radio_favorites_hint),
        Feed(RADIO_RECENT, Icons.Default.Radio, R.string.home_rows_radio_recent_title, R.string.home_rows_pick_radio_recent_hint),
        Feed(RADIO_POPULAR, Icons.Default.Radio, R.string.home_rows_radio_popular_title, R.string.home_rows_pick_radio_popular_hint)
    )

    private fun feed(source: String) = ALL.firstOrNull { it.source == source } ?: ALL.first()

    fun title(context: Context, row: HomeLiveRow): String =
        if (isNamed(row.source)) row.label.ifBlank { context.getString(R.string.music_screen_playlist) }
        else context.getString(feed(row.source).title)

    @StringRes fun hintRes(source: String): Int = when {
        source.startsWith(RADIO_COLLECTION) -> R.string.home_rows_pick_radio_collection_hint
        isNamed(source) -> R.string.home_rows_pick_music_playlist_hint
        else -> feed(source).hint
    }
}

private const val ROW_LIMIT = 30

/** A shuffled row keeps one order until the app starts again, so it doesn't change under you. */
private val shuffleSeed = System.nanoTime()
private fun orderOf(source: String) = kotlin.random.Random(shuffleSeed + source.hashCode())

/** What OK on a card plays, and the menu hold OK opens (null: Music itself). */
internal class MusicCardActions(val play: () -> Unit, val hold: (() -> Unit)?)

/** Each song, mix, pin and station card's actions, by its card key, as last shown. */
private val actions = ConcurrentHashMap<String, MusicCardActions>()

/** A card with its own actions ([SavedHomeIds.musicQueue]). */
internal fun actionCard(
    context: Context, key: String, name: String, art: String?, by: String?, background: String? = null, does: MusicCardActions
): SavedCard {
    actions[key] = does
    return squareCard(context, SavedHomeIds.musicQueue(key), name, art, by, background)
}

/** One Music row's cards (square covers). Empty while there's nothing to show, so the row stays hidden. */
@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun musicRowCards(source: String, shuffled: Boolean = false): List<SavedCard> {
    val context = LocalContext.current.applicationContext
    val cards by produceState(emptyList<SavedCard>(), source, shuffled) {
        // Music can fail to open (its files are encrypted with a key some devices lose): no row then, not a crash.
        try {
            suspend fun show(list: List<SavedCard>) {
                value = list
                value = withArtists(context, list) { value = it }
            }
            fun songs(list: List<Song>) = songCards(context, source, if (shuffled) list.shuffled(orderOf(source)) else list, shuffled)
            when {
                // Pins need nothing from the library until one is played.
                source == MusicHomeFeed.PINS -> {
                    withContext(Dispatchers.IO) { MusicHomePins.init(context); RadioGlow.init(context) }
                    MusicHomePins.pins.collectLatest { pins -> show(pinCards(context, if (shuffled) pins.shuffled(orderOf(source)) else pins)) }
                }
                source == MusicHomeFeed.DOWNLOADED -> {
                    // Downloads fill in as the store reads its index, so follow it instead of reading once.
                    val downloads = InAppMusic.open(context).musicDownloads
                    withContext(Dispatchers.Main) { downloads.init(context) }
                    downloads.state.map { state -> state.completed.map { it.song } }.distinctUntilChanged().collectLatest { show(songs(it)) }
                }
                source.startsWith(MusicHomeFeed.PLAYLIST) -> {
                    val library = InAppMusic.open(context).musicLibrary
                    withContext(Dispatchers.IO) { library.init(context) }
                    val id = source.removePrefix(MusicHomeFeed.PLAYLIST)
                    library.playlists.map { all -> all.firstOrNull { it.id == id }?.songs.orEmpty() }.distinctUntilChanged()
                        .collectLatest { list -> show(songs(list.map { it.toSong() })) }
                }
                else -> {
                    val music = InAppMusic.open(context)
                    show(withContext(Dispatchers.IO) { MusicRowReader(context, music, shuffled).cards(source) })
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            Log.w("HomeMusicRows", "couldn't load $source", e)
        }
    }
    return cards
}

/**
 * [cards] with their artist's picture behind them (the cover's where the artist has none), handed to [onMore] as each
 * arrives, so a long row doesn't wait for all of them.
 */
private suspend fun withArtists(context: Context, cards: List<SavedCard>, onMore: (List<SavedCard>) -> Unit): List<SavedCard> {
    var list = cards
    cards.forEachIndexed { i, card ->
        if (card.background != null) return@forEachIndexed
        val picture = runCatching { MusicBackdrop.artistPicture(context, card.artistId) }.getOrNull()
        val behind = MusicBackdrop.of(context, picture) ?: MusicBackdrop.of(context, card.poster) ?: return@forEachIndexed
        list = list.toMutableList().also { it[i] = card.copy(background = behind) }
        onMore(list)
    }
    return list
}

private fun art(song: Song): String? =
    song.artworkAt(COVER_PX)?.takeIf { it.isNotBlank() }
        ?: "https://i.ytimg.com/vi/${song.videoId}/hqdefault.jpg".takeIf { song.isYouTubeTrack() }

/** Covers come tiny (60 to 120 pixels) unless a sharp one is asked for. */
private const val COVER_PX = 544

/** A square card; a music note in the name's own colour stands in for a missing or broken [art]. */
private fun squareCard(context: Context, id: String, name: String, art: String?, by: String?, background: String? = null): SavedCard {
    val note = MusicNoteTile.uri(context, name)
    val picture = art?.takeIf { it.isNotBlank() && !MusicNoteTile.isTile(it) } ?: note
    return SavedCard(
        id = id,
        name = name,
        series = false,
        poster = picture,
        fallbackPoster = note,
        wide = picture,
        background = background,
        description = by,
        releaseInfo = by,
        shape = PosterShape.SQUARE
    )
}

/** A card per song; OK on one plays the row from that song. */
private fun songCards(context: Context, source: String, songs: List<Song>, shuffled: Boolean = false): List<SavedCard> {
    val list = songs.filter { it.videoId.isNotBlank() }.distinctBy { it.videoId }
    return list.take(ROW_LIMIT).mapIndexed { index, song ->
        val play = { playSongs(context, list, index) }
        actionCard(
            context, "$source${if (shuffled) "*" else ""}/${song.videoId}", song.title, art(song), song.artist.ifBlank { null },
            does = MusicCardActions(play) { MusicItemMenu.openSong(song, fromHome = true, play = play) }
        ).copy(artistId = song.artistId)
    }
}

private fun pinCards(context: Context, pins: List<MusicHomePin>): List<SavedCard> = pins.map { pin ->
    val play = { MusicHomePins.play(context, pin) }
    actionCard(
        context, "pin/${pin.key}", pin.title, pin.imageUrl.artworkAt(COVER_PX), pin.subtitle.ifBlank { null },
        // A station has no artist: the glow in its logo's colour, once Radio has made it.
        background = pin.station?.let { RadioGlow.glows.value[it.id] ?: RadioGlow.glowForTile(it.name) },
        does = MusicCardActions(play) { MusicItemMenu.openPin(pin, fromHome = true, play = play) }
    ).copy(artistId = if (pin.kind == MusicHomePin.KIND_ARTIST) pin.id else pin.song?.artistId)
}

private val playScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

private fun playSongs(context: Context, songs: List<Song>, start: Int) {
    playScope.launch { runCatching { InAppMusic.playQueue(context, songs, start) }.onFailure { Log.w("HomeMusicRows", "couldn't play", it) } }
}

/** A card per Daily Mix; OK plays the mix from its first song. */
private fun mixCards(context: Context, mixes: List<MusicCuratedMix>): List<SavedCard> =
    mixes.filter { it.tracks.isNotEmpty() }.take(ROW_LIMIT).map { mix ->
        actionCard(
            context, "mix/${mix.id}",
            com.nuvio.tv.core.util.KnownText.of(context, mix.name),
            mix.tracks.firstNotNullOfOrNull { art(it) },
            mix.artists.take(3).joinToString(", ").ifBlank { null },
            does = MusicCardActions({ playSongs(context, mix.tracks, 0) }, null)
        ).copy(artistId = mix.tracks.firstNotNullOfOrNull { it.artistId })
    }

/** Reads the rows from [music]. Blocking: use it off the main thread. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class MusicRowReader(private val context: Context, private val music: MusicRuntime, private val shuffled: Boolean) {
    fun cards(source: String): List<SavedCard> {
        music.musicLibrary.init(context)
        return when (source) {
            MusicHomeFeed.PLAYLISTS -> playlistCards()
            MusicHomeFeed.YT_MIXES -> ytMixCards()
            MusicHomeFeed.DAILY_MIXES -> mixCards(context, MusicCurator.loadCached(context)?.dailyMixes.orEmpty())
            else -> songCards(context, source, songsFor(source).let { if (shuffled) it.shuffled(orderOf(source)) else it }, shuffled)
        }
    }

    /** The songs of a track row. Quick Picks to Discover Weekly come from the last picks Music worked out. */
    private fun songsFor(source: String): List<Song> {
        if (source.startsWith(MusicHomeFeed.ACCOUNT_PLAYLIST)) return accountSongs(source.removePrefix(MusicHomeFeed.ACCOUNT_PLAYLIST))
        fun picks(read: (MusicCuration) -> List<Song>?): List<Song>? = MusicCurator.loadCached(context)?.let(read)
        val songs: List<Song>? = when (source) {
            MusicHomeFeed.RECENT -> music.musicLibrary.recents.value.map { it.toSong() }
            MusicHomeFeed.LIKED -> likedSongs()
            MusicHomeFeed.QUICK_PICKS -> picks { it.quickPicks }
            MusicHomeFeed.ON_REPEAT -> picks { it.onRepeat }
            MusicHomeFeed.FORGOTTEN -> picks { it.forgotten }
            MusicHomeFeed.DISCOVER -> picks { it.discoverWeekly?.tracks }
            else -> null
        }
        return songs.orEmpty()
    }

    /**
     * Liked Songs, as Music's Library shows them: the songs liked in the app, then the YouTube Music account's Liked
     * Music when signed in. Only the app's were read before, so an account full of likes showed an empty row.
     */
    private fun likedSongs(): List<Song> {
        val local = music.musicLibrary.liked.value.map { it.toSong() }
        music.musicAccountRepository.init(context)
        if (!music.musicAccountRepository.isSignedIn()) return local
        val account = music.musicAccountRepository.library().getOrNull()?.liked.orEmpty()
        return (local + account).distinctBy { it.videoId }
    }

    private fun accountSongs(playlistId: String): List<Song> {
        val account = music.musicAccountRepository
        account.init(context)
        if (!account.isSignedIn()) return emptyList()
        return account.playlistSongs(playlistId).getOrNull().orEmpty().ifEmpty {
            // A private playlist may only open once the account's playlists have been listed.
            account.playlists()
            account.playlistSongs(playlistId).getOrNull().orEmpty()
        }
    }

    /** Your YouTube Music playlists. Empty when Music isn't signed in. */
    private fun playlistCards(): List<SavedCard> {
        music.musicAccountRepository.init(context)
        if (!music.musicAccountRepository.isSignedIn()) return emptyList()
        return music.musicAccountRepository.playlists().getOrNull().orEmpty().map { p ->
            squareCard(context, SavedHomeIds.musicPlaylist(p.id), p.title, p.thumbnailUrl.artworkAt(COVER_PX), null)
        }
    }

    /** The mixes and playlists YouTube Music made for the account (its Music home), each opened as a queue. */
    private fun ytMixCards(): List<SavedCard> {
        music.musicAccountRepository.init(context)
        if (!music.musicAccountRepository.isSignedIn()) return emptyList()
        return music.musicAccountRepository.home().getOrNull().orEmpty()
            .flatMap { it.items }
            .filter { !it.browseId.isNullOrBlank() }
            .distinctBy { it.browseId }
            .take(ROW_LIMIT)
            .mapNotNull { item ->
                val key = item.browseId ?: return@mapNotNull null
                squareCard(context, SavedHomeIds.musicGroup(key), item.title, item.thumbnailUrl.artworkAt(COVER_PX), item.subtitle.ifBlank { null })
            }
    }
}

/** OK on a Music card: starts what it stands for in the background, so the Now Playing card shows it. */
internal fun playMusicCard(context: Context, scope: CoroutineScope, id: String) {
    SavedHomeIds.musicQueueOf(id)?.let { key -> actions[key]?.play?.invoke(); return }
    scope.launch {
        val app = context.applicationContext
        val account = InAppMusic.open(app).musicAccountRepository
        val songs = withContext(Dispatchers.IO) {
            account.init(app)
            val playlist = SavedHomeIds.musicPlaylistOf(id)
            val group = SavedHomeIds.musicGroupOf(id)
            val loaded = when {
                playlist != null -> account.playlistSongs(playlist)
                group != null -> account.groupSongs(group)
                else -> null
            }
            loaded?.getOrNull().orEmpty()
        }
        if (songs.isEmpty()) {
            // Nothing came back (no connection, or an emptied playlist): say so rather than do nothing.
            com.nuvio.tv.livetv.record.LiveTvNotice.show(app.withAppLocale().getString(R.string.music_err_track_play))
            return@launch
        }
        InAppMusic.playQueue(app, songs, 0)
    }
}

/** Hold OK on a Music card: its song's, station's or pin's menu; false when it has none. */
internal fun holdMusicCard(id: String): Boolean {
    val hold = SavedHomeIds.musicQueueOf(id)?.let { actions[it]?.hold } ?: return false
    hold()
    return true
}

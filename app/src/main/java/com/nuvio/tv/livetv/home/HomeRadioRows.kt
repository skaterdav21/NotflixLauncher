package com.nuvio.tv.livetv.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.music.InAppMusic
import com.nuvio.tv.music.MusicBackdrop
import com.nuvio.tv.music.MusicItemMenu
import com.nuvio.tv.radio.RadioBrowserApi
import com.nuvio.tv.radio.RadioCollections
import com.nuvio.tv.radio.RadioGlow
import com.nuvio.tv.radio.RadioLibrary
import com.nuvio.tv.radio.RadioLogos
import com.nuvio.tv.radio.RadioOnAirArt
import com.nuvio.tv.radio.RadioPlayback
import com.nuvio.tv.radio.RadioSongLike
import com.nuvio.tv.radio.RadioStation
import com.nuvio.tv.radio.prepareRadio
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** What the station playing has on air: its text, then the song and its artist's picture once they are found. */
private class OnAirNow(val stationId: String, val text: String, val song: String? = null, val backdrop: String? = null)

/** One radio row's stations ([MusicHomeFeed.RADIO_FAVORITES] and the others). */
@Composable
private fun radioRowStations(source: String): List<RadioStation> {
    val favorites by RadioLibrary.favorites.collectAsStateWithLifecycle()
    val recents by RadioLibrary.recents.collectAsStateWithLifecycle()
    val collections by RadioCollections.all.collectAsStateWithLifecycle()
    val country by RadioLibrary.homeCountry.collectAsStateWithLifecycle()
    val popular by produceState(emptyList<RadioStation>(), source, country) {
        if (source == MusicHomeFeed.RADIO_POPULAR) value = runCatching { RadioBrowserApi.popular(country) }.getOrDefault(emptyList())
    }
    return when (source) {
        MusicHomeFeed.RADIO_RECENT -> recents
        MusicHomeFeed.RADIO_POPULAR -> popular
        MusicHomeFeed.RADIO_FAVORITES -> favorites
        else -> collections.firstOrNull { it.id == source.removePrefix(MusicHomeFeed.RADIO_COLLECTION) }?.stations.orEmpty()
    }
}

/**
 * A radio row's cards: each station's logo with a glow in its colour behind it. The station playing says what's on air,
 * with that artist's picture behind it. OK plays a station with the rest of the row as its queue.
 */
@Composable
internal fun radioRowCards(source: String): List<SavedCard> {
    val context = LocalContext.current.applicationContext
    remember(context) { prepareRadio(context); RadioGlow.init(context) }
    val stations = radioRowStations(source)
    val logos by RadioLogos.found.collectAsStateWithLifecycle()
    val glows by RadioGlow.glows.collectAsStateWithLifecycle()
    LaunchedEffect(stations) {
        RadioLogos.prefetch(stations)
        RadioGlow.prefetch(stations) { RadioLogos.logoFor(it) }
    }
    val playing by remember { InAppMusic.state.map { it.song?.videoId }.distinctUntilChanged() }.collectAsStateWithLifecycle(null)
    val onAir by RadioSongLike.onAir.collectAsStateWithLifecycle()
    val heard = onAir?.takeIf { it.songId == playing }
    val live by produceState<OnAirNow?>(null, heard) {
        value = heard?.let { OnAirNow(it.songId, it.text) }
        if (heard == null) return@produceState
        val art = RadioOnAirArt.lookup(heard.text) ?: return@produceState
        value = OnAirNow(
            heard.songId, heard.text,
            song = listOf(art.artist, art.title).filter(String::isNotBlank).joinToString(" \u2013 "),
            backdrop = MusicBackdrop.of(context, art.backdrop)
        )
    }
    return remember(stations, logos, glows, live) {
        val texts = context.withAppLocale()
        stations.mapIndexed { index, station ->
            val now = live?.takeIf { it.stationId == RadioStation.ID_PREFIX + station.id }
            val play = { RadioPlayback.play(context, stations, index) }
            actionCard(
                context, "$source/${station.id}", station.name, RadioLogos.logoFor(station, logos), station.place.ifBlank { null },
                background = now?.backdrop ?: glows[station.id],
                does = MusicCardActions(play) { MusicItemMenu.openStation(station, fromHome = true, play = play) }
            ).copy(
                // The country and genres are the line above; this one is for the song on air.
                description = now?.let { texts.getString(R.string.radio_on_air, it.song ?: it.text) },
                genres = station.tags.take(3)
            )
        }
    }
}

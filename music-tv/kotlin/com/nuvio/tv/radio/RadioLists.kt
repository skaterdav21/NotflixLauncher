package com.nuvio.tv.radio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.music.bitchord.data.model.BrowseType
import com.nuvio.tv.R
import com.nuvio.tv.music.MusicBrowseRow
import com.nuvio.tv.music.MusicItemMenu
import com.nuvio.tv.music.MusicSectionHeader

/** How many stations Music's search lists under Radio Stations in All, and with the Radio Stations filter. */
internal const val RADIO_SEARCH_SHOWN = 5
internal const val RADIO_SEARCH_SHOWN_ALL = 60

/** Up to [limit] radio stations whose name matches [query], looked up while [active]. */
@Composable
internal fun rememberRadioSearch(query: String, active: Boolean, limit: Int): List<RadioStation> {
    val context = LocalContext.current
    remember(context) { prepareRadio(context) }
    val hits by produceState(emptyList<RadioStation>(), query, active, limit) {
        val text = query.trim()
        value = if (!active || text.length < 2) emptyList()
        else runCatching { RadioBrowserApi.search(text).take(limit) }.getOrDefault(emptyList())
    }
    return hits
}

/**
 * A list of stations under a header (the Radio tab's A to Z list). OK plays a station and the others become its queue.
 * Logos are looked up only for rows that show.
 */
internal fun LazyListScope.radioStationList(
    keyPrefix: String,
    title: @Composable () -> String,
    stations: List<RadioStation>,
    onPlayed: () -> Unit
) {
    if (stations.isEmpty()) return
    item(key = "$keyPrefix-header") { MusicSectionHeader(title = title()) }
    itemsIndexed(stations, key = { _, s -> "$keyPrefix-${s.id}" }) { index, station ->
        Box(Modifier.padding(horizontal = 26.dp)) { RadioStationRow(stations, index, onPlayed) }
    }
}

/** One station of a list: OK plays it with the others as its queue, hold OK opens its menu. */
@Composable
internal fun RadioStationRow(stations: List<RadioStation>, index: Int, onPlayed: () -> Unit) {
    val station = stations[index]
    val context = LocalContext.current
    val logos by RadioLogos.found.collectAsState()
    LaunchedEffect(station.id) { RadioLogos.prefetch(listOf(station)) }
    val play = {
        RadioPlayback.play(context, stations, index)
        onPlayed()
    }
    MusicBrowseRow(
        title = station.name,
        subtitle = station.subtitle,
        thumbnailUrl = RadioLogos.logoFor(station, logos),
        type = BrowseType.OTHER,
        onClick = play,
        onHold = { MusicItemMenu.openStation(station, play = play) }
    )
}

/**
 * The Radio Stations row on Music's main page: your favorite stations, then the ones you played lately. With neither
 * yet there is no row (the Radio tab has the popular ones).
 */
@Composable
internal fun RadioMusicHomeRow(onPlayed: () -> Unit) {
    val context = LocalContext.current
    remember(context) { prepareRadio(context) }
    val favorites by RadioLibrary.favorites.collectAsState()
    val recents by RadioLibrary.recents.collectAsState()
    val logos by RadioLogos.found.collectAsState()
    val stations = remember(favorites, recents) { (favorites + recents).distinctBy { it.id } }
    if (stations.isEmpty()) return
    LaunchedEffect(stations) { RadioLogos.prefetch(stations) }
    RadioShelf(stringResource(R.string.radio_music_home_row), stations, logos, onPlayed)
}

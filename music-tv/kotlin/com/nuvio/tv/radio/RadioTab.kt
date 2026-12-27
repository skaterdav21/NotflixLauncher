package com.nuvio.tv.radio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.music.bitchord.data.model.HomeShelf
import com.music.bitchord.data.model.ShelfItem
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.MuiItem
import com.nuvio.tv.livetv.mui.MuiMenu
import com.nuvio.tv.music.InAppMusic
import com.nuvio.tv.music.MusicEmptyState
import com.nuvio.tv.music.MusicItemMenu
import com.nuvio.tv.music.MusicLoading
import com.nuvio.tv.music.MusicSectionHeader
import com.nuvio.tv.music.MusicShelfRow
import com.nuvio.tv.music.MusicSubTab
import com.nuvio.tv.ui.components.listTopFade
import com.nuvio.tv.ui.components.rowEdgeFade
import java.util.Locale

/** One row of stations on the Radio tab. */
private class RadioRow(val key: String, val title: String, val stations: List<RadioStation>)

/**
 * The Radio tab inside Music: your country, its genres, your favorites, collections and recently played, and the most
 * played stations near you and worldwide, then the stations of your country A to Z. Picking a station plays it, opens
 * Now Playing ([onPlayed]), and the rest of its row or list becomes the queue (Next and Previous change station).
 */
@Composable
internal fun RadioTab(modifier: Modifier = Modifier, onPlayed: () -> Unit = {}) {
    val context = LocalContext.current
    remember(context) { prepareRadio(context) }
    LaunchedEffect(Unit) { RadioLibrary.openStandardCountry() }
    val logos by RadioLogos.found.collectAsState()
    val favorites by RadioLibrary.favorites.collectAsState()
    val collections by RadioCollections.all.collectAsState()
    val recents by RadioLibrary.recents.collectAsState()
    val playback by InAppMusic.state.collectAsState()
    val countryCode by RadioLibrary.country.collectAsState()

    var genres by remember { mutableStateOf<List<RadioCategory>>(emptyList()) }
    var genre by remember { mutableStateOf<RadioCategory?>(null) }
    var genreStations by remember { mutableStateOf<List<RadioStation>>(emptyList()) }
    var countries by remember { mutableStateOf<List<RadioCategory>>(emptyList()) }
    var pickingCountry by remember { mutableStateOf(false) }
    var nearYou by remember { mutableStateOf<List<RadioStation>>(emptyList()) }
    var aToZ by remember { mutableStateOf<List<RadioStation>>(emptyList()) }
    var worldwide by remember { mutableStateOf<List<RadioStation>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        failed = runCatching {
            worldwide = RadioBrowserApi.popular()
            countries = RadioBrowserApi.topCountries(limit = 250)
        }.isFailure
        loading = false
    }
    LaunchedEffect(countryCode) {
        genre = null
        nearYou = if (countryCode.isBlank()) emptyList()
        else runCatching { RadioBrowserApi.popular(countryCode) }.getOrDefault(emptyList())
        // The genres are the country's own: the commonest tags among its stations.
        val all = if (countryCode.isBlank()) emptyList()
        else runCatching { RadioBrowserApi.allInCountry(countryCode) }.getOrDefault(emptyList())
        genres = countryGenres(all)
        // One entry per name (the most liked, as the list comes most liked first), A to Z.
        aToZ = all.distinctBy { it.name.trim().lowercase() }.sortedBy { it.name.trim().lowercase() }
    }
    LaunchedEffect(genre, countryCode) {
        val picked = genre
        genreStations = emptyList()
        if (picked != null) genreStations = runCatching { RadioBrowserApi.byTag(picked.key, countryCode) }.getOrDefault(emptyList())
    }

    val rows = buildList {
        genre?.let { add(RadioRow("genre", it.name, genreStations)) }
        add(RadioRow("favorites", stringResource(R.string.radio_row_favorites), favorites))
        collections.forEach { add(RadioRow("collection-${it.id}", it.name, it.stations)) }
        add(RadioRow("recents", stringResource(R.string.radio_row_recent), recents))
        add(RadioRow("near", stringResource(R.string.radio_row_popular_in, RadioLibrary.countryName(countryCode)), nearYou))
        add(RadioRow("world", stringResource(R.string.radio_row_popular_worldwide), worldwide))
    }.filter { it.stations.isNotEmpty() }

    val playingId = playback.song?.takeIf { RadioStation.isRadio(it) }?.videoId?.removePrefix(RadioStation.ID_PREFIX)
    val playing = playingId?.let { id -> RadioLibrary.find(id) ?: rows.flatMap { it.stations }.firstOrNull { it.id == id } }

    if (pickingCountry) RadioCountryPicker(countries, countryCode, onPick = RadioLibrary::setCountry, onClose = { pickingCountry = false })

    val listState = rememberLazyListState()
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().listTopFade(listState),
        contentPadding = PaddingValues(top = 22.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        item(key = "radio-actions") {
            RadioActionBar(
                countryCode = countryCode,
                playing = playing,
                onPickCountry = { pickingCountry = true }
            )
        }
        if (genres.isNotEmpty()) item(key = "radio-genres") {
            Column {
                MusicSectionHeader(title = stringResource(R.string.radio_genres))
                val genreRow = rememberLazyListState()
                LazyRow(
                    state = genreRow,
                    modifier = Modifier.rowEdgeFade(genreRow, 26.dp),
                    // Room at the ends and above for the highlighted genre, which is drawn bigger.
                    contentPadding = PaddingValues(horizontal = 26.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(genres, key = { it.key }) { tag ->
                        MusicSubTab(tag.name, selected = tag.key == genre?.key, onClick = { genre = if (tag.key == genre?.key) null else tag })
                    }
                }
            }
        }
        items(rows, key = { it.key }) { row ->
            LaunchedEffect(row.stations) { RadioLogos.prefetch(row.stations) }
            RadioShelf(row.title, row.stations, logos, onPlayed)
        }
        radioStationList(
            keyPrefix = "radio-a-z",
            title = { stringResource(R.string.radio_row_a_to_z, RadioLibrary.countryName(countryCode)) },
            stations = aToZ,
            onPlayed = onPlayed
        )
        if (rows.isEmpty()) item(key = "radio-state") {
            if (loading) MusicLoading(Modifier.fillMaxWidth().padding(top = 60.dp))
            else MusicEmptyState(
                title = stringResource(if (failed) R.string.radio_offline_title else R.string.radio_empty_title),
                message = stringResource(if (failed) R.string.radio_offline_message else R.string.radio_empty_message),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** A row of stations as Music draws its rows: OK plays one with the rest as its queue, hold OK opens its menu. */
@Composable
internal fun RadioShelf(title: String, stations: List<RadioStation>, logos: Map<String, String>, onPlayed: () -> Unit) {
    val context = LocalContext.current
    MusicShelfRow(
        shelf = HomeShelf(title = title, items = stations.map { it.toShelfItem(RadioLogos.logoFor(it, logos)) }),
        onItemClick = { _, index ->
            RadioPlayback.play(context, stations, index)
            onPlayed()
        },
        onItemHold = { _, index ->
            stations.getOrNull(index)?.let { station ->
                MusicItemMenu.openStation(station) {
                    RadioPlayback.play(context, stations, index)
                    onPlayed()
                }
            }
        }
    )
}

/** Everything the radio pages and rows read, for the profile in use. */
internal fun prepareRadio(context: android.content.Context) {
    RadioLibrary.init(context)
    RadioCollections.init(context)
    RadioLogos.init(context)
}

internal fun RadioStation.toShelfItem(logo: String) = ShelfItem(
    title = name,
    subtitle = subtitle,
    thumbnailUrl = logo,
    videoId = RadioStation.ID_PREFIX + id,
    browseId = null
)

/** The countries with stations, with their flags: the one in use, then ones picked before, then the rest A to Z. */
@Composable
internal fun RadioCountryPicker(
    countries: List<RadioCategory>,
    current: String?,
    onPick: (String) -> Unit,
    onClose: () -> Unit,
    /** A row in front of the countries (Settings: no standard country). */
    first: MuiItem? = null
) {
    val picked by RadioLibrary.pickedCountries.collectAsState()
    val codes = remember(countries, current, picked) {
        val known = countries.map { it.key }.distinct()
        val lead = (listOfNotNull(current?.takeIf { it.isNotBlank() }) + picked).distinct()
        lead + known.filterNot { it in lead }.sortedBy { RadioLibrary.countryName(it).lowercase() }
    }
    MuiMenu(
        title = stringResource(R.string.radio_country_pick_title),
        items = listOfNotNull(first) + codes.map { code ->
            MuiItem(RadioLibrary.countryName(code), flag = code.lowercase(), selected = code == current) { onPick(code); onClose() }
        },
        onClose = onClose
    )
}

/** Radio Browser tags that name a country or region ("usa", "western-europe"), kept out of Genres. */
private val PLACE_WORDS: Set<String> by lazy {
    val names = Locale.getISOCountries().flatMap { code -> listOf(Locale("", code).getDisplayCountry(Locale.ENGLISH), code) }
    (names + listOf(
        "usa", "us", "uk", "america", "europe", "asia", "africa", "oceania", "latin america", "latino",
        "north america", "south america", "central america", "western europe", "eastern europe",
        "northern europe", "southern europe", "middle east", "caribbean", "scandinavia", "england",
        "scotland", "wales", "deutschland", "espana", "españa", "italia", "nederland", "france", "brasil"
    )).map { it.lowercase() }.toSet()
}

private fun isPlaceTag(tag: String): Boolean = tag.lowercase().replace('-', ' ').replace('_', ' ').trim() in PLACE_WORDS

/** The commonest genres among [stations], countries and regions left out. */
internal fun countryGenres(stations: List<RadioStation>): List<RadioCategory> =
    stations.flatMap { it.tags.map(String::lowercase).distinct() }
        .filterNot(::isPlaceTag)
        .groupingBy { it }.eachCount()
        .entries.sortedByDescending { it.value }
        .take(24)
        .map { (tag, count) -> RadioCategory(key = tag, name = tag.replaceFirstChar { it.uppercase() }, stationCount = count) }

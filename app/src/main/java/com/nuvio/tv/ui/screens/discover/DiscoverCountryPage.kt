package com.nuvio.tv.ui.screens.discover

import com.nuvio.tv.ui.components.NuvioChoiceMenu
import com.nuvio.tv.ui.components.NuvioChoice
import android.content.Context
import android.text.format.DateFormat
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Public
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.core.discover.DiscoverCountryRow
import com.nuvio.tv.core.discover.DiscoverCountryShelfSource
import com.nuvio.tv.core.discover.DiscoverCountryTitle
import com.nuvio.tv.core.discover.DiscoverPickDetail
import com.nuvio.tv.core.discover.DiscoverPicksFinder
import com.nuvio.tv.core.discover.discoverBoxRegion
import com.nuvio.tv.core.discover.discoverCountryChoices
import com.nuvio.tv.core.discover.discoverCountryNextRows
import com.nuvio.tv.core.discover.discoverRegionName
import com.nuvio.tv.data.local.DiscoverStore
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val COUNTRY_TILE_PREFIX = "country_tile_"
private const val COUNTRY_TAB_PREFIX = "country_tab_"
private const val COUNTRY_FOCUS_CHANGE = "country_change"
private const val COUNTRY_FOCUS_TRIES = 8
private const val COUNTRY_HERO_SETTLE_MS = 250L

data class DiscoverCountryState(
    val country: String = "",
    val on: Boolean = false,
    /** The country the Android TV is set to, which the page follows until another is chosen. */
    val box: String? = null,
    val loading: Boolean = true,
    val rows: Map<DiscoverCountryRow, List<DiscoverCountryTitle>> = emptyMap(),
    val tab: DiscoverCountryRow = DiscoverCountryRow.TOP,
    val focused: String? = null,
    val details: Map<String, DiscoverPickDetail> = emptyMap(),
    val logos: Map<String, String?> = emptyMap()
) {
    val tabs: List<DiscoverCountryRow> get() = DiscoverCountryRow.entries.filter { rows[it].orEmpty().isNotEmpty() }
    val shownTab: DiscoverCountryRow? get() = tab.takeIf { it in tabs } ?: tabs.firstOrNull()
    val titles: List<DiscoverCountryTitle> get() = shownTab?.let { rows[it] }.orEmpty()
    val focusedTitle: DiscoverCountryTitle? get() = titles.firstOrNull { it.pick.key == focused } ?: titles.firstOrNull()
}

@HiltViewModel
class DiscoverCountryViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val source: DiscoverCountryShelfSource,
    private val finder: DiscoverPicksFinder,
    private val store: DiscoverStore
) : ViewModel() {
    private val _state = MutableStateFlow(DiscoverCountryState(box = discoverBoxRegion()))
    val state: StateFlow<DiscoverCountryState> = _state.asStateFlow()
    private var family: Boolean? = null
    private var kids = false
    private var loadJob: Job? = null
    private var heroJob: Job? = null

    init {
        viewModelScope.launch {
            store.profile.map { it.settings.countryShelf to it.settings.shelfCountry }.distinctUntilChanged().collect { (on, chosen) ->
                val country = chosen.ifBlank { _state.value.box.orEmpty() }
                heroJob?.cancel()
                _state.update {
                    if (it.country == country) it.copy(on = on)
                    else DiscoverCountryState(country = country, on = on, box = it.box, details = it.details, logos = it.logos)
                }
                if (on) family?.let { load(it) }
            }
        }
    }

    /** Shows another country from now on; the box's own goes back to following the box. */
    fun choose(country: String) {
        viewModelScope.launch { store.update { it.copy(shelfCountry = if (country == _state.value.box) "" else country) } }
    }

    /** Family night or a profile with a rating limit; the first call starts the rows. */
    fun setFamily(on: Boolean) {
        if (family == on) return
        family = on
        if (_state.value.on) load(on)
    }

    /** Coming back to the page reads the rows again, so a title watched meanwhile drops out or gets its mark. */
    fun refresh() {
        if (loadJob?.isActive == true) return
        family?.takeIf { _state.value.on }?.let(::load)
    }

    private fun load(family: Boolean) {
        loadJob?.cancel()
        _state.update { it.copy(loading = true) }
        loadJob = viewModelScope.launch {
            kids = family || com.nuvio.tv.core.discover.discoverLimit(context) != null
            val country = _state.value.country
            val result = try {
                source.shelf(country, kids)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            _state.update { now -> now.copy(rows = discoverCountryNextRows(now.rows, now.country, result, country), loading = false) }
            _state.value.focusedTitle?.let { showHero(it, kids) }
        }
    }

    fun focusTab(tab: DiscoverCountryRow) {
        if (tab == _state.value.shownTab) return
        _state.update { it.copy(tab = tab, focused = null) }
        heroJob?.cancel()
        _state.value.focusedTitle?.let { title -> heroJob = viewModelScope.launch { showHero(title, kids) } }
    }

    fun focusTitle(title: DiscoverCountryTitle) {
        if (_state.value.focused == title.pick.key) return
        _state.update { it.copy(focused = title.pick.key) }
        heroJob?.cancel()
        heroJob = viewModelScope.launch {
            delay(COUNTRY_HERO_SETTLE_MS)
            showHero(title, kids)
        }
    }

    private suspend fun showHero(title: DiscoverCountryTitle, withRating: Boolean) {
        val key = title.pick.key
        val now = _state.value
        if (key !in now.details) finder.detail(title.pick, withRating)?.let { found -> _state.update { it.copy(details = it.details + (key to found)) } }
        if (key !in now.logos) {
            val logo = finder.logo(title.pick)
            _state.update { it.copy(logos = it.logos + (key to logo)) }
        }
    }
}

/** The country's name as Android writes it in the app's language. */
@Composable
@ReadOnlyComposable
internal fun discoverCountryName(country: String): String =
    discoverRegionName(country, LocalConfiguration.current.locales[0])

@Composable
@ReadOnlyComposable
internal fun discoverCountryRowName(row: DiscoverCountryRow, country: String): String {
    val name = discoverCountryName(country)
    return when (row) {
        DiscoverCountryRow.TOP -> stringResource(R.string.discover_country_top, name)
        DiscoverCountryRow.CINEMA -> stringResource(R.string.discover_country_cinemas, name)
        DiscoverCountryRow.MADE -> stringResource(R.string.discover_country_made, name)
    }
}

@Composable
@ReadOnlyComposable
private fun discoverCountryDate(iso: String?, skeleton: String): String? {
    val date = iso?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
    val locale = LocalConfiguration.current.locales[0]
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale).format(date)
}

/** The line under the hero: what the number, the date or the country means for this title. */
@Composable
@ReadOnlyComposable
internal fun discoverCountryWhy(row: DiscoverCountryRow, title: DiscoverCountryTitle, country: String): String {
    val name = discoverCountryName(country)
    return when (row) {
        DiscoverCountryRow.TOP -> stringResource(R.string.discover_country_why_top, title.rank ?: 1, name)
        DiscoverCountryRow.CINEMA -> discoverCountryDate(title.opened, "dMMMM")?.let { stringResource(R.string.discover_country_why_cinema, name, it) }
            ?: discoverCountryRowName(row, country)
        DiscoverCountryRow.MADE -> stringResource(if (title.pick.tv) R.string.discover_country_why_made_series else R.string.discover_country_why_made_film, name)
    }
}

/** The country's lists, with choosing another country at the end. */
@Composable
internal fun DiscoverCountryTabs(
    state: DiscoverCountryState,
    focus: (String) -> Modifier,
    entry: (String) -> FocusRequester,
    onTab: (DiscoverCountryRow) -> Unit,
    changing: Boolean,
    onChanging: (Boolean) -> Unit,
    onChoose: (String) -> Unit
) {
    val shown = state.shownTab
    DiscoverTabs(
        items = state.tabs.map { DiscoverTabItem(COUNTRY_TAB_PREFIX + it.code, discoverCountryRowName(it, state.country), it == shown) } +
            DiscoverTabItem(COUNTRY_FOCUS_CHANGE, stringResource(R.string.discover_country_change), false, Icons.Default.Public, menu = true),
        selected = entry(discoverCountryTabKey(state)),
        entry = { entry(it.key) },
        focus = focus,
        onFocused = { item -> DiscoverCountryRow.entries.firstOrNull { COUNTRY_TAB_PREFIX + it.code == item.key }?.let(onTab) },
        onClick = { if (it.key == COUNTRY_FOCUS_CHANGE) onChanging(true) },
        down = entry(DISCOVER_FOCUS_PLAY)
    )
    if (changing) DiscoverCountryMenu(state.country, state.box, onChoose, onDismiss = { onChanging(false) })
}

/** The tab focus lands on coming down from the top row. */
internal fun discoverCountryTabKey(state: DiscoverCountryState): String =
    state.shownTab?.let { COUNTRY_TAB_PREFIX + it.code } ?: COUNTRY_FOCUS_CHANGE

@Composable
internal fun DiscoverCountryTiles(
    state: DiscoverCountryState,
    tileHeight: Dp,
    focus: (String) -> Modifier,
    entry: (String) -> FocusRequester,
    onFocusTitle: (DiscoverCountryTitle) -> Unit,
    onOpen: (DiscoverCountryTitle) -> Unit,
    onLongPress: (DiscoverCountryTitle) -> Unit
) {
    key(state.country, state.shownTab) {
        DiscoverStrip(tileHeight, up = entry(DISCOVER_FOCUS_PLAY), first = state.titles.firstOrNull()?.let { entry(COUNTRY_TILE_PREFIX + it.pick.key) }) {
            items(state.titles, key = { it.pick.key }) { title ->
                DiscoverPosterTile(
                    picture = title.pick.poster ?: title.pick.backdrop,
                    title = title.pick.name,
                    height = tileHeight,
                    onClick = { onOpen(title) },
                    onLongClick = { onLongPress(title) },
                    onFocused = { onFocusTitle(title) },
                    rank = title.rank,
                    watched = title.watched,
                    modifier = focus(COUNTRY_TILE_PREFIX + title.pick.key)
                )
            }
        }
    }
}

/** Which country the page shows. */
@Composable
private fun DiscoverCountryMenu(country: String, box: String?, onChoose: (String) -> Unit, onDismiss: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val choices = remember(box, locale) { discoverCountryChoices(box, locale) }
    NuvioChoiceMenu(
        title = stringResource(R.string.discover_country_choose),
        choices = choices.map { NuvioChoice(it, discoverCountryName(it), if (it == box) stringResource(R.string.discover_country_this_tv) else null) },
        selected = country, onPick = onChoose, onDismiss = onDismiss
    )
}

/**
 * Focus stays on the word or tab that opened the page, and coming back from a title it returns to what was pressed.
 * With neither, it lands on the first tile, or on Change Country when there is nothing to show.
 */
@Composable
internal fun DiscoverCountryFirstFocus(state: DiscoverCountryState, last: String?, entry: (String) -> FocusRequester) {
    val first = state.titles.firstOrNull()?.pick?.key
    if (first == null && state.loading) return
    LaunchedEffect(Unit) {
        val back = last?.takeIf { it != DISCOVER_FOCUS_FOR_YOU }
        if (back != null) repeat(COUNTRY_FOCUS_TRIES) {
            if (entry(back).requestFocusAfterFrames()) return@LaunchedEffect
        }
        repeat(COUNTRY_FOCUS_TRIES) {
            if (entry(first?.let { COUNTRY_TILE_PREFIX + it } ?: COUNTRY_FOCUS_CHANGE).requestFocusAfterFrames()) return@LaunchedEffect
        }
    }
}

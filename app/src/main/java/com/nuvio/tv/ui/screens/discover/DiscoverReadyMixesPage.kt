package com.nuvio.tv.ui.screens.discover

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.discover.DiscoverMixDecade
import com.nuvio.tv.core.discover.DiscoverReadyMix
import com.nuvio.tv.core.discover.DiscoverReadyMixBuilder
import com.nuvio.tv.core.discover.DiscoverReadyMixes
import com.nuvio.tv.core.discover.DiscoverReadyTab
import com.nuvio.tv.core.discover.DiscoverTasteRepository
import com.nuvio.tv.core.discover.discoverNameList
import com.nuvio.tv.core.discover.discoverRegion
import com.nuvio.tv.core.discover.suitsFamily
import com.nuvio.tv.data.local.DiscoverMixStore
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.ui.components.NuvioChoice
import com.nuvio.tv.ui.components.NuvioChoiceMenu
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.time.format.TextStyle
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val NAMES_SHOWN = 4
private const val READY_TILE_PREFIX = "ready_tile_"
private const val READY_TAB_PREFIX = "ready_tab_"
private const val READY_FOCUS_TRIES = 8
internal const val READY_FOCUS_PLAY = "ready_play"
private const val READY_FOCUS_SAVE = "ready_save"
private const val READY_FOCUS_ADJUST = "ready_adjust"
internal const val READY_FOCUS_OWN = "ready_own"

/** What a tile shows before its mix is made: the first shows Discover would put in, and their artwork. */
data class DiscoverReadyTileState(
    val mix: DiscoverReadyMix,
    val art: String? = null,
    val names: List<String> = emptyList(),
    val loaded: Boolean = false,
    val hidden: Boolean = false,
    /** Every picture the tile could use, best first, so tiles side by side can each show a different one. */
    val arts: List<String> = emptyList()
)

data class DiscoverReadyState(
    val tab: DiscoverReadyTab = DiscoverReadyTab.DECADES,
    val tiles: List<DiscoverReadyTileState> = emptyList(),
    val focused: String? = null,
    val savedIds: Set<String> = emptySet()
) {
    val focusedTile: DiscoverReadyTileState? get() = tiles.firstOrNull { it.mix.id == focused } ?: tiles.firstOrNull()
}

@HiltViewModel
class DiscoverReadyMixesViewModel @Inject constructor(
    private val builder: DiscoverReadyMixBuilder,
    private val store: DiscoverMixStore,
    private val tasteRepository: DiscoverTasteRepository
) : ViewModel() {
    private val _state = MutableStateFlow(DiscoverReadyState())
    val state: StateFlow<DiscoverReadyState> = _state.asStateFlow()
    private var family = false
    private var loadJob: Job? = null
    private val loaded = HashMap<String, DiscoverReadyTileState>()
    private var taste: Map<String, Double> = emptyMap()

    init {
        showTab(DiscoverReadyTab.DECADES)
        viewModelScope.launch { taste = runCatching { tasteRepository.countryWeights() }.getOrDefault(emptyMap()) }
        viewModelScope.launch {
            store.mixes.collect { mixes -> _state.update { it.copy(savedIds = mixes.mapNotNull { mix -> mix.savedFrom }.toSet()) } }
        }
    }

    fun setFamily(on: Boolean) {
        if (on == family) return
        family = on
        loaded.clear()
        showTab(_state.value.tab)
    }

    fun focusTab(tab: DiscoverReadyTab) {
        if (tab != _state.value.tab) showTab(tab)
    }

    fun focusMix(id: String) {
        _state.update { it.copy(focused = id) }
    }

    fun save(id: String) {
        if (id in _state.value.savedIds) return
        viewModelScope.launch {
            val mix = builder.ensure(id, family)?.takeIf { it.shows.isNotEmpty() } ?: return@launch
            store.saveCopy(mix)
            _state.update { it.copy(savedIds = it.savedIds + id) }
        }
    }

    /** With Family night on, the mix is made to suit everyone before it opens; otherwise it opens at once. */
    fun prepare(id: String, go: () -> Unit) {
        if (!family) {
            go()
            return
        }
        viewModelScope.launch {
            runCatching { builder.ensure(id, true) }
            go()
        }
    }

    private fun showTab(tab: DiscoverReadyTab) {
        val mixes = DiscoverReadyMixes.tab(tab, family, LocalDate.now(), discoverRegion(), taste)
        _state.update { now ->
            DiscoverReadyState(
                tab = tab,
                tiles = discoverDistinctArt(mixes.map { loaded[it.id] ?: DiscoverReadyTileState(it) }.filterNot { it.hidden }),
                focused = mixes.firstOrNull()?.id,
                savedIds = now.savedIds
            )
        }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            coroutineScope {
                mixes.filter { it.id !in loaded }.map { mix -> async { mix to runCatching { tileFor(mix) }.getOrNull() } }.awaitAll()
            }.forEach { (mix, tile) ->
                if (tile != null) loaded[mix.id] = tile
            }
            _state.update { now -> if (now.tab != tab) now else now.copy(tiles = discoverDistinctArt(now.tiles.map { loaded[it.mix.id] ?: it.copy(loaded = true) }.filterNot { it.hidden })) }
        }
    }

    private suspend fun tileFor(mix: DiscoverReadyMix): DiscoverReadyTileState {
        val occasion = mix.occasion
        if (occasion != null) {
            val episodes = builder.fittingLimit(builder.occasionEpisodes(occasion).filter { !family || it.suitsFamily() })
            if (episodes.size < com.nuvio.tv.core.discover.DISCOVER_OCCASION_FEWEST) return DiscoverReadyTileState(mix, loaded = true, hidden = true)
            val chosen = com.nuvio.tv.core.discover.discoverOccasionChoice(episodes, family, com.nuvio.tv.core.discover.discoverReadyWeekSeed())
            val first = chosen.values.map { it.first() }
            val arts = first.mapNotNull { it.backdrop }.distinct()
            return DiscoverReadyTileState(mix, arts.firstOrNull(), discoverDistinctNames(first.map { it.name }).take(NAMES_SHOWN), true, arts = arts)
        }
        val recipe = mix.recipe ?: return DiscoverReadyTileState(mix, loaded = true)
        val preview = builder.preview(recipe.copy(family = family), mix.years)
        val arts = preview.picks.mapNotNull { it.backdrop }.distinct()
        return DiscoverReadyTileState(mix, arts.firstOrNull(), discoverDistinctNames(preview.picks.map { it.name }).take(NAMES_SHOWN), true, arts = arts)
    }
}

/** Tiles side by side each take the first picture no tile before them shows, so one show doesn't front them all. */
internal fun discoverDistinctArt(tiles: List<DiscoverReadyTileState>): List<DiscoverReadyTileState> {
    val used = HashSet<String>()
    return tiles.map { tile ->
        val art = tile.arts.firstOrNull { it !in used } ?: tile.art
        art?.let(used::add)
        if (art == tile.art) tile else tile.copy(art = art)
    }
}

/** Two shows can share a name (a remake, a revival); the line names each name once. */
internal fun discoverDistinctNames(names: List<String>): List<String> = names.distinctBy { it.trim().lowercase() }

@Composable
internal fun readyMixName(mix: DiscoverReadyMix): String = stringResource(mix.nameRes)

@Composable
private fun readyWhy(mix: DiscoverReadyMix): String {
    val decade = mix.recipe?.decade?.takeIf { it != DiscoverMixDecade.ANY && mix.tab == DiscoverReadyTab.DECADES }
    return if (decade != null) {
        stringResource(mix.whyRes, decade.from ?: 0, decade.to ?: LocalDate.now().year)
    } else stringResource(mix.whyRes)
}

@Composable
private fun namesLine(names: List<String>): String {
    val locale = LocalConfiguration.current.locales[0]
    return discoverNameList(names, locale) { it.joinToString(", ") }
}

/** When a holiday channel is at its best; the others say they are remade each week. */
@Composable
private fun readySeason(mix: DiscoverReadyMix): String {
    val occasion = mix.occasion ?: return stringResource(R.string.discover_premix_meta_weekly)
    val today = LocalDate.now()
    if (occasion.inSeason(today)) return stringResource(R.string.discover_premix_in_season)
    return stringResource(R.string.discover_premix_best_in, occasion.nextStart(today).month.getDisplayName(TextStyle.FULL_STANDALONE, LocalConfiguration.current.locales[0]))
}

/** The hero for the focused premade channel, in place of the picks hero. */
@Composable
internal fun DiscoverReadyHero(
    state: DiscoverReadyState,
    focus: (String) -> Modifier,
    onPlay: (String) -> Unit,
    onSave: (String) -> Unit,
    onAdjust: (String) -> Unit
) {
    val tile = state.focusedTile ?: return
    val mix = tile.mix
    val saved = mix.id in state.savedIds
    DiscoverHeroFit(NuvioTheme.spacing.sm) {
        DiscoverArtLabel(
            stringResource(R.string.discover_premix_kind) + " • " + readySeason(mix),
            tile.art,
            Modifier.layoutId(HERO_KIND).fillMaxWidth(com.nuvio.tv.mobile.discoverWidth(.5f))
        )
        Text(
            text = readyMixName(mix),
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            color = NuvioTheme.colors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(com.nuvio.tv.mobile.discoverWidth(.5f))
        )
        Text(
            text = readyWhy(mix),
            style = MaterialTheme.typography.titleSmall,
            color = NuvioTheme.colors.TextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.layoutId(HERO_REASON).fillMaxWidth(com.nuvio.tv.mobile.discoverWidth(.44f))
        )
        if (tile.names.isNotEmpty()) {
            Text(
                text = stringResource(R.string.discover_premix_and_more, namesLine(tile.names)),
                style = discoverReadingStyle(),
                color = NuvioTheme.colors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.layoutId(HERO_OVERVIEW).fillMaxWidth(com.nuvio.tv.mobile.discoverWidth(.44f))
            )
        }
        DiscoverHeroActions {
            DiscoverCircle(stringResource(R.string.hero_play), { onPlay(mix.id) }, focus(READY_FOCUS_PLAY)) { DiscoverCircleIcon(Icons.Default.PlayArrow) }
            DiscoverCircle(
                label = stringResource(if (saved) R.string.discover_premix_saved else R.string.discover_mixes_save),
                onClick = { onSave(mix.id) },
                modifier = focus(READY_FOCUS_SAVE),
                enabled = !saved
            ) { DiscoverCircleIcon(if (saved) Icons.Default.Check else Icons.Default.Add) }
            mix.recipe?.let { recipe ->
                DiscoverCircle(stringResource(R.string.discover_premix_adjust), { onAdjust(recipe.encode()) }, focus(READY_FOCUS_ADJUST)) { DiscoverCircleIcon(Icons.Default.Tune) }
            }
        }
    }
}

/** The tab focus lands on coming down from the top row. */
internal fun discoverReadyTabKey(state: DiscoverReadyState): String = READY_TAB_PREFIX + state.tab.name

/** The kinds of channel, with making your own at the end. */
@Composable
internal fun DiscoverReadyTabs(
    state: DiscoverReadyState,
    focus: (String) -> Modifier,
    entry: (String) -> FocusRequester,
    onTab: (DiscoverReadyTab) -> Unit,
    onOwn: () -> Unit
) {
    val upright = rememberIsMobileView()
    var choosing by remember { mutableStateOf(false) }
    // An upright phone has the kinds in a menu: a row of six was one more to slide.
    val kinds = if (upright) listOf(DiscoverTabItem(READY_TAB_PREFIX + state.tab.name, stringResource(state.tab.labelRes), true, Icons.Default.ExpandMore, menu = true))
        else DiscoverReadyTab.entries.map { DiscoverTabItem(READY_TAB_PREFIX + it.name, stringResource(it.labelRes), it == state.tab) }
    val tabs = kinds +
        DiscoverTabItem(READY_FOCUS_OWN, stringResource(R.string.discover_premix_own), false, Icons.Default.Add)
    DiscoverTabs(
        items = tabs,
        selected = entry(READY_TAB_PREFIX + state.tab.name),
        entry = { entry(it.key) },
        focus = focus,
        onFocused = { item -> DiscoverReadyTab.entries.firstOrNull { READY_TAB_PREFIX + it.name == item.key }?.let(onTab) },
        onClick = { if (it.key == READY_FOCUS_OWN) onOwn() else if (upright) choosing = true },
        down = entry(READY_FOCUS_PLAY)
    )
    if (choosing) NuvioChoiceMenu(
        "", DiscoverReadyTab.entries.map { NuvioChoice(it, stringResource(it.labelRes)) }, state.tab, // The button in its top says it
        onPick = { choosing = false; onTab(it) }, onDismiss = { choosing = false }
    )
}

@Composable
internal fun DiscoverReadyTiles(
    state: DiscoverReadyState,
    tileHeight: Dp,
    focus: (String) -> Modifier,
    entry: (String) -> FocusRequester,
    onFocusMix: (String) -> Unit,
    onOpen: (String) -> Unit
) {
    key(state.tab) {
        val list = rememberLazyListState()
        val scope = rememberCoroutineScope()
        DiscoverStrip(tileHeight, up = entry(READY_FOCUS_PLAY), first = state.tiles.firstOrNull()?.let { entry(READY_TILE_PREFIX + it.mix.id) }, whole = list) {
            itemsIndexed(state.tiles, key = { _, tile -> tile.mix.id }) { index, tile ->
                DiscoverWideTile(
                    picture = tile.art,
                    title = readyMixName(tile.mix),
                    line = null,
                    height = tileHeight,
                    onClick = { onOpen(tile.mix.id) },
                    onFocused = {
                        onFocusMix(tile.mix.id)
                        scope.launch { list.showWhole(index) }
                    },
                    modifier = focus(READY_TILE_PREFIX + tile.mix.id)
                )
            }
        }
    }
}

/**
 * Focus stays on the word that opened the page, and coming back from a channel or from making one it returns to what
 * was pressed. With neither, it lands on the first tile. Tries for a while, as the page may still be sliding in.
 */
@Composable
internal fun DiscoverReadyFirstFocus(state: DiscoverReadyState, last: String?, entry: (String) -> FocusRequester) {
    val first = state.tiles.firstOrNull()?.mix?.id ?: return
    LaunchedEffect(Unit) {
        val back = last?.takeIf { it != DISCOVER_FOCUS_FOR_YOU }
        if (back != null) repeat(READY_FOCUS_TRIES) {
            if (entry(back).requestFocusAfterFrames()) return@LaunchedEffect
        }
        repeat(READY_FOCUS_TRIES) {
            if (entry(READY_TILE_PREFIX + first).requestFocusAfterFrames()) return@LaunchedEffect
        }
    }
}


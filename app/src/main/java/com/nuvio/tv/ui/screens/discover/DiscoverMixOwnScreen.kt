package com.nuvio.tv.ui.screens.discover

import com.nuvio.tv.ui.components.NuvioPageTop
import com.nuvio.tv.ui.components.skinCard
import com.nuvio.tv.ui.components.pageBackground
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.core.discover.DISCOVER_READY_SHOWS
import com.nuvio.tv.core.discover.DISCOVER_NOT_FAMILY_FEELS
import com.nuvio.tv.core.discover.DiscoverMixBlend
import com.nuvio.tv.core.discover.DiscoverMixDecade
import com.nuvio.tv.core.discover.DiscoverMixFeel
import com.nuvio.tv.core.discover.DiscoverMixFrom
import com.nuvio.tv.core.discover.DiscoverMixKind
import com.nuvio.tv.core.discover.DiscoverMixPreview
import com.nuvio.tv.core.discover.DiscoverMixRecipe
import com.nuvio.tv.core.discover.DiscoverReadyMixBuilder
import com.nuvio.tv.core.discover.DiscoverWidened
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.mobile.MobileTwoLines
import com.nuvio.tv.mobile.mobilePageScroll
import com.nuvio.tv.mobile.rememberIsCompact
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.tabStripEdgeFade
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val SETTLE_MS = 500L
private const val LINE_PREFIX = "own_"
private const val FOCUS_MIX_IT = "own_mix_it"
private val LABEL_MAX_WIDTH = 180.dp
internal val POSTER_HEIGHT = 186.dp

data class DiscoverMixOwnState(
    val recipe: DiscoverMixRecipe = DiscoverMixRecipe(),
    val preview: DiscoverMixPreview? = null,
    val finding: Boolean = true,
    val making: Boolean = false
)

@HiltViewModel
class DiscoverMixOwnViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val builder: DiscoverReadyMixBuilder
) : ViewModel() {
    private val _state = MutableStateFlow(DiscoverMixOwnState(recipe = DiscoverMixRecipe.decode(savedStateHandle.get<String>("recipe")) ?: DiscoverMixRecipe()))
    val state: StateFlow<DiscoverMixOwnState> = _state.asStateFlow()
    private val _made = Channel<String>(Channel.CONFLATED)
    val made = _made.receiveAsFlow()
    private var previewJob: Job? = null
    private val limitChecked = CompletableDeferred<Unit>()

    init {
        viewModelScope.launch {
            val limited = try {
                builder.limited()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (limited && !_state.value.recipe.family) {
                _state.update { it.copy(recipe = discoverFamilyRecipe(it.recipe)) }
                findShows(settle = false)
            } else if (previewJob == null) {
                findShows(settle = false)
            }
            limitChecked.complete(Unit)
        }
    }

    fun choose(recipe: DiscoverMixRecipe) {
        if (recipe == _state.value.recipe) return
        _state.update { it.copy(recipe = recipe) }
        findShows(settle = true)
    }

    fun change(edit: (DiscoverMixRecipe) -> DiscoverMixRecipe) = choose(edit(_state.value.recipe))

    fun startOver() = choose(DiscoverMixRecipe(family = _state.value.recipe.family))

    fun mixIt(name: String) {
        if (_state.value.making) return
        _state.update { it.copy(making = true) }
        viewModelScope.launch {
            limitChecked.await()
            val mix = builder.own(_state.value.recipe, name)
            _state.update { it.copy(making = false) }
            if (mix != null) _made.trySend(mix.id)
        }
    }

    private fun findShows(settle: Boolean) {
        previewJob?.cancel()
        _state.update { it.copy(finding = true) }
        previewJob = viewModelScope.launch {
            if (settle) delay(SETTLE_MS)
            val recipe = _state.value.recipe
            val found = try {
                builder.preview(recipe)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            _state.update { if (it.recipe == recipe) it.copy(preview = found, finding = false) else it }
        }
    }
}

/** A family recipe keeps only the moods offered on Family night. */
internal fun discoverFamilyRecipe(recipe: DiscoverMixRecipe): DiscoverMixRecipe =
    recipe.copy(family = true, feel = if (recipe.feel in DISCOVER_NOT_FAMILY_FEELS) DiscoverMixFeel.ANY else recipe.feel)

internal class OwnLine(val key: String, val label: Int, val options: List<Pair<String, Int>>, val chosen: String, val apply: (DiscoverMixRecipe, String) -> DiscoverMixRecipe)

private fun ownLines(recipe: DiscoverMixRecipe): List<OwnLine> = listOf(
    OwnLine("decade", R.string.discover_premix_own_decade, DiscoverMixDecade.entries.map { it.code to it.labelRes }, recipe.decade.code) { r, c ->
        r.copy(decade = DiscoverMixDecade.entries.first { it.code == c })
    },
    OwnLine("kind", R.string.discover_premix_own_kind, DiscoverMixKind.entries.map { it.code to it.labelRes }, recipe.kind.code) { r, c ->
        r.copy(kind = DiscoverMixKind.entries.first { it.code == c })
    },
    OwnLine("mood", R.string.discover_premix_own_mood, DiscoverMixFeel.entries.filter { it.own && !(recipe.family && it in DISCOVER_NOT_FAMILY_FEELS) }.map { it.code to it.labelRes }, recipe.feel.code) { r, c ->
        r.copy(feel = DiscoverMixFeel.entries.first { it.code == c })
    },
    OwnLine("from", R.string.discover_premix_own_from, DiscoverMixFrom.entries.map { it.code to it.labelRes }, recipe.from.code) { r, c ->
        r.copy(from = DiscoverMixFrom.entries.first { it.code == c })
    },
    OwnLine("blend", R.string.discover_premix_own_blend, DiscoverMixBlend.entries.map { it.code to it.labelRes }, recipe.blend.code) { r, c ->
        r.copy(blend = DiscoverMixBlend.entries.first { it.code == c })
    }
)

/** The mix's name: the choices made, or the page's own name when everything is left open. */
@Composable
private fun ownMixName(recipe: DiscoverMixRecipe): String {
    val parts = buildList {
        if (recipe.decade != DiscoverMixDecade.ANY) add(stringResource(recipe.decade.labelRes))
        if (recipe.kind != DiscoverMixKind.ANY) add(stringResource(recipe.kind.labelRes))
        if (recipe.feel != DiscoverMixFeel.ANY) add(stringResource(recipe.feel.labelRes))
        if (recipe.from != DiscoverMixFrom.ANYWHERE) add(stringResource(recipe.from.labelRes))
    }
    return if (parts.isEmpty()) stringResource(R.string.discover_premix_own) else parts.joinToString(" • ")
}

@Composable
private fun ownNote(state: DiscoverMixOwnState): String? {
    if (state.finding) return stringResource(R.string.discover_premix_finding)
    val preview = state.preview ?: return null
    if (preview.picks.isEmpty()) return stringResource(R.string.discover_premix_none)
    val count = preview.picks.size.coerceAtMost(DISCOVER_READY_SHOWS)
    val goes = pluralStringResource(R.plurals.discover_premix_goes_in, count, count)
    val why = when {
        preview.tooFew -> stringResource(R.string.discover_premix_too_few)
        preview.widened == DiscoverWidened.DECADE -> stringResource(R.string.discover_premix_widened_decade)
        preview.widened == DiscoverWidened.VOTES -> stringResource(R.string.discover_premix_widened_votes)
        preview.widened == DiscoverWidened.MOOD -> stringResource(R.string.discover_premix_widened_mood)
        else -> null
    }
    return listOfNotNull(goes, why).joinToString(". ")
}

/** As wide as the longest of [labels], so the choices start right after them in every language. */
@Composable
private fun ownLabelWidth(labels: List<String>, style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(labels, style, density) {
        with(density) { labels.maxOf { measurer.measure(it, style, maxLines = 1).size.width }.toDp() + 1.dp }.coerceAtMost(LABEL_MAX_WIDTH)
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun DiscoverMixOwnScreen(
    onBack: () -> Unit,
    onMade: (mixId: String) -> Unit,
    viewModel: DiscoverMixOwnViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun requester(key: String) = requesters.getOrPut(key) { FocusRequester() }
    BackHandler { onBack() }
    LaunchedEffect(Unit) { viewModel.made.collect { onMade(it) } }
    val upright = rememberIsMobileView()
    LaunchedEffect(Unit) { if (!upright) requester(LINE_PREFIX + "decade_" + state.recipe.decade.code).requestFocusAfterFrames() }

    val recipe = state.recipe
    val picks = state.preview?.picks.orEmpty().take(DISCOVER_READY_SHOWS)
    val name = ownMixName(recipe)
    val lines = ownLines(recipe)
    if (upright) {
        PhoneMixOwn(
            lines, picks, ownNote(state), canCreate = picks.isNotEmpty() && !state.making,
            onChoose = { line, code -> viewModel.change { line.apply(it, code) } }, onCreate = { viewModel.mixIt(name) },
            onStartOver = viewModel::startOver.takeIf { recipe != DiscoverMixRecipe(family = recipe.family) }
        )
        return
    }
    val labelStyle = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
    val labelWidth = ownLabelWidth(lines.map { stringResource(it.label) }, labelStyle)
    val scrolls = rememberIsCompact()
    Box(Modifier.fillMaxSize().pageBackground()) {
        DiscoverBackdrop(picks.firstNotNullOfOrNull { it.backdrop }, wide = true)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .mobilePageScroll()
                .padding(
                    start = com.nuvio.tv.mobile.discoverEdge() - DiscoverFocusRoom,
                    end = com.nuvio.tv.mobile.discoverEdge() - DiscoverEndRoom,
                    top = NuvioTheme.spacing.lg,
                    bottom = NuvioTheme.spacing.lg
                )
        ) {
            NuvioPageTop(stringResource(R.string.discover_premix_own), Modifier.padding(DiscoverRowRoom))
            Spacer(Modifier.height(NuvioTheme.spacing.xl))
            lines.forEach { line ->
                MobileTwoLines(Modifier, 0.dp, start = {
                    Text(
                        text = stringResource(line.label),
                        style = labelStyle,
                        color = NuvioTheme.colors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = DiscoverFocusRoom).width(labelWidth)
                    )
                }, end = {
                    val items = line.options.map { (code, label) -> DiscoverTabItem(LINE_PREFIX + line.key + "_" + code, stringResource(label), code == line.chosen) }
                    DiscoverTabs(
                        items = items,
                        selected = requester(LINE_PREFIX + line.key + "_" + line.chosen),
                        entry = { requester(it.key) },
                        focus = { Modifier.focusRequester(requester(it)) },
                        onFocused = { item -> viewModel.change { line.apply(it, item.key.removePrefix(LINE_PREFIX + line.key + "_")) } },
                        onClick = { },
                        whole = true,
                        room = NuvioTheme.spacing.xs
                    )
                })
            }
            Spacer(Modifier.height(NuvioTheme.spacing.xs))
            Row(
                modifier = Modifier.fillMaxWidth().padding(DiscoverRowRoom),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm),
                    modifier = (if (picks.isNotEmpty()) Modifier.focusRestorer(requester(FOCUS_MIX_IT)) else Modifier).focusGroup()
                ) {
                    DiscoverChip(
                        label = stringResource(R.string.discover_premix_mix_it),
                        onClick = { viewModel.mixIt(name) },
                        enabled = picks.isNotEmpty() && !state.making,
                        modifier = Modifier.focusRequester(requester(FOCUS_MIX_IT)),
                        icon = { Icon(Icons.Default.Shuffle, null, Modifier.size(18.dp)) }
                    )
                    DiscoverChip(
                        label = stringResource(R.string.discover_premix_start_over),
                        onClick = viewModel::startOver,
                        icon = { Icon(Icons.Default.Replay, null, Modifier.size(18.dp)) }
                    )
                }
                ownNote(state)?.let { note ->
                    Text(note, style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                }
            }
            Spacer(Modifier.height(NuvioTheme.spacing.md))
            val strip = rememberLazyListState()
            LaunchedEffect(picks.map { it.key }) { strip.scrollToItem(0) }
            LazyRow(
                state = strip,
                // On a TV the posters take the height the choices leave, so they are always whole.
                modifier = (if (scrolls) Modifier.height(POSTER_HEIGHT) else Modifier.weight(1f)).tabStripEdgeFade(strip),
                contentPadding = DiscoverRowRoom,
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
                userScrollEnabled = !com.nuvio.tv.mobile.keyHintsShown
            ) {
                items(picks, key = { it.key }) { pick ->
                    AsyncImage(
                        model = pick.poster,
                        contentDescription = pick.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .heightIn(max = POSTER_HEIGHT)
                            .fillMaxHeight()
                            .aspectRatio(2f / 3f, matchHeightConstraintsFirst = true)
                            .skinCard(RoundedCornerShape(NuvioTheme.radii.md), NuvioTheme.colors.BackgroundCard)
                    )
                }
            }
        }
    }
}

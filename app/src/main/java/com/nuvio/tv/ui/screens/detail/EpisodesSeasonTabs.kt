package com.nuvio.tv.ui.screens.detail

import com.nuvio.tv.ui.components.nuvioCardGlow
import com.nuvio.tv.ui.components.nuvioTileRing
import com.nuvio.tv.ui.components.skinNavContent
import com.nuvio.tv.ui.components.skinNavFill
import com.nuvio.tv.ui.components.skinTabInk
import com.nuvio.tv.ui.components.skinTabFill
import com.nuvio.tv.ui.components.skinTabBorder
import com.nuvio.tv.ui.components.skinControlShape
import androidx.tv.material3.Glow
import com.nuvio.tv.ui.components.skinCard
import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.ui.util.isRtlLayout
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.BorderStroke
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.border
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowRgb565
import coil3.request.crossfade
import coil3.request.transformations
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.Meta
import com.nuvio.tv.ui.components.MonochromePosterPlaceholder
import com.nuvio.tv.ui.theme.NuvioMotion
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.domain.model.CardDepthSurface
import com.nuvio.tv.ui.components.LocalCardDepthStyle
import com.nuvio.tv.ui.components.nuvioCardDepth
import com.nuvio.tv.ui.util.SmoothDownscaleTransformation
import com.nuvio.tv.ui.util.rememberLongPressKeyTracker
import com.nuvio.tv.ui.util.spokenMore

private val SEASON_TAB_POSTER_HEIGHT = 150.dp
private val SEASON_TAB_POSTER_CORNER_RADIUS = 6.dp

@Immutable
data class SeasonPosterTabsStyle(
    val posters: Map<Int, String?>
)

/** Display order of the season tabs: regular seasons ascending, specials (season 0) last. */
internal fun seasonTabOrder(seasons: List<Int>): List<Int> {
    val regularSeasons = seasons.filter { it > 0 }.sorted()
    val specials = seasons.filter { it == 0 }
    return regularSeasons + specials
}

internal fun resolveSeasonPosters(meta: Meta, seasons: List<Int>): Map<Int, String>? {
    val posters = seasons.mapNotNull { season ->
        val poster = meta.videos.firstNotNullOfOrNull { video ->
            video.seasonPoster?.takeIf { video.season == season && it.isNotBlank() }
        } ?: meta.seasonPosters[season]?.takeIf { it.isNotBlank() }
        poster?.let { season to it }
    }.toMap()
    return posters.takeIf { it.isNotEmpty() }
}

@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SeasonTabs(
    seasons: List<Int>,
    selectedSeason: Int,
    onSeasonSelected: (Int) -> Unit,
    onSeasonLongPress: (Int) -> Unit = {},
    selectedTabFocusRequester: FocusRequester,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    isFocusEnabled: Boolean = true,
    posterStyle: SeasonPosterTabsStyle? = null
) {
    val notflix = com.nuvio.tv.ui.appearance.LocalNotflixPresentation.current.active
    // Move season 0 (specials) to the end
    val sortedSeasons = remember(seasons) { seasonTabOrder(seasons) }

    if (notflix) {
        NotflixSeasonSelector(sortedSeasons, selectedSeason, onSeasonSelected, onSeasonLongPress,
            selectedTabFocusRequester, upFocusRequester, downFocusRequester, isFocusEnabled)
        return
    }
    val isRtl = isRtlLayout()
    val initialSeasonIndex = remember(sortedSeasons, selectedSeason) {
        sortedSeasons.indexOf(selectedSeason).coerceAtLeast(0)
    }
    val lazyListState = rememberLazyListState(initialFirstVisibleItemIndex = initialSeasonIndex)

    var lastAppliedSeason by remember { mutableStateOf(selectedSeason) }
    var lastFocusedSeason by remember { mutableStateOf(selectedSeason) }
    val seasonFocusRequesters = remember { mutableMapOf<Int, FocusRequester>() }
    if (lastAppliedSeason != selectedSeason) {
        lastAppliedSeason = selectedSeason
        lastFocusedSeason = selectedSeason
    }

    var pendingSeason by remember { mutableStateOf<Int?>(null) }
    var seasonRowHasFocus by remember { mutableStateOf(false) }
    var lastHorizontalKeyRepeatTime by remember { mutableStateOf(0L) }
    val currentOnSeasonSelected by rememberUpdatedState(onSeasonSelected)
    val currentOnSeasonLongPress by rememberUpdatedState(onSeasonLongPress)
    val onTabClick: (Int) -> Unit = remember { { season -> currentOnSeasonSelected(season) } }
    val onTabLongPress: (Int) -> Unit = remember { { season -> currentOnSeasonLongPress(season) } }
    val onTabFocused: (Int, Boolean) -> Unit = remember {
        { season, isSelected ->
            lastFocusedSeason = season
            if (!isSelected) {
                pendingSeason = season
            } else if (pendingSeason != null) {
                pendingSeason = null
            }
        }
    }
    LaunchedEffect(pendingSeason) {
        val target = pendingSeason ?: return@LaunchedEffect
        delay(150)
        if (pendingSeason != target) return@LaunchedEffect
        currentOnSeasonSelected(target)
        if (pendingSeason == target) pendingSeason = null
    }

    LaunchedEffect(sortedSeasons, selectedSeason) {
        val selectedIndex = sortedSeasons.indexOf(selectedSeason)
        if (seasonRowHasFocus || selectedIndex < 0) return@LaunchedEffect
        lazyListState.requestScrollToItem(selectedIndex)
    }

    val restorerRequester = remember(lastFocusedSeason, selectedSeason, selectedTabFocusRequester) {
        when {
            lastFocusedSeason == selectedSeason -> selectedTabFocusRequester
            else -> seasonFocusRequesters.getOrPut(lastFocusedSeason) { FocusRequester() }
        }
    }

    val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
    val rowStartPaddingPx = with(LocalDensity.current) { com.nuvio.tv.mobile.mobileDp(NuvioTheme.spacing.xxxl, 16.dp).toPx() }
    val seasonBringIntoViewSpec = remember(defaultBringIntoViewSpec, rowStartPaddingPx, isRtl) {
        @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
        object : BringIntoViewSpec {
            override val scrollAnimationSpec: AnimationSpec<Float> = defaultBringIntoViewSpec.scrollAnimationSpec

            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                if (isRtl) {
                    (offset + size) - (containerSize - rowStartPaddingPx)
                } else {
                    offset - rowStartPaddingPx
                }
        }
    }

    CompositionLocalProvider(LocalBringIntoViewSpec provides seasonBringIntoViewSpec) {
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { seasonRowHasFocus = it.hasFocus }
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    val isHorizontalKey = native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_LEFT ||
                        native.keyCode == AndroidKeyEvent.KEYCODE_DPAD_RIGHT
                    if (
                        isHorizontalKey &&
                        native.action == AndroidKeyEvent.ACTION_DOWN &&
                        native.repeatCount > 0
                    ) {
                        val now = System.currentTimeMillis()
                        if (now - lastHorizontalKeyRepeatTime < EPISODE_SCROLL_REPEAT_THROTTLE_MS) {
                            return@onPreviewKeyEvent true
                        }
                        lastHorizontalKeyRepeatTime = now
                    }
                    false
                }
                .focusRestorer {
                    if (pendingSeason != null) {
                        FocusRequester.Cancel
                    } else {
                        restorerRequester
                    }
                }
                .focusGroup(),
            state = lazyListState,
            contentPadding = PaddingValues(horizontal = com.nuvio.tv.mobile.mobileDp(NuvioTheme.spacing.xxxl, 16.dp), vertical = NuvioTheme.spacing.xl),
            horizontalArrangement = Arrangement.spacedBy(if (posterStyle != null) NuvioTheme.spacing.lg else NuvioTheme.spacing.md)
        ) {
            items(sortedSeasons, key = { it }) { season ->
                val isSelected = season == selectedSeason
                val seasonFocusRequester = if (isSelected) {
                    selectedTabFocusRequester
                } else {
                    remember(season) { seasonFocusRequesters.getOrPut(season) { FocusRequester() } }
                }
                SeasonTab(
                    season = season,
                    isSelected = isSelected,
                    isLeftEdge = if (isRtl) season == sortedSeasons.last() else season == sortedSeasons.first(),
                    isRightEdge = if (isRtl) season == sortedSeasons.first() else season == sortedSeasons.last(),
                    isFocusEnabled = isFocusEnabled,
                    rowHasFocus = isSelected && seasonRowHasFocus,
                    isPosterMode = posterStyle != null,
                    posterUrl = posterStyle?.posters?.get(season),
                    focusRequester = seasonFocusRequester,
                    upFocusRequester = upFocusRequester,
                    downFocusRequester = downFocusRequester,
                    onClick = onTabClick,
                    onLongPress = onTabLongPress,
                    onFocused = onTabFocused
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SeasonTab(
    season: Int,
    isSelected: Boolean,
    isLeftEdge: Boolean,
    isRightEdge: Boolean,
    isFocusEnabled: Boolean,
    rowHasFocus: Boolean,
    isPosterMode: Boolean,
    posterUrl: String?,
    focusRequester: FocusRequester,
    upFocusRequester: FocusRequester?,
    downFocusRequester: FocusRequester?,
    onClick: (Int) -> Unit,
    onLongPress: (Int) -> Unit,
    onFocused: (Int, Boolean) -> Unit
) {
    val tabShape = if (isPosterMode) RoundedCornerShape(SEASON_TAB_POSTER_CORNER_RADIUS) else skinControlShape()
    val tabBorder = CardDefaults.border(
        border = if (isPosterMode) Border.None else skinTabBorder(isSelected, tabShape),
        focusedBorder = nuvioTileRing(tabShape)
    )
    val selectedPosterTabBorder = CardDefaults.border(
        border = Border(
            border = BorderStroke(NuvioTheme.spacing.hairline, NuvioTheme.colors.TextPrimary.copy(alpha = 0.25f)),
            shape = tabShape
        ),
        focusedBorder = nuvioTileRing(tabShape)
    )
    val tabScale = CardDefaults.scale(focusedScale = 1.0f)
    val textSecondary = NuvioTheme.extendedColors.textSecondary
    var isFocused by remember { mutableStateOf(false) }
    var longPressTriggered by remember { mutableStateOf(false) }
    val longPressKeyTracker = rememberLongPressKeyTracker()
    val label = if (season == 0) stringResource(R.string.episodes_specials) else stringResource(R.string.episodes_season, season)
    val isHighlighted = isFocused || (isSelected && !rowHasFocus)
    val containerColor by animateColorAsState(
        targetValue = if (isSelected && NuvioTheme.skin.outlinedTabs) skinTabFill() else if (isSelected) NuvioTheme.colors.SurfaceVariant else NuvioTheme.colors.BackgroundCard,
        animationSpec = NuvioMotion.mediumTween(),
        label = "seasonTabContainer"
    )
    val textColor by animateColorAsState(
        targetValue = when {
            isFocused -> skinNavContent(true, NuvioTheme.colors.OnSecondary)
            isSelected -> skinTabInk()
            else -> textSecondary
        },
        animationSpec = if (isFocused) snap() else NuvioMotion.mediumTween(),
        label = "seasonTabText"
    )

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Card(
            onClick = {
                if (longPressTriggered) {
                    longPressTriggered = false
                } else {
                    onClick(season)
                }
            },
            modifier = Modifier
                .mobileTap(onClick = { onClick(season) }, onLongPress = { onLongPress(season) }) // A finger tap in the mobile view
                .spokenMore { onLongPress(season) }
                .focusRequester(focusRequester)
                .focusProperties {
                    canFocus = isFocusEnabled
                    if (isRightEdge) right = FocusRequester.Cancel
                    if (isLeftEdge) left = FocusRequester.Cancel
                    if (isSelected && downFocusRequester != null) {
                        down = downFocusRequester
                    }
                    if (upFocusRequester != null) {
                        up = upFocusRequester
                    }
                }
                .onFocusChanged {
                    val nowFocused = it.isFocused
                    isFocused = nowFocused
                    if (nowFocused) {
                        onFocused(season, isSelected)
                    }
                }
                .onPreviewKeyEvent { event ->
                    val native = event.nativeKeyEvent
                    if (native.action == AndroidKeyEvent.ACTION_DOWN) {
                        if (native.keyCode == AndroidKeyEvent.KEYCODE_MENU) {
                            longPressTriggered = true
                            onLongPress(season)
                            return@onPreviewKeyEvent true
                        }
                    }
                    if (longPressKeyTracker.handle(native, ::isSelectKey) {
                            longPressTriggered = true
                            onLongPress(season)
                        }
                    ) {
                        if (native.action == AndroidKeyEvent.ACTION_UP) {
                            longPressTriggered = false
                        }
                        return@onPreviewKeyEvent true
                    }
                    if (native.action == AndroidKeyEvent.ACTION_UP &&
                        longPressTriggered &&
                        (isSelectKey(native.keyCode) || native.keyCode == AndroidKeyEvent.KEYCODE_MENU)
                    ) {
                        longPressTriggered = false
                        return@onPreviewKeyEvent true
                    }
                    false
                }
                .semantics {
                    role = Role.Tab
                    selected = isSelected
                },
            shape = CardDefaults.shape(shape = tabShape),
            colors = CardDefaults.colors(
                containerColor = containerColor,
                focusedContainerColor = skinNavFill(true, NuvioTheme.colors.Secondary)
            ),
            border = if (isPosterMode && isSelected && !rowHasFocus) selectedPosterTabBorder else tabBorder,
            scale = tabScale,
            glow = CardDefaults.glow(focusedGlow = if (isPosterMode) nuvioCardGlow() else Glow.None)
        ) {
            if (isPosterMode) {
                SeasonPosterImage(posterUrl = posterUrl, shape = tabShape)
            } else {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    color = textColor,
                    modifier = Modifier.padding(vertical = 10.dp, horizontal = 20.dp)
                )
            }
        }
        if (isPosterMode) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = if (isHighlighted) FontWeight.SemiBold else FontWeight.Normal,
                color = if (isHighlighted) NuvioTheme.colors.TextPrimary else textSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .width(SEASON_TAB_POSTER_HEIGHT * SEASON_POSTER_ASPECT)
                    .padding(top = NuvioTheme.spacing.sm)
            )
        }
    }
}

@Composable
private fun SeasonPosterImage(posterUrl: String?, shape: Shape) {
    val context = LocalContext.current
    val cardDepthStyle = LocalCardDepthStyle.current
    val density = LocalDensity.current
    val height = SEASON_TAB_POSTER_HEIGHT
    val width = height * SEASON_POSTER_ASPECT
    val imageRequest = remember(posterUrl, density) {
        posterUrl?.let { url ->
            val widthPx = with(density) { width.roundToPx() }.coerceAtLeast(1)
            val heightPx = with(density) { height.roundToPx() }.coerceAtLeast(1)
            ImageRequest.Builder(context)
                .data(url)
                .crossfade(true)
                .size(width = widthPx * 2, height = heightPx * 2)
                .allowRgb565(false)
                .transformations(SmoothDownscaleTransformation(widthPx, heightPx))
                .build()
        }
    }
    Box(
        modifier = Modifier
            .size(width = width, height = height)
            .skinCard(shape, NuvioTheme.colors.BackgroundCard)
            .nuvioCardDepth(
                shape = shape,
                surface = CardDepthSurface.POSTERS,
                style = cardDepthStyle
            )
    ) {
        if (imageRequest == null) {
            MonochromePosterPlaceholder(modifier = Modifier.fillMaxSize())
        } else {
            AsyncImage(
                model = imageRequest,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
    }
}

private fun isSelectKey(keyCode: Int): Boolean {
    return keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER
}

package com.nuvio.tv.ui.screens.home

import androidx.compose.ui.zIndex
import com.nuvio.tv.ui.appearance.NotflixBrowseStyle

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.activity.compose.BackHandler
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import kotlin.math.roundToInt
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.LocalContentFocusRequester
import com.nuvio.tv.R
import com.nuvio.tv.core.poster.reapplyCustomPosterUrls
import com.nuvio.tv.core.player.LocalTrailerPlayerPool
import com.nuvio.tv.core.player.TrailerPlayerPool
import com.nuvio.tv.core.ui.rememberNotflixConfirmSound
import com.nuvio.tv.ui.components.ContinueWatchingOptionsDialog
import com.nuvio.tv.ui.components.TrailerPlayer
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import com.nuvio.tv.domain.model.RatingSource
import com.nuvio.tv.domain.model.stableItemKeys
import com.nuvio.tv.ui.appearance.LocalNotflixPresentation
import com.nuvio.tv.ui.appearance.NotflixNavigationState
import com.nuvio.tv.ui.appearance.NotflixVisualSpec as Spec
import com.nuvio.tv.ui.appearance.notflixRating
import com.nuvio.tv.data.local.hiddenTitleKey
import com.nuvio.tv.ui.util.rememberLongPressKeyTracker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import java.time.format.TextStyle

internal enum class NotflixNewEpisodeBadge { NEW_EPISODE, NEW_SEASON }

internal const val NOTFLIX_AIRING_ROW_KEY = "airing"

/**
 * M66: a KIDS profile hides everything whose age rating cannot be resolved, and without the TMDB
 * key nothing can be resolved. Home then explains why instead of showing a generic empty message.
 */
internal fun notflixKidsNeedsTmdbKey(ageLimit: com.nuvio.tv.core.profile.AgeLevel?, tmdbKeyAvailable: Boolean): Boolean =
    com.nuvio.tv.core.profile.isKidsAgeLimit(ageLimit) && !tmdbKeyAvailable

/** A configured but unavailable TMDB source must not hide M66's recovery action behind empty folders. */
internal fun notflixKidsNeedsTmdbKey(state: HomeUiState): Boolean {
    if (notflixKidsNeedsTmdbKey(state.ageLimit, state.ageTmdbKeyAvailable)) return true
    if (!com.nuvio.tv.core.profile.isKidsAgeLimit(state.ageLimit)) return false
    val rows = state.notflixCatalog.rows.filter { it.folderTarget?.first == "notflix-kids" }
    return rows.isNotEmpty() && rows.all {
        it.catalog?.items.isNullOrEmpty() && (it.phase == NotflixRowPhase.ERROR ||
            (it.phase == NotflixRowPhase.READY && it.catalog != null && it.catalog.addonId != "tmdb"))
    }
}

internal data class NotflixFullscreenTrailer(
    val identity: String,
    val title: String,
    val logo: String?,
    val source: PreviewSource,
    val startPositionMs: Long,
    val meta: MetaPreview,
    val base: String,
    /** Acción enfocada antes de Arriba; Abajo desde el arte del regreso vuelve a ella. */
    val actionIndex: Int = 0
)

/** Salida de la vista grande: siempre devuelve el foco a la tarjeta; solo Atrás/Volver reanuda el vídeo. */
internal data class NotflixFullscreenReturn(val identity: String, val resumePositionMs: Long?, val actionIndex: Int = 0)

internal data class NotflixTile(
    val key: String, val canonical: String, val title: String, val poster: String?,
    val backdrop: String? = null, val subtitle: String? = null, val meta: MetaPreview? = null,
    val cw: ContinueWatchingItem? = null, val folder: Pair<String, String>? = null,
    val progress: Float? = null, val watched: Boolean = false,
    val seeAllCatalog: Triple<String, String, String>? = null,
    val newEpisodeBadge: NotflixNewEpisodeBadge? = null,
    val caption: String? = null,
    /** «Ver todo» tiles: the first posters of the row, drawn as a small fanned collage. */
    val collage: List<String> = emptyList(),
    /** Collection folder tiles: the cover fields the official folder card already exposes. */
    val coverEmoji: String? = null,
    val tileShape: PosterShape = PosterShape.SQUARE,
    val hideTitle: Boolean = false,
    /** Netflix-style Top 10 rank numeral (1..10) drawn overlapping the left edge of the poster. */
    val rank: Int? = null
)
internal data class NotflixDisplayRow(
    val key: String, val loadKey: String, val title: String, val phase: NotflixRowPhase,
    val tiles: List<NotflixTile>, val wide: Boolean = false,
    val folderTarget: Pair<String, String>? = null, val empty: Boolean = false
)
private class NotflixFocusMoves {
    var job: Job? = null
    var serial = 0L
    var expected: String? = null
    var acquiring: String? = null
    var pending: NotflixFocusRecord? = null
    var requestLoop = false
}

internal fun NotflixCatalogRow.withHomeCustomPosters(pattern: String): NotflixCatalogRow {
    val row = catalog ?: return this
    val portraitItems = row.items.map { item ->
        if (item.posterShape == PosterShape.POSTER) item else item.copy(posterShape = PosterShape.POSTER)
    }
    val updated = portraitItems.reapplyCustomPosterUrls(pattern)
    return if (updated == row.items) this else copy(catalog = row.copy(items = updated))
}

internal fun formatCwRemainingCaption(episodeLabel: String?, remainingMs: Long, durationMs: Long): String? {
    val minutes = if (durationMs > 0L && remainingMs > 0L) ((remainingMs + 59_999L) / 60_000L).coerceAtLeast(1L) else null
    val remText = minutes?.let { "$it min" }
    return when {
        !episodeLabel.isNullOrBlank() && remText != null -> "$episodeLabel · $remText"
        !episodeLabel.isNullOrBlank() -> episodeLabel
        else -> remText
    }
}

internal fun notflixRows(state: HomeUiState, keepPendingCw: Boolean, cwTitle: String, episodePattern: String, seeAll: String,
    myListRow: NotflixCatalogRow? = null, becauseRow: NotflixCatalogRow? = null,
    airingTitle: String = "", airingCaption: (AiringEntry) -> String = { "" },
    airingNow: java.time.Instant = java.time.Instant.now(),
    airingZone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
    top10MoviesRow: NotflixCatalogRow? = null,
    top10SeriesRow: NotflixCatalogRow? = null,
    top10KidsRow: NotflixCatalogRow? = null,
    landscapePosters: Boolean = false): List<NotflixDisplayRow> = buildList {
    if (notflixKidsNeedsTmdbKey(state)) return@buildList
    val hiddenKeys = state.hiddenTitleKeys
    val alertByContentId = state.continueWatchingItems.asSequence()
        .filterIsInstance<ContinueWatchingItem.NextUp>()
        .filter { it.info.isReleaseAlert }
        .associate { it.info.contentId to it.info.isNewSeasonRelease }
    val airing = airingThisWeek(state.upcomingItems, airingNow, airingZone)
        .filter { hiddenTitleKey(it.info.contentType, it.info.contentId) !in hiddenKeys }
        .mapNotNull { entry ->
            val meta = entry.info.toAiringMetaPreview()
            if (!state.allowsForAge(meta)) null else entry to meta
        }
    if (state.continueWatchingEnabled && (state.continueWatchingItems.isNotEmpty() ||
            (keepPendingCw && state.notflixCwPhase != NotflixRowPhase.READY))) {
        add(NotflixDisplayRow("cw", "cw", cwTitle, state.notflixCwPhase,
            state.continueWatchingItems.map { item ->
                when (item) {
                    is ContinueWatchingItem.InProgress -> item.progress.let { p ->
                        val epLabel = p.season?.let { episodePattern.format(it, p.episode ?: "?") }
                        val caption = formatCwRemainingCaption(epLabel, p.remainingTime, p.duration)
                        NotflixTile(continueWatchingItemKey(item), "${p.contentType}:${p.contentId}", p.name,
                            p.poster, item.episodeThumbnail ?: p.backdrop,
                            epLabel, cw = item, progress = p.progressPercentage, caption = caption)
                    }
                    is ContinueWatchingItem.NextUp -> item.info.let { p ->
                        val epLabel = episodePattern.format(p.season, p.episode)
                        NotflixTile(continueWatchingItemKey(item), "${p.contentType}:${p.contentId}", p.name,
                            p.poster, p.thumbnail ?: p.backdrop, epLabel, cw = item, caption = epLabel)
                    }
                }
            }, wide = landscapePosters))
    }
    if (airing.isNotEmpty() && NOTFLIX_AIRING_ROW_KEY !in state.disabledHomeCatalogKeys) {
        add(NotflixDisplayRow(
            key = NOTFLIX_AIRING_ROW_KEY,
            loadKey = NOTFLIX_AIRING_ROW_KEY,
            title = airingTitle,
            phase = NotflixRowPhase.READY,
            wide = landscapePosters,
            tiles = airing.map { (entry, meta) ->
                NotflixTile(
                    key = "airing:${entry.info.contentType}:${entry.info.contentId}",
                    canonical = notflixMetaKey(meta),
                    title = meta.name,
                    poster = meta.poster,
                    backdrop = meta.background ?: meta.landscapePoster,
                    meta = meta,
                    caption = airingCaption(entry)
                )
            }
        ))
    }
    // Personal rows (M28) + International Top 10 by Country:
    // Kids gets Top 10 Kids near the top; standard profiles get Top 10 Movies & Top 10 Series.
    val catalogRows = state.notflixCatalog.rows
    val isKids = com.nuvio.tv.core.profile.isKidsAgeLimit(state.ageLimit)
    val ordered = buildList {
        myListRow?.let(::add)
        if (isKids) {
            top10KidsRow?.let(::add)
            catalogRows.forEachIndexed { index, row -> add(row); if (index == 0) becauseRow?.let(::add) }
        } else {
            catalogRows.forEachIndexed { index, row ->
                add(row)
                if (index == 0) {
                    top10MoviesRow?.let(::add)
                    becauseRow?.let(::add)
                }
                if (index == 1) {
                    top10SeriesRow?.let(::add)
                }
            }
            if (catalogRows.size <= 1) {
                if (catalogRows.isEmpty()) {
                    top10MoviesRow?.let(::add)
                    becauseRow?.let(::add)
                }
                top10SeriesRow?.let(::add)
            }
        }
    }
    val rankedRowKeys = setOf(NOTFLIX_TOP10_MOVIES_KEY, NOTFLIX_TOP10_SERIES_KEY, NOTFLIX_TOP10_KIDS_KEY)
    ordered.forEach { row ->
        val isRankedRow = row.key in rankedRowKeys
        val tiles = if (row.collection != null) row.collection.folders.map { folder ->
            NotflixTile(folder.id, "folder:${row.collection.id}:${folder.id}", folder.title,
                folder.coverImageUrl, folder.heroBackdropUrl, folder = row.collection.id to folder.id,
                coverEmoji = folder.coverEmoji, tileShape = folder.tileShape, hideTitle = folder.hideTitle)
        } else row.catalog?.let { catalog ->
            val ageItems = if (state.ageLimit == null) catalog.items else catalog.items.filter { state.allowsForAge(it) }
            val items = if (hiddenKeys.isEmpty()) ageItems else ageItems.filterNot { it.isHiddenTitle(hiddenKeys) }
            val keys = if (items === catalog.items) catalog.stableItemKeys() else catalog.copy(items = items).stableItemKeys()
            items.mapIndexed { index, item ->
                val isSeries = item.apiType.equals("series", ignoreCase = true) ||
                    item.apiType.equals("tv", ignoreCase = true)
                val watched = if (isSeries) {
                    item.id in state.fullyWatchedSeriesIds
                } else {
                    item.id in state.watchedMovieIds
                }
                val newEpisodeBadge = if (isSeries) {
                    alertByContentId[item.id]?.let { newSeason ->
                        if (newSeason) NotflixNewEpisodeBadge.NEW_SEASON else NotflixNewEpisodeBadge.NEW_EPISODE
                    }
                } else null
                NotflixTile(keys[index], notflixMetaKey(item), item.name, item.poster,
                    item.background ?: item.landscapePoster, meta = item, watched = watched,
                    newEpisodeBadge = newEpisodeBadge,
                    rank = if (isRankedRow && index < 10) index + 1 else null)
            }
        }.orEmpty()
        val folderAction = row.folderTarget?.let { target ->
            NotflixTile("see-all", "folder:${target.first}:${target.second}", seeAll, null, folder = target,
                collage = tiles.mapNotNull { it.poster }.take(3))
        }
        val catalogAction = row.catalog?.takeIf { row.folderTarget == null && it.addonId != "notflix" && tiles.isNotEmpty() }?.let { catalog ->
            NotflixTile(
                key = "see-all",
                canonical = "catalog:${row.key}",
                title = seeAll,
                poster = null,
                seeAllCatalog = Triple(catalog.catalogId, catalog.addonId, catalog.apiType),
                collage = tiles.mapNotNull { it.poster }.take(3)
            )
        }
        add(NotflixDisplayRow(row.key, row.loadKey, row.title, row.phase,
            if (row.folderTarget != null && row.phase == NotflixRowPhase.PENDING && tiles.isEmpty()) emptyList()
            else tiles + listOfNotNull(folderAction, catalogAction),
            wide = row.collection?.let { notflixCollectionRowIsWide(it.folders) } ?: (landscapePosters && !isRankedRow),
            folderTarget = row.folderTarget,
            empty = row.catalog?.let { catalog ->
                catalog.items.isEmpty() || catalog.items.none {
                    state.allowsForAge(it) && !it.isHiddenTitle(hiddenKeys)
                }
            } == true && row.phase == NotflixRowPhase.READY))
    }
}

/** Native Notflix composition; official data/actions and optional scoped official card preview. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NotflixHomeContent(
    state: HomeUiState,
    memory: NotflixHomeMemory,
    enriched: Map<String, MetaPreview> = emptyMap(),
    scrollToTopTrigger: Int = 0,
    /** Notflix Launcher: Up from the billboard moves into the launcher's top-right bar; false when it isn't there. */
    onUpFromTop: (() -> Boolean)? = null,
    loadLocalizedPoster: (suspend (MetaPreview, String) -> String?)? = null,
    localizePick: (suspend (MetaPreview) -> MetaPreview)? = null,
    navigation: NotflixNavigationState = requireNotNull(LocalNotflixPresentation.current.navigation),
    onDetail: (String, String, String) -> Unit,
    onPlay: ((String, String, String) -> Unit)? = null,
    onContinue: (ContinueWatchingItem) -> Unit,
    onContinueFromBeginning: (ContinueWatchingItem) -> Unit = onContinue,
    onContinueManually: (ContinueWatchingItem) -> Unit = onContinue,
    showContinueManually: Boolean = false,
    onRemoveContinue: (ContinueWatchingItem) -> Unit = {},
    onFolder: (String, String) -> Unit,
    onSeeAllCatalog: (String, String, String) -> Unit = { _, _, _ -> },
    onVisibleRow: (String) -> Unit,
    onHiddenRow: (String) -> Unit = {},
    onLoadMore: (String, String, String) -> Unit = { _, _, _ -> },
    onFocusedMeta: (MetaPreview) -> Unit = {},
    onLongPress: (MetaPreview, String) -> Unit = { _, _ -> },
    previewSession: NotflixPreviewSession? = null,
    cardActions: NotflixCardActionsHost? = null,
    myListRow: NotflixCatalogRow? = null,
    becauseRow: NotflixCatalogRow? = null,
    top10MoviesRow: NotflixCatalogRow? = null,
    top10SeriesRow: NotflixCatalogRow? = null,
    top10KidsRow: NotflixCatalogRow? = null,
    /** M66: settings shortcut from the KIDS notice; the host decides the destination. */
    onOpenIntegrations: () -> Unit = {},
    onOpenAddons: () -> Unit = {},
    onRetry: () -> Unit,
    /** Notflix Launcher: the launcher's Apps row (Live TV draws only when it is set to show on Home). */
    showAppsRow: Boolean = false
) {
    val presentation = remember(state, memory) { retainNotflixPresentation(state, memory) }
    val undoFocus = LocalHiddenTitleUndoFocus.current
    LocalNotflixCompositionObserver.current?.let { observer -> SideEffect { observer("home") } }
    SideEffect {
        memory.retainedCatalog = presentation.notflixCatalog
        memory.retainedCw = presentation.continueWatchingItems
    }
    val cwTitle = stringResource(R.string.notflix_continue_watching)
    val episodePattern = stringResource(R.string.notflix_episode)
    val seeAll = stringResource(R.string.notflix_collection_see_all)
    val airingTitle = stringResource(R.string.notflix_airing_this_week)
    val todayLabel = stringResource(R.string.cw_airs_today_short)
    val tomorrowLabel = stringResource(R.string.cw_airs_tomorrow_short)
    val locale = LocalConfiguration.current.locales[0]
    val countryOverride by NotflixCountryPreference.selectedCountry.collectAsState()
    val showTop10 by NotflixCountryPreference.showTop10.collectAsState()
    val showMyList by NotflixCountryPreference.showMyList.collectAsState()
    val showForYou by NotflixCountryPreference.showForYou.collectAsState()
    val landscapePosters by NotflixCountryPreference.landscapePosters.collectAsState()
    val countryName = remember(locale, countryOverride) {
        val code = NotflixCountryPreference.resolveCountryCode(locale, countryOverride)
        NotflixCountryPreference.displayCountryName(code, locale)
    }
    val fallbackTop10MoviesTitle = stringResource(R.string.top10_movies_country, countryName)
    val fallbackTop10SeriesTitle = stringResource(R.string.top10_series_country, countryName)
    val fallbackTop10KidsTitle = stringResource(R.string.top10_kids_country, countryName)
    // Offline / no-TMDB-key fallback: derive Top 10 from already-loaded catalogs so Top 10 always works.
    val effectiveTop10Movies = remember(showTop10, top10MoviesRow, presentation.notflixCatalog.rows, fallbackTop10MoviesTitle, state.ageLimit, state.ageRatings, state.hiddenTitleKeys) {
        if (!showTop10) null else top10MoviesRow ?: if (!com.nuvio.tv.core.profile.isKidsAgeLimit(state.ageLimit)) {
            val items = presentation.notflixCatalog.rows.asSequence()
                .mapNotNull { it.catalog }
                .filter { it.apiType.equals("movie", ignoreCase = true) }
                .flatMap { it.items.asSequence() }
                .distinctBy { it.id }
                .filter { state.ageLimit == null || state.allowsForAge(it) }
                .filterNot { state.hiddenTitleKeys.isNotEmpty() && it.isHiddenTitle(state.hiddenTitleKeys) }
                .take(10)
                .toList()
            notflixPersonalRow(NOTFLIX_TOP10_MOVIES_KEY, fallbackTop10MoviesTitle, items)
        } else null
    }
    val effectiveTop10Series = remember(showTop10, top10SeriesRow, presentation.notflixCatalog.rows, fallbackTop10SeriesTitle, state.ageLimit, state.ageRatings, state.hiddenTitleKeys) {
        if (!showTop10) null else top10SeriesRow ?: if (!com.nuvio.tv.core.profile.isKidsAgeLimit(state.ageLimit)) {
            val items = presentation.notflixCatalog.rows.asSequence()
                .mapNotNull { it.catalog }
                .filter { it.apiType.equals("series", ignoreCase = true) || it.apiType.equals("tv", ignoreCase = true) }
                .flatMap { it.items.asSequence() }
                .distinctBy { it.id }
                .filter { state.ageLimit == null || state.allowsForAge(it) }
                .filterNot { state.hiddenTitleKeys.isNotEmpty() && it.isHiddenTitle(state.hiddenTitleKeys) }
                .take(10)
                .toList()
            notflixPersonalRow(NOTFLIX_TOP10_SERIES_KEY, fallbackTop10SeriesTitle, items)
        } else null
    }
    val effectiveTop10Kids = remember(showTop10, top10KidsRow, presentation.notflixCatalog.rows, fallbackTop10KidsTitle, state.ageLimit, state.ageRatings, state.hiddenTitleKeys) {
        if (!showTop10) null else top10KidsRow ?: if (com.nuvio.tv.core.profile.isKidsAgeLimit(state.ageLimit)) {
            val items = presentation.notflixCatalog.rows.asSequence()
                .mapNotNull { it.catalog }
                .flatMap { it.items.asSequence() }
                .distinctBy { it.id }
                .filter { state.ageLimit == null || state.allowsForAge(it) }
                .filterNot { state.hiddenTitleKeys.isNotEmpty() && it.isHiddenTitle(state.hiddenTitleKeys) }
                .take(10)
                .toList()
            notflixPersonalRow(NOTFLIX_TOP10_KIDS_KEY, fallbackTop10KidsTitle, items)
        } else null
    }
    val airingCaption = remember(todayLabel, tomorrowLabel, episodePattern, locale) {
        { entry: AiringEntry ->
            val day = when (entry.dayLabel) {
                AiringDayLabel.TODAY -> todayLabel
                AiringDayLabel.TOMORROW -> tomorrowLabel
                AiringDayLabel.WEEKDAY -> entry.localDate.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
            }
            "$day · ${episodePattern.format(entry.info.season, entry.info.episode)}"
        }
    }
    var focused by remember { mutableStateOf(memory.focus) }
    // M32: rows only care whether focus sits on Continue watching. Keying the whole list by the
    // focused row rebuilt every tile on each Up/Down; this derived flag changes only at that row.
    val keepPendingCw by remember { derivedStateOf { focused?.rowKey == "cw" } }
    val homePosterPattern = remember(state.customPosterUrlPattern, state.customPosterEnabledScreens) {
        com.nuvio.tv.core.poster.patternForScreen(
            state.customPosterUrlPattern,
            com.nuvio.tv.core.poster.CustomPosterScreen.HOME,
            state.customPosterEnabledScreens,
        )
    }
    val styledMyListRow = remember(myListRow, homePosterPattern) { myListRow?.withHomeCustomPosters(homePosterPattern) }
    val styledBecauseRow = remember(becauseRow, homePosterPattern) { becauseRow?.withHomeCustomPosters(homePosterPattern) }
    val styledTop10Movies = remember(effectiveTop10Movies, homePosterPattern) { effectiveTop10Movies?.withHomeCustomPosters(homePosterPattern) }
    val styledTop10Series = remember(effectiveTop10Series, homePosterPattern) { effectiveTop10Series?.withHomeCustomPosters(homePosterPattern) }
    val styledTop10Kids = remember(effectiveTop10Kids, homePosterPattern) { effectiveTop10Kids?.withHomeCustomPosters(homePosterPattern) }
    val rows = remember(presentation.notflixCatalog, presentation.continueWatchingItems, state.upcomingItems, state.continueWatchingEnabled,
        state.notflixCwPhase, keepPendingCw, cwTitle, episodePattern, seeAll, styledMyListRow, styledBecauseRow,
        styledTop10Movies, styledTop10Series, styledTop10Kids, showTop10, showMyList, showForYou, landscapePosters,
        state.ageLimit, state.ageTmdbKeyAvailable, state.ageRatings, state.watchedMovieIds, state.fullyWatchedSeriesIds,
        state.hiddenTitleKeys, state.disabledHomeCatalogKeys, airingTitle, airingCaption) {
        // Only the rows hide: the "My list" quick pick keeps using myListRow.
        notflixRows(presentation, keepPendingCw, cwTitle, episodePattern, seeAll,
            styledMyListRow.takeIf { showMyList }, styledBecauseRow.takeIf { showForYou },
            airingTitle, airingCaption,
            top10MoviesRow = styledTop10Movies.takeIf { showTop10 },
            top10SeriesRow = styledTop10Series.takeIf { showTop10 },
            top10KidsRow = styledTop10Kids.takeIf { showTop10 },
            landscapePosters = landscapePosters)
    }
    val heroes = remember(
        state.heroSectionEnabled,
        state.ageLimit,
        state.ageTmdbKeyAvailable,
        state.ageRatings,
        state.hiddenTitleKeys,
        presentation.notflixCatalog.heroItems
    ) {
        if (state.heroSectionEnabled && !notflixKidsNeedsTmdbKey(state)) {
            val source = presentation.notflixCatalog.heroItems
            val ageAllowed = if (state.ageLimit == null) source else source.filter { state.allowsForAge(it) }
            val visible = if (state.hiddenTitleKeys.isEmpty()) ageAllowed else ageAllowed.filterNot { it.isHiddenTitle(state.hiddenTitleKeys) }
            notflixBillboardItems(visible)
        } else emptyList()
    }
    val reducedHome = LocalNotflixPresentation.current.reduceHomeMotion
    val cardOpening = LocalNotflixPresentation.current.cardOpening
    val cardOpenDelayMs by rememberUpdatedState(Spec.cardOpenDelayMs(cardOpening))
    val introPhase by com.nuvio.tv.ui.appearance.NotflixIntroProcess.coordinator.state.collectAsState()
    val idleHeaderReady = previewSession?.billboardReady == true &&
        (introPhase as? com.nuvio.tv.ui.appearance.IntroPhase.Finished)?.reason != com.nuvio.tv.ui.appearance.IntroFinishReason.SKIPPED
    var manualEditorialEpoch by remember { mutableLongStateOf(0L) }
    var billboardLaunched by remember { mutableStateOf(false) }
    val freshBillboardEntry = remember(memory, previewSession?.binding) { memory.focus == null }
    var editorial by remember { mutableIntStateOf(memory.editorialIndex.coerceIn(0, (heroes.size - 1).coerceAtLeast(0))) }
    var editorialKey by remember { mutableStateOf(memory.editorialKey) }
    val selectedEditorial = notflixBillboardIndex(heroes, editorialKey, editorial)
    val hero = heroes.getOrNull(selectedEditorial)?.let { original ->
        enriched[original.id]?.takeIf { notflixMetaKey(it) == notflixMetaKey(original) } ?: original
    }
    var editorialInteracting by remember { mutableStateOf(false) }
    val rotationReady = previewSession?.billboardRotationReady == true
    val rotationProgress = rememberNotflixBillboardRotation(previewSession?.binding, hero?.let(::notflixMetaKey),
        manualEditorialEpoch, rotationReady, editorialInteracting, heroes.size,
        onAdvance = {
            if (heroes.isNotEmpty()) {
                val next = (selectedEditorial + 1) % heroes.size
                editorial = next; editorialKey = notflixMetaKey(heroes[next])
                memory.editorialIndex = next; memory.editorialKey = editorialKey
            }
        }, liveAllowed = { previewSession?.billboardRotationReady == true })
    LaunchedEffect(rotationReady) { if (rotationReady) billboardLaunched = false }
    SideEffect {
        memory.editorialIndex = selectedEditorial
        memory.editorialKey = hero?.let(::notflixMetaKey)
    }
    val column = rememberLazyListState(memory.columnIndex, memory.columnOffset)
    val verticalGlider = remember(column) { NotflixVerticalGlider(column) }
    val visibleLoadKeys = remember { mutableSetOf<String>() }
    LaunchedEffect(column, rows, presentation.notflixCatalog, state.hideUnreleasedContent) {
        snapshotFlow { column.layoutInfo.visibleItemsInfo.map { it.key }.toSet() }.distinctUntilChanged().collect { visible ->
            val window = notflixRowLoadWindow(rows.map { it.key }, visible.filterIsInstance<String>().toSet())
            val keys = window.mapNotNull { key -> rows.firstOrNull { it.key == key }?.loadKey }.toSet()
            (visibleLoadKeys - keys).forEach(onHiddenRow)
            visibleLoadKeys.clear(); visibleLoadKeys.addAll(keys)
            keys.forEach(onVisibleRow)
        }
    }
    DisposableEffect(Unit) { onDispose { visibleLoadKeys.toList().forEach(onHiddenRow); visibleLoadKeys.clear() } }
    val rowStates = remember { mutableMapOf<String, LazyListState>() }
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    val heroRequester = remember { FocusRequester() }
    val heroPlayRequester = remember { FocusRequester() }
    val retryRequester = remember { FocusRequester() }
    // M66: the KIDS notice without the TMDB key leads with «Integraciones»; retrying cannot fix it.
    val kidsIntegrationsRequester = remember { FocusRequester() }
    val addonsRequester = remember { FocusRequester() }
    // No add-on and no server: newcomers get the steps instead of a bare error.
    val noSources = state.ageLimit == null && state.error == stringResource(R.string.home_empty_no_sources_title)
    val scope = rememberCoroutineScope()
    val moves = remember { NotflixFocusMoves() }
    val latestRows by rememberUpdatedState(rows)
    val latestEnriched by rememberUpdatedState(enriched)
    val latestHeroes by rememberUpdatedState(heroes)
    val latestEditorial by rememberUpdatedState(selectedEditorial)
    // Claude (M69 review): only the billboard decodes at screen size. Cards request their art at
    // card size, so a screen-size prefetch for them never hit Coil's memory cache and only cost RAM.
    NotflixBackdropPrefetch(previewSession?.binding ?: state.notflixCatalog.context) {
        notflixNeighbourBackdrops(latestHeroes, latestEditorial, wrap = true)
    }
    // Speculatively warm Coil's memory cache with exact card-sized posters for the row below focus
    // so pressing Down renders crisp posters with zero decode hitch.
    val prefetchContext = LocalContext.current
    val prefetchCardSize = LocalNotflixPresentation.current.cardSize
    val prefetchDensity = LocalDensity.current
    val focusedRowIndex = focused?.rowIndex ?: -1
    // Notflix Launcher: warms the next two rows with the exact request the cards make (same size and
    // same cache key, fallback included), so a row is already decoded when focus lands on it.
    LaunchedEffect(focusedRowIndex, rows, prefetchCardSize) {
        val loader = SingletonImageLoader.get(prefetchContext)
        for (ahead in 1..2) {
            val nextRow = rows.getOrNull(focusedRowIndex + ahead) ?: break
            if (nextRow.tiles.isEmpty()) continue
            val landscape = nextRow.wide || Spec.CARD_LANDSCAPE
            val (wPx, hPx) = with(prefetchDensity) {
                if (landscape) Spec.wideWidth(prefetchCardSize).dp.roundToPx() to Spec.wideHeight(prefetchCardSize).dp.roundToPx()
                else Spec.posterWidth(prefetchCardSize).dp.roundToPx() to Spec.posterHeight(prefetchCardSize).dp.roundToPx()
            }
            nextRow.tiles.take(8).forEach { tile ->
                val url = (if (landscape) tile.backdrop ?: tile.poster else tile.poster)?.takeIf { it.isNotBlank() } ?: return@forEach
                val fallbackPoster = tile.meta?.rawPosterUrl
                loader.enqueue(ImageRequest.Builder(prefetchContext).data(url).size(wPx, hPx).apply {
                    if (!fallbackPoster.isNullOrBlank() && fallbackPoster != url) memoryCacheKeyExtras(
                        mapOf(com.nuvio.tv.core.image.CustomPosterFallbackInterceptor.FALLBACK_URL_KEY to fallbackPoster))
                }.build())
            }
        }
    }
    val latestOnFocusedMeta by rememberUpdatedState(onFocusedMeta)
    val latestConfigured by rememberUpdatedState(state.notflixCatalog.configured)
    var expanded by remember { mutableStateOf(memory.focus?.takeIf { it.expanded }?.let { "${it.rowKey}|${it.itemKey}" }) }
    var initialPlacement by remember { mutableStateOf(false) }
    var moving by remember { mutableStateOf(false) }
    var cwOptions by remember { mutableStateOf<ContinueWatchingItem?>(null) }
    var actualPreviewFocus by remember { mutableStateOf<String?>(null) }
    var actualPreviewSession by remember { mutableStateOf<NotflixPreviewSession?>(null) }
    var previewFocusEpoch by remember { mutableLongStateOf(0L) }
    var cardCursor by remember { mutableStateOf<NotflixCardCursor?>(null) }
    var fullscreenTrailer by remember { mutableStateOf<NotflixFullscreenTrailer?>(null) }
    var pendingFullscreenReturn by remember { mutableStateOf<NotflixFullscreenReturn?>(null) }
    LaunchedEffect(state.notflixCatalog.context, previewSession?.binding) {
        if (fullscreenTrailer != null) {
            fullscreenTrailer = null
            pendingFullscreenReturn = null
        }
    }
    LaunchedEffect(fullscreenTrailer) {
        if (fullscreenTrailer == null) {
            val exit = pendingFullscreenReturn ?: return@LaunchedEffect
            pendingFullscreenReturn = null
            runCatching { requesters[exit.identity]?.requestFocus() }
            val resume = exit.resumePositionMs
            if (resume != null) {
                cardCursor = NotflixCardCursor(exit.identity, exit.actionIndex, artwork = true)
                previewSession?.restartWithPosition(exit.identity, resume)
            } else {
                cardCursor = null
                previewSession?.suppressNextVisit(exit.identity)
                previewSession?.cancel()
            }
        }
    }
    // La capa grande oculta la barra superior; al salir de Inicio también se restaura.
    LaunchedEffect(fullscreenTrailer != null) { navigation.immersive = fullscreenTrailer != null }
    DisposableEffect(navigation) { onDispose { navigation.immersive = false } }
    fun recordActualFocus(identity: String, hasFocus: Boolean) {
        val recorded = focused?.let { "${it.rowKey}|${it.itemKey}" }
        if (hasFocus && recorded == identity) {
            if (actualPreviewFocus != identity || actualPreviewSession !== previewSession) {
                previewSession?.cancel()
                actualPreviewFocus = identity; actualPreviewSession = previewSession; previewFocusEpoch++
            }
        } else if (!hasFocus && actualPreviewFocus == identity) {
            previewSession?.cancel(); actualPreviewFocus = null; actualPreviewSession = null
        }
    }
    val contentRequester = LocalContentFocusRequester.current
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    fun acceptFocus(identity: String): Boolean {
        val expected = moves.expected
        val saved = memory.focus?.let { "${it.rowKey}|${it.itemKey}" }
        // Compose can pick a neighbour when a keyed node disappears. That is not
        // a user decision and must not overwrite the identity awaiting resolution.
        if (expected != null && expected != identity && moves.acquiring != identity) return false
        if (expected == null && saved != null && saved != identity && moves.acquiring != identity) return false
        if (expected == identity) moves.expected = null
        return true
    }

    val lastRequestAt = remember { longArrayOf(0L) }
    fun move(requestLoop: Boolean = false, block: suspend () -> Unit) {
        previewSession?.cancel()
        val serial = ++moves.serial
        moves.job?.cancel()
        moves.requestLoop = requestLoop
        moves.acquiring = null
        if (!requestLoop) moves.pending = null
        moves.job = scope.launch {
            moving = true
            try { block() } finally {
                if (serial == moves.serial) {
                    moving = false; moves.requestLoop = false; moves.acquiring = null
                }
            }
        }
    }
    fun cancelMoves() {
        moves.serial++; moves.job?.cancel()
        moves.expected = null; moves.acquiring = null; moves.pending = null
        moves.requestLoop = false; moving = false
    }

    fun recordTile(rowIndex: Int, row: NotflixDisplayRow, index: Int, tile: NotflixTile) {
        val identity = "${row.key}|${tile.key}"
        if (!acceptFocus(identity)) return
        navigation.topFocused = false
        navigation.homeAtTop = false
        navigation.homeBrowsing = rowIndex > 0
        val changed = focused?.let { "${it.rowKey}|${it.itemKey}" } != identity
        if (changed) notflixHomeTiming("focus", tile.canonical.hashCode())
        if (changed) expanded = null
        val record = NotflixFocusRecord(row.key, tile.key, tile.canonical, index, rowIndex, expanded == identity)
        focused = record; memory.focus = record
        if (changed) presentation.notflixCatalog.rows.firstOrNull { it.key == row.key }?.catalog?.let { catalog ->
            if (row.folderTarget == null && row.phase == NotflixRowPhase.READY && catalog.hasMore && index >= row.tiles.size - 4) onLoadMore(catalog.catalogId, catalog.addonId, catalog.apiType)
        }
    }
    fun recordStatus(rowIndex: Int, row: NotflixDisplayRow) {
        if (!acceptFocus("${row.key}|status")) return
        navigation.topFocused = false; navigation.homeAtTop = false; navigation.homeBrowsing = rowIndex > 0
        val record = NotflixFocusRecord(row.key, "status", "", 0, rowIndex)
        focused = record; memory.focus = record
    }

    fun request(rowIndex: Int, itemIndex: Int) {
        val row = latestRows.getOrNull(rowIndex) ?: return
        // Notflix Launcher: glide on single presses; while a key is held, jump so focus keeps up.
        val now = android.os.SystemClock.uptimeMillis()
        val glide = !reducedHome && now - lastRequestAt[0] > NOTFLIX_HOLD_GAP_MS
        val netflixGlide = NotflixBrowseStyle.glide.value == NotflixBrowseStyle.Glide.NETFLIX
        lastRequestAt[0] = now
        val targetIndex = itemIndex.coerceIn(0, row.tiles.lastIndex.coerceAtLeast(0))
        val tile = row.tiles.getOrNull(targetIndex)
        moves.pending = NotflixFocusRecord(row.key, tile?.key ?: "status", tile?.canonical.orEmpty(), targetIndex, rowIndex)
        moves.expected = "${row.key}|${tile?.key ?: "status"}"
        // Conflate incoming intent, but finish each acquisition. Cancelling on every
        // repeat starves focus when events arrive faster than layout's six frames.
        if (moves.requestLoop && moves.job?.isActive == true) return
        move(requestLoop = true) {
            var lastIntent: Any? = null
            var retryCount = 0
            while (moves.pending != null) {
                val intent = requireNotNull(moves.pending)
                moves.pending = null
                if (intent == lastIntent) {
                    if (++retryCount >= 15) {
                        moves.expected = null
                        moves.acquiring = null
                        break
                    }
                } else {
                    lastIntent = intent
                    retryCount = 0
                }
                val current = latestRows
                val sameRow = current.indexOfFirst { it.key == intent.rowKey }
                val exact = current.getOrNull(sameRow)?.tiles?.indexOfFirst { it.key == intent.itemKey } ?: -1
                val result = when {
                    exact >= 0 -> NotflixFocusResolution.Item(sameRow, exact)
                    intent.itemKey == "status" && sameRow >= 0 && current[sameRow].tiles.isEmpty() &&
                        current[sameRow].phase != NotflixRowPhase.READY -> NotflixFocusResolution.Item(sameRow, 0)
                    else -> resolveNotflixFocus(intent, current.map { candidate -> NotflixFocusRow(candidate.key,
                        candidate.phase, candidate.tiles.map { NotflixFocusItem(it.key, it.canonical) }) }, latestConfigured)
                }
                when (result) {
                    NotflixFocusResolution.Wait -> {
                        if (moves.pending == null) moves.pending = intent
                        withFrameNanos { }
                    }
                    NotflixFocusResolution.Top -> { navigation.focusTop(); break }
                    is NotflixFocusResolution.Item -> {
                        val destination = current[result.row]
                        val index = result.index
                        val identity = "${destination.key}|${destination.tiles.getOrNull(index)?.key ?: "status"}"
                        navigation.homeBrowsing = result.row > 0
                        navigation.homeAtTop = false
                        // Fast-path same-row moves: skip redundant vertical scroll and frame stalls
                        // when the destination row is already laid out and visible.
                        val sameRowVisible = focused?.rowKey == destination.key &&
                            rowStates[destination.key] != null &&
                            column.layoutInfo.visibleItemsInfo.any { it.index == result.row + 1 }
                        if (!sameRowVisible) {
                            // Presentation alignment only: keep the editorial tail for the first
                            // carousel, and previous-row context below the persistent TV header.
                            val columnItem = if (result.row == 0) 0 else result.row + 1
                            val columnOffset = if (result.row == 0) { if (hero == null) 0 else
                                with(density) { (Spec.HERO_HEIGHT - 164).dp.roundToPx() } }
                            else -with(density) { (Spec.NAV_HEIGHT + 80).dp.roundToPx() }
                            val visible = column.layoutInfo.visibleItemsInfo
                            // Notflix Launcher: the next row just below the screen (Continue Watching under the
                            // billboard) has a known place too, so it glides in instead of the page jumping.
                            val onScreenOffset = visible.firstOrNull { it.index == columnItem }?.offset
                                ?: visible.lastOrNull()?.takeIf { it.index + 1 == columnItem }
                                    ?.let { it.offset + it.size + column.layoutInfo.mainAxisItemSpacing }
                            if ((glide || netflixGlide) && !reducedHome && onScreenOffset != null) {
                                val distance = (onScreenOffset + columnOffset).toFloat()
                                scope.launch { verticalGlider.glideBy(distance, held = !glide) }
                            } else column.scrollToItem(columnItem, columnOffset)
                            // A row gliding in from below the screen is composed once the glide brings it in.
                            var waited = 0
                            while (rowStates[destination.key] == null && waited++ < 30) withFrameNanos { }
                        }
                        val rowState = rowStates[destination.key]
                        var rowScrolled = false
                        val margin = with(density) { 8.dp.toPx() }
                        val visibleTiles = rowState?.layoutInfo?.visibleItemsInfo.orEmpty()
                        val nextToVisible = visibleTiles.isNotEmpty() &&
                            (index == visibleTiles.last().index + 1 || index == visibleTiles.first().index - 1)
                        if (netflixGlide && destination.tiles.isNotEmpty() && rowState != null) {
                            // Netflix: focus stays at the row's left edge and the row glides beneath it.
                            val gap = with(density) { 7.dp.toPx() }
                            val info = visibleTiles.firstOrNull { it.index == index }
                            val distance: Float? = when {
                                info != null -> info.offset.toFloat()
                                nextToVisible && index > visibleTiles.last().index ->
                                    (visibleTiles.last().offset + visibleTiles.last().size + gap)
                                nextToVisible -> (visibleTiles.first().offset - visibleTiles.first().size - gap)
                                else -> null
                            }
                            // An open card in this row shrinks while the row glides, which moves everything after it.
                            // Scrolling to the item re-aims every frame, so the new card still lands on the left edge.
                            val openCardInRow = expanded?.startsWith("${destination.key}|") == true
                            if (distance == null) { rowState.scrollToItem(index); rowScrolled = true }
                            else if (openCardInRow && !reducedHome && distance != 0f) {
                                scope.launch { rowState.animateScrollToItem(index) }
                            }
                            else if (distance != 0f) {
                                if (reducedHome) { rowState.scrollBy(distance); rowScrolled = true }
                                else scope.launch { rowState.animateScrollBy(distance,
                                    if (glide) NotflixBrowseStyle.glideSpec() else NotflixBrowseStyle.heldGlideSpec()) }
                            }
                        } else if (destination.tiles.isNotEmpty() && rowState != null && visibleTiles.none { it.index == index }) {
                            if (glide && nextToVisible) {
                                // Notflix Launcher: one card past the edge slides in instead of the row jumping.
                                val gap = with(density) { 7.dp.toPx() }
                                val start = rowState.layoutInfo.viewportStartOffset + margin
                                val end = rowState.layoutInfo.viewportEndOffset - margin
                                val distance = if (index > visibleTiles.last().index) {
                                    val edge = visibleTiles.last()
                                    edge.offset + 2 * edge.size + gap - end
                                } else {
                                    val edge = visibleTiles.first()
                                    edge.offset - edge.size - gap - start
                                }
                                scope.launch { rowState.animateScrollBy(distance, NotflixBrowseStyle.glideSpec()) }
                            } else rowState.scrollToItem(index)
                            rowScrolled = true
                        }
                        if (!netflixGlide) rowState?.layoutInfo?.visibleItemsInfo?.firstOrNull { it.index == index }?.let { info ->
                            val start = rowState.layoutInfo.viewportStartOffset + margin
                            val end = rowState.layoutInfo.viewportEndOffset - margin
                            val distance = when {
                                info.offset < start -> info.offset - start
                                info.offset + info.size > end -> info.offset + info.size - end
                                else -> 0f
                            }
                            if (distance != 0f) {
                                if (glide) scope.launch { rowState.animateScrollBy(distance.toFloat(), NotflixBrowseStyle.glideSpec()) }
                                else { rowState.scrollBy(distance.toFloat()); rowScrolled = true }
                            }
                        }
                        if (rowScrolled || requesters[identity] == null) {
                            withFrameNanos { }
                        }
                        if (moves.pending == null) moves.expected = identity
                        moves.acquiring = identity
                        var acquired = requesters[identity]?.let { runCatching { it.requestFocus() }.getOrDefault(false) } == true
                        if (!acquired) {
                            withFrameNanos { }
                            acquired = requesters[identity]?.let { runCatching { it.requestFocus() }.getOrDefault(false) } == true
                        }
                        if (acquired) destination.tiles.getOrNull(index)?.let { recordTile(result.row, destination, index, it) }
                            ?: recordStatus(result.row, destination)
                        else if (moves.pending == null) moves.pending = intent
                        moves.acquiring = null
                    }
                }
            }
        }
    }
    fun focusHeroOrFirst() {
        navigation.topFocused = false
        moves.expected = hero?.let { "hero|${notflixMetaKey(it)}" }
        move {
            if (!reducedHome && column.firstVisibleItemIndex in 1..6) column.animateScrollToItem(0)
            else column.scrollToItem(0)
            navigation.homeAtTop = true
            navigation.homeBrowsing = false
            repeat(2) { withFrameNanos { } }
            if (hero != null) runCatching {
                (if (onPlay != null && memory.editorialAction == "play") heroPlayRequester else heroRequester).requestFocus()
            }
            else {
                val first = rows.indexOfFirst { it.tiles.isNotEmpty() || it.phase != NotflixRowPhase.READY }
                if (first >= 0) request(first, 0)
                else if (notflixKidsNeedsTmdbKey(state)) {
                    moves.expected = "kids-integrations|kids-integrations"
                    runCatching { kidsIntegrationsRequester.requestFocus() }
                }
                else if (noSources) {
                    moves.expected = "add-addons|add-addons"
                    runCatching { addonsRequester.requestFocus() }
                }
                else if (state.notflixCatalog.configured) {
                    moves.expected = "retry|retry"
                    runCatching { retryRequester.requestFocus() }
                } else navigation.focusTop()
            }
        }
    }

    // Notflix Launcher: the Live TV and Apps rows sit under Notflix's own rows. Notflix moves
    // focus row by row itself, so going into and out of them is wired up here.
    val launcherRowsRequester = remember { FocusRequester() }
    var launcherRowsFocused by remember { mutableStateOf(false) }
    val launcherFocusManager = androidx.compose.ui.platform.LocalFocusManager.current
    fun focusLauncherRows() {
        scope.launch {
            val last = column.layoutInfo.totalItemsCount - 1
            if (last < 0) return@launch
            column.scrollToItem(last)
            androidx.compose.runtime.withFrameNanos { }
            runCatching { launcherRowsRequester.requestFocus() }
        }
    }
    fun returnFromLauncherRows() {
        val last = rows.indexOfLast { it.tiles.isNotEmpty() || it.phase != NotflixRowPhase.READY }
        if (last >= 0) request(last, 0) else focusHeroOrFirst()
    }

    fun restore(fromTop: Boolean = false): Boolean {
        val original = memory.focus
        val replacement = original?.rowKey?.let { presentation.notflixCatalog.focusAliases[it] }
        val saved = if (original != null && rows.none { it.key == original.rowKey } && rows.any { it.key == replacement })
            original.copy(rowKey = requireNotNull(replacement)) else original
        if (saved != original) memory.focus = saved
        if (saved?.rowKey == "hero" && hero != null) { focusHeroOrFirst(); return true }
        else if (saved != null) {
            when (val result = resolveNotflixFocus(saved, rows.map { row ->
                NotflixFocusRow(row.key, row.phase, row.tiles.map { NotflixFocusItem(it.key, it.canonical) })
            }, state.notflixCatalog.configured)) {
                is NotflixFocusResolution.Item -> request(result.row, result.index)
                NotflixFocusResolution.Top -> if (fromTop) focusHeroOrFirst() else navigation.focusTop()
                NotflixFocusResolution.Wait -> return false
            }
        } else focusHeroOrFirst()
        return true
    }

    DisposableEffect(navigation, memory) {
        navigation.homeDown = { restore(true) }
        navigation.homeEntry = {
            cancelMoves()
            scope.launch { column.scrollToItem(0); navigation.homeAtTop = true }
        }
        navigation.homeCancelFocus = { cancelMoves() }
        navigation.homeNeedsFocusRepair = {
            moves.expected != null || (!initialPlacement && memory.focus != null) ||
                notflixFocusNeedsRepair(memory.focus, latestRows.map { row ->
                    NotflixFocusRow(row.key, row.phase, row.tiles.map { NotflixFocusItem(it.key, it.canonical) })
                }, latestConfigured)
        }
        onDispose {
            memory.columnIndex = column.firstVisibleItemIndex
            memory.columnOffset = column.firstVisibleItemScrollOffset
            rowStates.forEach { (key, value) -> memory.rowScroll[key] = value.firstVisibleItemIndex to value.firstVisibleItemScrollOffset }
            navigation.homeDown = null
            navigation.homeEntry = null
            navigation.homeCancelFocus = null
            navigation.homeNeedsFocusRepair = null
            // Keep browsing geometry across child destinations; explicit top focus resets it.
            if (navigation.topFocused) navigation.homeBrowsing = false
            navigation.homeAtTop = true
        }
    }
    // Update callbacks without disposing the session bridge when only data changes.
    SideEffect { navigation.homeDown = { restore(true) } }
    // M32: `moving` only gates the reconciliation below. Reading it as an effect key restarted this
    // body and recomposed Home on every move start/end; observe it inside the coroutine instead.
    LaunchedEffect(rows, hero?.id, state.notflixCatalog.configured) {
        snapshotFlow { moving to (undoFocus?.hasFocus == true) }.collectLatest { (isMoving, undoFocused) ->
            if (undoFocused) return@collectLatest
            if (!initialPlacement && state.notflixCatalog.configured && !navigation.topFocused && !navigation.interacted) {
                if (freshBillboardEntry && hero != null && previewSession?.binding != null && !reducedHome) {
                    // Idle Normal entry uses the Home header. Down enters the primary CTA and pauses rotation.
                    memory.editorialAction = "play"
                    // Keep content focus under the intro; Back-to-skip must not inherit a root exit target.
                    if (idleHeaderReady) {
                        navigation.focusTop()
                        initialPlacement = true
                    } else initialPlacement = restore()
                } else initialPlacement = restore()
            } else if (!initialPlacement && memory.focus != null && !navigation.topFocused) {
                initialPlacement = restore()
            } else if (initialPlacement && !navigation.topFocused && !isMoving) {
                val saved = memory.focus
                // The empty-state actions (Retry, KIDS Integrations) are not rows: never bounce them to the top bar.
                val emptyAction = saved?.rowKey in NOTFLIX_EMPTY_ACTION_KEYS
                if (emptyAction && rows.any { it.tiles.isNotEmpty() }) focusHeroOrFirst()
                else if (saved != null && saved.rowKey != "hero" && !emptyAction && rows.none { row ->
                        row.key == saved.rowKey && row.tiles.any { it.key == saved.itemKey }
                    }) restore()
                else if (saved != null && saved.rowKey != "hero" && !emptyAction) {
                    val rowIndex = rows.indexOfFirst { it.key == saved.rowKey }
                    val index = rows.getOrNull(rowIndex)?.tiles?.indexOfFirst { it.key == saved.itemKey } ?: -1
                    if (index >= 0 && (saved.index != index || saved.rowIndex != rowIndex)) {
                        val updated = saved.copy(index = index, rowIndex = rowIndex)
                        memory.focus = updated; focused = updated
                    }
                }
            }
        }
    }
    LaunchedEffect(memory, previewSession?.binding, freshBillboardEntry, reducedHome, hero != null, idleHeaderReady) {
        if (freshBillboardEntry && hero != null && previewSession?.binding != null && !reducedHome && idleHeaderReady) {
            // Chrome can be subcomposed after Home's first effect. Wait for registration,
            // and never override a real key/action that arrived during initial layout.
            repeat(2) { withFrameNanos { } }
            if (!navigation.interacted && !billboardLaunched) navigation.focusTop()
        }
    }
    LaunchedEffect(navigation.topFocused) {
        if (navigation.topFocused) { expanded = null; memory.focus = memory.focus?.copy(expanded = false) }
    }
    // The action cursor belongs to one expanded visit; collapse, another title or another context drops it.
    LaunchedEffect(expanded, previewSession?.binding) { if (cardCursor?.identity != expanded) cardCursor = null }
    // M32: focus was this effect's key, so every navigation step invalidated Home's composition.
    // Observe the record inside the coroutine; the expand delay and callback order are unchanged.
    LaunchedEffect(Unit) {
        snapshotFlow { Triple(focused?.rowKey, focused?.itemKey, navigation.topFocused) }
            .collectLatest { (rowKey, itemKey, topFocused) ->
                if (topFocused) return@collectLatest
                val saved = focused?.takeIf { it.rowKey == rowKey && it.itemKey == itemKey } ?: return@collectLatest
                if (saved.rowKey == "hero") return@collectLatest
                val row = latestRows.find { it.key == saved.rowKey } ?: return@collectLatest
                val tile = row.tiles.find { it.key == saved.itemKey } ?: return@collectLatest
                tile.meta?.let(latestOnFocusedMeta)
                if (!row.wide && tile.meta != null && expanded != "${row.key}|${tile.key}" &&
                    NotflixBrowseStyle.expandOnHover.value) {
                    delay(cardOpenDelayMs)
                    if (!navigation.topFocused) {
                        expanded = "${row.key}|${tile.key}"
                        memory.focus = saved.copy(expanded = true)
                    }
                }
            }
    }
    LaunchedEffect(hero?.let(::notflixMetaKey), navigation.topFocused) {
        val selected = hero
        if (selected != null && !navigation.topFocused && memory.focus?.rowKey == "hero" &&
            memory.focus?.canonicalKey != notflixMetaKey(selected)) {
            val record = NotflixFocusRecord("hero", notflixMetaKey(selected), notflixMetaKey(selected), selectedEditorial, -1)
            focused = record; memory.focus = record
            onFocusedMeta(selected)
        }
    }
    var showQuickPick by remember { mutableStateOf(false) }
    val showWatchToday by NotflixCountryPreference.showWatchToday.collectAsState()
    val isKidsMode = com.nuvio.tv.core.profile.isKidsAgeLimit(state.ageLimit)
    val quickPickAvailable = showWatchToday && rows.any { it.tiles.isNotEmpty() } && fullscreenTrailer == null
    val quickPickBarLabel = stringResource(if (isKidsMode) R.string.quick_pick_kids_title else R.string.quick_pick_title)
    DisposableEffect(navigation, quickPickAvailable, quickPickBarLabel) {
        if (quickPickAvailable) {
            navigation.homeQuickPick = { showQuickPick = true }
            navigation.homeQuickPickLabel = quickPickBarLabel
        } else {
            navigation.homeQuickPick = null
            navigation.homeQuickPickLabel = null
        }
        onDispose {
            navigation.homeQuickPick = null
            navigation.homeQuickPickLabel = null
        }
    }
    // M32: candidate and scroll/focus gating were computed in composition; every move recomposed the
    // whole screen. Publish both from one snapshot flow so the session only hears real changes.
    LaunchedEffect(previewSession) {
        val session = previewSession ?: return@LaunchedEffect
        snapshotFlow {
            val saved = focused?.takeIf {
                actualPreviewSession === session && actualPreviewFocus == "${it.rowKey}|${it.itemKey}" && !navigation.topFocused
            }
            val row = saved?.let { s -> latestRows.find { it.key == s.rowKey && !it.wide && it.phase == NotflixRowPhase.READY } }
            val tile = row?.tiles?.find { "${row.key}|${it.key}" == actualPreviewFocus }
            val meta = tile?.meta?.let { latestEnriched[it.id] ?: it }
            val candidate = session.binding?.let { binding ->
                if (row != null && tile != null && meta != null) {
                    val identity = "${row.key}|${tile.key}"
                    PreviewCandidate(PreviewVisit(binding, identity, notflixMetaKey(meta), previewFocusEpoch),
                        meta, expanded == identity)
                } else null
            }
            candidate to (moving || column.isScrollInProgress || rowStates.values.any { it.isScrollInProgress } || cwOptions != null || showQuickPick)
        }.collectLatest { (candidate, blocked) -> session.card(candidate, blocked) }
    }
    DisposableEffect(previewSession) { onDispose { previewSession?.card(null, true) } }
    // Notflix Launcher: the remote's Home button while already on Home (or a single tap from elsewhere)
    // returns to the billboard, the launcher's "Home goes to the top" behaviour.
    val seenTopTrigger = remember { intArrayOf(scrollToTopTrigger) }
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger == seenTopTrigger[0]) return@LaunchedEffect
        seenTopTrigger[0] = scrollToTopTrigger
        cardCursor = null
        previewSession?.cancel()
        memory.focus = null
        focusHeroOrFirst()
    }
    BackHandler(!navigation.topFocused) {
        // M32: one handler reads the action cursor at event time; the second handler's enabled flag
        // was a composition read. Back inside the panel still returns to the card itself.
        if (cardCursor != null) { cardCursor = null; return@BackHandler }
        previewSession?.cancel()
        val saved = memory.focus
        // Notflix Launcher: Back walks out one step at a time, like Netflix: to the start of the row,
        // then up to the top of Home, then into the side menu.
        if (saved != null && saved.rowKey != "hero" && saved.index > 0) {
            val index = rows.indexOfFirst { it.key == saved.rowKey }
            if (index >= 0) request(index, 0) else navigation.leaveContent()
        } else if (saved != null && saved.rowKey != "hero" && hero != null) {
            focusHeroOrFirst()
        } else navigation.leaveContent()
    }
    // All scrolling comes from explicit row navigation/one expansion edge adjustment.
    val noAutomaticScroll = remember { object : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
    } }
    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Menu && rows.any { it.tiles.isNotEmpty() }) {
                    showQuickPick = !showQuickPick
                    true
                } else false
            }
    ) {
    // Notflix Launcher: the focused title's art behind the rows while browsing (Settings > Home > Browsing).
    val immersive by NotflixBrowseStyle.immersiveBackground.collectAsState()
    val immersiveUrl by produceState<String?>(null, immersive, reducedHome) {
        if (!immersive || reducedHome) { value = null; return@produceState }
        snapshotFlow {
            val record = focused
            if (!navigation.homeBrowsing || navigation.topFocused || record == null) null
            else latestRows.firstOrNull { it.key == record.rowKey }?.tiles?.firstOrNull { it.key == record.itemKey }
                ?.let { it.backdrop ?: it.meta?.background ?: it.meta?.landscapePoster }?.takeIf { it.isNotBlank() }
        }.distinctUntilChanged().collectLatest { next ->
            // Held keys skip the titles passed on the way; only a resting focus loads art.
            if (next != null) delay(380)
            value = next
        }
    }
    if (immersive && !reducedHome) NotflixImmersiveBackground(immersiveUrl, previewSession?.binding ?: state.notflixCatalog.context)
    CompositionLocalProvider(LocalBringIntoViewSpec provides noAutomaticScroll) {
        LazyColumn(
            state = column, contentPadding = PaddingValues(bottom = 24.dp),
            // Perf: the Notflix shell root paints the background; a second full-screen fill here was pure overdraw.
            modifier = Modifier.fillMaxSize()
                .focusRequester(contentRequester).focusGroup().testTag("notflix-home")
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown && undoFocus?.requester != null) {
                        cancelMoves(); undoFocus.enter { restore() }
                    } else false
                }
        ) {
            item("editorial") {
                Column(Modifier.fillMaxWidth()) {
                    if (hero != null) {
                        fun selectEditorial(position: Int, manual: Boolean) {
                            val target = position.coerceIn(heroes.indices)
                            editorial = target; editorialKey = notflixMetaKey(heroes[target])
                            memory.editorialIndex = target; memory.editorialKey = editorialKey
                            if (manual) manualEditorialEpoch++
                        }
                        fun recordHero(action: BillboardAction) {
                            if (!acceptFocus("hero|${notflixMetaKey(hero)}")) return
                            navigation.topFocused = false
                            navigation.homeAtTop = true
                            memory.editorialAction = if (action == BillboardAction.PLAY) "play" else "info"
                            editorialKey = notflixMetaKey(hero); memory.editorialKey = editorialKey
                            onFocusedMeta(hero)
                            val record = NotflixFocusRecord("hero", notflixMetaKey(hero), notflixMetaKey(hero), selectedEditorial, -1)
                            focused = record; memory.focus = record
                        }
                        fun activateHero(action: BillboardAction) {
                            if (billboardLaunched || (previewSession != null && !previewSession.billboardReady)) return
                            billboardLaunched = true
                            previewSession?.cancel(); cancelMoves()
                            moves.expected = "hero|${notflixMetaKey(hero)}"
                            recordHero(action)
                            HeroBackdropState.update(hero.background ?: hero.landscapePoster ?: hero.poster)
                            if (action == BillboardAction.PLAY) onPlay?.invoke(hero.id, hero.apiType, hero.sourceAddonBaseUrl.orEmpty())
                            else onDetail(hero.id, hero.apiType, hero.sourceAddonBaseUrl.orEmpty())
                        }
                        val billboardContext = LocalContext.current
                        LaunchedEffect(selectedEditorial, heroes) {
                            if (heroes.size <= 1) return@LaunchedEffect
                            val next = heroes[(selectedEditorial + 1) % heroes.size]
                            val loader = SingletonImageLoader.get(billboardContext)
                            (next.background ?: next.landscapePoster)?.takeIf { it.isNotBlank() }?.let { url ->
                                loader.enqueue(ImageRequest.Builder(billboardContext).data(url).size(1280, 720).build())
                            }
                            next.logo?.takeIf { it.isNotBlank() }?.let { logo ->
                                loader.enqueue(ImageRequest.Builder(billboardContext).data(logo).build())
                            }
                        }
                        NotflixBillboard(hero, selectedEditorial, heroes.size, previewSession?.binding, reducedHome,
                            eligible = rotationReady,
                            manualEpoch = manualEditorialEpoch, infoRequester = heroRequester, playRequester = heroPlayRequester,
                            liveAllowed = { previewSession?.billboardRotationReady == true },
                            onAdvance = { selectEditorial((selectedEditorial + 1) % heroes.size, false) },
                            onSelect = { selectEditorial(it, true) }, onInteraction = { editorialInteracting = it }, onFocus = ::recordHero,
                            onKey = { action, key ->
                                when (key) {
                                    Key.MediaPlayPause, Key.MediaPlay -> if (onPlay != null) activateHero(BillboardAction.PLAY)
                                    Key.DirectionUp -> if (onUpFromTop?.invoke() != true) navigation.focusTop()
                                    Key.DirectionDown -> rows.indexOfFirst { it.tiles.isNotEmpty() || it.phase != NotflixRowPhase.READY }
                                        .takeIf { it >= 0 }?.let { request(it, 0) }
                                    Key.DirectionLeft, Key.DirectionRight -> {
                                        val step = if ((key == Key.DirectionRight) != rtl) 1 else -1
                                        when {
                                            onPlay != null && action == BillboardAction.PLAY && step > 0 -> heroRequester.requestFocus()
                                            onPlay != null && action == BillboardAction.INFO && step < 0 -> heroPlayRequester.requestFocus()
                                            // Notflix Launcher: Left from the first button opens the side menu.
                                            !navigation.hasTopBar && step < 0 &&
                                                (onPlay == null || action == BillboardAction.PLAY) -> navigation.leaveContent()
                                            else -> selectEditorial((selectedEditorial + step).coerceIn(heroes.indices), true)
                                        }
                                    }
                                    else -> Unit
                                }
                            }, onInfo = { activateHero(BillboardAction.INFO) },
                            onPlay = onPlay?.let { { activateHero(BillboardAction.PLAY) } }, rotationProgress = rotationProgress)
                    } else Spacer(Modifier.height((Spec.NAV_HEIGHT + 12).dp))
                }
            }
            itemsIndexed(rows, key = { _, row -> row.key }, contentType = { _, row -> if (row.wide) "notflix-row-wide" else "notflix-row-portrait" }) { rowIndex, row ->
                if (row.tiles.isNotEmpty() || row.phase != NotflixRowPhase.READY) {
                    val savedScroll = memory.rowScroll[row.key]
                    val horizontal = rememberLazyListState(savedScroll?.first ?: 0, savedScroll?.second ?: 0)
                    DisposableEffect(row.key, horizontal) {
                        rowStates[row.key] = horizontal
                        onDispose {
                            memory.rowScroll[row.key] = horizontal.firstVisibleItemIndex to horizontal.firstVisibleItemScrollOffset
                            rowStates.remove(row.key)
                        }
                    }
                    NotflixRow(row, horizontal, enriched, expanded, requesters,
                        loadLocalizedPoster = loadLocalizedPoster,
                        posterLanguage = locale.toLanguageTag(),
                        cwCustomPosterActive = com.nuvio.tv.core.poster.patternForScreen(
                            state.customPosterUrlPattern,
                            com.nuvio.tv.core.poster.CustomPosterScreen.CONTINUE_WATCHING,
                            state.customPosterEnabledScreens
                        ).isNotBlank(),
                        preview = previewSession, onActualFocus = ::recordActualFocus,
                        cardActions = cardActions, canPlay = onPlay != null, forward = !rtl, cursor = { cardCursor },
                        onCursor = { navigation.interacted = true; cardCursor = it },
                        onOpenFullscreen = { tile, identity ->
                            val meta = tile.meta
                            val source = previewSession?.playingSource(identity)
                            if (meta != null && source != null) {
                                val position = previewSession.currentPositionMs()
                                previewSession.cancel()
                                fullscreenTrailer = NotflixFullscreenTrailer(
                                    identity = identity,
                                    title = meta.name,
                                    logo = meta.logo,
                                    source = source,
                                    startPositionMs = position,
                                    meta = meta,
                                    base = rowCatalogBase(state, row.key)
                                        .ifBlank { meta.sourceAddonBaseUrl.orEmpty() },
                                    actionIndex = cardCursor?.takeIf { it.identity == identity }?.index ?: 0
                                )
                            }
                        },
                        onAction = { tile, action ->
                            val meta = tile.meta
                            val identity = "${row.key}|${tile.key}"
                            val base = rowCatalogBase(state, row.key).ifBlank { meta?.sourceAddonBaseUrl.orEmpty() }
                            if (meta != null) when (action) {
                                NotflixCardAction.PLAY, NotflixCardAction.INFO -> {
                                    previewSession?.cancel()
                                    cancelMoves()
                                    moves.expected = identity
                                    recordTile(rowIndex, row, row.tiles.indexOfFirst { it.key == tile.key }, tile)
                                    HeroBackdropState.update(tile.backdrop ?: meta.backdropUrl)
                                    if (action == NotflixCardAction.PLAY) onPlay?.invoke(meta.id, meta.apiType, base)
                                    else onDetail(meta.id, meta.apiType, base)
                                }
                                NotflixCardAction.LIBRARY -> cardActions?.onLibrary?.invoke(meta, base)
                                NotflixCardAction.WATCHED -> cardActions?.onWatched?.invoke(meta)
                                NotflixCardAction.SOUND -> previewSession?.toggleSound(identity)
                                NotflixCardAction.HIDE -> cardActions?.onHide?.invoke(meta)
                            }
                        },
                        onStatusFocused = statusFocus@ {
                            recordStatus(rowIndex, row)
                        },
                        onFocused = tileFocus@ { index, tile ->
                            recordTile(rowIndex, row, index, tile)
                        },
                        onKey = { index, key ->
                            navigation.interacted = true
                            previewSession?.cancel()
                            when (key) {
                                Key.DirectionRight, Key.DirectionLeft -> {
                                    val step = if ((key == Key.DirectionRight) != rtl) 1 else -1
                                    // Several repeat/down events can arrive before the focus job
                                    // completes. Advance from its pending target, not the old node.
                                    val pending = moves.expected?.let { expected -> row.tiles.indexOfFirst { "${row.key}|${it.key}" == expected } }
                                        ?.takeIf { it >= 0 } ?: index
                                    // Notflix Launcher: Left past the first card opens the side menu.
                                    if (!navigation.hasTopBar && step < 0 && pending == 0) navigation.leaveContent()
                                    else request(rowIndex, (pending + step).coerceIn(0, row.tiles.lastIndex.coerceAtLeast(0)))
                                }
                                Key.DirectionUp -> {
                                    val previous = (rowIndex - 1 downTo 0).firstOrNull { rows[it].tiles.isNotEmpty() || rows[it].phase != NotflixRowPhase.READY }
                                    if (previous == null) { if (hero != null) focusHeroOrFirst() else navigation.focusTop() }
                                    else request(previous, index)
                                }
                                Key.DirectionDown -> (rowIndex + 1 until rows.size)
                                    .firstOrNull { rows[it].tiles.isNotEmpty() || rows[it].phase != NotflixRowPhase.READY }
                                    ?.let { request(it, index) } ?: focusLauncherRows()
                                else -> Unit
                            }
                        }, onClick = { tile ->
                            previewSession?.cancel()
                            cancelMoves()
                            moves.expected = "${row.key}|${tile.key}"
                            recordTile(rowIndex, row, row.tiles.indexOfFirst { it.key == tile.key }, tile)
                            when {
                                tile.meta != null -> {
                                    HeroBackdropState.update(tile.backdrop ?: tile.meta.backdropUrl)
                                    val base = rowCatalogBase(state, row.key).ifBlank { tile.meta.sourceAddonBaseUrl.orEmpty() }
                                    if (com.nuvio.tv.data.local.NotflixDirectPlayPreference.enabled.value && onPlay != null) {
                                        onPlay(tile.meta.id, tile.meta.apiType, base)
                                    } else {
                                        onDetail(tile.meta.id, tile.meta.apiType, base)
                                    }
                                }
                                tile.cw != null -> onContinue(tile.cw)
                                tile.folder != null -> onFolder(tile.folder.first, tile.folder.second)
                                tile.seeAllCatalog != null -> onSeeAllCatalog(
                                    tile.seeAllCatalog.first,
                                    tile.seeAllCatalog.second,
                                    tile.seeAllCatalog.third
                                )
                            }
                        }, onLongPress = { tile ->
                            previewSession?.cancel()
                            cancelMoves()
                            moves.expected = "${row.key}|${tile.key}"
                            recordTile(rowIndex, row, row.tiles.indexOfFirst { it.key == tile.key }, tile)
                            if (tile.cw != null) cwOptions = tile.cw
                            else tile.meta?.let {
                                val base = rowCatalogBase(state, row.key).ifBlank { it.sourceAddonBaseUrl.orEmpty() }
                                if (com.nuvio.tv.data.local.NotflixDirectPlayPreference.enabled.value) {
                                    HeroBackdropState.update(tile.backdrop ?: it.backdropUrl)
                                    onDetail(it.id, it.apiType, base)
                                } else {
                                    onLongPress(it, base)
                                }
                            }
                        }, onRetry = { row.folderTarget?.let { onFolder(it.first, it.second) } ?: onRetry() })
                }
            }
            item("launcher_rows") {
                Column(
                    Modifier.fillMaxWidth().padding(top = 8.dp)
                        .focusRequester(launcherRowsRequester)
                        .focusGroup()
                        .onFocusChanged { state ->
                            val entered = state.hasFocus && !launcherRowsFocused
                            launcherRowsFocused = state.hasFocus
                            if (entered) {
                                navigation.topFocused = false
                                scope.launch { column.animateScrollToItem((column.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)) }
                            }
                        }
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                                val moved = launcherFocusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Up)
                                if (!moved || !launcherRowsFocused) returnFromLauncherRows()
                                true
                            } else false
                        }
                ) {
                    com.nuvio.tv.livetv.home.LiveTvHomeRow(
                        above = true,
                        startPadding = Spec.GUTTER.dp,
                        takeInitialFocus = false
                    )
                    if (showAppsRow) {
                        com.nuvio.tv.ui.components.InstalledAppsHomeRow(startPadding = Spec.GUTTER.dp)
                    }
                }
            }
            if (rows.none { it.tiles.isNotEmpty() } && rows.none { it.phase == NotflixRowPhase.PENDING }) {
                item("empty") {
                    Column(Modifier.padding(horizontal = Spec.GUTTER.dp, vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        val kidsNeedsKey = notflixKidsNeedsTmdbKey(state)
                        if (state.ageLimit != null) {
                            if (kidsNeedsKey) {
                                Text(stringResource(R.string.notflix_kids_tmdb_required), color = Spec.Secondary, fontSize = 18.sp)
                            } else {
                                Text(stringResource(R.string.notflix_age_empty), color = Spec.Secondary, fontSize = 18.sp)
                                if (!state.ageTmdbKeyAvailable) {
                                    Text(stringResource(R.string.notflix_age_empty_no_tmdb), color = Spec.Secondary, fontSize = 16.sp)
                                }
                            }
                        } else if (noSources) {
                            Text(stringResource(R.string.notflix_no_sources_title), color = Spec.Text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.notflix_no_sources_body), color = Spec.Secondary, fontSize = 16.sp, lineHeight = 22.sp)
                            Text(stringResource(R.string.notflix_no_sources_account), color = Spec.Secondary, fontSize = 16.sp, lineHeight = 22.sp)
                            NotflixAction(stringResource(R.string.notflix_no_sources_action),
                                Modifier.focusRequester(addonsRequester).onFocusChanged {
                                    if (it.isFocused && acceptFocus("add-addons|add-addons")) {
                                        navigation.topFocused = false
                                        focused = NotflixFocusRecord("add-addons", "add-addons", "", 0, -1)
                                        memory.focus = focused
                                    }
                                }.testTag("notflix-add-addons"),
                                onClick = onOpenAddons)
                        } else {
                            Text(if (!state.notflixCatalog.configured) stringResource(R.string.notflix_loading_catalogs)
                                else state.error ?: stringResource(R.string.notflix_no_content),
                                color = Spec.Secondary, fontSize = 18.sp)
                        }
                        if (kidsNeedsKey) {
                            NotflixAction(stringResource(R.string.settings_integration),
                                Modifier.focusRequester(kidsIntegrationsRequester).onFocusChanged {
                                    if (it.isFocused && acceptFocus("kids-integrations|kids-integrations")) {
                                        navigation.topFocused = false
                                        focused = NotflixFocusRecord("kids-integrations", "kids-integrations", "", 0, -1)
                                        memory.focus = focused
                                    }
                                }.testTag("notflix-kids-integrations"),
                                onClick = onOpenIntegrations)
                        }
                        if (state.notflixCatalog.configured) NotflixAction(stringResource(R.string.notflix_retry), Modifier.focusRequester(retryRequester)
                            .onFocusChanged {
                                if (it.isFocused && acceptFocus("retry|retry")) {
                                    navigation.topFocused = false
                                    focused = NotflixFocusRecord("retry", "retry", "", 0, -1)
                                    memory.focus = focused
                                }
                            }.testTag("notflix-retry"), onClick = onRetry)
                    }
                }
            }
        }
    }
    fullscreenTrailer?.let { trailer ->
        NotflixFullscreenTrailerOverlay(
            trailer = trailer,
            onPlay = {
                fullscreenTrailer = null
                pendingFullscreenReturn = null
                cardCursor = null
                onPlay?.invoke(trailer.meta.id, trailer.meta.apiType, trailer.base)
            },
            onClose = { restore, position ->
                fullscreenTrailer = null
                pendingFullscreenReturn = NotflixFullscreenReturn(
                    trailer.identity,
                    position.takeIf { restore },
                    trailer.actionIndex
                )
            }
        )
    }
    }
    if (showQuickPick) {
        val quickPool = remember(rows, enriched) {
            rows.asSequence()
                .flatMap { it.tiles.asSequence() }
                .mapNotNull { tile -> tile.meta?.let { enriched[it.id] ?: it } }
                .distinctBy { "${it.apiType.lowercase()}:${it.id.lowercase()}" }
                .toList()
        }
        val quickMyList = remember(myListRow, enriched) {
            myListRow?.catalog?.items.orEmpty().map { enriched[it.id] ?: it }
        }
        NotflixQuickPickDialog(
            pool = quickPool,
            myList = quickMyList,
            watchedMovieIds = state.watchedMovieIds,
            watchedSeriesIds = state.fullyWatchedSeriesIds,
            isKids = isKidsMode,
            localize = localizePick,
            onDismiss = { showQuickPick = false; restore() },
            onPlay = onPlay?.let { play ->
                { meta ->
                    showQuickPick = false
                    play(meta.id, meta.apiType, meta.sourceAddonBaseUrl.orEmpty())
                }
            },
            onDetails = { meta ->
                showQuickPick = false
                HeroBackdropState.update(meta.background ?: meta.landscapePoster ?: meta.poster)
                onDetail(meta.id, meta.apiType, meta.sourceAddonBaseUrl.orEmpty())
            }
        )
    }
    cwOptions?.let { selected ->
        ContinueWatchingOptionsDialog(
            item = selected,
            onDismiss = { cwOptions = null; restore() },
            onRemove = {
                val removedId = selected.contentId()
                memory.retainedCw = memory.retainedCw.filterNot { it.contentId() == removedId }
                onRemoveContinue(selected)
                cwOptions = null
                restore()
            },
            onDetails = { cwOptions = null; onDetail(selected.contentId(), selected.contentType(), "") },
            onStartFromBeginning = { cwOptions = null; onContinueFromBeginning(selected) },
            showPlayManually = showContinueManually,
            onPlayManually = { cwOptions = null; onContinueManually(selected) }
        )
    }
}

private fun rowCatalogBase(state: HomeUiState, key: String) = state.notflixCatalog.rows.firstOrNull { it.key == key }?.catalog?.addonBaseUrl.orEmpty()

private val NotflixSnappyEasing = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)

private val directions = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)

/** Presses closer together than this are a held key: rows jump instead of gliding so focus never lags. */
private const val NOTFLIX_HOLD_GAP_MS = 140L

internal fun KeyEvent.toCardKey(): NotflixCardKey = when (nativeKeyEvent.keyCode) {
    android.view.KeyEvent.KEYCODE_DPAD_UP -> NotflixCardKey.UP
    android.view.KeyEvent.KEYCODE_DPAD_DOWN -> NotflixCardKey.DOWN
    android.view.KeyEvent.KEYCODE_DPAD_LEFT -> NotflixCardKey.LEFT
    android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> NotflixCardKey.RIGHT
    android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER, android.view.KeyEvent.KEYCODE_NUMPAD_ENTER -> NotflixCardKey.CENTER
    else -> NotflixCardKey.OTHER
}

@Composable
private fun NotflixRow(
    row: NotflixDisplayRow, horizontal: LazyListState, enriched: Map<String, MetaPreview>, expanded: String?,
    requesters: MutableMap<String, FocusRequester>, preview: NotflixPreviewSession?, onActualFocus: (String, Boolean) -> Unit,
    loadLocalizedPoster: (suspend (MetaPreview, String) -> String?)?,
    posterLanguage: String,
    cwCustomPosterActive: Boolean = false,
    cardActions: NotflixCardActionsHost?, canPlay: Boolean, forward: Boolean, cursor: () -> NotflixCardCursor?,
    onCursor: (NotflixCardCursor?) -> Unit, onAction: (NotflixTile, NotflixCardAction) -> Unit,
    onFocused: (Int, NotflixTile) -> Unit,
    onStatusFocused: () -> Unit,
    onKey: (Int, Key) -> Unit, onClick: (NotflixTile) -> Unit, onLongPress: (NotflixTile) -> Unit, onRetry: () -> Unit,
    onOpenFullscreen: (NotflixTile, String) -> Unit
) {
    val density = LocalDensity.current
    val context = LocalContext.current
    val reducedMotion = LocalNotflixPresentation.current.reduceHomeMotion
    val cardSize = LocalNotflixPresentation.current.cardSize
    val (prefetchW, prefetchH) = remember(density, cardSize, row.wide) {
        with(density) {
            if (row.wide) {
                Spec.wideWidth(cardSize).dp.roundToPx() to Spec.wideHeight(cardSize).dp.roundToPx()
            } else {
                Spec.posterWidth(cardSize).dp.roundToPx() to Spec.posterHeight(cardSize).dp.roundToPx()
            }
        }
    }
    LaunchedEffect(horizontal, row.tiles, prefetchW, prefetchH, row.wide) {
        if (row.tiles.isEmpty()) return@LaunchedEffect
        val loader = SingletonImageLoader.get(context)
        val warmed = HashSet<String>()
        snapshotFlow {
            if (horizontal.isScrollInProgress) null
            else horizontal.layoutInfo.visibleItemsInfo.lastOrNull()?.index
        }.distinctUntilChanged().collectLatest { lastVisible ->
            if (lastVisible == null) return@collectLatest
            delay(60)
            val start = lastVisible + 1
            val end = minOf(lastVisible + 3, row.tiles.lastIndex)
            for (i in start..end) {
                val t = row.tiles[i]
                val url = (if (row.wide || Spec.CARD_LANDSCAPE) t.backdrop ?: t.poster else t.poster)
                    ?.takeIf { it.isNotBlank() } ?: continue
                if (warmed.add(url)) {
                    val fallbackPoster = t.meta?.rawPosterUrl
                    loader.enqueue(
                        ImageRequest.Builder(context).data(url).size(prefetchW, prefetchH).apply {
                            if (!fallbackPoster.isNullOrBlank() && fallbackPoster != url) {
                                memoryCacheKeyExtras(
                                    mapOf(com.nuvio.tv.core.image.CustomPosterFallbackInterceptor.FALLBACK_URL_KEY to fallbackPoster)
                                )
                            }
                        }.build()
                    )
                }
            }
        }
    }
    LaunchedEffect(expanded, reducedMotion, cardSize) {
        val target = row.tiles.indexOfFirst { "${row.key}|${it.key}" == expanded }
        if (target >= 0) {
            val focusedTile = row.tiles[target]
            val backdropUrl = (focusedTile.backdrop ?: focusedTile.meta?.background ?: focusedTile.meta?.landscapePoster)
                ?.takeIf { it.isNotBlank() }
            if (backdropUrl != null) {
                SingletonImageLoader.get(context).enqueue(
                    ImageRequest.Builder(context).data(backdropUrl).size(1280, 720).build()
                )
            }
            withFrameNanos { }
            val info = horizontal.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
            if (info != null) {
                val overflow = info.offset + with(density) { (NotflixBrowseStyle.expandedWidth(cardSize) + 8).dp.toPx() } - horizontal.layoutInfo.viewportEndOffset
                if (overflow > 0) {
                    if (reducedMotion) horizontal.scrollBy(overflow) else horizontal.animateScrollBy(overflow)
                }
            }
        }
    }
    // Notflix Launcher: the row you are in reads at full strength, the others step back slightly.
    var rowHasFocus by remember { mutableStateOf(false) }
    val titleAlpha by animateFloatAsState(if (rowHasFocus || reducedMotion) 1f else 0.62f,
        tween(260, easing = NotflixBrowseStyle.NetflixEase), label = "notflix-row-title")
    Column(Modifier.fillMaxWidth().onFocusChanged { rowHasFocus = it.hasFocus }.testTag("notflix-row-${row.key}")) {
        val title = if (row.folderTarget != null && row.phase == NotflixRowPhase.ERROR && row.tiles.none { it.meta != null })
            stringResource(R.string.notflix_collection_unavailable, row.title)
            else if (row.empty) stringResource(R.string.notflix_collection_empty, row.title) else if (row.tiles.isEmpty() && row.folderTarget == null) row.title else when (row.phase) {
            NotflixRowPhase.PENDING -> stringResource(R.string.notflix_row_updating, row.title)
            NotflixRowPhase.ERROR -> stringResource(R.string.notflix_row_retained, row.title)
            NotflixRowPhase.READY -> row.title
        }
        Text(title, color = Spec.Text, fontFamily = Spec.BodyFont, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.graphicsLayer { alpha = titleAlpha; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }
                .padding(start = Spec.GUTTER.dp, end = Spec.GUTTER.dp, bottom = 2.dp))
        if (row.tiles.isEmpty()) {
            val requester = remember { FocusRequester() }
            DisposableEffect(row.key) {
                requesters["${row.key}|status"] = requester
                onDispose { requesters.remove("${row.key}|status") }
            }
            NotflixAction(stringResource(if (row.folderTarget != null) R.string.notflix_collection_see_all else if (row.phase == NotflixRowPhase.ERROR) R.string.notflix_retry_load else R.string.notflix_loading),
                Modifier.focusRequester(requester).padding(horizontal = Spec.GUTTER.dp, vertical = 24.dp)
                    .onFocusChanged { if (it.isFocused) onStatusFocused() }
                    .testTag("notflix-status-${row.key}")
                    .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown && it.key in directions) { onKey(0, it.key); true } else false }, onRetry)
        } else LazyRow(state = horizontal, contentPadding = PaddingValues(horizontal = Spec.GUTTER.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            itemsIndexed(row.tiles, key = { _, tile -> tile.key }, contentType = { _, tile ->
                when {
                    tile.folder != null -> "folder"
                    tile.seeAllCatalog != null -> "see-all"
                    row.wide -> "wide"
                    else -> "poster"
                }
            }) { index, original ->
                val posterKey = "${original.canonical}|$posterLanguage|$cwCustomPosterActive"
                val localizedPoster by androidx.compose.runtime.produceState(
                    NotflixLocalizedPosters.get(posterKey), original.meta?.id, original.canonical, posterLanguage, loadLocalizedPoster, cwCustomPosterActive
                ) {
                    // Notflix Launcher: a poster already resolved this session is shown straight away. Starting from
                    // null made every card that scrolled back into view show its first poster, then swap (a reload).
                    val known = NotflixLocalizedPosters.get(posterKey)
                    value = known
                    if (known == null && !NotflixLocalizedPosters.contains(posterKey) && !row.wide) {
                        val lookupMeta = original.meta ?: original.cw?.takeIf { !cwCustomPosterActive }?.let { cw ->
                            val id = cw.contentId()
                            val apiType = cw.contentType()
                            MetaPreview(
                                id = id,
                                type = com.nuvio.tv.domain.model.ContentType.fromString(apiType),
                                rawType = apiType,
                                name = original.title,
                                poster = original.poster,
                                posterShape = PosterShape.POSTER,
                                background = original.backdrop,
                                logo = null,
                                description = null,
                                releaseInfo = null,
                                imdbRating = null,
                                genres = emptyList()
                            )
                        }
                        lookupMeta?.let { lookup ->
                            loadLocalizedPoster?.let { load ->
                                val found = load(lookup, posterLanguage)
                                NotflixLocalizedPosters.put(posterKey, found)
                                value = found
                            }
                        }
                    }
                }
                val poster = localizedPoster ?: original.poster
                val tile = original.meta?.let { base ->
                    enriched[base.id]?.let { notflixCardMetadata(base, it) }
                }?.let { meta ->
                    // Promoter (08-11): focus enrichment must not swap the catalog art for another TMDB version.
                    original.copy(meta = meta, title = meta.name, poster = poster ?: meta.poster,
                        backdrop = original.backdrop ?: meta.background ?: meta.landscapePoster)
                } ?: if (poster == original.poster) original else original.copy(poster = poster)
                val identity = "${row.key}|${tile.key}"
                val requester = remember { FocusRequester() }
                DisposableEffect(identity) {
                    requesters[identity] = requester
                    onDispose { requesters.remove(identity) }
                }
                val meta = tile.meta
                // Actions exist only when Home supplies its official callbacks/state; without them the card keeps M15 behaviour.
                val withActions = expanded == identity && !row.wide && meta != null && cardActions != null
                val sound = if (withActions) preview?.sound(identity) else null
                val actions = if (withActions && meta != null && cardActions != null) notflixCardActions(meta, cardActions, sound, canPlay) else emptyList()
                // M44: activating an expanded-card action is a confirmation and sounds like one;
                // these buttons never go through the card clickable (the cursor consumes OK).
                val confirmSound = rememberNotflixConfirmSound()
                LaunchedEffect(withActions, meta?.id) { if (withActions && meta != null) cardActions?.onExpanded?.invoke(meta) }
                val cursorIndex = notflixCardCursorIndex(withActions, cursor, identity, actions.size)
                // Only the expanded card reads the cursor; its artwork border exists while the trailer plays.
                val artworkCursor = withActions && cursor()?.let { it.identity == identity && it.artwork } == true
                val trailerFocused = artworkCursor && preview?.artworkPlaying(identity) == true
                var busyPulse by remember(identity) { mutableIntStateOf(0) }
                var busyPulseIndex by remember(identity) { mutableIntStateOf(-1) }
                // M56: a saving control cannot run a second write, but the press must answer.
                fun activateAction(position: Int) {
                    val action = actions.getOrNull(position) ?: return
                    if (action.enabled) {
                        confirmSound()
                        onAction(tile, action.action)
                    } else if (action.busy) {
                        busyPulseIndex = position
                        busyPulse++
                    }
                }
                // M56: pending flips enabled and recomposes; an armed cursor must not survive that change.
                val actionStates = actions.joinToString(",") { if (it.enabled) "1" else "0" }
                LaunchedEffect(withActions, actionStates) {
                    val current = cursor()
                    if (current != null && current.identity == identity && current.armed) {
                        onCursor(current.copy(armed = false))
                    }
                }
                // Notflix Launcher: the cards beside an open card step back so it stands out (Settings > Home > Browsing).
                val dimAround by NotflixBrowseStyle.dimAroundExpanded.collectAsState()
                val stepBack = dimAround && !reducedMotion && expanded != null && expanded != identity &&
                    expanded.startsWith("${row.key}|")
                val dimAlpha = animateFloatAsState(if (stepBack) 0.45f else 1f,
                    tween(220, easing = NotflixBrowseStyle.NetflixEase), label = "notflix-dim-around")
                // The grown, outlined selected card draws above its neighbours.
                var cardFocused by remember(identity) { mutableStateOf(false) }
                val cardModifier = Modifier.zIndex(if (cardFocused) 1f else 0f).graphicsLayer { alpha = dimAlpha.value; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }.focusRequester(requester).onFocusChanged {
                    cardFocused = it.isFocused
                    if (it.isFocused) onFocused(index, tile)
                    onActualFocus(identity, it.isFocused)
                }
                    .onPreviewKeyEvent { event ->
                        val key = event.toCardKey()
                        val inButtons = cursor()?.identity == identity
                        if (actions.isNotEmpty() && key != NotflixCardKey.OTHER && NotflixBrowseStyle.entersButtons(key, inButtons)) {
                            // Read at event time: down and up of one press can arrive before any recomposition.
                            val current = cursor()
                            val (next, result) = notflixCardKey(current, identity, actions.size, key,
                                event.type == KeyEventType.KeyDown, event.nativeKeyEvent.repeatCount, forward,
                                trailerPlaying = preview?.isPlaying(identity) == true)
                            // The artwork cursor clears even when the key then falls through to row movement.
                            if (next != current) onCursor(next)
                            if (result != NotflixCardKeyResult.Pass) {
                                when (result) {
                                    is NotflixCardKeyResult.Activate -> activateAction(result.index)
                                    NotflixCardKeyResult.ActivateArtwork -> onOpenFullscreen(tile, identity)
                                    NotflixCardKeyResult.ExitDown -> onKey(index, Key.DirectionDown)
                                    else -> Unit
                                }
                                return@onPreviewKeyEvent true
                            }
                        }
                        // Notflix Launcher: the remote's Play key plays the focused title straight away, like Netflix.
                        if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0 &&
                            (event.key == Key.MediaPlayPause || event.key == Key.MediaPlay)) {
                            when {
                                tile.meta != null -> onAction(tile, NotflixCardAction.PLAY)
                                else -> onClick(tile) // Continue Watching resumes; folders and See all open
                            }
                            return@onPreviewKeyEvent true
                        }
                        // The remote's Info button opens the title's details.
                        if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0 &&
                            event.key == Key.Info && tile.meta != null) {
                            onAction(tile, NotflixCardAction.INFO)
                            return@onPreviewKeyEvent true
                        }
                        if (event.type == KeyEventType.KeyDown && event.key in directions) { onKey(index, event.key); true }
                        else false
                    }.testTag("notflix-card-$identity")
                val card: @Composable () -> Unit = {
                    NotflixCard(tile, identity, row.wide, expanded == identity, cardModifier,
                        onLongClick = if (tile.meta != null || tile.cw != null) { { onLongPress(tile) } } else null,
                        // OK on the expanded card with no button selected plays (promoter 08-11); otherwise it opens info.
                        onClick = { actions.firstOrNull { it.action == NotflixCardAction.PLAY && it.enabled }?.let { onAction(tile, it.action) } ?: onClick(tile) },
                        preview = preview, actions = actions, cursorIndex = cursorIndex,
                        trailerFocused = trailerFocused,
                        busyPulse = busyPulse, busyPulseIndex = busyPulseIndex,
                        onActivate = ::activateAction)
                }
                val rank = tile.rank
                val isTileExpanded = expanded == identity
                val renderedCard: @Composable () -> Unit = {
                    if (rank != null) {
                        val scale = cardSize.scale
                        val leadPadding = if (isTileExpanded) 0.dp else ((if (rank >= 10) 114f else 78f) * scale).dp
                        Box(contentAlignment = Alignment.BottomStart) {
                            if (!isTileExpanded) {
                                NotflixTop10RankNumeral(
                                    rank = rank,
                                    scale = scale,
                                    modifier = Modifier
                                        .graphicsLayer { alpha = dimAlpha.value; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha } // fades with its card
                                        .align(Alignment.BottomStart)
                                        .offset(
                                            x = ((if (rank >= 10) -8f else 0f) * scale).dp,
                                            y = (26f * scale).dp
                                        )
                                )
                            }
                            Box(Modifier.padding(start = leadPadding)) { card() }
                        }
                    } else {
                        card()
                    }
                }
                if (tile.caption.isNullOrBlank()) {
                    renderedCard()
                } else {
                    Column(horizontalAlignment = Alignment.Start) {
                        renderedCard()
                        Text(
                            text = tile.caption,
                            color = Spec.Secondary,
                            fontFamily = Spec.BodyFont,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(Spec.posterWidth(cardSize).dp).padding(top = 4.dp, start = 2.dp, end = 2.dp)
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
internal fun NotflixCard(tile: NotflixTile, identity: String, wide: Boolean, expanded: Boolean, modifier: Modifier,
    onLongClick: (() -> Unit)?, onClick: () -> Unit, preview: NotflixPreviewSession? = null,
    actions: List<NotflixCardActionUi> = emptyList(), cursorIndex: Int? = null,
    trailerFocused: Boolean = false, busyPulse: Int = 0, busyPulseIndex: Int = -1,
    onActivate: (Int) -> Unit = {},
    /** M63: la cuadrícula de colección abre el panel al lado, con el alto del póster de la rejilla. */
    besidePanelHeight: Dp? = null,
    /** M63: ancho del arte en esa apertura lateral: el del póster de la rejilla, no el de Inicio. */
    besideArtWidth: Dp? = null,
    /** Panel width beside the art; the collection grid passes one wide enough for every action. */
    besidePanelWidth: Dp? = null,
    /** M63: líneas de sinopsis del panel lateral; la rejilla pequeña no tiene alto para tres. */
    besideSynopsisLines: Int = 3,
    besidePanelAtStart: Boolean = false,
    focusScaleOverride: Float? = null,
    /** M63: la tarjeta dibujada encima de la rejilla no recibe foco; el cursor vive en el póster. */
    interactive: Boolean = true, looksFocused: Boolean = false,
    widthOverride: (() -> Dp)? = null, heightOverride: (() -> Dp)? = null) {
    LocalNotflixCompositionObserver.current?.let { observer -> SideEffect { observer("card:$identity") } }
    LaunchedEffect(expanded, identity) {
        if (expanded) notflixHomeTiming("panel-open", tile.canonical.hashCode())
    }
    var focused by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    val longPress = rememberLongPressKeyTracker()
    val confirmSound = rememberNotflixConfirmSound()
    val reducedMotion = LocalNotflixPresentation.current.reduceHomeMotion
    val cardSize = LocalNotflixPresentation.current.cardSize
    // M32: browsing branches already return identical sizes (NotflixVisualSpec), so this card no
    // longer reads homeBrowsing; the texture is the same and row items stop invalidating on it.
    val collapsedWidth = Spec.posterWidth(cardSize)
    // Notflix Launcher: Widescreen opens the card only as far as a 16:9 art box needs (Settings > Home > Browsing).
    val expandShape by NotflixBrowseStyle.expandShape.collectAsState()
    val widescreen = expandShape == NotflixBrowseStyle.ExpandShape.WIDESCREEN && besidePanelHeight == null
    val openWidth = if (widescreen) NotflixBrowseStyle.widescreenExpandedWidth(cardSize) else Spec.expandedWidth(cardSize)
    val targetWidth = (if (wide) Spec.wideWidth(cardSize) else if (expanded) openWidth else collapsedWidth).dp
    // M64: the expanded card keeps its current height room so the panel never clips at Small.
    val targetHeight = when {
        wide -> Spec.wideHeight(cardSize).dp
        expanded && besidePanelHeight != null -> besidePanelHeight
        expanded -> Spec.expandedHeight(cardSize).dp
        else -> Spec.posterHeight(cardSize).dp
    }
    // Notflix Launcher: opening glides out over about half a second (it was a 150 ms snap);
    // closing stays brisk so moving on never waits.
    val sizeSpec: androidx.compose.animation.core.AnimationSpec<androidx.compose.ui.unit.Dp> = when {
        reducedMotion -> snap()
        expanded -> tween(Spec.EXPAND_OPEN_MS, easing = NotflixBrowseStyle.NetflixEase)
        else -> tween(Spec.EXPAND_CLOSE_MS, easing = NotflixSnappyEasing)
    }
    val animatedWidth = animateDpAsState(targetWidth, sizeSpec, label = "notflix-t1-width")
    val animatedHeight = animateDpAsState(targetHeight, sizeSpec, label = "notflix-t1-height")
    val focusedLook = focused || looksFocused
    val targetScale = when {
        reducedMotion -> 1f
        pressed -> 0.97f
        focusedLook -> Spec.FOCUS_SCALE
        else -> 1f
    }
    val animatedScale = animateFloatAsState(targetScale,
        if (reducedMotion) snap() else tween(if (pressed) 45 else Spec.FOCUS_MS, easing = NotflixSnappyEasing), label = "notflix-focus")
    val contentAlpha = animateFloatAsState(
        targetValue = if (tile.watched && !focusedLook) 0.5f else 1f,
        animationSpec = if (reducedMotion) snap() else tween(Spec.FOCUS_MS, easing = NotflixSnappyEasing),
        label = "notflix-watched-alpha"
    )
    val width = { widthOverride?.invoke() ?: if (reducedMotion) targetWidth else animatedWidth.value }
    val height = { heightOverride?.invoke() ?: if (reducedMotion) targetHeight else animatedHeight.value }
    val scale = { focusScaleOverride ?: if (reducedMotion) 1f else animatedScale.value }
    // M69: the outer clip already reveals the panel as the card opens. Its data/actions are
    // opaque from the first frame; a second fade used to hide usable content behind the opening.
    // Width/height affect sibling placement, so keep measuring the same animation, but read its
    // state in layout. Scale/dimming are draw reads; none recompose the card at every frame.
    val cardBox = modifier.layout { measurable, constraints ->
            val w = width().roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
            val h = height().roundToPx().coerceIn(constraints.minHeight, constraints.maxHeight)
            val child = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
            layout(w, h) { child.placeRelative(0, 0) }
        }
        .graphicsLayer { scaleX = scale(); scaleY = scale() }
        .onFocusChanged {
            focused = it.isFocused
            if (!it.isFocused) pressed = false
        }.clip(RoundedCornerShape(5.dp))
        .background(Spec.Surface).border(Spec.FOCUS_BORDER.dp, if (focusedLook) Color.White else Color.Transparent, RoundedCornerShape(5.dp))
    Box(
        (if (interactive) cardBox
            .onPreviewKeyEvent { event ->
                val isSelectKey = event.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER ||
                    event.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
                    event.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
                if (isSelectKey) {
                    if (event.type == KeyEventType.KeyDown) pressed = true
                    else if (event.type == KeyEventType.KeyUp) pressed = false
                }
                if (onLongClick == null) false else longPress.handle(event.nativeKeyEvent,
                    { it == android.view.KeyEvent.KEYCODE_DPAD_CENTER || it == android.view.KeyEvent.KEYCODE_ENTER || it == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER },
                    onLongClick)
            }.clickable(role = Role.Button, onClick = { pressed = false; confirmSound(); onClick() })
        else cardBox).semantics {
            contentDescription = tile.title
            this[Spec.RenderedCardScale] = scale()
            this[Spec.RenderedCardWidthDp] = width().value
        }) {
        if (tile.meta == null && tile.folder != null) {
            NotflixFolderArtwork(tile, focusedLook, Modifier.fillMaxSize(), wide)
        } else if (tile.meta == null && tile.seeAllCatalog != null) {
            NotflixSeeAllArtwork(tile, focusedLook, Modifier.fillMaxSize())
        } else if (expanded && !wide && (besidePanelHeight != null || Spec.CARD_LANDSCAPE)) {
            val artWidth = besideArtWidth ?: Spec.posterWidth(cardSize).dp
            val panelWidth = besidePanelWidth ?: (Spec.expandedWidth(cardSize) - Spec.posterWidth(cardSize)).dp
            val artwork: @Composable () -> Unit = {
                CardArtwork(tile, tile.backdrop ?: tile.poster, true,
                    Modifier.width(artWidth).fillMaxHeight().testTag("notflix-card-art-$identity"),
                    contentAlpha = { contentAlpha.value }, trailerFocused = trailerFocused) {
                    preview?.Artwork(identity, Modifier.matchParentSize())
                }
            }
            val panel: @Composable () -> Unit = {
                val panelModifier = Modifier.width(panelWidth).fillMaxHeight()
                    .padding(Spec.PANEL_PADDING.dp)
                    .testTag("notflix-card-panel-$identity")
                if (tile.meta != null) NotflixCardPanel(tile.meta, identity, actions, cursorIndex, onLongClick != null, false,
                    panelModifier, onActivate, synopsisLines = besideSynopsisLines,
                    busyPulse = busyPulse, busyPulseIndex = busyPulseIndex)
                else Box(panelModifier)
            }
            // Measure once at the final width; the outer card clips the reveal without reflow.
            Row(Modifier.fillMaxHeight()
                .wrapContentWidth(if (besidePanelAtStart) Alignment.End else Alignment.Start, unbounded = true)
                .requiredWidth(artWidth + panelWidth)) {
                if (besidePanelAtStart) { panel(); artwork() } else { artwork(); panel() }
            }
        } else if (expanded && !wide) Column(Modifier.fillMaxSize()) {
            CardArtwork(tile, tile.backdrop ?: tile.poster, true,
                (if (widescreen) Modifier.wrapContentWidth(Alignment.Start, unbounded = true)
                    .requiredWidth(openWidth.dp).aspectRatio(16f / 9f)
                else Modifier.fillMaxWidth().weight(1f - Spec.PANEL_WEIGHT)).testTag("notflix-card-art-$identity"),
                contentAlpha = { contentAlpha.value }, trailerFocused = trailerFocused,
                sharpImage = if (tile.backdrop.isNullOrBlank() && focusedLook && Spec.SHARPER_FOCUSED_POSTER)
                    sharperPosterUrl(tile.poster) else null) {
                preview?.Artwork(identity, Modifier.matchParentSize())
            }
            // Claude (M69 review): anchored at the start, like the beside panel. Centred, the clip hid
            // its leading edge (Play) for most of the opening now that the panel no longer fades in.
            val panel = Modifier.weight(if (widescreen) 1f else Spec.PANEL_WEIGHT)
                .wrapContentWidth(Alignment.Start, unbounded = true)
                .requiredWidth(openWidth.dp)
                .fillMaxHeight().padding(Spec.PANEL_PADDING.dp)
                .testTag("notflix-card-panel-$identity")
            // M29: the larger portrait panel had empty space (promoter); two synopsis lines fill it.
            if (tile.meta != null) NotflixCardPanel(tile.meta, identity, actions, cursorIndex, onLongClick != null, tile.backdrop.isNullOrBlank(), panel, onActivate,
                synopsisLines = 2, busyPulse = busyPulse, busyPulseIndex = busyPulseIndex)
            else Box(panel)
        } else {
            // Landscape tiles show backdrop + logo/title like Continue watching; portrait keeps the poster.
            val landscape = wide || Spec.CARD_LANDSCAPE
            CardArtwork(
                tile = tile,
                image = if (landscape) tile.backdrop ?: tile.poster else tile.poster,
                showTitle = landscape,
                modifier = Modifier.fillMaxSize(),
                contentAlpha = { contentAlpha.value },
                trailerFocused = trailerFocused,
                sharpImage = if (!landscape && focusedLook && Spec.SHARPER_FOCUSED_POSTER)
                    sharperPosterUrl(tile.poster) else null
            )
            Column(
                modifier = Modifier.align(Alignment.TopStart).padding(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                tile.newEpisodeBadge?.let { NewEpisodeBadge(it) }
                RatingBadge(tile.meta?.imdbRating, source = tile.meta?.ratingSource ?: RatingSource.IMDB)
            }
        }
        tile.progress?.let { progress ->
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Spec.Secondary)) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(Spec.Accent))
            }
        }
    }
}

private val CardTitleScrim = Brush.verticalGradient(
    0f to Color.Transparent,
    .5f to Color.Transparent,
    1f to Spec.Background.copy(.8f)
)

@Composable
private fun CardArtwork(tile: NotflixTile, image: String?, showTitle: Boolean, modifier: Modifier,
    contentAlpha: () -> Float = { 1f }, sharpImage: String? = null, trailerFocused: Boolean = false,
    preview: @Composable BoxScope.() -> Unit = {}) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val cardSize = LocalNotflixPresentation.current.cardSize
    val (reqW, reqH) = remember(density, cardSize, showTitle) {
        with(density) {
            if (showTitle) {
                Spec.wideWidth(cardSize).dp.roundToPx() to Spec.wideHeight(cardSize).dp.roundToPx()
            } else {
                Spec.posterWidth(cardSize).dp.roundToPx() to Spec.posterHeight(cardSize).dp.roundToPx()
            }
        }
    }
    val fallbackPoster = tile.meta?.rawPosterUrl
    val baseRequest = remember(context, image, reqW, reqH, fallbackPoster) {
        image?.takeIf { it.isNotBlank() }?.let {
            ImageRequest.Builder(context).data(it).size(reqW, reqH).apply {
                // A custom poster (BetterPoster…) that fails falls back to the catalog's own, as ContentCard does.
                if (!fallbackPoster.isNullOrBlank() && fallbackPoster != it) memoryCacheKeyExtras(
                    mapOf(com.nuvio.tv.core.image.CustomPosterFallbackInterceptor.FALLBACK_URL_KEY to fallbackPoster))
            }.build()
        }
    }
    var failed by remember(image) { mutableStateOf(false) }
    var shownRequest by remember { mutableStateOf<ImageRequest?>(null) }
    var logoFailed by remember(tile.meta?.logo) { mutableStateOf(false) }
    var sharpFailed by remember(sharpImage) { mutableStateOf(false) }
    var sharpLoaded by remember(sharpImage) { mutableStateOf(false) }
    // Perf: the card already paints Spec.Surface underneath; no second fill below the poster.
    // Watched dimming is a dark veil drawn on top (read in draw only), not layer alpha, which forced an
    // offscreen buffer per watched card on the TV GPU.
    Box(modifier.drawWithContent {
        drawContent()
        val veil = 1f - contentAlpha()
        if (veil > 0f) drawRect(Spec.Background.copy(alpha = veil))
    }) {
        // Notflix Launcher: when the art changes (the catalog poster giving way to the one in the app language),
        // the old one stays until the new one is ready, instead of the card going blank while it loads.
        val previous = shownRequest
        if (previous != null && previous != baseRequest && !failed) AsyncImage(previous, null, Modifier.matchParentSize(),
            contentScale = ContentScale.Crop)
        if (baseRequest != null && !failed) AsyncImage(baseRequest, null, Modifier.matchParentSize(),
            contentScale = ContentScale.Crop, onSuccess = {
                shownRequest = baseRequest
                notflixHomeTiming("poster-ready", tile.canonical.hashCode())
            },
            onError = { failed = true })
        if (!sharpImage.isNullOrBlank() && sharpImage != image && !sharpFailed) {
            // La imagen normal ya está visible; la nítida solo tapa cuando Coil la tiene.
            AsyncImage(
                model = sharpImage,
                contentDescription = null,
                modifier = Modifier.matchParentSize().graphicsLayer { alpha = if (sharpLoaded) 1f else 0f },
                contentScale = ContentScale.Crop,
                onSuccess = { sharpLoaded = true },
                onError = { sharpFailed = true; sharpLoaded = false }
            )
        }
        preview()
        if (showTitle || image.isNullOrBlank() || failed) {
            // M29: lighter scrim so landscape art keeps its colour; only the lower half darkens behind the title.
            Box(Modifier.matchParentSize().background(CardTitleScrim))
            val logo = tile.meta?.logo
            if (showTitle && !logo.isNullOrBlank() && !logoFailed) AsyncImage(logo, tile.title,
                Modifier.align(Alignment.BottomStart).padding(10.dp).widthIn(max = 170.dp).height(40.dp),
                contentScale = ContentScale.Fit, alignment = Alignment.CenterStart, onError = { logoFailed = true })
            else Text(tile.title, color = Spec.Text, fontFamily = Spec.BodyFont, fontSize = if (showTitle) 15.sp else 12.sp,
                lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp))
            tile.subtitle?.let { Text(it, color = Spec.Secondary, fontFamily = Spec.BodyFont, fontSize = 10.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) }
        }
        if (trailerFocused) {
            Box(Modifier.matchParentSize().border(2.dp, Spec.Text, RoundedCornerShape(5.dp)))
        }
    }
}

@Composable
private fun NotflixTop10RankNumeral(rank: Int, scale: Float = 1f, modifier: Modifier = Modifier) {
    val label = rank.toString()
    val fontSize = ((if (rank >= 10) 190f else 230f) * scale).sp
    val strokeWidth = 7.5f * scale
    val strokeStyle = remember(fontSize, strokeWidth) {
        androidx.compose.ui.text.TextStyle(
            fontFamily = Spec.BrandFont,
            fontSize = fontSize,
            lineHeight = fontSize,
            fontWeight = FontWeight.Black,
            drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(
                width = strokeWidth,
                join = androidx.compose.ui.graphics.StrokeJoin.Round
            )
        )
    }
    Box(modifier) {
        Text(
            text = label,
            color = Color(0xFFB4B4BE),
            style = strokeStyle,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = label,
            color = Color(0xFF0E0E12),
            fontFamily = Spec.BrandFont,
            fontSize = fontSize,
            lineHeight = fontSize,
            fontWeight = FontWeight.Black,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
internal fun RatingBadge(value: Float?, modifier: Modifier = Modifier, source: RatingSource = RatingSource.IMDB) {
    val rating = notflixRating(value) ?: return
    Row(modifier.background(Color.Black.copy(.85f), RoundedCornerShape(2.dp)).padding(horizontal = 3.dp, vertical = 1.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(source.label, color = if (source == RatingSource.TMDB) Spec.Secondary else Color(0xFFF5C518),
            fontFamily = Spec.BodyFont, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text(rating, color = Spec.Text, fontFamily = Spec.BodyFont, fontSize = 10.sp)
    }
}

@Composable
private fun NewEpisodeBadge(badge: NotflixNewEpisodeBadge) {
    Text(
        text = stringResource(
            if (badge == NotflixNewEpisodeBadge.NEW_SEASON) R.string.cw_new_season else R.string.cw_new_episode_short
        ),
        color = Color.White,
        fontFamily = Spec.BodyFont,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .background(Spec.Accent, RoundedCornerShape(2.dp))
            .padding(horizontal = 4.dp, vertical = 1.dp)
            .testTag("notflix-new-episode-badge")
    )
}

@Composable
internal fun NotflixFullscreenTrailerOverlay(
    trailer: NotflixFullscreenTrailer,
    onPlay: () -> Unit,
    onClose: (restore: Boolean, positionMs: Long) -> Unit,
    controlsTimeoutMs: Long = Spec.FULLSCREEN_CONTROLS_TIMEOUT_MS,
    video: @Composable (onEnded: () -> Unit, onProgress: (Long) -> Unit) -> Unit = { ended, progress ->
        val pool = LocalTrailerPlayerPool.current
        // Movimiento reducido: la vista aparece directamente, sin animación de apertura.
        val motion = if (LocalNotflixPresentation.current.reduceHomeMotion)
            EnterTransition.None else fadeIn(tween(240))
        TrailerPlayer(
            trailerUrl = trailer.source.video,
            trailerAudioUrl = trailer.source.audio,
            isPlaying = true,
            onEnded = ended,
            onProgressChanged = { position, _ -> progress(position) },
            muted = false,
            cropToFill = true,
            startPositionMs = trailer.startPositionMs,
            modifier = Modifier.fillMaxSize(),
            enter = motion,
            trailerPlayerPool = pool
        )
    },
    onRelease: (TrailerPlayerPool?) -> Unit = { it?.stop() }
) {
    val pool = LocalTrailerPlayerPool.current
    var controlsVisible by remember { mutableStateOf(true) }
    var interactions by remember { mutableIntStateOf(0) }
    var playFocused by remember { mutableStateOf(true) }
    // Posición real del vídeo: Atrás/Volver reanuda el tráiler de la tarjeta desde donde está.
    var currentPositionMs by remember { mutableLongStateOf(trailer.startPositionMs) }
    val playRequester = remember { FocusRequester() }
    val backRequester = remember { FocusRequester() }
    val rootRequester = remember { FocusRequester() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val description = stringResource(R.string.notflix_trailer_description, trailer.title)
    LaunchedEffect(controlsVisible) {
        if (controlsVisible) runCatching { playRequester.requestFocus() } else runCatching { rootRequester.requestFocus() }
    }
    // Inactivity timer: any key press restarts it; the controls only hide while they are shown.
    LaunchedEffect(controlsVisible, interactions) {
        if (!controlsVisible) return@LaunchedEffect
        delay(controlsTimeoutMs)
        controlsVisible = false
    }
    DisposableEffect(Unit) { onDispose { onRelease(pool) } }
    BackHandler { onClose(true, currentPositionMs) }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) interactions++
                val wasHidden = !controlsVisible
                if (wasHidden && event.key != Key.Back) {
                    controlsVisible = true
                    // The key that wakes the controls only wakes them; the next one navigates.
                    true
                } else if (event.type == KeyEventType.KeyDown && controlsVisible) {
                    // Two focusable controls: Left/Right swap them and Up/Down never escape to Home.
                    when (event.key) {
                        Key.DirectionLeft, Key.DirectionRight -> {
                            val toBack = (event.key == Key.DirectionRight) != rtl
                            if (toBack && playFocused) backRequester.requestFocus()
                            else if (!toBack && !playFocused) playRequester.requestFocus()
                            true
                        }
                        Key.DirectionUp, Key.DirectionDown -> true
                        else -> false
                    }
                } else false
            }
            .semantics { contentDescription = description }
            .testTag("notflix-fullscreen-trailer")
    ) {
        video({ onClose(false, currentPositionMs) }, { currentPositionMs = it })
        if (controlsVisible) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(Spec.GUTTER.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!trailer.logo.isNullOrBlank()) {
                    AsyncImage(
                        trailer.logo,
                        trailer.title,
                        Modifier.widthIn(max = 280.dp).height(64.dp),
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.BottomStart
                    )
                } else {
                    Text(
                        text = trailer.title,
                        color = Spec.Text,
                        fontFamily = Spec.BodyFont,
                        fontSize = 28.sp,
                        lineHeight = 32.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    NotflixAction(
                        title = stringResource(R.string.notflix_billboard_play),
                        modifier = Modifier.focusRequester(playRequester).testTag("notflix-fullscreen-play")
                            .onFocusChanged { if (it.isFocused) playFocused = true },
                        onClick = onPlay
                    )
                    NotflixAction(
                        title = stringResource(R.string.notflix_fullscreen_back),
                        modifier = Modifier.focusRequester(backRequester).testTag("notflix-fullscreen-back")
                            .onFocusChanged { if (it.isFocused) playFocused = false },
                        onClick = { onClose(true, currentPositionMs) },
                        primary = false
                    )
                }
            }
        }
    }
}

@Composable
internal fun HiddenTitleUndoNotice(undo: HiddenTitleUndo, onUndo: () -> Unit, modifier: Modifier = Modifier,
    autoFocus: Boolean = true, onFocusChange: (Boolean) -> Unit = {}) {
    var focused by remember(undo) { mutableStateOf(false) }
    val requester = remember(undo.profileId, undo.key) { FocusRequester() }
    val bridge = LocalHiddenTitleUndoFocus.current
    val navigation = LocalNotflixPresentation.current.navigation
    // Notflix enters through the shared Down shortcut. The legacy caller may still request auto focus.
    LaunchedEffect(undo.key, autoFocus) {
        if (!autoFocus) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        runCatching { requester.requestFocus() }
    }
    BackHandler(focused && bridge != null) { bridge?.leave() }
    DisposableEffect(undo, autoFocus, bridge, requester) {
        bridge?.requester = requester
        onDispose {
            if (bridge != null && bridge.requester === requester) bridge.requester = null
            if (focused) {
                bridge?.hasFocus = false
                onFocusChange(false)
                if (bridge != null) bridge.leave()
                else if (autoFocus) navigation?.homeDown?.invoke() else navigation?.focusTop()
            }
        }
    }
    Row(
        modifier = modifier
            .background(Spec.Surface, RoundedCornerShape(4.dp))
            .border(1.dp, Spec.Secondary.copy(alpha = 0.35f), RoundedCornerShape(4.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = stringResource(R.string.notflix_title_hidden, undo.title),
            color = Spec.Text,
            fontFamily = Spec.BodyFont,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = stringResource(R.string.notflix_undo),
            color = Spec.Background,
            fontFamily = Spec.BodyFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 12.sp,
            modifier = Modifier
                .focusRequester(requester)
                .onFocusChanged { focused = it.isFocused; bridge?.hasFocus = it.isFocused; onFocusChange(it.isFocused) }
                .onPreviewKeyEvent {
                    if (bridge != null && it.type == KeyEventType.KeyDown && it.key == Key.DirectionUp) {
                        bridge.leave(); true
                    } else bridge != null && it.type == KeyEventType.KeyDown &&
                        it.key in setOf(Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)
                }
                // The gap keeps the white focus ring visible around the white button.
                .border(2.dp, if (focused) Spec.Text else Color.Transparent, RoundedCornerShape(4.dp))
                .padding(3.dp)
                .background(Spec.Text, RoundedCornerShape(3.dp))
                .clickable(role = Role.Button, onClick = { onUndo(); bridge?.leave() })
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .testTag("notflix-undo-hide")
        )
    }
}

@Composable
private fun NotflixAction(title: String, modifier: Modifier = Modifier, onClick: () -> Unit, primary: Boolean = true) {
    var focused by remember { mutableStateOf(false) }
    val confirmSound = rememberNotflixConfirmSound()
    Text(title, color = if (primary) Spec.Background else Spec.Text, fontFamily = Spec.BodyFont, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 18.sp, modifier = modifier
        .onFocusChanged { focused = it.isFocused }
        .border(2.dp, if (focused) Spec.Text else Color.Transparent, RoundedCornerShape(4.dp)).padding(3.dp)
        .background(if (primary) Spec.Text else Spec.Surface, RoundedCornerShape(3.dp))
        .clickable(role = Role.Button, onClick = { confirmSound(); onClick() })
        .padding(horizontal = 16.dp, vertical = 8.dp))
}

/** Folder card: official cover respecting the folder shape, emoji or the «Ver todo» drawing as fallback. */
@Composable
private fun NotflixFolderArtwork(tile: NotflixTile, focused: Boolean, modifier: Modifier, wide: Boolean = false) {
    var imageFailed by remember(tile.poster) { mutableStateOf(false) }
    val mode = notflixFolderArtworkMode(tile.poster, imageFailed, tile.coverEmoji, tile.tileShape, wide)
    if (mode == NotflixFolderArtworkMode.FALLBACK) {
        NotflixSeeAllArtwork(tile, focused, modifier, showTitle = !tile.hideTitle)
        return
    }
    Box(modifier.background(Spec.Surface), contentAlignment = Alignment.Center) {
        when (mode) {
            NotflixFolderArtworkMode.CROP -> AsyncImage(tile.poster, null, Modifier.matchParentSize(),
                contentScale = ContentScale.Crop, onError = { imageFailed = true })
            NotflixFolderArtworkMode.FIT -> AsyncImage(tile.poster, null,
                Modifier.fillMaxSize().padding(14.dp), contentScale = ContentScale.Fit,
                onError = { imageFailed = true })
            NotflixFolderArtworkMode.EMOJI -> Text(tile.coverEmoji.orEmpty(), color = Spec.Text,
                fontFamily = Spec.BodyFont, fontSize = 56.sp)
            NotflixFolderArtworkMode.FALLBACK -> Unit
        }
        if (!tile.hideTitle) {
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                .55f to Color.Transparent, 1f to Spec.Background.copy(.85f))))
            Text(tile.title, color = Spec.Text, fontFamily = Spec.BodyFont, fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 8.dp, vertical = 28.dp))
        }
    }
}

/** «Ver todo»: fanned collage of the row's first posters, an arrow and a clear label. */
@Composable
private fun NotflixSeeAllArtwork(tile: NotflixTile, focused: Boolean, modifier: Modifier, showTitle: Boolean = true) {
    Box(modifier.background(Brush.verticalGradient(listOf(Spec.Surface, Spec.Background)))) {
        val fan = listOf(-1, 1, 0) // side posters first, the centre one on top
        tile.collage.take(3).forEachIndexed { index, url ->
            val slot = if (tile.collage.size == 1) 0 else fan[index]
            AsyncImage(url, null, Modifier.align(Alignment.TopCenter).padding(top = 34.dp)
                .fillMaxWidth(.5f).aspectRatio(2f / 3f)
                .graphicsLayer {
                    translationX = slot * size.width * .42f
                    rotationZ = slot * 7f
                    alpha = if (slot == 0) .85f else .6f
                }.clip(RoundedCornerShape(4.dp)), contentScale = ContentScale.Crop)
        }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color.Transparent, .45f to Spec.Background.copy(.35f), .78f to Spec.Background.copy(.95f))))
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(46.dp).clip(CircleShape)
                .background(if (focused) Spec.Text else Color.Transparent)
                .border(2.dp, Spec.Text, CircleShape), contentAlignment = Alignment.Center) {
                Text("→", color = if (focused) Color.Black else Spec.Text, fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold, fontFamily = Spec.BodyFont)
            }
            if (showTitle) Text(tile.title, color = Spec.Text, fontFamily = Spec.BodyFont, fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold)
        }
    }
}

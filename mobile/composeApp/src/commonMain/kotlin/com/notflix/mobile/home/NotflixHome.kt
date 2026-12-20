package com.notflix.mobile.home

import nuvio.composeapp.generated.resources.notflix_tv_airing_this_week
import nuvio.composeapp.generated.resources.cw_airs_tomorrow_short
import nuvio.composeapp.generated.resources.cw_airs_today_short
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import com.nuvio.app.core.ui.skeleton
import com.notflix.mobile.age.rememberTitleFilter
import com.notflix.mobile.filter.NotflixTitleFilter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import nuvio.composeapp.generated.resources.extras_quick_pick_chip
import nuvio.composeapp.generated.resources.extras_quick_pick_kids_chip
import nuvio.composeapp.generated.resources.extras_top10_kids_country
import nuvio.composeapp.generated.resources.extras_top10_movies_country
import nuvio.composeapp.generated.resources.extras_top10_series_country
import nuvio.composeapp.generated.resources.extras_tv_remote_title
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.notflix.mobile.appearance.NotflixBrandFont
import com.notflix.mobile.appearance.NotflixColors
import com.notflix.mobile.shell.LocalNotflixSwitchProfile
import com.nuvio.app.ContentPlayAction
import com.nuvio.app.features.streams.PlaybackAvailability
import com.notflix.mobile.shell.NotflixNavigationActions
import com.notflix.mobile.shell.NotflixWordmark
import com.notflix.mobile.settings.NotflixPosterSize
import com.notflix.mobile.settings.rememberNotflixPosterStyle
import com.nuvio.app.features.details.components.formatOneDecimal
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.groupedEpisodesForDisplay
import com.nuvio.app.features.home.HomeCatalogSection
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.core.poster.reapplyCustomPosterUrls
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.library.LibraryItem
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.toLibraryItem
import com.nuvio.app.features.profiles.ActiveProfileMiniAvatar
import com.nuvio.app.features.profiles.AvatarRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.continueWatchingItemKey
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import com.nuvio.app.core.auth.AuthRepository
import com.notflix.mobile.streams.NotflixProfileContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.home_empty_no_rows_message
import nuvio.composeapp.generated.resources.home_empty_no_rows_title
import nuvio.composeapp.generated.resources.notflix_no_sources_account
import nuvio.composeapp.generated.resources.notflix_no_sources_action
import nuvio.composeapp.generated.resources.notflix_no_sources_body
import nuvio.composeapp.generated.resources.notflix_no_sources_title
import nuvio.composeapp.generated.resources.notflix_for_you
import nuvio.composeapp.generated.resources.notflix_continue_watching
import nuvio.composeapp.generated.resources.notflix_details
import nuvio.composeapp.generated.resources.notflix_episode_code
import nuvio.composeapp.generated.resources.notflix_home_all_categories
import nuvio.composeapp.generated.resources.notflix_home_categories
import nuvio.composeapp.generated.resources.notflix_home_clear_filter
import nuvio.composeapp.generated.resources.notflix_home_movies
import nuvio.composeapp.generated.resources.notflix_home_series
import nuvio.composeapp.generated.resources.notflix_in_my_list
import nuvio.composeapp.generated.resources.notflix_minutes_left
import nuvio.composeapp.generated.resources.notflix_more_options
import nuvio.composeapp.generated.resources.notflix_my_list
import nuvio.composeapp.generated.resources.notflix_play
import nuvio.composeapp.generated.resources.notflix_profile
import nuvio.composeapp.generated.resources.notflix_view_all
import nuvio.composeapp.generated.resources.media_movie
import nuvio.composeapp.generated.resources.media_series
import org.jetbrains.compose.resources.stringResource

private val SidePadding = 16.dp
private val ChipBorder = Color(0xFF7B7B86)
private val Muted = Color(0xFF8B8B95)

/**
 * Notflix Home: brand and type chips fixed on top, one big featured title, "Seguir viendo" first,
 * then "Mi lista" and the add-on rows. Nuvio's HomeScreen keeps loading the data and hands it over;
 * nothing here is composed with the Nuvio appearance.
 */
@Composable
fun NotflixHomeContent(
    heroItems: List<MetaPreview>,
    sections: List<HomeCatalogSection>,
    continueWatching: List<ContinueWatchingItem>,
    isLoading: Boolean,
    maxWidth: Dp,
    maxHeight: Dp,
    onPosterClick: ((MetaPreview) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    onCatalogClick: ((HomeCatalogSection) -> Unit)?,
    onContinueWatchingClick: ((ContinueWatchingItem) -> Unit)?,
    onContinueWatchingLongPress: ((ContinueWatchingItem) -> Unit)?,
    upcoming: List<ContinueWatchingItem> = emptyList(),
    collections: List<Pair<Int, com.nuvio.app.features.collection.Collection>> = emptyList(),
    onFolderClick: ((collectionId: String, folderId: String) -> Unit)? = null,
    listState: LazyListState? = null,
    // No add-on and no server: newcomers get the steps instead of a bare "no content".
    noSources: Boolean = false,
    onAddAddonsClick: (() -> Unit)? = null,
) {
    // Titles hidden by the profile or above its age limit never reach the screen (emptied rows disappear).
    val filter = rememberTitleFilter()
    // One card per title, as Netflix: the same movie can arrive twice under different ids (IMDb and TMDB,
    // local and Trakt progress). shortcut: matched by type + name, two different titles with the same name
    // would merge; use a shared IMDb/TMDB id once ContinueWatchingItem carries one.
    val shownContinueWatching = remember(continueWatching, filter) {
        filter.continueWatching(continueWatching)
            .distinctBy { it.parentMetaType.trim().lowercase() to it.title.trim().lowercase() }
    }
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val account by AuthRepository.state.collectAsStateWithLifecycle()
    val context = remember(profile, account) { NotflixProfileContext() }
    val kids = com.notflix.mobile.age.isKidsAgeLimit(filter.age.limit)
    val kidsSections = if (kids) rememberNotflixKidsRows(context) else null
    val homeSections = if (kids) kidsSections.orEmpty() else sections
    // My Notflix shows the same «Continuar viendo» and acts like Home (com.notflix.mobile.library).
    androidx.compose.runtime.SideEffect {
        com.notflix.mobile.library.NotflixMyNotflixState.owner = context
        com.notflix.mobile.calendar.NotflixCalendarState.owner = context
        com.notflix.mobile.library.NotflixMyNotflixState.continueWatching.value = shownContinueWatching
        com.notflix.mobile.library.NotflixMyNotflixState.onContinueClick = onContinueWatchingClick
        com.notflix.mobile.library.NotflixMyNotflixState.onContinueMore = onContinueWatchingLongPress
        com.notflix.mobile.library.NotflixMyNotflixState.onOpen = onPosterClick
        com.notflix.mobile.calendar.NotflixCalendarState.upcoming.value = upcoming
    }
    val warmPlatformContext = coil3.compose.LocalPlatformContext.current
    val warmOnPosterClick: ((MetaPreview) -> Unit)? = onPosterClick?.let { open ->
        remember(open, warmPlatformContext) {
            { item: MetaPreview ->
                (item.heroBackdrop() ?: item.heroPoster())?.let { url ->
                    coil3.SingletonImageLoader.get(warmPlatformContext).enqueue(
                        coil3.request.ImageRequest.Builder(warmPlatformContext)
                            .data(url)
                            .size(1280, 720)
                            .precision(coil3.size.Precision.INEXACT)
                            .build(),
                    )
                }
                open(item)
            }
        }
    }
    // «What's new» once per version after an update, from the Home (as the TV's M58).
    com.notflix.mobile.updater.NotflixWhatsNewHost(enabled = !isLoading)
    NotflixHomeBody(
        context = context,
        heroItems = remember(kids, heroItems, filter) {
            if (kids) emptyList() else filter.items(heroItems)
        },
        sections = remember(homeSections, filter) { filter.sections(homeSections) },
        continueWatching = shownContinueWatching,
        isLoading = isLoading || (kids && kidsSections == null),
        maxWidth = maxWidth,
        maxHeight = maxHeight,
        onPosterClick = warmOnPosterClick,
        onPosterLongClick = onPosterLongClick,
        onCatalogClick = onCatalogClick,
        onContinueWatchingClick = onContinueWatchingClick,
        onContinueWatchingLongPress = onContinueWatchingLongPress,
        titleFilter = filter,
        kids = kids,
        upcoming = upcoming,
        collections = if (kids) emptyList() else collections,
        onFolderClick = onFolderClick,
        externalListState = listState,
        noSources = noSources,
        onAddAddonsClick = onAddAddonsClick,
    )
}

private object NotflixHomeScrollMemory {
    var ownerKey: String? = null
    var index: Int = 0
    var offset: Int = 0
    var forYouProfileId: Int? = null
    var forYouAnchors: List<Pair<String, String>> = emptyList()
    var forYouItems: List<MetaPreview> = emptyList()
    var forYouFeedback: Any? = null
}

@Composable
private fun NotflixHomeBody(
    context: NotflixProfileContext,
    titleFilter: NotflixTitleFilter,
    kids: Boolean,
    heroItems: List<MetaPreview>,
    sections: List<HomeCatalogSection>,
    continueWatching: List<ContinueWatchingItem>,
    isLoading: Boolean,
    maxWidth: Dp,
    maxHeight: Dp,
    onPosterClick: ((MetaPreview) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    onCatalogClick: ((HomeCatalogSection) -> Unit)?,
    onContinueWatchingClick: ((ContinueWatchingItem) -> Unit)?,
    onContinueWatchingLongPress: ((ContinueWatchingItem) -> Unit)?,
    upcoming: List<ContinueWatchingItem>,
    collections: List<Pair<Int, com.nuvio.app.features.collection.Collection>>,
    onFolderClick: ((collectionId: String, folderId: String) -> Unit)?,
    externalListState: LazyListState? = null,
    noSources: Boolean = false,
    onAddAddonsClick: (() -> Unit)? = null,
) {
    var filterName by rememberSaveable { mutableStateOf(NotflixTypeFilter.ALL.name) }
    var genre by rememberSaveable { mutableStateOf<String?>(null) }
    val filter = remember(filterName) { NotflixTypeFilter.valueOf(filterName) }

    LaunchedEffect(Unit) { LibraryRepository.ensureLoaded() }
    val libraryState by LibraryRepository.uiState.collectAsStateWithLifecycle()
    val scope = androidx.compose.runtime.key(context) { rememberCoroutineScope() }

    val genres = remember(sections, filter, collections) {
        val folders = collections.asSequence().map { it.second }.filter { it.id == NotflixHomeCollection.ID }
            .flatMap { it.folders.take(NotflixHomeRules.COLLECTION_MAX_ROWS).asSequence() }.toList()
        NotflixHomeRules.genres(sections, filter, folders)
    }
    val activeGenre = genre?.let(::notflixGenreKey)?.takeIf { wanted -> genres.any { it.equals(wanted, ignoreCase = true) } }
    val rows = remember(sections, filter, activeGenre) { NotflixHomeRules.filterSections(sections, filter, activeGenre) }
    val resume = remember(continueWatching, filter) { NotflixHomeRules.filterContinueWatching(continueWatching, filter) }
    val rawMyList = remember(libraryState.items, filter, activeGenre, titleFilter) {
        NotflixHomeRules.filterPreviews(titleFilter.items(libraryState.items.map { it.toPreview() }), filter, activeGenre)
    }
    val selectedAppLanguage by com.nuvio.app.features.settings.ThemeSettingsRepository.selectedAppLanguage
        .collectAsStateWithLifecycle()
    val deviceLocale = androidx.compose.ui.text.intl.Locale.current
    val activeLanguageTag = remember(selectedAppLanguage, deviceLocale) {
        if (selectedAppLanguage != com.nuvio.app.features.settings.AppLanguage.DEVICE) {
            selectedAppLanguage.code
        } else {
            deviceLocale.toLanguageTag()
        }
    }
    val myList by produceState(rawMyList, rawMyList, activeLanguageTag) {
        value = rawMyList
        if (rawMyList.isNotEmpty()) {
            value = runCatching {
                com.nuvio.app.features.tmdb.TmdbMetadataService.localizeMyListPreviews(rawMyList, activeLanguageTag)
            }.getOrDefault(rawMyList)
        }
    }
    val wide = NotflixHomeRules.useWideHero(maxWidth.value, maxHeight.value)

    val progressState by WatchProgressRepository.uiState.collectAsStateWithLifecycle()
    val watchedState by WatchedRepository.uiState.collectAsStateWithLifecycle()
    val feedbackRevision by com.notflix.mobile.personal.NotflixTitleFeedbackStore.revision.collectAsStateWithLifecycle()
    val likedEntries = remember(context.profileId, feedbackRevision) {
        com.notflix.mobile.personal.NotflixTitleFeedbackStore.likedEntries(context.profileId)
    }
    val dislikedEntries = remember(context.profileId, feedbackRevision) {
        com.notflix.mobile.personal.NotflixTitleFeedbackStore.dislikedEntries(context.profileId)
    }
    val dislikedIds = remember(dislikedEntries) { dislikedEntries.mapTo(mutableSetOf()) { it.second } }
    val likedGenres = remember(context.profileId, feedbackRevision) {
        com.notflix.mobile.personal.NotflixTitleFeedbackStore.likedGenres(context.profileId)
    }
    val dislikedGenres = remember(context.profileId, feedbackRevision) {
        com.notflix.mobile.personal.NotflixTitleFeedbackStore.dislikedGenres(context.profileId)
    }
    val anchorKeys = remember(progressState.entries, libraryState.items, watchedState.watchedKeys, titleFilter, likedEntries, dislikedIds) {
        val visibleHistory = titleFilter.items(progressState.entries.map {
            MetaPreview(id = it.parentMetaId, type = it.parentMetaType, name = it.title)
        }).map { it.type to it.id }.toSet()
        val allowedHistory = progressState.entries.filter {
            (it.parentMetaType to it.parentMetaId) in visibleHistory && it.parentMetaId.trim().lowercase() !in dislikedIds
        }
        val allowedLibrary = titleFilter.items(libraryState.items.map { it.toPreview() })
            .filterNot { it.id.trim().lowercase() in dislikedIds }
        val baseAnchors = NotflixHomeRules.forYouProfileAnchors(
            history = allowedHistory,
            library = allowedLibrary,
            watchedKeys = watchedState.watchedKeys,
            maxAnchors = 8,
        )
        val likedAnchors = likedEntries.take(4)
        (likedAnchors + baseAnchors)
            .distinctBy { it.second.trim().lowercase() }
            .take(8)
    }
    val likedAnchorIds = remember(likedEntries) { likedEntries.mapTo(mutableSetOf()) { it.second.trim().lowercase() } }
    // Anchors that come only from My List (not watched, not liked) weigh less.
    val myListOnlyIds = remember(libraryState.items, progressState.entries, watchedState.watchedKeys) {
        val seen = progressState.entries.mapTo(mutableSetOf()) { it.parentMetaId.trim().lowercase() } +
            watchedState.watchedKeys.map { it.substringAfter(':').trim().lowercase() }
        libraryState.items.map { it.toPreview().id.trim().lowercase() }.filterNot { it in seen }.toSet()
    }
    val initialSimilar = remember(context.profileId, anchorKeys, feedbackRevision) {
        if (NotflixHomeScrollMemory.forYouProfileId == context.profileId) {
            NotflixHomeScrollMemory.forYouItems.filterNot { it.id.trim().lowercase() in dislikedIds }
        } else emptyList()
    }
    val exactCacheHit = NotflixHomeScrollMemory.forYouProfileId == context.profileId &&
        NotflixHomeScrollMemory.forYouAnchors == anchorKeys &&
        NotflixHomeScrollMemory.forYouFeedback == (likedEntries to dislikedEntries) &&
        initialSimilar.isNotEmpty()
    val similar by androidx.compose.runtime.key(context.profileId, anchorKeys, feedbackRevision) {
        produceState(initialSimilar) {
            if (exactCacheHit) return@produceState
            val dislikedRelatedKeys = mutableSetOf<String>()
            if (dislikedEntries.isNotEmpty()) {
                coroutineScope {
                    dislikedEntries.take(3).map { (dType, dId) ->
                        async {
                            withTimeoutOrNull(4_000L) {
                                runCatching { MetaDetailsRepository.fetch(dType, dId)?.moreLikeThis }
                                    .onFailure { error -> if (error is CancellationException) throw error }.getOrNull()
                            }.orEmpty().map(MetaPreview::stableKey)
                        }
                    }.awaitAll().forEach { dislikedRelatedKeys += it }
                }
            }
            val weightedLists = mutableListOf<Pair<List<MetaPreview>, Int>>()
            for (batch in anchorKeys.chunked(2)) {
                weightedLists += coroutineScope {
                    batch.map { (anchorType, anchorId) ->
                        async {
                            val items = withTimeoutOrNull(5_000L) {
                                runCatching { MetaDetailsRepository.fetch(anchorType, anchorId)?.moreLikeThis }
                                    .onFailure { error -> if (error is CancellationException) throw error }.getOrNull()
                            }.orEmpty()
                            val id = anchorId.trim().lowercase()
                            val weight = when (id) {
                                in likedAnchorIds -> NotflixHomeRules.FOR_YOU_WEIGHT_LIKED
                                in myListOnlyIds -> NotflixHomeRules.FOR_YOU_WEIGHT_MY_LIST
                                else -> NotflixHomeRules.FOR_YOU_WEIGHT_WATCHED
                            }
                            items to weight
                        }
                    }.awaitAll()
                }
                currentCoroutineContext().ensureActive()
                val merged = NotflixHomeRules.forYouRecommendationsWeighted(
                    sources = weightedLists,
                    dislikedIds = dislikedIds,
                    dislikedRelatedKeys = dislikedRelatedKeys,
                    likedGenres = likedGenres,
                    dislikedGenres = dislikedGenres,
                )
                value = merged
                NotflixHomeScrollMemory.forYouProfileId = context.profileId
                NotflixHomeScrollMemory.forYouAnchors = anchorKeys
                NotflixHomeScrollMemory.forYouItems = merged
                NotflixHomeScrollMemory.forYouFeedback = likedEntries to dislikedEntries
            }
        }
    }
    val because = remember(similar, progressState.entries, continueWatching, watchedState.watchedKeys, filter, activeGenre, titleFilter, dislikedIds) {
        val cwIds = continueWatching.mapNotNull { entry ->
            entry.toPreview().id.trim().lowercase().takeIf { it.isNotEmpty() }
        }
        val cwNames = continueWatching.mapNotNull { it.toPreview().name.trim().lowercase().takeIf { n -> n.isNotEmpty() } }.toSet()
        val anchorIds = progressState.entries.mapTo(mutableSetOf()) { it.parentMetaId.trim().lowercase() } + dislikedIds + cwIds
        val filteredSimilar = similar.filterNot { item ->
            item.id.trim().lowercase() in anchorIds ||
                item.name.trim().lowercase() in cwNames
        }
        NotflixHomeRules.becauseItems(titleFilter.items(filteredSimilar), anchorIds, { item ->
            if (item.type.equals("movie", ignoreCase = true)) WatchedRepository.isWatched(item.id, item.type)
            else WatchedRepository.isFullyWatchedSeries(item.id, item.type)
        }, filter, activeGenre)
    }
    // «En emisión esta semana» as the TV: next episodes of followed series airing in the next 7 days.
    val airing = remember(upcoming, titleFilter) {
        airingThisWeek(upcoming, com.nuvio.app.features.watchprogress.WatchProgressClock.nowEpochMs())
            .filter { titleFilter.items(listOf(it.item.toPreview())).isNotEmpty() }
    }
    val homeRowsRevision by NotflixHomeRowsPreference.revision.collectAsStateWithLifecycle()
    val showTop10 = remember(context.profileId, homeRowsRevision) { NotflixHomeRowsPreference.showTop10(context.profileId) }
    val showAddonName = remember(context.profileId, homeRowsRevision) { NotflixHomeRowsPreference.showAddonName(context.profileId) }
    val posterPattern by remember {
        com.nuvio.app.core.poster.CustomPosterUrlRepository.ensureLoaded()
        com.nuvio.app.core.poster.CustomPosterUrlRepository.pattern
    }.collectAsStateWithLifecycle()
    val posterScreens by com.nuvio.app.core.poster.CustomPosterUrlRepository.enabledScreens.collectAsStateWithLifecycle()
    val homePosterPattern = if (com.nuvio.app.core.poster.CustomPosterScreen.HOME in posterScreens) posterPattern else ""
    // Only the rows hide: the "My list" quick pick keeps using myList.
    // Personal/TMDB rows bypass HomeRepository, so the custom poster source (BetterPoster, RPDB…) is applied here.
    val showMyListRow = remember(context.profileId, homeRowsRevision) { NotflixHomeRowsPreference.showMyList(context.profileId) }
    val showForYouRow = remember(context.profileId, homeRowsRevision) { NotflixHomeRowsPreference.showForYou(context.profileId) }
    val shownMyList = remember(showMyListRow, myList, homePosterPattern) {
        if (showMyListRow) myList.reapplyCustomPosterUrls(homePosterPattern) else emptyList()
    }
    val shownBecause = remember(showForYouRow, because, homePosterPattern) {
        if (showForYouRow) because.reapplyCustomPosterUrls(homePosterPattern) else emptyList()
    }
    val countryOverride by NotflixCountryPreference.selectedCountry.collectAsStateWithLifecycle()
    val countryCode = remember(deviceLocale, countryOverride) {
        NotflixCountryPreference.resolveCountryCode(deviceLocale.region, countryOverride)
    }
    val countryDisplayName = remember(countryCode, activeLanguageTag) {
        localizedCountryName(countryCode, activeLanguageTag)
    }
    val cachedTop10Movies = remember(showTop10, kids, countryCode, activeLanguageTag) {
        if (!showTop10 || kids) emptyList() else com.nuvio.app.features.tmdb.TmdbMetadataService.cachedTop10ByCountry(
            mediaType = com.nuvio.app.features.tmdb.TmdbEntityMediaType.MOVIE,
            countryCode = countryCode,
            language = activeLanguageTag,
            kidsOnly = false,
        ).orEmpty()
    }
    val top10MoviesRemote by androidx.compose.runtime.key(context.profileId, showTop10, kids, countryCode, activeLanguageTag) {
        produceState(cachedTop10Movies) {
            if (showTop10 && !kids && value.isEmpty()) {
                value = runCatching {
                    com.nuvio.app.features.tmdb.TmdbMetadataService.fetchTop10ByCountry(
                        mediaType = com.nuvio.app.features.tmdb.TmdbEntityMediaType.MOVIE,
                        countryCode = countryCode,
                        language = activeLanguageTag,
                        kidsOnly = false,
                    )
                }.getOrDefault(emptyList())
            }
        }
    }
    val cachedTop10Series = remember(showTop10, kids, countryCode, activeLanguageTag) {
        if (!showTop10 || kids) emptyList() else com.nuvio.app.features.tmdb.TmdbMetadataService.cachedTop10ByCountry(
            mediaType = com.nuvio.app.features.tmdb.TmdbEntityMediaType.TV,
            countryCode = countryCode,
            language = activeLanguageTag,
            kidsOnly = false,
        ).orEmpty()
    }
    val top10SeriesRemote by androidx.compose.runtime.key(context.profileId, showTop10, kids, countryCode, activeLanguageTag) {
        produceState(cachedTop10Series) {
            if (showTop10 && !kids && value.isEmpty()) {
                value = runCatching {
                    com.nuvio.app.features.tmdb.TmdbMetadataService.fetchTop10ByCountry(
                        mediaType = com.nuvio.app.features.tmdb.TmdbEntityMediaType.TV,
                        countryCode = countryCode,
                        language = activeLanguageTag,
                        kidsOnly = false,
                    )
                }.getOrDefault(emptyList())
            }
        }
    }
    val cachedTop10Kids = remember(showTop10, kids, countryCode, activeLanguageTag) {
        if (!showTop10 || !kids) emptyList() else com.nuvio.app.features.tmdb.TmdbMetadataService.cachedTop10ByCountry(
            mediaType = com.nuvio.app.features.tmdb.TmdbEntityMediaType.MOVIE,
            countryCode = countryCode,
            language = activeLanguageTag,
            kidsOnly = true,
        ).orEmpty()
    }
    val top10KidsRemote by androidx.compose.runtime.key(context.profileId, showTop10, kids, countryCode, activeLanguageTag) {
        produceState(cachedTop10Kids) {
            if (showTop10 && kids && value.isEmpty()) {
                value = runCatching {
                    com.nuvio.app.features.tmdb.TmdbMetadataService.fetchTop10ByCountry(
                        mediaType = com.nuvio.app.features.tmdb.TmdbEntityMediaType.MOVIE,
                        countryCode = countryCode,
                        language = activeLanguageTag,
                        kidsOnly = true,
                    )
                }.getOrDefault(emptyList())
            }
        }
    }
    val top10Movies = remember(kids, top10MoviesRemote, sections, filter, activeGenre, titleFilter, showTop10, homePosterPattern) {
        if (!showTop10 || kids || filter == NotflixTypeFilter.SERIES || activeGenre != null) emptyList()
        else {
            val raw = top10MoviesRemote.ifEmpty {
                sections.asSequence()
                    .flatMap { it.items.asSequence() }
                    .filter { it.type.equals("movie", ignoreCase = true) }
                    .distinctBy(MetaPreview::stableKey)
                    .take(10)
                    .toList()
            }
            titleFilter.items(raw).take(10).reapplyCustomPosterUrls(homePosterPattern)
        }
    }
    val top10Series = remember(kids, top10SeriesRemote, sections, filter, activeGenre, titleFilter, showTop10, homePosterPattern) {
        if (!showTop10 || kids || filter == NotflixTypeFilter.MOVIES || activeGenre != null) emptyList()
        else {
            val raw = top10SeriesRemote.ifEmpty {
                sections.asSequence()
                    .flatMap { it.items.asSequence() }
                    .filter { it.type.equals("series", ignoreCase = true) || it.type.equals("tv", ignoreCase = true) }
                    .distinctBy(MetaPreview::stableKey)
                    .take(10)
                    .toList()
            }
            titleFilter.items(raw).take(10).reapplyCustomPosterUrls(homePosterPattern)
        }
    }
    val top10Kids = remember(kids, top10KidsRemote, sections, filter, activeGenre, titleFilter, showTop10, homePosterPattern) {
        if (!showTop10 || !kids || activeGenre != null) emptyList()
        else {
            val raw = top10KidsRemote.ifEmpty {
                sections.asSequence()
                    .flatMap { it.items.asSequence() }
                    .distinctBy(MetaPreview::stableKey)
                    .take(10)
                    .toList()
            }
            NotflixHomeRules.filterPreviews(titleFilter.items(raw), filter, null).take(10).reapplyCustomPosterUrls(homePosterPattern)
        }
    }

    val heroMetas by com.nuvio.app.features.home.HomeHeroMetaRepository.metas.collectAsStateWithLifecycle()
    val heroes = remember(kids, heroItems, sections, filter, activeGenre, heroMetas, top10Movies, top10Series) {
        val details = heroMetas.mapNotNull { (key, meta) -> meta.details?.let { key to it } }.toMap()
        val candidates = if (kids) NotflixHomeRules.kidsBillboardCandidates(sections) else heroItems
        // The Top 10 completes the 6 when the catalogs give fewer (promoter 01-12: only 2 with Debrid rows).
        val top10 = (0 until maxOf(top10Movies.size, top10Series.size))
            .flatMap { listOfNotNull(top10Movies.getOrNull(it), top10Series.getOrNull(it)) }
        NotflixHomeRules.heroes(candidates, sections, filter, activeGenre, details, top10)
    }
    val hero = heroes.firstOrNull()

    // Play on the featured title starts playback: what is in progress, the film, or the first episode.
    var heroBusy by remember(context) { mutableStateOf(false) }
    val playHero: (MetaPreview) -> Unit = { item ->
        // Nothing can play it (no source, no download): open the detail page instead of doing nothing.
        val play = NotflixNavigationActions.play?.let { launch ->
            val guarded: ContentPlayAction = { type, videoId, parentMetaId, parentMetaType, title, logo, poster, background, season, episode, episodeTitle, episodeThumbnail, pauseDescription, resumePositionMs ->
                if (PlaybackAvailability.current().canPlay(type, videoId, parentMetaId, season, episode)) {
                    launch(type, videoId, parentMetaId, parentMetaType, title, logo, poster, background, season, episode, episodeTitle, episodeThumbnail, pauseDescription, resumePositionMs)
                } else {
                    onPosterClick?.invoke(item)
                }
            }
            guarded
        }
        val started = continueWatching.firstOrNull { it.parentMetaId == item.id }
        when {
            play == null -> onPosterClick?.invoke(item)
            started != null -> play(
                started.parentMetaType, started.videoId, started.parentMetaId, started.parentMetaType, started.title,
                started.logo, started.poster, started.background, started.seasonNumber, started.episodeNumber,
                started.episodeTitle, started.episodeThumbnail, started.pauseDescription,
                started.resumePositionMs.takeIf { it > 0 },
            )
            item.type.equals("movie", ignoreCase = true) -> play(
                item.type, item.id, item.id, item.type, item.name, item.logo, item.poster, item.banner,
                null, null, null, null, item.description, null,
            )
            !heroBusy -> {
                heroBusy = true
                val owner = ProfileRepository.state.value
                scope.launch {
                    try {
                        val meta = runCatching { MetaDetailsRepository.fetch(item.type, item.id) }
                            .onFailure { if (it is CancellationException) throw it }.getOrNull()
                        currentCoroutineContext().ensureActive()
                        if (ProfileRepository.state.value !== owner) return@launch
                        val episode = meta?.let { NotflixHomeRules.firstEpisode(it.groupedEpisodesForDisplay()) }
                        if (meta != null && episode != null) {
                            play(
                                meta.type, episode.id, meta.id, meta.type, meta.name, meta.logo, meta.poster,
                                meta.background, episode.season, episode.episode, episode.title, episode.thumbnail,
                                episode.overview, null,
                            )
                        } else {
                            onPosterClick?.invoke(item)
                        }
                    } finally {
                        heroBusy = false
                    }
                }
            }
        }
    }

    val directPlayRevision by com.notflix.mobile.personal.NotflixDirectPlay.revision.collectAsStateWithLifecycle()
    val directPlayEnabled = remember(directPlayRevision, context.profileId) {
        com.notflix.mobile.personal.NotflixDirectPlay.enabled(context.profileId)
    }
    val cardPrimaryClick: ((MetaPreview) -> Unit)? = if (directPlayEnabled) {
        { item -> playHero(item) }
    } else {
        onPosterClick
    }
    val cardSecondaryLongClick: ((MetaPreview) -> Unit)? = if (directPlayEnabled) {
        onPosterClick
    } else {
        onPosterLongClick
    }

    val scrollOwnerKey = "${context.profileId}:$kids:$filterName:${activeGenre.orEmpty()}"
    val fallbackListState = rememberLazyListState(
        initialFirstVisibleItemIndex = if (NotflixHomeScrollMemory.ownerKey == scrollOwnerKey) NotflixHomeScrollMemory.index else 0,
        initialFirstVisibleItemScrollOffset = if (NotflixHomeScrollMemory.ownerKey == scrollOwnerKey) NotflixHomeScrollMemory.offset else 0,
    )
    val homeListState = externalListState ?: fallbackListState
    val totalHomeRows = rows.size + (if (hero != null) 1 else 0) + (if (resume.isNotEmpty()) 1 else 0) +
        (if (shownMyList.isNotEmpty()) 1 else 0) + (if (top10Movies.isNotEmpty()) 1 else 0) +
        (if (top10Series.isNotEmpty()) 1 else 0) + (if (top10Kids.isNotEmpty()) 1 else 0) +
        (if (shownBecause.isNotEmpty()) 1 else 0)
    var restoredScrollForEntry by remember(scrollOwnerKey, homeListState) { mutableStateOf(false) }
    LaunchedEffect(scrollOwnerKey, homeListState, totalHomeRows) {
        if (!restoredScrollForEntry &&
            NotflixHomeScrollMemory.ownerKey == scrollOwnerKey &&
            (NotflixHomeScrollMemory.index > 0 || NotflixHomeScrollMemory.offset > 0) &&
            totalHomeRows > NotflixHomeScrollMemory.index
        ) {
            if (homeListState.firstVisibleItemIndex != NotflixHomeScrollMemory.index ||
                homeListState.firstVisibleItemScrollOffset != NotflixHomeScrollMemory.offset
            ) {
                homeListState.scrollToItem(NotflixHomeScrollMemory.index, NotflixHomeScrollMemory.offset)
            }
            restoredScrollForEntry = true
        }
    }
    LaunchedEffect(scrollOwnerKey, homeListState) {
        var userScrolled = false
        androidx.compose.runtime.snapshotFlow {
            Triple(
                homeListState.isScrollInProgress,
                homeListState.firstVisibleItemIndex,
                homeListState.firstVisibleItemScrollOffset,
            )
        }.collect { (scrolling, idx, off) ->
            if (scrolling) userScrolled = true
            val canRecordZero = userScrolled && (restoredScrollForEntry || NotflixHomeScrollMemory.ownerKey != scrollOwnerKey)
            if (idx > 0 || off > 0 || canRecordZero) {
                NotflixHomeScrollMemory.ownerKey = scrollOwnerKey
                NotflixHomeScrollMemory.index = idx
                NotflixHomeScrollMemory.offset = off
            }
        }
    }
    var showQuickPick by rememberSaveable { mutableStateOf(false) }
    var showTvRemote by rememberSaveable { mutableStateOf(false) }
    val showFolders = filter == NotflixTypeFilter.ALL && activeGenre == null
    val homeRows = remember(rows, collections, showFolders) {
        val collectionsBySlot = collections.groupBy { it.first }
        buildList<Any> {
            fun addCollection(collection: com.nuvio.app.features.collection.Collection) {
                if (collection.id == NotflixHomeCollection.ID) {
                    collection.folders.take(NotflixHomeRules.COLLECTION_MAX_ROWS)
                        .forEach { add(collection to it) }
                } else if (showFolders) add(collection)
            }
            rows.forEachIndexed { index, section ->
                collectionsBySlot[index].orEmpty().forEach { addCollection(it.second) }
                add(section)
            }
            collections.filter { it.first >= rows.size }.forEach { addCollection(it.second) }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(NotflixColors.Background)
            // Landscape: keep the avatar and the rows clear of the side navigation bar.
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))
            .testTag("notflix-home"),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(start = SidePadding, end = SidePadding, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NotflixWordmark(sizeSp = if (wide) 26 else 30)
            if (wide) {
                Spacer(Modifier.width(20.dp))
                FilterChips(filter, activeGenre, genres, kids, { filterName = it.name }, { genre = it }, { showQuickPick = true })
            }
            Spacer(Modifier.weight(1f))
            val tvRemoteCd = stringResource(Res.string.extras_tv_remote_title)
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .border(1.dp, ChipBorder, CircleShape)
                    .clickable(role = Role.Button) { showTvRemote = true }
                    .semantics { contentDescription = tvRemoteCd },
                contentAlignment = Alignment.Center,
            ) {
                Text("TV", color = NotflixColors.Text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(8.dp))
            ProfileAvatar()
        }
        if (!wide) {
            FilterChips(
                filter, activeGenre, genres, kids, { filterName = it.name }, { genre = it }, { showQuickPick = true },
                Modifier.padding(start = SidePadding, top = 4.dp),
            )
        }
        Spacer(Modifier.height(8.dp))

        when {
            hero == null && rows.isEmpty() && resume.isEmpty() && shownMyList.isEmpty() &&
                collections.none { (_, collection) ->
                    if (collection.id == NotflixHomeCollection.ID) collection.folders.isNotEmpty()
                    else filter == NotflixTypeFilter.ALL && activeGenre == null
                } && airing.isEmpty() && shownBecause.isEmpty() &&
                top10Movies.isEmpty() && top10Series.isEmpty() && top10Kids.isEmpty() -> {
                if (isLoading) {
                    Column(
                        Modifier.fillMaxSize().padding(horizontal = SidePadding, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height((maxHeight * 0.46f).coerceAtMost(maxWidth * 1.15f))
                                .skeleton(shape = RoundedCornerShape(14.dp)),
                        )
                        repeat(2) {
                            Box(Modifier.width(140.dp).height(18.dp).skeleton(shape = RoundedCornerShape(4.dp)))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                repeat(4) {
                                    Box(Modifier.size(width = 108.dp, height = 156.dp).skeleton(shape = RoundedCornerShape(10.dp)))
                                }
                            }
                        }
                    }
                } else if (noSources && !kids) {
                    Box(Modifier.fillMaxSize().padding(24.dp).testTag("notflix-no-sources"), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                stringResource(Res.string.notflix_no_sources_title),
                                color = NotflixColors.Text, fontWeight = FontWeight.Bold, fontSize = 19.sp,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                stringResource(Res.string.notflix_no_sources_body),
                                color = NotflixColors.Secondary, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                stringResource(Res.string.notflix_no_sources_account),
                                color = NotflixColors.Secondary, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center,
                            )
                            if (onAddAddonsClick != null) {
                                Spacer(Modifier.height(18.dp))
                                NotflixButton(
                                    label = stringResource(Res.string.notflix_no_sources_action),
                                    icon = null,
                                    primary = true,
                                    onClick = onAddAddonsClick,
                                )
                            }
                        }
                    }
                } else {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                stringResource(Res.string.home_empty_no_rows_title),
                                color = NotflixColors.Text, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                stringResource(Res.string.home_empty_no_rows_message),
                                color = NotflixColors.Secondary, fontSize = 13.sp, textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }

            else -> LazyColumn(
                Modifier.fillMaxSize().testTag("notflix-home-list"),
                state = homeListState,
                contentPadding = PaddingValues(
                    bottom = 16.dp + com.nuvio.app.core.ui.LocalNuvioBottomNavigationOverlayPadding.current,
                ),
            ) {
                // Always present: if the rows load first, a hero inserted later would land above the viewport.
                item(key = "notflix_hero", contentType = "hero") {
                    if (hero == null) {
                        Spacer(Modifier.height(1.dp))
                    } else {
                        val savedKeys = remember(libraryState.items) {
                            libraryState.items.mapTo(HashSet(libraryState.items.size)) { "${it.type}:${it.id}" }
                        }
                        val optimisticSaved = remember { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
                        val haptics = LocalHapticFeedback.current
                        // Several featured titles that pass by themselves (as on the TV), or by swiping.
                        NotflixBillboard(heroes) { item ->
                            val itemKey = "${item.type}:${item.id}"
                            val serverSaved = itemKey in savedKeys
                            val saved = optimisticSaved[itemKey] ?: serverSaved
                            LaunchedEffect(itemKey, serverSaved) {
                                if (optimisticSaved[itemKey] == serverSaved) {
                                    optimisticSaved.remove(itemKey)
                                }
                            }
                            NotflixHero(
                                item = item,
                                wide = wide,
                                height = if (wide) maxHeight * 0.58f else (maxHeight * 0.52f).coerceAtMost(maxWidth * 1.25f),
                                saved = saved,
                                onOpen = { onPosterClick?.invoke(item) },
                                onPlay = { playHero(item) },
                                onToggleSaved = {
                                    val nextSaved = !saved
                                    optimisticSaved[itemKey] = nextSaved
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    scope.launch {
                                        runCatching { LibraryRepository.toggleSaved(item.toLibraryItem(0L)) }
                                            .onFailure { optimisticSaved.remove(itemKey) }
                                    }
                                },
                            )
                        }
                    }
                }
                if (resume.isNotEmpty()) {
                    item(key = "notflix_resume", contentType = "resume") {
                        RowTitle(stringResource(Res.string.notflix_continue_watching), null)
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = SidePadding),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.testTag("notflix-continue-watching"),
                        ) {
                            items(resume, key = { continueWatchingItemKey(it) }, contentType = { "continue_card" }) { entry ->
                                ContinueCard(
                                    item = entry,
                                    onPlay = { onContinueWatchingClick?.invoke(entry) },
                                    onInfo = { onPosterClick?.invoke(entry.toPreview()) },
                                    onMore = { onContinueWatchingLongPress?.invoke(entry) },
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
                if (airing.isNotEmpty()) {
                    item(key = "notflix_airing", contentType = "row") {
                        AiringRow(airing, cardPrimaryClick, cardSecondaryLongClick)
                    }
                }
                if (shownMyList.isNotEmpty()) {
                    item(key = "notflix_my_list", contentType = "row") {
                        PosterRow(stringResource(Res.string.notflix_my_list), shownMyList, null, cardPrimaryClick, cardSecondaryLongClick, homeListState)
                    }
                }
                if (top10Kids.isNotEmpty()) {
                    item(key = "notflix_top10_kids", contentType = "top10_row") {
                        Top10Row(
                            title = stringResource(nuvio.composeapp.generated.resources.Res.string.extras_top10_kids_country, countryDisplayName),
                            items = top10Kids,
                            onPosterClick = cardPrimaryClick,
                            onPosterLongClick = cardSecondaryLongClick,
                            homeListState = homeListState,
                        )
                    }
                }
                if (top10Movies.isNotEmpty()) {
                    item(key = "notflix_top10_movies", contentType = "top10_row") {
                        Top10Row(
                            title = stringResource(nuvio.composeapp.generated.resources.Res.string.extras_top10_movies_country, countryDisplayName),
                            items = top10Movies,
                            onPosterClick = cardPrimaryClick,
                            onPosterLongClick = cardSecondaryLongClick,
                            homeListState = homeListState,
                        )
                    }
                }
                if (top10Series.isNotEmpty()) {
                    item(key = "notflix_top10_series", contentType = "top10_row") {
                        Top10Row(
                            title = stringResource(nuvio.composeapp.generated.resources.Res.string.extras_top10_series_country, countryDisplayName),
                            items = top10Series,
                            onPosterClick = cardPrimaryClick,
                            onPosterLongClick = cardSecondaryLongClick,
                            homeListState = homeListState,
                        )
                    }
                }
                if (shownBecause.isNotEmpty()) {
                    item(key = "notflix_because", contentType = "row") {
                        PosterRow(
                            stringResource(Res.string.notflix_for_you),
                            shownBecause, null, cardPrimaryClick, cardSecondaryLongClick, homeListState,
                        )
                    }
                }
                homeRows.forEach { row ->
                    when (row) {
                        is HomeCatalogSection -> item(key = "notflix_row_${row.key}", contentType = "row") {
                            PosterRow(
                                title = NotflixHomeRules.rowTitle(row.title, if (showAddonName) row.addonName else ""),
                                items = row.items,
                                onViewAll = onCatalogClick?.let { open -> { open(row) } },
                                homeListState = homeListState,
                                onPosterClick = cardPrimaryClick,
                                onPosterLongClick = cardSecondaryLongClick,
                            )
                        }
                        is com.nuvio.app.features.collection.Collection -> item(key = "notflix_collection_${row.id}", contentType = "collection") {
                            CollectionRow(row, onFolderClick)
                        }
                        is Pair<*, *> -> {
                            val collection = row.first as com.nuvio.app.features.collection.Collection
                            val folder = row.second as com.nuvio.app.features.collection.CollectionFolder
                            item(key = "notflix_folder_${collection.id}:${folder.id}", contentType = "row") {
                                FolderTitlesRow(
                                    folder, titleFilter, filter, activeGenre, homePosterPattern,
                                    onCatalogClick, cardPrimaryClick, cardSecondaryLongClick, homeListState,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    if (showQuickPick) {
        val quickPool = remember(sections, top10Movies, top10Series, top10Kids) {
            (top10Kids + top10Movies + top10Series + sections.flatMap { it.items }).distinctBy(MetaPreview::stableKey)
        }
        NotflixQuickPickScreen(
            pool = quickPool,
            myList = myList,
            isKids = kids,
            onPlay = { picked ->
                showQuickPick = false
                playHero(picked)
            },
            onOpenDetails = { picked ->
                showQuickPick = false
                onPosterClick?.invoke(picked)
            },
            onBack = { showQuickPick = false },
        )
    }
    if (showTvRemote) {
        com.notflix.mobile.companion.NotflixTvRemoteScreen(
            onBack = { showTvRemote = false },
        )
    }
}

/** The active profile, top right; tapping it opens Nuvio's profile selection. */
@Composable
internal fun ProfileAvatar() {
    val switchProfile = LocalNotflixSwitchProfile.current ?: return
    val profileState by ProfileRepository.state.collectAsStateWithLifecycle()
    val avatars by AvatarRepository.avatars.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { AvatarRepository.refreshAvatars() }
    val label = stringResource(Res.string.notflix_profile)
    Box(
        Modifier
            .size(38.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = switchProfile)
            .semantics { contentDescription = label }
            .testTag("notflix-home-profile"),
        contentAlignment = Alignment.Center,
    ) {
        ActiveProfileMiniAvatar(profile = profileState.activeProfile, avatars = avatars, selected = false, size = 30)
    }
}

@Composable
private fun FilterChips(
    filter: NotflixTypeFilter,
    genre: String?,
    genres: List<String>,
    kids: Boolean,
    onFilter: (NotflixTypeFilter) -> Unit,
    onGenre: (String?) -> Unit,
    onQuickPick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val language = androidx.compose.ui.text.intl.Locale.current.language
    Row(
        modifier
            .horizontalScroll(androidx.compose.foundation.rememberScrollState())
            .testTag("notflix-home-filters"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (filter != NotflixTypeFilter.ALL || genre != null) {
            val clear = stringResource(Res.string.notflix_home_clear_filter)
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .border(1.dp, ChipBorder, CircleShape)
                    .clickable(role = Role.Button) { onFilter(NotflixTypeFilter.ALL); onGenre(null) }
                    .semantics { contentDescription = clear },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Close, null, tint = NotflixColors.Text, modifier = Modifier.size(16.dp)) }
        }
        if (filter != NotflixTypeFilter.MOVIES) {
            Chip(stringResource(Res.string.notflix_home_series), filter == NotflixTypeFilter.SERIES) {
                onFilter(if (filter == NotflixTypeFilter.SERIES) NotflixTypeFilter.ALL else NotflixTypeFilter.SERIES)
            }
        }
        if (filter != NotflixTypeFilter.SERIES) {
            Chip(stringResource(Res.string.notflix_home_movies), filter == NotflixTypeFilter.MOVIES) {
                onFilter(if (filter == NotflixTypeFilter.MOVIES) NotflixTypeFilter.ALL else NotflixTypeFilter.MOVIES)
            }
        }
        if (genres.isNotEmpty()) {
            Box {
                Chip(genre?.let { notflixGenreLabel(it, language) } ?: stringResource(Res.string.notflix_home_categories), genre != null, Icons.Filled.ArrowDropDown) {
                    com.notflix.mobile.shell.NotflixOpenScreens.categories = true
                }
                // A screen of its own, not a pop-up (promoter's rule; as in the reference app).
                if (com.notflix.mobile.shell.NotflixOpenScreens.categories) {
                    com.notflix.mobile.shell.NotflixChoiceScreen(
                        title = stringResource(Res.string.notflix_home_categories),
                        options = listOf<String?>(null) + genres.sortedBy { notflixGenreLabel(it, language).lowercase() },
                        selected = genre,
                        label = { it?.let { name -> notflixGenreLabel(name, language) } ?: stringResource(Res.string.notflix_home_all_categories) },
                        onSelect = onGenre,
                        onBack = { com.notflix.mobile.shell.NotflixOpenScreens.categories = false },
                    )
                }
            }
        }
        Chip(
            label = stringResource(if (kids) Res.string.extras_quick_pick_kids_chip else Res.string.extras_quick_pick_chip),
            selected = false,
            onClick = onQuickPick,
        )
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, trailing: ImageVector? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .height(32.dp)
            .clip(shape)
            .background(if (selected) NotflixColors.Text else Color.Transparent)
            .border(1.dp, if (selected) NotflixColors.Text else ChipBorder, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(start = 13.dp, end = if (trailing != null) 6.dp else 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = if (selected) Color.Black else NotflixColors.Text
        Text(
            label, color = color, fontSize = 13.sp, maxLines = 1,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
        if (trailing != null) Icon(trailing, null, tint = color, modifier = Modifier.size(18.dp))
    }
}

private val HeroWideHorizontalScrim = Brush.horizontalGradient(
    0f to NotflixColors.Background,
    0.34f to NotflixColors.Background,
    0.7f to Color.Transparent,
)
private val HeroWideVerticalScrim = Brush.verticalGradient(0.7f to Color.Transparent, 1f to NotflixColors.Background)
private val HeroPortraitScrim = Brush.verticalGradient(0.42f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.92f))

@Composable
private fun NotflixHero(
    item: MetaPreview,
    wide: Boolean,
    height: Dp,
    saved: Boolean,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onToggleSaved: () -> Unit,
) {
    val language = androidx.compose.ui.text.intl.Locale.current.language
    val tags = item.genres.map { notflixGenreLabel(it, language) }.distinct().take(3).joinToString(" · ")
    val backdrop = item.heroBackdrop()
    val posterArt = rememberNotflixPoster(
        item, rememberNotflixPosterOptions(), catalogPoster = item.heroPoster(),
        resolveArtwork = !wide || backdrop == null,
    )
    val poster = posterArt.url
    val primaryArtwork = when {
        posterArt.pending -> null
        wide -> backdrop ?: poster
        else -> poster ?: backdrop
    }
    val alternateArtwork = (if (wide) poster else backdrop)?.takeUnless { posterArt.pending || it == primaryArtwork }
    var artworkFailed by remember(primaryArtwork, alternateArtwork) { mutableStateOf(false) }
    val artwork = if (artworkFailed) alternateArtwork else primaryArtwork
    val imageRequest = rememberNotflixPosterRequest(
        NotflixPosterArt(artwork, posterArt.fallbackUrl.takeIf { artwork == poster }),
    )
    if (wide) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(height)
                .clickable(onClick = onOpen)
                .testTag("notflix-hero"),
        ) {
            AsyncImage(
                model = imageRequest,
                onError = { if (artwork != null) artworkFailed = true },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.68f),
            )
            Box(Modifier.fillMaxSize().background(HeroWideHorizontalScrim))
            Box(Modifier.fillMaxSize().background(HeroWideVerticalScrim))
            Column(
                Modifier.align(Alignment.CenterStart).fillMaxWidth(0.44f).padding(start = SidePadding),
            ) {
                HeroBrand(item)
                HeroTitle(item, Alignment.CenterStart, TextAlign.Start, 64.dp)
                if (tags.isNotEmpty()) {
                    Text(tags, color = NotflixColors.Text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(12.dp))
                HeroButtons(saved, onPlay, onToggleSaved)
            }
        }
    } else {
        val shape = RoundedCornerShape(12.dp)
        Box(
            Modifier
                .padding(horizontal = 22.dp)
                .padding(bottom = 14.dp)
                .fillMaxWidth()
                .height(height)
                .clip(shape)
                .border(1.dp, Color(0xFF3A3A42), shape)
                .background(NotflixColors.Card)
                .clickable(onClick = onOpen)
                .testTag("notflix-hero"),
        ) {
            AsyncImage(
                model = imageRequest,
                onError = { if (artwork != null) artworkFailed = true },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(HeroPortraitScrim))
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                HeroBrand(item)
                if (artwork == null || artwork != poster) HeroTitle(item, Alignment.Center, TextAlign.Center, 72.dp)
                if (tags.isNotEmpty()) {
                    Text(tags, color = NotflixColors.Text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(10.dp))
                HeroButtons(saved, onPlay, onToggleSaved)
            }
        }
    }
}

@Composable
private fun HeroBrand(item: MetaPreview) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NotflixWordmark(sizeSp = 17)
        Text(
            stringResource(if (item.type == "movie") Res.string.media_movie else Res.string.media_series).uppercase(),
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
        )
    }
}

@Composable
internal fun NotflixPosterRatingBadge(rating: Double, modifier: Modifier = Modifier) {
    Text(
        "★ ${formatOneDecimal(rating)}",
        color = Color.White,
        fontWeight = FontWeight.Bold,
        fontSize = 11.sp,
        maxLines = 1,
        modifier = modifier.padding(5.dp)
            .background(Color.Black.copy(alpha = 0.85f), RoundedCornerShape(5.dp))
            .padding(horizontal = 5.dp, vertical = 3.dp),
    )
}

@Composable
private fun HeroTitle(item: MetaPreview, alignment: Alignment, textAlign: TextAlign, logoHeight: Dp) {
    if (!item.logo.isNullOrBlank()) {
        AsyncImage(
            model = item.logo,
            contentDescription = item.name,
            contentScale = ContentScale.Fit,
            alignment = alignment,
            modifier = Modifier.fillMaxWidth(0.8f).height(logoHeight).padding(bottom = 6.dp),
        )
    } else {
        Text(
            item.name,
            color = NotflixColors.Text,
            fontFamily = NotflixBrandFont,
            fontSize = 40.sp,
            lineHeight = 40.sp,
            letterSpacing = 1.sp,
            textAlign = textAlign,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = 6.dp),
        )
    }
}

@Composable
private fun HeroButtons(saved: Boolean, onPlay: () -> Unit, onToggleSaved: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        NotflixButton(
            label = stringResource(Res.string.notflix_play),
            icon = Icons.Filled.PlayArrow,
            primary = true,
            onClick = onPlay,
            modifier = Modifier.weight(1f).testTag("notflix-hero-play"),
        )
        NotflixButton(
            label = stringResource(if (saved) Res.string.notflix_in_my_list else Res.string.notflix_my_list),
            icon = if (saved) Icons.Filled.Check else Icons.Filled.Add,
            primary = false,
            onClick = onToggleSaved,
            modifier = Modifier.weight(1f).testTag("notflix-hero-my-list"),
        )
    }
}

/** The two Notflix buttons: white for the main action, grey for the rest. Shared with the detail screen. */
@Composable
fun NotflixButton(
    label: String,
    icon: ImageVector?,
    primary: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
) {
    val shape = RoundedCornerShape(6.dp)
    val color = if (primary) Color.Black else NotflixColors.Text
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 700f),
        label = "notflix-btn-scale",
    )
    Row(
        modifier
            .graphicsLayer {
                val s = scale.value
                scaleX = s
                scaleY = s
            }
            .height(height)
            .clip(shape)
            .background(if (primary) NotflixColors.Text else Color(0x8C6E6E78))
            .clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = color, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = color, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun RowTitle(title: String, onViewAll: (() -> Unit)?) {
    val viewAll = stringResource(Res.string.notflix_view_all)
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onViewAll != null) Modifier.clickable(onClick = onViewAll) else Modifier)
            .padding(start = SidePadding, end = 10.dp, top = 6.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title, color = NotflixColors.Text, fontWeight = FontWeight.Bold, fontSize = 16.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (onViewAll != null) {
            Icon(
                Icons.Filled.KeyboardArrowRight, null, tint = Muted,
                modifier = Modifier.size(22.dp).semantics { contentDescription = viewAll },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Top10Row(
    title: String,
    items: List<MetaPreview>,
    onPosterClick: ((MetaPreview) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    homeListState: LazyListState,
) {
    val style = rememberNotflixPosterStyle()
    val tabletScale = com.notflix.mobile.settings.LocalNotflixTabletScale.current
    val posterWidth = (NotflixPosterSize.fromWidth(style.widthDp).width * tabletScale).toInt()
    val posterHeight = posterWidth * 1.45f
    val density = androidx.compose.ui.platform.LocalDensity.current
    val (reqW, reqH) = remember(density, posterWidth, posterHeight) {
        with(density) { posterWidth.dp.roundToPx() to posterHeight.dp.roundToPx() }
    }
    val posters = remember(items) { items.distinctBy { it.stableKey() }.take(10) }
    val options = rememberNotflixPosterOptions()
    val rowState = rememberLazyListState()
    PrefetchNotflixRowPosters(homeListState, rowState, posters, options, widthPx = reqW, heightPx = reqH)
    val brandFont = NotflixBrandFont
    val rankOutlineStyle = remember(brandFont) {
        androidx.compose.ui.text.TextStyle(
            fontFamily = brandFont,
            fontSize = 112.sp,
            lineHeight = 104.sp,
            drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(
                width = 4f,
                join = androidx.compose.ui.graphics.StrokeJoin.Round,
            ),
        )
    }
    val rankFillStyle = remember(brandFont) {
        androidx.compose.ui.text.TextStyle(
            fontFamily = brandFont,
            fontSize = 112.sp,
            lineHeight = 104.sp,
        )
    }
    Column(Modifier.padding(bottom = 14.dp).testTag("notflix-top10-row")) {
        RowTitle(title, null)
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = SidePadding),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(posters, key = { _, it -> "t10_${it.stableKey()}" }, contentType = { _, _ -> "top10_card" }) { index, item ->
                val rankText = (index + 1).toString()
                val slotExtraWidth = if (index == 9) 56.dp else 36.dp
                val interactionSource = remember { MutableInteractionSource() }
                val pressed by interactionSource.collectIsPressedAsState()
                val pressScale = animateFloatAsState(
                    targetValue = if (pressed) 0.96f else 1f,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 750f),
                    label = "notflix-t10-scale",
                )
                Box(
                    Modifier
                        .size(width = posterWidth.dp + slotExtraWidth, height = posterHeight.dp)
                        .graphicsLayer {
                            val s = pressScale.value
                            scaleX = s
                            scaleY = s
                        }
                        .combinedClickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = { onPosterClick?.invoke(item) },
                            onLongClick = onPosterLongClick?.let { { it(item) } },
                        )
                        .semantics { contentDescription = "$rankText. ${item.name}" },
                ) {
                    // Giant Netflix-style outlined rank numeral on bottom-left behind the poster edge.
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(bottom = 0.dp),
                    ) {
                        Text(
                            text = rankText,
                            color = Color(0xFF0A0A0A),
                            style = rankFillStyle,
                            maxLines = 1,
                            softWrap = false,
                        )
                        Text(
                            text = rankText,
                            color = Color.White.copy(alpha = 0.72f),
                            style = rankOutlineStyle,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                    Box(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .size(width = posterWidth.dp, height = posterHeight.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(NotflixColors.Card),
                    ) {
                        val artwork = rememberNotflixPoster(item, options, showRating = style.showPosterRatings)
                        PosterFallbackTitle(item.name)
                        AsyncImage(
                            model = rememberNotflixPosterRequest(artwork, reqW, reqH),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        artwork.rating?.let { rating ->
                            NotflixPosterRatingBadge(rating, Modifier.align(Alignment.TopEnd))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PosterRow(
    title: String,
    items: List<MetaPreview>,
    onViewAll: (() -> Unit)?,
    onPosterClick: ((MetaPreview) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    homeListState: LazyListState,
) {
    val style = rememberNotflixPosterStyle()
    val tabletScale = com.notflix.mobile.settings.LocalNotflixTabletScale.current
    val width = (NotflixPosterSize.fromWidth(style.widthDp).width * tabletScale).toInt()
    val height = width * 1.45f
    val density = androidx.compose.ui.platform.LocalDensity.current
    val (reqW, reqH) = remember(density, width, height) {
        with(density) { width.dp.roundToPx() to height.dp.roundToPx() }
    }
    val posters = remember(items) { items.distinctBy { it.stableKey() } }
    val options = rememberNotflixPosterOptions()
    val rowState = rememberLazyListState()
    PrefetchNotflixRowPosters(homeListState, rowState, posters, options, widthPx = reqW, heightPx = reqH)
    Column(Modifier.padding(bottom = 12.dp)) {
        RowTitle(title, onViewAll)
        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = SidePadding),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(posters, key = { it.stableKey() }, contentType = { "poster_card" }) { item ->
                val interactionSource = remember { MutableInteractionSource() }
                val pressed by interactionSource.collectIsPressedAsState()
                val pressScale = animateFloatAsState(
                    targetValue = if (pressed) 0.96f else 1f,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 750f),
                    label = "notflix-poster-scale",
                )
                Box(
                    Modifier
                        .size(width = width.dp, height = height.dp)
                        .graphicsLayer {
                            val s = pressScale.value
                            scaleX = s
                            scaleY = s
                        }
                        .clip(RoundedCornerShape(10.dp))
                        .background(NotflixColors.Card)
                        .combinedClickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = { onPosterClick?.invoke(item) },
                            onLongClick = onPosterLongClick?.let { { it(item) } },
                        )
                        .semantics { contentDescription = item.name },
                ) {
                    val artwork = rememberNotflixPoster(item, options, showRating = style.showPosterRatings)
                    PosterFallbackTitle(item.name)
                    AsyncImage(
                        model = rememberNotflixPosterRequest(artwork, reqW, reqH),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    artwork.rating?.let { rating ->
                        NotflixPosterRatingBadge(rating, Modifier.align(Alignment.TopEnd))
                    }
                }
            }
        }
    }
}

/**
 * One folder of «Notflix Inicio» as its own row of titles (the TV's `NotflixCollectionRows`): the
 * folder's catalogue, at most 40 titles, filtered like any row; «see all» opens the folder. A folder
 * that gives nothing (for example its add-on is not installed) shows no row.
 */
@Composable
private fun FolderTitlesRow(
    folder: com.nuvio.app.features.collection.CollectionFolder,
    titleFilter: NotflixTitleFilter,
    filter: NotflixTypeFilter,
    genre: String?,
    homePosterPattern: String,
    onCatalogClick: ((HomeCatalogSection) -> Unit)?,
    onPosterClick: ((MetaPreview) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
    homeListState: LazyListState,
) {
    val addons by com.nuvio.app.features.addons.AddonRepository.uiState.collectAsStateWithLifecycle()
    val target = remember(folder, addons.addons) { NotflixHomeCollection.catalogTarget(folder, addons.addons) }
    val fetched by produceState(emptyList<MetaPreview>(), folder, addons.addons) {
        value = NotflixHomeCollection.loadFolder(folder, addons.addons)
    }
    // Folder rows fetch the catalog themselves, so the custom poster source (BetterPoster…) is applied here.
    val loaded = remember(fetched, homePosterPattern) { fetched.reapplyCustomPosterUrls(homePosterPattern) }
    val items = remember(loaded, folder, titleFilter, filter, genre) {
        val folderGenre = folder.resolvedSources.singleOrNull()?.addonCatalogSource()?.genre
        val itemGenre = genre?.takeUnless { folderGenre?.let(::notflixGenreKey) == notflixGenreKey(it) }
        NotflixHomeRules.filterPreviews(titleFilter.items(loaded), filter, itemGenre)
    }
    if (items.isEmpty()) return
    PosterRow(
        title = folder.title,
        items = items,
        onViewAll = target?.let { catalog ->
            onCatalogClick?.let { open ->
                { open(HomeCatalogSection(folder.id, folder.title, "", "", catalog, items)) }
            }
        },
        homeListState = homeListState,
        onPosterClick = onPosterClick,
        onPosterLongClick = onPosterLongClick,
    )
}

/** A collection on the Home: its folders as tiles (cover, emoji or name), as the TV's collection rows. */
@Composable
private fun CollectionRow(
    collection: com.nuvio.app.features.collection.Collection,
    onFolderClick: ((collectionId: String, folderId: String) -> Unit)?,
) {
    Column(Modifier.padding(bottom = 12.dp).testTag("notflix-collection-${collection.id}")) {
        RowTitle(collection.title, null)
        LazyRow(
            contentPadding = PaddingValues(horizontal = SidePadding),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(collection.folders, key = { it.id }) { folder ->
                val shape = folder.tileShape.lowercase()
                val isLandscape = shape == "landscape" || shape == "wide"
                val isSquare = shape == "square"
                val tileWidth = when {
                    isLandscape -> 196.dp
                    isSquare -> 124.dp
                    else -> 104.dp
                }
                val tileHeight = when {
                    isLandscape -> 110.dp
                    isSquare -> 124.dp
                    else -> 150.dp
                }
                Box(
                    Modifier
                        .size(width = tileWidth, height = tileHeight)
                        .clip(RoundedCornerShape(6.dp))
                        .background(NotflixColors.Card)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button) { onFolderClick?.invoke(collection.id, folder.id) }
                        .semantics { contentDescription = folder.title },
                    contentAlignment = Alignment.Center,
                ) {
                    val emoji = folder.coverEmoji?.takeIf { it.isNotBlank() }
                    if (emoji != null) Text(emoji, fontSize = 40.sp) else if (!folder.hideTitle) PosterFallbackTitle(folder.title)
                    folder.coverImageUrl?.takeIf { it.isNotBlank() }?.let { cover ->
                        val platformContext = coil3.compose.LocalPlatformContext.current
                        val blurRequest = remember(cover, platformContext) {
                            coil3.request.ImageRequest.Builder(platformContext)
                                .data(cover)
                                .size(64, 64)
                                .precision(coil3.size.Precision.INEXACT)
                                .build()
                        }
                        // Preserve original artwork aspect ratio inside the folder's chosen tile shape
                        // (landscape, square or portrait) with a soft blurred fill decoded at 64px for low GPU cost.
                        AsyncImage(
                            model = blurRequest, contentDescription = null, contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().blur(8.dp).graphicsLayer { alpha = 0.6f },
                        )
                        AsyncImage(
                            model = cover, contentDescription = null, contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().padding(if (isLandscape) 0.dp else 4.dp),
                        )
                    }
                }
            }
        }
    }
}

/** «En emisión esta semana»: poster and, under it, the day and the episode (as the TV's caption). */
@Composable
private fun AiringRow(
    entries: List<AiringEntry>,
    onPosterClick: ((MetaPreview) -> Unit)?,
    onPosterLongClick: ((MetaPreview) -> Unit)?,
) {
    val today = stringResource(Res.string.cw_airs_today_short)
    val tomorrow = stringResource(Res.string.cw_airs_tomorrow_short)
    val localeTag = androidx.compose.ui.text.intl.Locale.current.toLanguageTag()
    Column(Modifier.padding(bottom = 12.dp).testTag("notflix-airing")) {
        RowTitle(stringResource(Res.string.notflix_tv_airing_this_week), null)
        LazyRow(
            contentPadding = PaddingValues(horizontal = SidePadding),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(entries, key = { "airing:${it.item.parentMetaType}:${it.item.parentMetaId}" }) { entry ->
                val preview = entry.item.toPreview()
                val day = when (entry.dayLabel) {
                    AiringDayLabel.TODAY -> today
                    AiringDayLabel.TOMORROW -> tomorrow
                    AiringDayLabel.WEEKDAY -> notflixWeekdayName(entry.epochDay, localeTag)
                }
                val episode = entry.item.seasonNumber?.let { season ->
                    stringResource(Res.string.notflix_episode_code, season, entry.item.episodeNumber ?: 0)
                }
                val cardW = (104f * com.notflix.mobile.settings.LocalNotflixTabletScale.current).dp
                Column(Modifier.width(cardW)) {
                    Box(
                        Modifier
                            .size(width = 104.dp, height = 150.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(NotflixColors.Card)
                            .combinedClickable(
                                onClick = { onPosterClick?.invoke(preview) },
                                onLongClick = onPosterLongClick?.let { { it(preview) } },
                            )
                            .semantics { contentDescription = preview.name },
                    ) {
                        PosterFallbackTitle(preview.name)
                        AsyncImage(
                            model = entry.item.poster ?: entry.item.imageUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Text(
                        listOfNotNull(day, episode).joinToString(" · "),
                        fontSize = 11.sp,
                        color = Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun PosterFallbackTitle(name: String) {
    Text(
        name,
        color = NotflixColors.Secondary,
        fontFamily = NotflixBrandFont,
        fontSize = 17.sp,
        lineHeight = 18.sp,
        maxLines = 3,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(7.dp),
    )
}

@Composable
internal fun ContinueCard(
    item: ContinueWatchingItem,
    onPlay: () -> Unit,
    onInfo: () -> Unit,
    onMore: () -> Unit,
) {
    val label = when (val progress = NotflixHomeRules.progressLabel(item)) {
        is NotflixProgressLabel.Episode ->
            stringResource(Res.string.notflix_episode_code, progress.season, progress.episode)
        is NotflixProgressLabel.MinutesLeft -> stringResource(Res.string.notflix_minutes_left, progress.minutes)
        NotflixProgressLabel.None -> ""
    }
    val tabletScale = com.notflix.mobile.settings.LocalNotflixTabletScale.current
    val cardWidth = (118f * tabletScale).dp
    val cardHeight = (160f * tabletScale).dp
    Column(Modifier.width(cardWidth).clip(RoundedCornerShape(6.dp)).background(NotflixColors.Surface)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(cardHeight)
                .background(NotflixColors.Card)
                .clickable(role = Role.Button, onClick = onPlay)
                .semantics { contentDescription = item.title },
        ) {
            PosterFallbackTitle(item.title)
            val cardImage = item.poster ?: item.rawPosterUrl ?: item.imageUrl
            val platformContext = coil3.compose.LocalPlatformContext.current
            val density = androidx.compose.ui.platform.LocalDensity.current
            val (cwW, cwH) = remember(density, cardWidth, cardHeight) {
                with(density) { cardWidth.roundToPx() to cardHeight.roundToPx() }
            }
            // A custom poster (BetterPoster…) that fails falls back to the catalog's own, as the other rows do.
            val cardRequest = remember(cardImage, item.rawPosterUrl, cwW, cwH, platformContext) {
                cardImage?.let { url ->
                    coil3.request.ImageRequest.Builder(platformContext).data(url)
                        .size(cwW, cwH)
                        .precision(coil3.size.Precision.INEXACT)
                        .apply {
                            item.rawPosterUrl?.takeIf { it.isNotBlank() && it != url }?.let { fallback ->
                                memoryCacheKeyExtras(mapOf(com.nuvio.app.core.poster.CustomPosterFallbackInterceptor.FALLBACK_URL_KEY to fallback))
                            }
                        }.build()
                }
            }
            AsyncImage(
                model = cardRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .align(Alignment.Center)
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.5f))
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(26.dp)) }
        }
        Box(Modifier.fillMaxWidth().height(3.dp).background(Color(0xFF55555E))) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(item.progressFraction.coerceIn(0f, 1f))
                    .background(NotflixColors.Accent),
            )
        }
        Row(Modifier.fillMaxWidth().height(36.dp).padding(start = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label, color = NotflixColors.Secondary, fontSize = 11.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            SmallIcon(Icons.Filled.Info, stringResource(Res.string.notflix_details), onInfo)
            SmallIcon(Icons.Filled.MoreVert, stringResource(Res.string.notflix_more_options), onMore)
        }
    }
}

@Composable
private fun SmallIcon(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(30.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = NotflixColors.Secondary, modifier = Modifier.size(18.dp)) }
}

internal fun LibraryItem.toPreview(): MetaPreview = MetaPreview(
    id = id,
    type = type,
    name = name,
    poster = poster,
    banner = banner,
    logo = logo,
    posterShape = posterShape,
    description = description,
    releaseInfo = releaseInfo,
    imdbRating = imdbRating,
    genres = genres,
    rawPosterUrl = rawPosterUrl,
    landscapePoster = landscapePoster,
)

internal fun ContinueWatchingItem.toPreview(): MetaPreview = MetaPreview(
    id = parentMetaId,
    type = parentMetaType,
    name = title,
    poster = poster,
    banner = background,
    logo = logo,
    rawPosterUrl = rawPosterUrl,
)

/**
 * The featured titles in a pager: they pass every 10 s, can be swiped, and stop while touched or when
 * the app is not in front. Dots show the position.
 */
@Composable
private fun NotflixBillboard(items: List<MetaPreview>, page: @Composable (MetaPreview) -> Unit) {
    val pager = androidx.compose.foundation.pager.rememberPagerState { items.size }
    var touching by remember { mutableStateOf(false) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val resumed = lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    val dragging by pager.interactionSource.collectIsDraggedAsState()
    val running = NotflixHomeRules.billboardRotates(resumed, touching || dragging, items.size)
    // Keyed on the settled page: currentPage changes half-way through a swipe, and restarting here
    // would cancel the animation and leave the billboard between two titles.
    LaunchedEffect(running, pager.settledPage, items.size) {
        if (!running) return@LaunchedEffect
        kotlinx.coroutines.delay(NotflixHomeRules.BILLBOARD_PERIOD_MS)
        pager.animateScrollToPage((pager.settledPage + 1) % items.size)
    }
    // Speculatively prefetch full metadata + detail backdrop for the active hero item, and warm
    // the next slide's artwork so swiping or auto-rotating paints on Frame 0.
    val platformContext = coil3.compose.LocalPlatformContext.current
    LaunchedEffect(pager.settledPage, items, platformContext) {
        val current = items.getOrNull(pager.settledPage) ?: return@LaunchedEffect
        val loader = coil3.SingletonImageLoader.get(platformContext)
        current.heroBackdrop()?.let { url ->
            loader.enqueue(
                coil3.request.ImageRequest.Builder(platformContext).data(url)
                    .size(1280, 720).precision(coil3.size.Precision.INEXACT).build(),
            )
        }
        if (items.size > 1) {
            val next = items[(pager.settledPage + 1) % items.size]
            (next.heroPoster() ?: next.heroBackdrop())?.let { url ->
                loader.enqueue(coil3.request.ImageRequest.Builder(platformContext).data(url).build())
            }
            next.logo?.takeIf { it.isNotBlank() }?.let { logo ->
                loader.enqueue(coil3.request.ImageRequest.Builder(platformContext).data(logo).build())
            }
        }
        kotlinx.coroutines.delay(350)
        runCatching {
            com.nuvio.app.features.details.MetaDetailsRepository.fetch(current.type, current.id)
        }
    }
    Column(
        Modifier.pointerInput(Unit) {
            // Watch the touch without taking it: buttons and swipes still get it.
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                touching = true
                do {
                    val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                } while (event.changes.any { it.pressed })
                touching = false
            }
        },
    ) {
        androidx.compose.foundation.pager.HorizontalPager(
            state = pager,
            beyondViewportPageCount = 1,
            key = { "${items[it].type}:${items[it].id}" },
            modifier = Modifier.testTag("notflix-billboard"),
        ) { index -> page(items[index]) }
        if (items.size > 1) {
            NotflixBillboardDots(count = items.size, currentPage = { pager.currentPage })
        }
    }
}

@Composable
private fun NotflixBillboardDots(count: Int, currentPage: () -> Int) {
    val active by remember { androidx.compose.runtime.derivedStateOf(currentPage) }
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        repeat(count) { index ->
            val isActive = index == active
            val dotWidth by androidx.compose.animation.core.animateDpAsState(
                targetValue = if (isActive) 18.dp else 6.dp,
                animationSpec = androidx.compose.animation.core.tween(durationMillis = 200),
                label = "notflix-dot-width",
            )
            Box(
                Modifier
                    .size(width = dotWidth, height = 6.dp)
                    .clip(CircleShape)
                    .background(if (isActive) NotflixColors.Text else Muted),
            )
        }
    }
}

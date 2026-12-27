package com.nuvio.tv.ui.screens.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.mobile.MobileHeroRatings
import com.nuvio.tv.mobile.MobileHeroTurn
import com.nuvio.tv.mobile.MobileHomeHero
import com.nuvio.tv.ui.util.formatHeroRuntime
import com.nuvio.tv.ui.util.StableList
import com.nuvio.tv.ui.util.asStable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One title of the phone's hero, ready to draw. */
@Immutable
internal data class PhoneHeroTitle(
    val preview: HeroPreview,
    val backdrop: String?,
    /** Its details (logo, wide picture, ratings) are still being looked up. */
    val loading: Boolean,
    val payload: ModernPayload,
    /** What its details are looked up with; null for one that has none. */
    val item: MetaPreview? = null,
) {
    /** It has a page of its own to open. */
    val opens: Boolean get() = payload is ModernPayload.Catalog || payload is ModernPayload.ContinueWatching
}

/** How many titles the phone's hero goes through. */
internal const val PHONE_HERO_TITLES = 6

/** The titles the phone's hero goes through: the first of [row]. None while the row holds only its empty placeholders. */
internal fun phoneHeroTitles(
    row: HeroCarouselRow?,
    enriched: Map<String, MetaPreview>,
    failed: Set<String>,
    detailsLookedUp: Boolean,
): List<PhoneHeroTitle> = row?.items?.list.orEmpty().take(PHONE_HERO_TITLES).filter { it.title.isNotBlank() }.map { item ->
    val id = item.metaPreview?.id
    // A song or station changes by itself, so its own card is the current one.
    val music = id != null && com.nuvio.tv.livetv.home.SavedHomeIds.isMusic(id)
    val details = id?.takeUnless { music }?.let(enriched::get)
    val preview = details?.let(item::heroPreviewWith) ?: item.heroPreview
    PhoneHeroTitle(
        preview = preview,
        backdrop = firstNonBlank(preview.backdrop, preview.imageUrl, preview.poster),
        loading = detailsLookedUp && id != null && !music && details == null && id !in failed,
        payload = item.payload,
        item = item.metaPreview
    )
}

/** The card's hero with the [details] looked up for it. */
internal fun ModernCarouselItem.heroPreviewWith(details: MetaPreview): HeroPreview = HeroPreview(
    title = details.name,
    logo = details.logo,
    description = details.description,
    contentTypeText = heroPreview.contentTypeText,
    isSeries = isSeriesType(details.apiType),
    yearText = extractYearText(details.type, details.releaseInfo, details.released)
        ?: heroPreview.yearText,
    runtimeText = formatHeroRuntime(details.runtime)
        ?: heroPreview.runtimeText,
    imdbText = details.imdbRating
        ?.let { String.format(java.util.Locale.US, "%.1f", it) },
    ageRatingText = details.ageRating,
    statusText = details.status,
    countryText = details.country,
    languageText = details.language?.uppercase(),
    genres = details.genres.take(3).asStable(),
    poster = details.poster,
    backdrop = details.backdropUrl,
    imageUrl = heroPreview.imageUrl,
    mdbListRatings = details.mdbListRatings,
    mdbListRatingOrder = details.mdbListRatingOrder,
    frozenBackdropUrl = heroPreview.frozenBackdropUrl,
    frozenLogoUrl = heroPreview.frozenLogoUrl,
    discoverReason = heroPreview.discoverReason
)

/**
 * The hero of Home on a phone or tablet: which titles it goes through, moving on by itself, and asking for their
 * details. It draws them when held [upright]; sideways ModernHomeContent draws the TV's hero for the same title.
 */
@Composable
internal fun PhoneHero(
    rows: StableList<HeroCarouselRow>,
    late: State<Boolean>,
    activeRowKey: State<String?>,
    turn: MobileHeroTurn,
    uiState: HomeUiState,
    enrichedPreviews: State<Map<String, MetaPreview>>,
    failedEnrichmentIds: State<Set<String>>,
    upright: Boolean,
    height: Dp,
    onItemFocus: (MetaPreview) -> Unit,
    onPreloadAdjacentItem: (MetaPreview) -> Unit,
    onNavigateToDetail: (String, String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val row = pickPhoneHeroRow(rows.list, late.value) ?: rows.list.firstOrNull { it.key == activeRowKey.value }
    val titles = phoneHeroTitles(row, enrichedPreviews.value, failedEnrichmentIds.value, uiState.heroEnrichmentEnabled)
    SideEffect { turn.count = titles.size }
    val scope = rememberCoroutineScope()
    LaunchedEffect(turn.page, turn.held, titles.size) { // A swipe restarts the wait
        if (titles.size > 1 && !turn.held) {
            delay(PHONE_HERO_STAYS_MS)
            scope.launch { turn.step(forward = true) } // Not in here: the page changes half way, which ends this
        }
    }
    // Nothing is highlighted by touch, so the title showing asks for its artwork and logo here, and the next one's.
    val shown = titles.getOrNull(turn.index)?.item
    LaunchedEffect(shown?.id) {
        shown?.let(onItemFocus)
        if (titles.size > 1) titles[turn.indexOf(turn.page + 1)].item?.let(onPreloadAdjacentItem)
    }
    if (upright) MobileHomeHero(
        titles = titles,
        turn = turn,
        ratings = remember(uiState.homeImdbRatingsVisibility, uiState.mdbListShowOnHero, uiState.mdbListRatingOrder) {
            MobileHeroRatings(uiState.homeImdbRatingsVisibility.showRatings, uiState.mdbListShowOnHero, uiState.mdbListRatingOrder)
        },
        height = height,
        onOpen = { title ->
            when (val payload = title.payload) {
                is ModernPayload.Catalog -> onNavigateToDetail(payload.itemId, payload.itemType, payload.addonBaseUrl)
                is ModernPayload.ContinueWatching -> onNavigateToDetail(payload.item.contentId(), payload.item.contentType(), "")
                else -> Unit
            }
        },
        modifier = modifier
    )
}

/** How long the phone's hero stays on a title. */
private const val PHONE_HERO_STAYS_MS = 5_000L

/** How long the phone's hero waits for a catalog before it shows Continue Watching instead. */
private const val PHONE_CATALOGS_LATE_MS = 6_000L

/** True once Home has been open long enough for its catalogs to have loaded. */
@Composable
internal fun rememberPhoneCatalogsLate(): State<Boolean> = produceState(false) {
    delay(PHONE_CATALOGS_LATE_MS)
    value = true
}

/**
 * The row the phone's hero shows: the first catalog. Without internet the catalogs never load and their rows hold
 * empty placeholders, so once they are [late] it is Continue Watching, which is saved on the phone.
 */
internal fun pickPhoneHeroRow(rows: List<HeroCarouselRow>, late: Boolean): HeroCarouselRow? {
    fun first(test: (ModernCarouselItem) -> Boolean) =
        rows.firstOrNull { row -> row.items.list.firstOrNull()?.let(test) == true }
    val loading = first { item -> item.payload is ModernPayload.Catalog }
    if (!late || loading?.items?.list?.firstOrNull()?.title?.isNotBlank() == true) return loading
    return first { item -> item.payload is ModernPayload.Catalog && item.title.isNotBlank() }
        ?: first { item -> item.payload is ModernPayload.ContinueWatching }
        ?: loading
}

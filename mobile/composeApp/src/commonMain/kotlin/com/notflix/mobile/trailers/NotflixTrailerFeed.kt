package com.notflix.mobile.trailers

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.notflix.mobile.age.NotflixAgeLimit
import com.notflix.mobile.age.NotflixAgeRatings
import com.notflix.mobile.age.isAllowed
import com.notflix.mobile.appearance.NotflixColors
import com.notflix.mobile.hidden.NotflixHiddenTitles
import com.notflix.mobile.home.NotflixCountryPreference
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.build.TrailerPlaybackMode
import com.nuvio.app.features.details.components.HeroTrailerPlayerSurface
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.toLibraryItem
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tmdb.TmdbEntityMediaType
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.random.Random
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.media_movie
import nuvio.composeapp.generated.resources.media_series
import nuvio.composeapp.generated.resources.notflix_details
import nuvio.composeapp.generated.resources.notflix_in_my_list
import nuvio.composeapp.generated.resources.notflix_my_list
import nuvio.composeapp.generated.resources.notflix_nav_trailers
import nuvio.composeapp.generated.resources.notflix_trailers_empty
import nuvio.composeapp.generated.resources.notflix_trailers_sound_off
import nuvio.composeapp.generated.resources.notflix_trailers_sound_on
import org.jetbrains.compose.resources.stringResource

/** The "Trailers" tab (promoter 30-11): full-screen trailers of what is popular, one swipe each. */
object NotflixTrailerFeed {
    /** Only where trailers play inside the app; the Play Store build opens YouTube instead. */
    val supported: Boolean
        get() = AppFeaturePolicy.heroTrailerPlaybackSupported &&
            AppFeaturePolicy.trailerPlaybackMode == TrailerPlaybackMode.IN_APP

    /** Top 10 movies and series taking turns, then the week's trends; only TMDB titles (they have trailers), each once. */
    fun order(
        topMovies: List<MetaPreview>,
        topSeries: List<MetaPreview>,
        trending: List<MetaPreview>,
        isHidden: (MetaPreview) -> Boolean,
    ): List<MetaPreview> {
        val top = (0 until maxOf(topMovies.size, topSeries.size))
            .flatMap { listOfNotNull(topMovies.getOrNull(it), topSeries.getOrNull(it)) }
        return (top + trending)
            .filter { it.id.startsWith("tmdb:") }
            .distinctBy { "${it.type}:${it.id}" }
            .filterNot(isHidden)
    }

    /**
     * One batch of the endless feed (promoter 01-12: "12 hours of trailers"): TMDB page [page] of the popular,
     * trending, new and own-language lists, with the Top 10 on the first. Empty only when TMDB has no more pages.
     */
    internal suspend fun load(countryCode: String, language: String, profileId: Int, page: Int, first: Boolean): List<MetaPreview> = coroutineScope {
        val movies = async {
            if (!first) emptyList()
            else runCatching { TmdbMetadataService.fetchTop10ByCountry(TmdbEntityMediaType.MOVIE, countryCode, language) }
                .getOrDefault(emptyList())
        }
        val series = async {
            if (!first) emptyList()
            else runCatching { TmdbMetadataService.fetchTop10ByCountry(TmdbEntityMediaType.TV, countryCode, language) }
                .getOrDefault(emptyList())
        }
        val trending = async {
            runCatching { TmdbMetadataService.fetchTrendingPreviews(language, page = page) }.getOrDefault(emptyList())
        }
        val hidden = NotflixHiddenTitles.dataFor(profileId)
        // Shuffled on every visit (promoter 01-12: "always the same list").
        val ordered = order(movies.await(), series.await(), trending.await()) { hidden.isHidden(it.type, it.id) }.shuffled()
        val limit = NotflixAgeLimit.limit(profileId) ?: return@coroutineScope ordered
        // A profile with an age limit only sees titles whose rating is known and inside it.
        ordered.map { item -> async { item.takeIf { isAllowed(limit, NotflixAgeRatings.resolve(item.type, item.id)) } } }
            .awaitAll()
            .filterNotNull()
    }
}

/** The feed's titles, one TMDB page at a time; it starts on a random page so each visit differs. */
private class FeedPages(val countryCode: String, val language: String, val profileId: Int) {
    val items = mutableStateListOf<MetaPreview>()
    var exhausted by mutableStateOf(false)
        private set
    private var loading = false
    private var loaded = 0
    private var emptyInARow = 0
    private val firstPage = Random.nextInt(1, 4)
    private val seen = mutableSetOf<String>()

    suspend fun loadMore() {
        if (loading || exhausted) return
        loading = true
        try {
            // Pages whose titles were all seen already are skipped; three empty pages in a row (or TMDB's
            // page limit) end the feed, so being offline shows the empty message instead of spinning.
            while (!exhausted) {
                val page = firstPage + loaded
                val batch = NotflixTrailerFeed.load(countryCode, language, profileId, page, first = loaded == 0)
                loaded++
                emptyInARow = if (batch.isEmpty()) emptyInARow + 1 else 0
                if (emptyInARow >= 3 || page >= MAX_TMDB_PAGE) exhausted = true
                val fresh = batch.filter { seen.add("${it.type}:${it.id}") }
                if (fresh.isNotEmpty()) {
                    items += fresh
                    return
                }
            }
        } finally {
            loading = false
        }
    }

    private companion object {
        const val MAX_TMDB_PAGE = 500
    }
}

private sealed interface FeedTrailer {
    data object Loading : FeedTrailer
    data class Ready(val source: TrailerPlaybackSource) : FeedTrailer
}

@Composable
fun NotflixTrailerFeedScreen(
    onOpenDetails: (MetaPreview) -> Unit,
    playing: Boolean,
    modifier: Modifier = Modifier,
) {
    val selectedAppLanguage by com.nuvio.app.features.settings.ThemeSettingsRepository.selectedAppLanguage
        .collectAsStateWithLifecycle()
    val deviceLocale = androidx.compose.ui.text.intl.Locale.current
    val language = remember(selectedAppLanguage, deviceLocale) {
        if (selectedAppLanguage != com.nuvio.app.features.settings.AppLanguage.DEVICE) selectedAppLanguage.code
        else deviceLocale.toLanguageTag()
    }
    val countryOverride by NotflixCountryPreference.selectedCountry.collectAsStateWithLifecycle()
    val countryCode = remember(deviceLocale, countryOverride) {
        NotflixCountryPreference.resolveCountryCode(deviceLocale.region, countryOverride)
    }
    val profileState by ProfileRepository.state.collectAsStateWithLifecycle()
    val profileId = remember(profileState) { ProfileRepository.activeProfileId }
    val feed = remember(countryCode, language, profileId) { FeedPages(countryCode, language, profileId) }
    val scope = rememberCoroutineScope()

    Box(modifier.fillMaxSize().background(Color.Black).testTag("notflix-trailer-feed")) {
        TrailerPager(feed, language, playing, onOpenDetails, onNeedMore = { scope.launch { feed.loadMore() } })
        Text(
            text = stringResource(Res.string.notflix_nav_trailers),
            color = Color.White,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.TopStart)
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun TrailerPager(
    feed: FeedPages,
    language: String,
    playing: Boolean,
    onOpenDetails: (MetaPreview) -> Unit,
    onNeedMore: () -> Unit,
) {
    val items = feed.items
    val trailers = remember(feed) { mutableStateMapOf<String, FeedTrailer>() }
    // Titles whose trailer cannot be found or played leave the feed, so swiping never lands on a dead page.
    val missing = remember(feed) { mutableStateMapOf<String, Boolean>() }
    val shown = remember(feed, items.size, missing.size) { items.filterNot { missing[it.feedKey] == true } }
    if (shown.isEmpty()) {
        if (!feed.exhausted) {
            LaunchedEffect(feed, items.size, missing.size) { onNeedMore() }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = NotflixColors.Accent)
            }
            return
        }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(Res.string.notflix_trailers_empty),
                color = NotflixColors.Secondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(32.dp),
            )
        }
        return
    }
    val currentShown by rememberUpdatedState(shown)
    val pagerState = rememberPagerState { currentShown.size }
    val scope = rememberCoroutineScope()
    var muted by remember { mutableStateOf(false) }
    val libraryState by LibraryRepository.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { LibraryRepository.ensureLoaded() }
    // The next TMDB page is fetched well before the end, so the feed never runs out.
    LaunchedEffect(feed, pagerState.currentPage, shown.size) {
        if (shown.size - pagerState.currentPage < 15) onNeedMore()
    }

    // The trailer on screen and the next five are looked up ahead (promoter 01-12: slow to load; titles
    // without a trailer in the app language drop out); each address is resolved once.
    LaunchedEffect(feed, pagerState.currentPage, shown) {
        (pagerState.currentPage..pagerState.currentPage + 5)
            .mapNotNull(shown::getOrNull)
            .filter { it.feedKey !in trailers }
            .forEach { item ->
                trailers[item.feedKey] = FeedTrailer.Loading
                // Not this effect's scope: a swipe restarts the effect and must not leave the lookup half done.
                scope.launch {
                    val source = runCatching {
                        TmdbMetadataService.fetchFeedTrailerUrl(item.id, item.type, language)
                            ?.let { TrailerPlaybackResolver.resolveFromYouTubeUrl(it) }
                    }.getOrNull()
                    if (source != null) trailers[item.feedKey] = FeedTrailer.Ready(source) else missing[item.feedKey] = true
                }
            }
    }

    VerticalPager(
        state = pagerState,
        key = { shown[it].feedKey },
        // The next page is composed off screen so its trailer can buffer before the swipe.
        beyondViewportPageCount = 1,
        modifier = Modifier.fillMaxSize(),
    ) { page ->
        val item = shown[page]
        // The feed's ids are TMDB ones but the details page saves the IMDb id, so My List would hold the title
        // twice and details would not see it as saved (promoter 03-12): the feed saves under the IMDb id too.
        val imdbId by androidx.compose.runtime.produceState<String?>(null, item.feedKey) {
            value = item.id.removePrefix("tmdb:").toIntOrNull()
                ?.let { runCatching { com.nuvio.app.features.tmdb.TmdbService.tmdbToImdb(it, item.type) }.getOrNull() }
        }
        val savedImdb = remember(libraryState.items, imdbId) { imdbId?.let { LibraryRepository.isSaved(it, item.type) } == true }
        val savedTmdb = remember(libraryState.items, item.id) { LibraryRepository.isSaved(item.id, item.type) }
        val saved = savedImdb || savedTmdb
        val libraryEntry = when {
            savedImdb -> item.copy(id = imdbId!!)
            savedTmdb -> item
            else -> item.copy(id = imdbId ?: item.id)
        }
        TrailerPage(
            item = item,
            trailer = trailers[item.feedKey],
            active = playing && page == pagerState.settledPage,
            preload = playing && page == pagerState.settledPage + 1,
            muted = muted,
            saved = saved,
            onToggleMuted = { muted = !muted },
            onToggleSaved = { scope.launch { runCatching { LibraryRepository.toggleSaved(libraryEntry.toLibraryItem(0L)) } } },
            onOpenDetails = { onOpenDetails(item) },
            onEnded = {
                if (page + 1 < shown.size) scope.launch { pagerState.animateScrollToPage(page + 1) }
            },
            onError = { missing[item.feedKey] = true },
        )
    }
}

@Composable
private fun TrailerPage(
    item: MetaPreview,
    trailer: FeedTrailer?,
    active: Boolean,
    preload: Boolean,
    muted: Boolean,
    saved: Boolean,
    onToggleMuted: () -> Unit,
    onToggleSaved: () -> Unit,
    onOpenDetails: () -> Unit,
    onEnded: () -> Unit,
    onError: () -> Unit,
) {
    var ready by remember(item.id) { mutableStateOf(false) }
    // The player is released when neither on screen nor next; coming back, a new one has to load again.
    LaunchedEffect(active, preload) { if (!active && !preload) ready = false }
    val videoAlpha by animateFloatAsState(if (ready && active) 1f else 0f, label = "feedTrailerAlpha")
    Box(Modifier.fillMaxSize()) {
        AsyncImage(
            model = item.banner ?: item.poster,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().alpha(0.35f),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.6f), 0.4f to Color.Transparent, 1f to Color.Black),
            ),
        )
        Box(
            Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color.Black)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onToggleMuted),
        ) {
            AsyncImage(
                model = item.banner ?: item.poster,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            val source = (trailer as? FeedTrailer.Ready)?.source
            // The settled page plays and the next one buffers paused and silent (promoter 01-12: "like TikTok");
            // at most two decoders, none for pages swiped past.
            if ((active || preload) && source != null) {
                HeroTrailerPlayerSurface(
                    sourceUrl = source.videoUrl,
                    sourceAudioUrl = source.audioUrl,
                    playWhenReady = active,
                    muted = muted || !active,
                    modifier = Modifier.fillMaxSize().alpha(videoAlpha),
                    onReady = { ready = true },
                    onEnded = onEnded,
                    onError = onError,
                )
            }
            if (active && !ready) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.align(Alignment.Center).size(28.dp),
                )
            }
        }
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, end = 88.dp, bottom = 24.dp),
        ) {
            Text(
                text = item.name,
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val kind = stringResource(if (item.type == "series") Res.string.media_series else Res.string.media_movie)
            Text(
                text = listOfNotNull(item.releaseInfo, kind).joinToString(" · "),
                color = NotflixColors.Secondary,
                style = MaterialTheme.typography.bodyMedium,
            )
            item.description?.let {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = it,
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            FeedAction(
                icon = if (saved) Icons.Filled.Check else Icons.Filled.Add,
                label = stringResource(if (saved) Res.string.notflix_in_my_list else Res.string.notflix_my_list),
                onClick = onToggleSaved,
            )
            FeedAction(Icons.Filled.Info, stringResource(Res.string.notflix_details), onOpenDetails)
            FeedAction(
                icon = if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                label = stringResource(if (muted) Res.string.notflix_trailers_sound_off else Res.string.notflix_trailers_sound_on),
                onClick = onToggleMuted,
            )
        }
    }
}

@Composable
private fun FeedAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier
            .width(72.dp)
            .clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// A film and a series can share a TMDB number, so the feed keys titles by type as well.
private val MetaPreview.feedKey: String get() = "$type:$id"

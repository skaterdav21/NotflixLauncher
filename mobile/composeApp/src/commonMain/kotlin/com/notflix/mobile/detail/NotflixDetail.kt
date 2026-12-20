package com.notflix.mobile.detail

import nuvio.composeapp.generated.resources.random_episode_title
import nuvio.composeapp.generated.resources.shuffle_stop
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.extras_download_season
import nuvio.composeapp.generated.resources.extras_recap_season
import nuvio.composeapp.generated.resources.extras_send_to_tv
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.notflix.mobile.age.NotflixAgeBlocked
import com.notflix.mobile.age.rememberTitleFilter
import com.notflix.mobile.appearance.NotflixBrandFont
import com.notflix.mobile.appearance.NotflixColors
import com.notflix.mobile.home.NotflixButton
import com.notflix.mobile.shell.NotflixNavigationActions
import com.notflix.mobile.shell.notflixShareText
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaTrailer
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.details.components.DetailTrailersSection
import com.nuvio.app.features.details.components.RatingSheet
import com.nuvio.app.features.details.components.ratingReference
import com.nuvio.app.features.details.components.rememberRatingState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.features.tracking.TrackingProviderRegistry
import com.nuvio.app.features.details.groupedEpisodesForDisplay
import com.nuvio.app.features.details.seasonSortKey
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.home.stableKey
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.extras_dislike_title
import nuvio.composeapp.generated.resources.extras_like_title
import nuvio.composeapp.generated.resources.notflix_detail_back
import nuvio.composeapp.generated.resources.notflix_detail_cast
import nuvio.composeapp.generated.resources.notflix_detail_close
import nuvio.composeapp.generated.resources.notflix_detail_created
import nuvio.composeapp.generated.resources.notflix_detail_directed
import nuvio.composeapp.generated.resources.notflix_detail_download
import nuvio.composeapp.generated.resources.notflix_detail_download_episode
import nuvio.composeapp.generated.resources.notflix_detail_episodes
import nuvio.composeapp.generated.resources.notflix_detail_more
import nuvio.composeapp.generated.resources.notflix_detail_rate
import nuvio.composeapp.generated.resources.addons_badge_unavailable
import nuvio.composeapp.generated.resources.settings_tracking_connect_first
import nuvio.composeapp.generated.resources.settings_tracking_ratings
import nuvio.composeapp.generated.resources.settings_tracking_ratings_picker_subtitle
import nuvio.composeapp.generated.resources.notflix_detail_season
import nuvio.composeapp.generated.resources.notflix_detail_seasons
import nuvio.composeapp.generated.resources.notflix_detail_share
import nuvio.composeapp.generated.resources.notflix_detail_similar
import nuvio.composeapp.generated.resources.notflix_detail_specials
import nuvio.composeapp.generated.resources.notflix_detail_trailers
import nuvio.composeapp.generated.resources.notflix_detail_watched
import nuvio.composeapp.generated.resources.notflix_episode_code
import nuvio.composeapp.generated.resources.notflix_in_my_list
import nuvio.composeapp.generated.resources.notflix_my_list
import nuvio.composeapp.generated.resources.notflix_minutes_left
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private val Side = 14.dp
private val Muted = Color(0xFF8B8B95)
private val Track = Color(0xFF55555E)

/**
 * Notflix detail screen: backdrop on top, one big play button, small actions, and the tabs
 * Episodios · Similares · Tráileres inside the screen. Nuvio's MetaDetailsScreen keeps loading the
 * data and deciding what "play" does; nothing here is composed with the Nuvio appearance.
 */
@Composable
fun NotflixDetailContent(
    meta: MetaDetails,
    playLabel: String,
    playEnabled: Boolean,
    playProgress: Float?,
    isSaved: Boolean,
    isWatched: Boolean,
    preferredSeason: Int?,
    progressByVideoId: Map<String, WatchProgressEntry>,
    downloadSeason: Int?,
    downloadEpisode: Int?,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onPlayLongClick: (() -> Unit)?,
    onDownload: (() -> Unit)?,
    onEpisodeDownload: (MetaVideo) -> (() -> Unit)?,
    onToggleSaved: () -> Unit,
    onSaveLongClick: (() -> Unit)?,
    onToggleWatched: () -> Unit,
    onEpisodeClick: (MetaVideo) -> Unit,
    onEpisodeLongPress: (MetaVideo) -> Unit,
    onOpenMeta: ((MetaPreview) -> Unit)?,
    onTrailerClick: (MetaTrailer) -> Unit,
    onShuffleClick: (() -> Unit)? = null,
    shuffleActive: Boolean = false,
    onSeasonLongPress: ((Int) -> Unit)? = null,
    episodeWatched: (MetaVideo) -> Boolean = { false },
) {
    // A title above the profile's age limit is not shown; related titles are filtered like any list.
    val titleFilter = rememberTitleFilter()
    if (!titleFilter.age.allows(meta.type, meta.id, meta.ageRating)) {
        NotflixAgeBlocked(onBack)
        return
    }
    val related = remember(meta.moreLikeThis, titleFilter) { titleFilter.items(meta.moreLikeThis) }
    val episodesBySeason = remember(meta.videos, meta.type) { meta.groupedEpisodesForDisplay() }
    val seasons = remember(episodesBySeason) { episodesBySeason.keys.sortedBy(::seasonSortKey) }
    // The app language first, then English, then the rest (the TV's trailer language rule).
    val appLanguage = androidx.compose.ui.text.intl.Locale.current.language
    val trailers = remember(meta.trailers, appLanguage) { com.notflix.mobile.tmdb.preferredTrailerOrder(meta.trailers, appLanguage) }
    val tabs = remember(seasons, related, meta.trailers) {
        NotflixDetailRules.tabs(seasons.isNotEmpty(), related.isNotEmpty(), meta.trailers.isNotEmpty())
    }
    var savedTab by rememberSaveable(meta.id) { mutableStateOf<String?>(null) }
    val tab = NotflixDetailRules.selectedTab(savedTab, tabs)
    var savedSeason by rememberSaveable(meta.id) { mutableStateOf<Int?>(null) }
    var showSeasonDownloadSheet by remember(meta.id) { mutableStateOf(false) }
    val season = savedSeason?.takeIf { it in episodesBySeason } ?: NotflixDetailRules.initialSeason(seasons, preferredSeason)
    val episodes = season?.let { episodesBySeason[it] }.orEmpty()
    val prefetchContext = coil3.compose.LocalPlatformContext.current
    LaunchedEffect(episodes, related, prefetchContext) {
        val loader = coil3.SingletonImageLoader.get(prefetchContext)
        episodes.take(4).forEach { ep ->
            ep.thumbnail?.takeIf { it.isNotBlank() }?.let { url ->
                loader.enqueue(
                    coil3.request.ImageRequest.Builder(prefetchContext)
                        .data(url)
                        .size(360, 204)
                        .precision(coil3.size.Precision.INEXACT)
                        .build(),
                )
            }
        }
        related.take(6).forEach { sim ->
            (sim.poster ?: sim.rawPosterUrl)?.takeIf { it.isNotBlank() }?.let { url ->
                loader.enqueue(
                    coil3.request.ImageRequest.Builder(prefetchContext)
                        .data(url)
                        .size(320, 480)
                        .precision(coil3.size.Precision.INEXACT)
                        .build(),
                )
            }
        }
    }

    val ratingMedia = remember(meta) { meta.ratingReference() }
    val ratingState by rememberRatingState(ratingMedia)
    val connectedProviders by TrackingProviderRegistry.connectedProviderIds.collectAsStateWithLifecycle()
    var showRating by remember(meta.id) { mutableStateOf(false) }
    var showRateHint by remember(meta.id) { mutableStateOf(false) }
    var showTvRemote by remember(meta.id) { mutableStateOf(false) }
    var recapSearching by remember(meta.id) { mutableStateOf(false) }
    val detailScope = rememberCoroutineScope()

    // Speculative stream pre-warming after 450ms dwell so tapping Play opens immediately.
    // The episode Play will open (the next one to watch, like the TV), not just the season's first.
    val nextEpisode = remember(meta.videos, downloadSeason, downloadEpisode) {
        if (downloadSeason == null || downloadEpisode == null) null
        else meta.videos.firstOrNull { it.season == downloadSeason && it.episode == downloadEpisode }
    }
    LaunchedEffect(meta.id, season, nextEpisode?.id ?: episodes.firstOrNull()?.id) {
        kotlinx.coroutines.delay(450L)
        val isSeries = meta.type.equals("series", ignoreCase = true) || meta.type.equals("tv", ignoreCase = true)
        if (isSeries) {
            val ep = nextEpisode ?: episodes.firstOrNull() ?: return@LaunchedEffect
            val playbackId = com.nuvio.app.features.watchprogress.buildPlaybackVideoId(meta.id, ep.season, ep.episode, ep.id)
            com.nuvio.app.features.streams.StreamsRepository.prewarm(
                type = meta.type,
                videoId = playbackId,
                parentMetaId = meta.id,
                season = ep.season,
                episode = ep.episode,
            )
        } else {
            com.nuvio.app.features.streams.StreamsRepository.prewarm(
                type = meta.type,
                videoId = meta.id,
                parentMetaId = meta.id,
            )
        }
    }
    val rateHint = if (showRateHint && !ratingState.isAvailable) {
        val connectedRatingProviders = TrackingProviderRegistry.ratingProviders()
            .filter { it.providerId in connectedProviders }
        when {
            connectedRatingProviders.isEmpty() ->
                stringResource(Res.string.settings_tracking_connect_first, "Simkl / MDBList")
            connectedRatingProviders.none { it.supports(ratingMedia) } ->
                stringResource(Res.string.addons_badge_unavailable)
            else -> stringResource(Res.string.settings_tracking_ratings) + " · " +
                stringResource(Res.string.settings_tracking_ratings_picker_subtitle)
        }
    } else null
    val downloadLabel = if (downloadSeason != null && downloadEpisode != null) {
        stringResource(
            Res.string.notflix_detail_download_episode,
            stringResource(Res.string.notflix_episode_code, downloadSeason, downloadEpisode),
        )
    } else {
        stringResource(Res.string.notflix_detail_download)
    }

    val header: @Composable (Boolean) -> Unit = { compact ->
        DetailHeader(
            meta = meta,
            compact = compact,
            seasonCount = NotflixDetailRules.seasonCount(seasons),
            playLabel = playLabel,
            playEnabled = playEnabled,
            playProgress = playProgress,
            isSaved = isSaved,
            isWatched = isWatched,
            isRated = ratingState.rating != null,
            rateHint = rateHint,
            downloadLabel = downloadLabel,
            onBack = onBack,
            onClose = { NotflixNavigationActions.closeDetails?.invoke() ?: onBack() },
            onPlay = onPlay,
            onPlayLongClick = onPlayLongClick,
            onDownload = onDownload,
            onRate = { if (ratingState.isAvailable) showRating = true else showRateHint = !showRateHint },
            onShare = { notflixShareText(NotflixDetailRules.shareText(meta)) },
            onSendToTv = {
                val paired = com.notflix.mobile.companion.NotflixTvCompanionClient.ensureLoaded()
                if (paired == null) {
                    showTvRemote = true
                } else {
                    detailScope.launch {
                        val ok = com.notflix.mobile.companion.NotflixTvCompanionClient.cast(
                            itemId = meta.id,
                            itemType = meta.type,
                            title = meta.name,
                            autoPlay = false,
                            endpoint = paired,
                        )
                        if (!ok) showTvRemote = true
                    }
                }
            },
            onToggleSaved = onToggleSaved,
            onSaveLongClick = onSaveLongClick,
            onToggleWatched = onToggleWatched,
            onTrailerClick = trailers.firstOrNull()?.let { first -> { onTrailerClick(first) } },
            onShuffleClick = onShuffleClick,
            shuffleActive = shuffleActive,
        )
    }
    val similarRows = remember(related) { related.distinctBy { it.stableKey() }.chunked(3) }
    val tabItems: LazyListScope.() -> Unit = {
        if (tabs.isNotEmpty() && tab != null) {
            item(key = "notflix_tabs", contentType = "tabs") { TabBar(tabs, tab) { savedTab = it.name } }
            when (tab) {
                NotflixDetailTab.EPISODES -> {
                    item(key = "notflix_season", contentType = "season") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(end = Side),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SeasonPicker(seasons, season, onSeasonLongPress) { savedSeason = it }
                            if (season != null && season > 1) {
                                val prevSeason = season - 1
                                val recapLabel = stringResource(
                                    nuvio.composeapp.generated.resources.Res.string.extras_recap_season,
                                    prevSeason,
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(NotflixColors.Card)
                                        .clickable(enabled = !recapSearching, role = Role.Button) {
                                            recapSearching = true
                                            detailScope.launch {
                                                try {
                                                    val recap = com.nuvio.app.features.tmdb.TmdbMetadataService.fetchSeasonRecapTrailer(
                                                        showTitle = meta.name,
                                                        seasonNumber = prevSeason,
                                                        language = appLanguage,
                                                    )
                                                    if (recap != null) onTrailerClick(recap)
                                                } finally {
                                                    recapSearching = false
                                                }
                                            }
                                        }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                ) {
                                    Text(
                                        text = recapLabel,
                                        color = NotflixColors.Text,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                            if (season != null && episodes.isNotEmpty() && episodes.any { onEpisodeDownload(it) != null }) {
                                val dlSeasonLabel = stringResource(
                                    nuvio.composeapp.generated.resources.Res.string.extras_download_season,
                                    season,
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(NotflixColors.Card)
                                        .clickable(role = Role.Button) {
                                            showSeasonDownloadSheet = true
                                        }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                ) {
                                    Text(
                                        text = dlSeasonLabel,
                                        color = NotflixColors.Text,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                    itemsIndexed(episodes, key = { idx, ep -> "notflix_ep_${ep.season}_${ep.episode}_${ep.id}_$idx" }, contentType = { _, _ -> "episode" }) { _, video ->
                        val playbackId = com.nuvio.app.features.watchprogress.buildPlaybackVideoId(
                            meta.id, video.season, video.episode, video.id,
                        )
                        val progress = progressByVideoId[playbackId] ?: progressByVideoId[video.id]
                        EpisodeRow(
                            video = video,
                            fraction = if (episodeWatched(video) || progress?.isCompleted == true) {
                                1f
                            } else {
                                progress?.progressFraction
                            },
                            onClick = { onEpisodeClick(video) },
                            onLongClick = { onEpisodeLongPress(video) },
                            onDownload = onEpisodeDownload(video),
                        )
                    }
                }

                NotflixDetailTab.SIMILAR -> {
                    items(similarRows, key = { "notflix_sim_${it.first().stableKey()}" }, contentType = { "similar" }) { row ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = Side).padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            row.forEach { item ->
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .aspectRatio(2f / 3f)
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(NotflixColors.Card)
                                        .clickable { onOpenMeta?.invoke(item) }
                                        .semantics { contentDescription = item.name },
                                ) {
                                    Text(
                                        item.name, color = NotflixColors.Secondary, fontFamily = NotflixBrandFont,
                                        fontSize = 17.sp, lineHeight = 18.sp, maxLines = 3,
                                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(7.dp),
                                    )
                                    val similarContext = coil3.compose.LocalPlatformContext.current
                                    val similarUrl = item.poster ?: item.rawPosterUrl
                                    val similarRequest = remember(similarUrl, similarContext) {
                                        similarUrl?.takeIf { it.isNotBlank() }?.let { url ->
                                            coil3.request.ImageRequest.Builder(similarContext)
                                                .data(url)
                                                .size(320, 480)
                                                .precision(coil3.size.Precision.INEXACT)
                                                .build()
                                        }
                                    }
                                    AsyncImage(
                                        model = similarRequest,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }

                NotflixDetailTab.TRAILERS -> item(key = "notflix_trailers", contentType = "trailers") {
                    DetailTrailersSection(
                        trailers = trailers,
                        onTrailerClick = onTrailerClick,
                        modifier = Modifier.padding(horizontal = Side, vertical = 10.dp),
                        showHeader = false,
                    )
                }
            }
        }
        item(key = "notflix_bottom") { Spacer(Modifier.windowInsetsPadding(WindowInsets.navigationBars).height(24.dp)) }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(NotflixColors.Background)
            .testTag("notflix-detail"),
    ) {
        if (NotflixDetailRules.useTwoPanes(maxWidth.value, maxHeight.value, tabs.size)) {
            // Keep both panes clear of the side navigation bar.
            Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal))) {
                Column(Modifier.fillMaxHeight().fillMaxWidth(0.44f).verticalScroll(rememberScrollState())) {
                    header(true)
                    NotflixWikipediaBlock(meta, Side) // Notflix TV: «What critics said · Wikipedia»
                    Spacer(Modifier.height(16.dp))
                }
                Box(Modifier.fillMaxHeight().width(1.dp).background(NotflixColors.Divider))
                LazyColumn(
                    Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).testTag("notflix-detail-tabs-pane"),
                    content = tabItems,
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().testTag("notflix-detail-list")) {
                item(key = "notflix_header", contentType = "header") { header(false) }
                item(key = "notflix_wikipedia", contentType = "wikipedia") { NotflixWikipediaBlock(meta, Side) }
                tabItems()
            }
        }
    }
    if (showRating) {
        RatingSheet(media = ratingMedia, title = meta.name, state = ratingState, onDismiss = { showRating = false })
    }
    if (showTvRemote) {
        com.notflix.mobile.companion.NotflixTvRemoteScreen(
            pendingCastItem = Triple(meta.id, meta.type, meta.name),
            onBack = { showTvRemote = false },
        )
    }
    if (showSeasonDownloadSheet && season != null) {
        com.notflix.mobile.downloads.NotflixSeasonDownloadSheet(
            meta = meta,
            seasonNumber = season,
            episodes = episodes,
            isEpisodeWatched = episodeWatched,
            onDismiss = { showSeasonDownloadSheet = false },
        )
    }
}

private val DetailHeaderScrim = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.45f),
    0.3f to Color.Transparent,
    0.75f to Color.Transparent,
    1f to NotflixColors.Background,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DetailHeader(
    meta: MetaDetails,
    compact: Boolean,
    seasonCount: Int,
    playLabel: String,
    playEnabled: Boolean,
    playProgress: Float?,
    isSaved: Boolean,
    isWatched: Boolean,
    isRated: Boolean,
    rateHint: String?,
    downloadLabel: String,
    onBack: () -> Unit,
    onClose: () -> Unit,
    onPlay: () -> Unit,
    onPlayLongClick: (() -> Unit)?,
    onDownload: (() -> Unit)?,
    onRate: () -> Unit,
    onShare: () -> Unit,
    onSendToTv: () -> Unit = {},
    onToggleSaved: () -> Unit,
    onSaveLongClick: (() -> Unit)?,
    onToggleWatched: () -> Unit,
    onTrailerClick: (() -> Unit)?,
    onShuffleClick: (() -> Unit)?,
    shuffleActive: Boolean,
) {
    val myListLabel = stringResource(if (isSaved) Res.string.notflix_in_my_list else Res.string.notflix_my_list)
    Column {
        Box(Modifier.fillMaxWidth().aspectRatio(if (compact) 2.2f else 16f / 9f).background(NotflixColors.Card)) {
            val platformContext = coil3.compose.LocalPlatformContext.current
            val headerImageUrl = meta.background ?: meta.poster
            val headerRequest = remember(headerImageUrl, platformContext) {
                headerImageUrl?.takeIf { it.isNotBlank() }?.let { url ->
                    coil3.request.ImageRequest.Builder(platformContext)
                        .data(url)
                        .size(1280, 720)
                        .precision(coil3.size.Precision.INEXACT)
                        .build()
                }
            }
            AsyncImage(
                model = headerRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(DetailHeaderScrim))
            RoundIcon(
                Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.notflix_detail_back), onBack,
                Modifier.align(Alignment.TopStart).windowInsetsPadding(WindowInsets.statusBars).padding(start = 10.dp, top = 6.dp)
                    .testTag("notflix-detail-back"),
            )
            RoundIcon(
                Icons.Filled.Close, stringResource(Res.string.notflix_detail_close), onClose,
                Modifier.align(Alignment.TopEnd).windowInsetsPadding(WindowInsets.statusBars).padding(end = 10.dp, top = 6.dp)
                    .testTag("notflix-detail-close"),
            )
            if (onTrailerClick != null) {
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.5f))
                        .border(1.5.dp, Color.White, CircleShape)
                        .clickable(role = Role.Button, onClick = onTrailerClick)
                        .testTag("notflix-detail-trailer"),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.PlayArrow, stringResource(Res.string.notflix_detail_trailers), tint = Color.White, modifier = Modifier.size(28.dp)) }
            }
        }
        Column(Modifier.padding(horizontal = Side)) {
            // The title's logo, as on the TV; the name in text when there is none or it does not load.
            var logoFailed by remember(meta.logo) { mutableStateOf(false) }
            val logo = meta.logo?.trim()?.takeIf { it.isNotEmpty() && !logoFailed }
            if (logo != null) {
                AsyncImage(
                    model = logo,
                    contentDescription = meta.name,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    onError = { logoFailed = true },
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .fillMaxWidth(if (compact) 0.5f else 0.7f)
                        .height(if (compact) 56.dp else 72.dp)
                        .testTag("notflix-detail-logo"),
                )
            } else Text(
                meta.name,
                color = NotflixColors.Text,
                fontFamily = NotflixBrandFont,
                fontSize = if (compact) 28.sp else 32.sp,
                lineHeight = if (compact) 29.sp else 33.sp,
                letterSpacing = 0.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp).testTag("notflix-detail-title"),
            )
            Row(
                Modifier.padding(top = 6.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NotflixDetailRules.year(meta)?.let { MetaText(it) }
                meta.ageRating?.trim()?.takeIf { it.isNotEmpty() }?.let { Badge(it) }
                if (seasonCount > 0) {
                    MetaText(pluralStringResource(Res.plurals.notflix_detail_seasons, seasonCount, seasonCount))
                } else {
                    meta.runtime?.trim()?.takeIf { it.isNotEmpty() }?.let { MetaText(it) }
                }
                meta.imdbRating?.trim()?.takeIf { it.isNotEmpty() }?.let { MetaText("IMDb $it") }
            }
            val playButton: @Composable (Modifier) -> Unit = { modifier ->
                Box(
                    modifier
                        .height(46.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (playEnabled) NotflixColors.Text else NotflixColors.Text.copy(alpha = 0.35f))
                        .combinedClickable(
                            enabled = playEnabled,
                            role = Role.Button,
                            onClick = onPlay,
                            onLongClick = onPlayLongClick,
                        )
                        .padding(horizontal = 8.dp)
                        .testTag("notflix-detail-play"),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(playLabel, color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (compact) {
                // Landscape: play, download and "Mi lista" share one line.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    playButton(Modifier.weight(1f))
                    if (onDownload != null) {
                        SquareButton(
                            Icons.Filled.Download, downloadLabel, true, onDownload,
                            Modifier.testTag("notflix-detail-download"),
                        )
                    }
                    SquareButton(
                        if (isSaved) Icons.Filled.Check else Icons.Filled.Add, myListLabel, true, onToggleSaved,
                        Modifier.testTag("notflix-detail-my-list"),
                    )
                }
            } else {
                playButton(Modifier.fillMaxWidth())
            }
            if (playProgress != null && playProgress > 0f) {
                Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(3.dp).background(Track)) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(playProgress.coerceIn(0f, 1f)).background(NotflixColors.Accent))
                }
            }
            if (!compact && onDownload != null) {
                NotflixButton(
                    label = downloadLabel,
                    icon = Icons.Filled.Download,
                    primary = false,
                    onClick = onDownload,
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .fillMaxWidth()
                        .testTag("notflix-detail-download"),
                    height = 46.dp,
                )
            }
            meta.description?.trim()?.takeIf { it.isNotEmpty() }?.let { text ->
                var expanded by rememberSaveable(meta.id) { mutableStateOf(false) }
                Text(
                    text,
                    color = NotflixColors.Text,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    maxLines = if (expanded) Int.MAX_VALUE else 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 12.dp).clickable { expanded = !expanded },
                )
                if (!expanded) {
                    Text(
                        stringResource(Res.string.notflix_detail_more), color = Muted, fontSize = 12.sp,
                        modifier = Modifier.clickable { expanded = true }.padding(vertical = 2.dp),
                    )
                }
            }
            val credits = listOfNotNull(
                NotflixDetailRules.castLine(meta)?.let { stringResource(Res.string.notflix_detail_cast, it) },
                NotflixDetailRules.directorLine(meta)?.let { stringResource(Res.string.notflix_detail_directed, it) },
                NotflixDetailRules.creatorLine(meta)?.let { stringResource(Res.string.notflix_detail_created, it) },
            ).joinToString(" · ")
            if (credits.isNotEmpty()) {
                Text(
                    credits,
                    color = NotflixColors.Secondary, fontSize = 12.sp, lineHeight = 16.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
                )
            }
            val profileState by com.nuvio.app.features.profiles.ProfileRepository.state.collectAsStateWithLifecycle()
            val feedbackProfileId = remember(profileState) { com.nuvio.app.features.profiles.ProfileRepository.activeProfileId }
            val feedbackRev by com.notflix.mobile.personal.NotflixTitleFeedbackStore.revision.collectAsStateWithLifecycle()
            val feedback = remember(feedbackProfileId, meta.type, meta.id, feedbackRev) {
                com.notflix.mobile.personal.NotflixTitleFeedbackStore.get(feedbackProfileId, meta.type, meta.id)
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(androidx.compose.foundation.rememberScrollState())
                    .padding(top = 10.dp, bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (!compact) {
                    SmallAction(
                        icon = if (isSaved) Icons.Filled.Check else Icons.Filled.Add,
                        label = myListLabel,
                        active = isSaved,
                        onClick = onToggleSaved,
                        onLongClick = onSaveLongClick,
                        modifier = Modifier.testTag("notflix-detail-my-list"),
                    )
                }
                SmallAction(
                    icon = Icons.Filled.Check,
                    label = stringResource(Res.string.notflix_detail_watched),
                    active = isWatched,
                    onClick = onToggleWatched,
                    onLongClick = null,
                    modifier = Modifier.testTag("notflix-detail-watched"),
                )
                SmallAction(
                    icon = Icons.Filled.ThumbUp,
                    label = stringResource(Res.string.extras_like_title),
                    active = feedback == com.notflix.mobile.personal.NotflixTitleFeedback.LIKE,
                    onClick = {
                        com.notflix.mobile.personal.NotflixTitleFeedbackStore.toggleLike(
                            profileId = feedbackProfileId,
                            type = meta.type,
                            id = meta.id,
                            genres = meta.genres,
                        )
                    },
                    onLongClick = null,
                    modifier = Modifier.testTag("notflix-detail-like"),
                )
                SmallAction(
                    icon = Icons.Filled.ThumbDown,
                    label = stringResource(Res.string.extras_dislike_title),
                    active = feedback == com.notflix.mobile.personal.NotflixTitleFeedback.DISLIKE,
                    onClick = {
                        com.notflix.mobile.personal.NotflixTitleFeedbackStore.toggleDislike(
                            profileId = feedbackProfileId,
                            type = meta.type,
                            id = meta.id,
                            genres = meta.genres,
                        )
                    },
                    onLongClick = null,
                    modifier = Modifier.testTag("notflix-detail-dislike"),
                )
                // Random episode (Nuvio's shuffle, the TV's «Episodio aleatorio»); active, it stops it.
                if (onShuffleClick != null) {
                    SmallAction(
                        icon = Icons.Filled.Shuffle,
                        label = stringResource(if (shuffleActive) Res.string.shuffle_stop else Res.string.random_episode_title),
                        active = shuffleActive,
                        onClick = onShuffleClick,
                        onLongClick = null,
                        modifier = Modifier.testTag("notflix-detail-shuffle"),
                    )
                }
                SmallAction(
                    icon = Icons.Filled.Star,
                    label = stringResource(Res.string.notflix_detail_rate),
                    active = isRated,
                    onClick = onRate,
                    onLongClick = null,
                    modifier = Modifier.testTag("notflix-detail-rate"),
                )
                SmallAction(
                    icon = Icons.Filled.Share,
                    label = stringResource(Res.string.notflix_detail_share),
                    active = false,
                    onClick = onShare,
                    onLongClick = null,
                    modifier = Modifier.testTag("notflix-detail-share"),
                )
                SmallAction(
                    icon = Icons.Filled.PlayArrow,
                    label = stringResource(nuvio.composeapp.generated.resources.Res.string.extras_send_to_tv),
                    active = false,
                    onClick = onSendToTv,
                    onLongClick = null,
                    modifier = Modifier.testTag("notflix-detail-send-tv"),
                )
            }
            if (rateHint != null) {
                Text(
                    rateHint,
                    color = NotflixColors.Secondary, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp),
                )
            }
        }
    }
}

/** Square grey button with only an icon: download and "Mi lista" beside play in landscape. */
@Composable
private fun SquareButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(46.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0x8C6E6E78))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = NotflixColors.Text, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun MetaText(text: String) {
    Text(text, color = NotflixColors.Secondary, fontSize = 12.sp, maxLines = 1)
}

@Composable
private fun Badge(text: String) {
    Text(
        text, color = NotflixColors.Text, fontSize = 10.5.sp, maxLines = 1,
        modifier = Modifier.border(1.dp, Color(0xFF7B7B86), RoundedCornerShape(3.dp)).padding(horizontal = 4.dp),
    )
}

@Composable
private fun RoundIcon(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp)) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SmallAction(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, tint = if (active) NotflixColors.Accent else NotflixColors.Text, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(3.dp))
        Text(label, color = NotflixColors.Secondary, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun TabBar(tabs: List<NotflixDetailTab>, selected: NotflixDetailTab, onSelect: (NotflixDetailTab) -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("notflix-detail-tabs")) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(NotflixColors.Divider))
        Row(Modifier.padding(horizontal = Side), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            tabs.forEach { tab ->
                val on = tab == selected
                Column(Modifier.clickable(role = Role.Tab) { onSelect(tab) }) {
                    Box(Modifier.width(48.dp).height(3.dp).background(if (on) NotflixColors.Accent else Color.Transparent))
                    Text(
                        stringResource(
                            when (tab) {
                                NotflixDetailTab.EPISODES -> Res.string.notflix_detail_episodes
                                NotflixDetailTab.SIMILAR -> Res.string.notflix_detail_similar
                                NotflixDetailTab.TRAILERS -> Res.string.notflix_detail_trailers
                            },
                        ),
                        color = if (on) NotflixColors.Text else Muted,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(top = 8.dp, bottom = 9.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun seasonName(season: Int): String =
    if (season <= 0) stringResource(Res.string.notflix_detail_specials) else stringResource(Res.string.notflix_detail_season, season)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SeasonPicker(seasons: List<Int>, selected: Int?, onLongPress: ((Int) -> Unit)?, onSelect: (Int) -> Unit) {
    if (selected == null) return
    Box(Modifier.padding(start = Side, top = 4.dp, bottom = 8.dp)) {
        Row(
            Modifier
                .clip(RoundedCornerShape(5.dp))
                .background(NotflixColors.Card)
                // Long press: Nuvio's season actions (mark the season, or the previous ones, as watched).
                .combinedClickable(
                    enabled = seasons.size > 1 || onLongPress != null,
                    role = Role.Button,
                    onClick = { if (seasons.size > 1) com.notflix.mobile.shell.NotflixOpenScreens.seasons = true },
                    onLongClick = onLongPress?.let { { it(selected) } },
                )
                .padding(start = 11.dp, end = 5.dp, top = 7.dp, bottom = 7.dp)
                .testTag("notflix-detail-season"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(seasonName(selected), color = NotflixColors.Text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            if (seasons.size > 1) Icon(Icons.Filled.ArrowDropDown, null, tint = NotflixColors.Text, modifier = Modifier.size(20.dp))
            else Spacer(Modifier.width(6.dp))
        }
        // A screen of its own, not a pop-up (promoter's rule; as in the reference app).
        if (com.notflix.mobile.shell.NotflixOpenScreens.seasons) {
            com.notflix.mobile.shell.NotflixChoiceScreen(
                title = seasonName(selected),
                options = seasons,
                selected = selected,
                label = { seasonName(it) },
                onSelect = onSelect,
                onBack = { com.notflix.mobile.shell.NotflixOpenScreens.seasons = false },
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeRow(
    video: MetaVideo,
    fraction: Float?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDownload: (() -> Unit)?,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = Side, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 116.dp, height = 66.dp).clip(RoundedCornerShape(5.dp)).background(NotflixColors.Card)) {
                val epContext = coil3.compose.LocalPlatformContext.current
                val epThumbRequest = remember(video.thumbnail, epContext) {
                    video.thumbnail?.takeIf { it.isNotBlank() }?.let { url ->
                        coil3.request.ImageRequest.Builder(epContext)
                            .data(url)
                            .size(360, 204)
                            .precision(coil3.size.Precision.INEXACT)
                            .build()
                    }
                }
                AsyncImage(
                    model = epThumbRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .align(Alignment.Center)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.5f))
                        .border(1.dp, Color.White, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
                if (fraction != null && fraction > 0f) {
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(Track)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).background(NotflixColors.Accent))
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    NotflixDetailRules.episodeTitle(video), color = NotflixColors.Text, fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                video.runtime?.takeIf { it > 0 }?.let {
                    Text(stringResource(Res.string.notflix_minutes_left, it), color = NotflixColors.Secondary, fontSize = 11.5.sp)
                }
            }
            if (fraction != null && fraction >= 1f) {
                Icon(Icons.Filled.Check, stringResource(Res.string.notflix_detail_watched), tint = NotflixColors.Accent, modifier = Modifier.size(20.dp))
            }
            if (onDownload != null) {
                val download = stringResource(Res.string.notflix_detail_download)
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onDownload)
                        .semantics { contentDescription = download },
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Download, null, tint = NotflixColors.Secondary, modifier = Modifier.size(22.dp)) }
            }
        }
        video.overview?.trim()?.takeIf { it.isNotEmpty() }?.let {
            Text(
                it, color = NotflixColors.Secondary, fontSize = 11.5.sp, lineHeight = 16.sp,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.stream

import androidx.compose.foundation.layout.ColumnScope
import com.nuvio.tv.ui.appearance.LocalNotflixPresentation
import com.nuvio.tv.ui.theme.faded
import com.nuvio.tv.ui.util.contentTextDirection
import com.nuvio.tv.ui.util.towardEnd
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import com.nuvio.tv.ui.util.tryRequestFocus
import com.nuvio.tv.ui.util.isRtlLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.lazy.rememberLazyListState
import coil3.request.ImageRequest
import coil3.request.crossfade
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.nuvio.tv.core.party.PartySource
import com.nuvio.tv.ui.util.localizeEpisodeTitle
import androidx.tv.material3.Border
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.core.streams.StreamBadgePlacement
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.components.SourceChipItem
import com.nuvio.tv.ui.components.SourceChipStatus
import com.nuvio.tv.ui.screens.player.AddonFilterChips
import com.nuvio.tv.ui.screens.player.focusChip
import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch as coroutineLaunch
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.mobile.mobileSourcesPadding
import com.nuvio.tv.ui.util.spokenHeading
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect

@Composable
internal fun LeftContentSection(
    title: String,
    logo: String?,
    isEpisode: Boolean,
    season: Int?,
    episode: Int?,
    episodeName: String?,
    runtime: Int?,
    genres: String?,
    year: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var logoLoadFailed by remember(logo) { mutableStateOf(false) }
    val density = LocalDensity.current
    val logoModel = remember(context, logo) {
        logo?.let { image ->
            ImageRequest.Builder(context)
                .data(image)
                .crossfade(false)
                .build()
        }
    }
    val infoText = remember(genres, year) {
        listOfNotNull(genres, year).joinToString(" • ")
    }
    if (LocalNotflixPresentation.current.active) {
        NotflixStreamHeading(title = title, logo = logoModel.takeUnless { logoLoadFailed },
            onLogoError = { logoLoadFailed = true },
            episodeLabel = if (isEpisode && season != null && episode != null) stringResource(R.string.stream_episode_label, season, episode) else null,
            episodeName = episodeName?.localizeEpisodeTitle(context), runtime = runtime,
            movieInfo = infoText.takeUnless { isEpisode }, modifier = modifier)
        return
    }
    Box(
        modifier = modifier.padding(start = com.nuvio.tv.mobile.mobileDp(NuvioTheme.spacing.xxxl, 0.dp), end = com.nuvio.tv.mobile.mobileDp(NuvioTheme.spacing.xl, 0.dp)),
        contentAlignment = if (com.nuvio.tv.mobile.rememberIsMobileView()) Alignment.Center else Alignment.CenterStart
    ) {
        Column(
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth(0.8f)
        ) {
            if (logoModel != null && !logoLoadFailed) {
                AsyncImage(
                    model = logoModel,
                    contentDescription = title,
                    onError = { logoLoadFailed = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(com.nuvio.tv.mobile.mobileDp(120.dp, 72.dp)),
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.Center
                )
            } else {
                Text(
                    text = title,
                    style = MaterialTheme.typography.displaySmall,
                    color = NuvioTheme.colors.TextPrimary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.spokenHeading()
                )
            }

            // Show episode info or movie info
            if (isEpisode && season != null && episode != null) {
                // Episode info
                Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))
                Text(
                    text = stringResource(R.string.stream_episode_label, season, episode),
                    style = MaterialTheme.typography.titleLarge,
                    color = NuvioTheme.extendedColors.textSecondary,
                    textAlign = TextAlign.Center
                )
                if (episodeName != null) {
                    Spacer(modifier = Modifier.height(NuvioTheme.spacing.xs))
                    val localizedEpisodeName = episodeName.localizeEpisodeTitle(LocalContext.current)
                    Text(
                        text = localizedEpisodeName,
                        style = MaterialTheme.typography.bodyLarge.copy(textDirection = localizedEpisodeName.contentTextDirection()),
                        color = NuvioTheme.colors.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
                if (runtime != null) {
                    Spacer(modifier = Modifier.height(NuvioTheme.spacing.xs))
                    val runtimeText = com.nuvio.tv.core.util.formatRuntimeMinutes(runtime).orEmpty()
                    Text(
                        text = runtimeText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NuvioTheme.extendedColors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                // Movie info - genres and year
                Spacer(modifier = Modifier.height(NuvioTheme.spacing.sm))
                if (infoText.isNotEmpty()) {
                    Text(
                        text = infoText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = NuvioTheme.extendedColors.textSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun RightStreamSection(
    downloadMode: Boolean,
    isLoading: Boolean,
    resumeText: String?,
    error: String?,
    sourceNotice: Int? = null,
    streams: List<Stream>,
    availableAddons: List<String>,
    sourceChips: List<SourceChipItem>,
    selectedAddonFilter: String?,
    showFileSizeBadges: Boolean,
    showAddonLogo: Boolean,
    badgePlacement: StreamBadgePlacement,
    hasBadgeRules: Boolean = false,
    onAddonFilterSelected: (String?) -> Unit,
    onRefresh: () -> Unit,
    sharedStream: SharedStream?,
    partySource: PartySource?,
    onSharedStreamSelected: (Stream) -> Unit,
    onStreamSelected: (Stream) -> Unit,
    focusedStreamIndex: Int,
    shouldRestoreFocusedStream: Boolean,
    onRestoreFocusedStreamHandled: () -> Unit,
    onRetry: () -> Unit,
    noStreamAddons: Boolean = false,
    onAddAddons: () -> Unit = {},
    onExpandStreams: () -> Unit = {},
    hazeState: HazeState?,
    /** "Find in On Demand", at the top beside where you left off (VodFindCopy.kt). */
    findCopy: @Composable () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val notflix = LocalNotflixPresentation.current.active
    val isRtl = isRtlLayout()
    var enter by remember { mutableStateOf(false) }
    var firstStreamFocusRequestId by remember { mutableStateOf(0) }
    var listHasFocus by remember { mutableStateOf(false) }
    var focusedStreamKeyInList by remember { mutableStateOf<String?>(null) }
    var userMovedFromFirstResult by remember { mutableStateOf(shouldRestoreFocusedStream) }
    var firstResultFocusAssigned by remember { mutableStateOf(shouldRestoreFocusedStream) }
    val scope = rememberCoroutineScope()
    var focusJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val orderedAddonNames = remember(availableAddons, sourceChips) {
        buildList {
            addAll(availableAddons)
            sourceChips.forEach { if (it.name !in this) add(it.name) }
        }
    }
    val firstStreamKey = streams.firstOrNull()?.stableKey(0)
    val refreshFocusRequester = remember { FocusRequester() }
    val allFocusRequester = remember { FocusRequester() }
    val addonFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val chipFocusRequesters = remember(orderedAddonNames) {
        // Remove stale entries for addons that no longer exist
        addonFocusRequesters.keys.retainAll(orderedAddonNames.toSet())
        buildList {
            add(refreshFocusRequester)
            add(allFocusRequester)
            orderedAddonNames.forEach { addon ->
                add(addonFocusRequesters.getOrPut(addon) { FocusRequester() })
            }
        }
    }
    val chipListState = rememberLazyListState()
    val bestPickFocus = remember { FocusRequester() }
    var bestPickShown by remember { mutableStateOf(false) }
    fun onAddonFilterSelectedGuarded(addon: String?) {
        userMovedFromFirstResult = true
        val targetRequester = if (addon == null) {
            chipFocusRequesters.getOrNull(1)
        } else {
            addonFocusRequesters[addon]
        }
        focusJob?.cancel()
        // Focus the chip before the results change: once the focused card is gone,
        // Compose would otherwise park focus on another chip first.
        focusJob = scope.coroutineLaunch(start = CoroutineStart.UNDISPATCHED) {
            chipListState.focusChip(chipFocusRequesters.indexOf(targetRequester), chipFocusRequesters)
        }
        onAddonFilterSelected(addon)
    }

    LaunchedEffect(Unit) {
        enter = true
    }
    LaunchedEffect(shouldRestoreFocusedStream) {
        if (shouldRestoreFocusedStream) {
            userMovedFromFirstResult = true
        }
    }
    LaunchedEffect(isLoading, firstStreamKey, userMovedFromFirstResult, firstResultFocusAssigned) {
        if (!isLoading && firstStreamKey != null && !userMovedFromFirstResult && !firstResultFocusAssigned) {
            firstResultFocusAssigned = true
            firstStreamFocusRequestId += 1
        }
    }
    var trackedFirstStreamKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(firstStreamKey, selectedAddonFilter, listHasFocus) {
        if (selectedAddonFilter != null) {
            trackedFirstStreamKey = firstStreamKey
            return@LaunchedEffect
        }
        val focusWasOnFirst = trackedFirstStreamKey != null &&
            focusedStreamKeyInList == trackedFirstStreamKey
        if (firstStreamKey != null && trackedFirstStreamKey != null &&
            firstStreamKey != trackedFirstStreamKey &&
            listHasFocus && focusWasOnFirst
        ) {
            firstStreamFocusRequestId += 1
        }
        trackedFirstStreamKey = firstStreamKey
    }
    fun requestChipFocus(index: Int) {
        if (index !in chipFocusRequesters.indices) return
        userMovedFromFirstResult = true
        focusJob?.cancel()
        focusJob = scope.coroutineLaunch {
            withFrameNanos { }
            chipListState.focusChip(index, chipFocusRequesters)
        }
    }

    val panelContent: @Composable ColumnScope.() -> Unit = {
                val headerText = if (downloadMode) {
                    stringResource(R.string.catalog_download_choose_source)
                } else resumeText
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
                ) {
                headerText?.let { text ->
                    Box(
                        modifier = Modifier
                            .padding(bottom = NuvioTheme.spacing.sm)
                            .height(36.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(NuvioTheme.colors.BackgroundCard)
                            .border(NuvioTheme.spacing.hairline, NuvioTheme.colors.Border, RoundedCornerShape(20.dp))
                            .padding(horizontal = NuvioTheme.spacing.lg),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = text,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = NuvioTheme.colors.TextPrimary
                        )
                    }
                }
                    findCopy()
                }

                // Addon filter chips. Down goes to the Play best box when it's there: on its own, the search from a
                // chip passed it by and landed in the source list.
                Box(modifier = Modifier.height(if (notflix) 56.dp else NuvioTheme.spacing.huge).focusProperties {
                    if (bestPickShown) down = bestPickFocus
                }) {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = downloadMode || sourceChips.isNotEmpty() || (!isLoading && availableAddons.isNotEmpty()),
                        enter = fadeIn(animationSpec = tween(300)),
                        exit = fadeOut(animationSpec = tween(300))
                    ) {
                        AddonFilterChips(
                            addons = availableAddons,
                            sourceChips = sourceChips,
                            selectedAddon = selectedAddonFilter,
                            isStillFetching = sourceChips.any { it.status == SourceChipStatus.LOADING },
                            onRefresh = {
                                userMovedFromFirstResult = false
                                firstResultFocusAssigned = false
                                onRefresh()
                            },
                            onAddonSelected = { onAddonFilterSelected(it) },
                            externalFocusRequesters = chipFocusRequesters,
                            externalOrderedNames = orderedAddonNames,
                            chipListState = chipListState,
                            debugTag = "StreamScreen"
                        )
                    }
                }

                // Best quality's pick for this TV, and why (Nuvio One's Play best box).
                if (!downloadMode && sharedStream == null && streams.isNotEmpty()) {
                    // Up goes to the chosen source chip, as from the first source card, not the nearest one.
                    val selectedChip = if (selectedAddonFilter == null) 1 else orderedAddonNames.indexOf(selectedAddonFilter) + 2
                    StreamBestPickCard(
                        streams, onStreamSelected,
                        Modifier.focusRequester(bestPickFocus).onKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) { requestChipFocus(selectedChip); true } else false
                        },
                        onShown = { bestPickShown = it }
                    )
                }

                if (sourceNotice != null) {
                    Text(
                        text = stringResource(sourceNotice),
                        style = MaterialTheme.typography.bodySmall,
                        color = NuvioTheme.extendedColors.textSecondary,
                        modifier = Modifier.padding(horizontal = NuvioTheme.spacing.xs, vertical = NuvioTheme.spacing.xs)
                    )
                }

                // Streams / loading / error / empty
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        sharedStream == null && isLoading -> {
                            LoadingState(showAddonLogo = showAddonLogo)
                        }
                        sharedStream == null && error != null -> {
                            ErrorState(
                                message = error,
                                onRetry = onRetry
                            )
                        }
                        sharedStream == null && streams.isEmpty() -> {
                            EmptyState(downloadMode)
                        }
                        else -> {
                            StreamsList(
                                streams = streams,
                                sharedStream = sharedStream,
                                partySource = partySource,
                                onSharedStreamSelected = onSharedStreamSelected,
                                onStreamSelected = onStreamSelected,
                                focusedStreamIndex = focusedStreamIndex,
                                shouldRestoreFocusedStream = shouldRestoreFocusedStream,
                                onRestoreFocusedStreamHandled = onRestoreFocusedStreamHandled,
                                firstStreamFocusRequestId = firstStreamFocusRequestId,
                                availableAddons = availableAddons,
                                selectedAddonFilter = selectedAddonFilter,
                                showFileSizeBadges = showFileSizeBadges,
                                showAddonLogo = showAddonLogo,
                                badgePlacement = badgePlacement,
                                hasBadgeRules = hasBadgeRules,
                                onAddonFilterSelected = { onAddonFilterSelectedGuarded(it) },
                                orderedAddonNames = orderedAddonNames,
                                // Up from the first source: Play Best when it's there, not past it to the chips.
                                onRequestChipFocus = { if (bestPickShown) bestPickFocus.tryRequestFocus() else requestChipFocus(it) },
                                onUserNavigatedFromFirstResult = {
                                    userMovedFromFirstResult = true
                                },
                                onFocusedStreamKeyChanged = { focusedStreamKeyInList = it },
                                onFocusChanged = { listHasFocus = it },
                                onExpandStreams = onExpandStreams
                            )
                        }
                    }
                }
                }
    if (notflix) {
        NotflixStreamPanel(modifier = modifier, content = panelContent)
        return
    }

    Column(
        modifier = modifier
            .then(Modifier.mobileSourcesPadding(NuvioTheme.spacing.xxxl))
    ) {
        androidx.compose.animation.AnimatedVisibility(
            visible = enter,
            enter = fadeIn(animationSpec = tween(260)) +
                slideInHorizontally(
                    animationSpec = tween(260),
                    initialOffsetX = { fullWidth -> (fullWidth * 0.06f).toInt().towardEnd(isRtl) }
                ),
            exit = fadeOut(animationSpec = tween(120))
        ) {
            // Content area – resume pill, addon chips and streams all inside one card
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(NuvioTheme.radii.xl))
                    .then(
                        if (hazeState != null) {
                            Modifier.hazeEffect(state = hazeState) {
                                blurRadius = NuvioTheme.effects.blurPanel
                                noiseFactor = 0.04f
                                inputScale = HazeInputScale.Fixed(0.66f)
                            }
                        } else {
                            Modifier
                        }
                    )
                    .background(
                        if (hazeState != null) {
                            Color(0xFF1C1C1E).copy(alpha = 0.65f)
                        } else {
                            NuvioTheme.colors.BackgroundCard.faded(0.5f)
                        }
                    )
                    .padding(NuvioTheme.spacing.lg)
            ) {
                panelContent()
}
        }
    }
}

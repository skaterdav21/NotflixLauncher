package com.nuvio.tv.livetv.home

import com.nuvio.tv.ui.components.rowEdgeFade
import com.nuvio.tv.ui.components.skinCard
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.ChannelLogo
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.LiveTvViewModel
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.livetv.ui.liveCellColors
import com.nuvio.tv.livetv.ui.minutesLeftLabel
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.tryRequestFocus
import kotlinx.coroutines.launch
import com.nuvio.tv.livetv.ui.spokenPlaying
import com.nuvio.tv.livetv.ui.LiveType
import com.nuvio.tv.livetv.ui.LiveLook

/** What the home screen row can do (provided by the navigation, so the home screen needn't know). */
data class LiveTvHomeActions(
    /** True only on Nuvio's real home screen (the same layouts are reused for collections). */
    val onHome: Boolean = false,
    /** The channel is now playing in Live TV: open it full screen. */
    val openFullscreen: () -> Unit = {},
    /** Open the Live TV guide. */
    val openGuide: () -> Unit = {},
    /** Open a game's page in Sports (Back comes back to Home). */
    val openGame: (String) -> Unit = {}
)

val LocalLiveTvHomeActions = compositionLocalOf { LiveTvHomeActions() }

/**
 * Whether this Home page has the Live TV row (a drawer above Continue Watching, see [LiveTvHomeDrawer]): turned on
 * for this profile, and Live TV is in the menu.
 */
@Composable
fun rememberLiveTvHomeRowOn(): Boolean {
    // Collections reuse the home screen's layouts: the Live TV row belongs on Home only.
    if (!LocalLiveTvHomeActions.current.onHome) return false
    val context = LocalContext.current
    val entryPoint = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext, com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint::class.java
        )
    }
    val settings by entryPoint.liveTvPreferences().settings.collectAsStateWithLifecycle(initialValue = null)
    val profileId by entryPoint.profileManager().activeProfileId.collectAsStateWithLifecycle()
    // On or off per Nuvio profile.
    return settings?.let { it.showInSidebar && profileId !in it.homeRowHiddenProfiles } == true
}

/** The remote's last use, for "are you still watching" (set by the app's key handling). */
object LiveTvHomeFocus {
    @Volatile var lastKeyAt = 0L
}

/**
 * Notflix Home: the Live TV row in its launcher rows (not a drawer), when it is on for this profile.
 * The row never takes the first focus, so [takeInitialFocus] only keeps the call sites unchanged.
 */
@Suppress("UNUSED_PARAMETER")
@Composable
fun LiveTvHomeRow(above: Boolean, startPadding: Dp, takeInitialFocus: Boolean = above) {
    if (!above || !rememberLiveTvHomeRowOn()) return
    LiveTvHomeRow(
        startPadding = startPadding,
        titleStyle = androidx.tv.material3.MaterialTheme.typography.titleMedium,
        topGap = 0.dp,
        titleGap = NuvioTheme.spacing.lg,
        bottomGap = 0.dp,
        inDrawer = false
    )
}

/**
 * The Live TV drawer's content: your favorites (or a group) with what's on now. Half the height of Continue
 * watching; OK plays full screen (or opens the guide, by setting). Goes in a [LiveTvHomeDrawerHost].
 */
@Composable
fun LiveTvHomeRow(
    /** Line up with the home layout's own rows (Classic 48, Modern 52, Grid 0 as the grid pads). */
    startPadding: Dp,
    /** The home layout's row-title style, so the title matches the other rows. */
    titleStyle: TextStyle,
    /** Space over the title, under it, and between the row and the one below: the layout's own gaps. */
    topGap: Dp,
    titleGap: Dp,
    bottomGap: Dp,
    /** False for Notflix Home, where the row sits in its launcher rows instead of the drawer. */
    inDrawer: Boolean = true,
    viewModel: LiveTvHomeRowViewModel = hiltViewModel()
) {
    val settings = viewModel.settings.collectAsStateWithLifecycle().value
    val actions = LocalLiveTvHomeActions.current
    val entries by viewModel.homeRow.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val preview = LocalHomePreview.current
    val playback by viewModel.playbackState.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    HomeGuideWindow(listState, entries, now, viewModel::requestCards)
    val scope = rememberCoroutineScope()
    // Each card's focus handle, and the one you were last on (to come back to it).
    val cardFocus = remember { mutableMapOf<String, FocusRequester>() }
    var lastFocusedKey by remember { mutableStateOf<String?>(null) }

    var rowHasFocus by remember { mutableStateOf(false) }
    if (preview?.active == true && rowHasFocus) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val focused = entries.firstOrNull { it.channel.key == lastFocusedKey }
        androidx.compose.runtime.DisposableEffect(preview, focused, now, settings.use24HourClock) {
            preview.rowHero = focused?.let { channelHero(context, "home-channel", it, settings.use24HourClock, now) }
            onDispose { preview.rowHero = null }
        }
    }
    val hasChannels = entries.isNotEmpty()
    DisposableEffect(hasChannels, inDrawer) {
        if (!inDrawer) return@DisposableEffect onDispose { }
        val focusRow = { fromStart: Boolean ->
            val wanted = if (fromStart) entries.firstOrNull()?.channel?.key else lastFocusedKey
            // Else whatever card is on screen: the list is still on its way back to its start, or the channel is gone.
            cardFocus[wanted]?.tryRequestFocus() == true ||
                listState.layoutInfo.visibleItemsInfo.any { cardFocus[it.key]?.tryRequestFocus() == true }
        }
        LiveTvHomeDrawer.focusRow = focusRow
        LiveTvHomeDrawer.available = hasChannels
        onDispose {
            if (LiveTvHomeDrawer.focusRow === focusRow) {
                LiveTvHomeDrawer.focusRow = null
                LiveTvHomeDrawer.available = false
                LiveTvHomeDrawer.close()
            }
        }
    }
    if (!hasChannels) return
    // Closed: back to the first channel, ready for the next Up.
    val open = !inDrawer || LiveTvHomeDrawer.open
    LaunchedEffect(open) { if (!open) listState.scrollToItem(0) }

    Column(modifier = Modifier.fillMaxWidth().padding(top = topGap, bottom = bottomGap)) {
        // Your own title wins; otherwise the title says what the row holds.
        val title = settings.homeRowTitle.ifBlank {
            when (settings.homeRowSource) {
                "recent" -> stringResource(R.string.iptv_settings_recently_watched)
                "favorites", "" -> stringResource(R.string.iptv_settings_favorites)
                else -> stringResource(R.string.iptv_home_row_live_tv)
            }
        }
        Text(
            text = title,
            style = titleStyle,
            color = NuvioTheme.colors.TextPrimary,
            modifier = Modifier.padding(start = startPadding, end = startPadding, bottom = titleGap)
        )
        HomeRowScroll(startPadding) {
            LazyRow(
                state = listState,
                modifier = Modifier.rowEdgeFade(listState, startPadding),
                contentPadding = PaddingValues(start = startPadding, end = maxOf(startPadding, 24.dp)),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(entries, key = { _, it -> it.channel.key }) { index, e ->
                    HomeCard(
                        modifier = Modifier
                            .focusRequester(cardFocus.getOrPut(e.channel.key) { FocusRequester() })
                            .focusProperties { canFocus = !inDrawer || LiveTvHomeDrawer.open },
                        // Keep the highlighted card fully on screen, and the very start of the row
                        // in view at the first card.
                        onFocused = {
                            lastFocusedKey = e.channel.key
                            scope.launch {
                                val info = listState.layoutInfo
                                val visible = info.visibleItemsInfo
                                val fullyVisible = visible.filter {
                                    it.offset >= 0 && it.offset + it.size <= info.viewportEndOffset - info.afterContentPadding
                                }.map { it.index }
                                when {
                                    index == 0 -> listState.animateScrollToItem(0)
                                    fullyVisible.isEmpty() || index < fullyVisible.first() -> listState.animateScrollToItem(index)
                                    index > fullyVisible.last() ->
                                        listState.animateScrollToItem((index - (fullyVisible.size - 1).coerceAtLeast(0)).coerceAtLeast(0))
                                }
                            }
                        },
                        entry = e,
                        now = now,
                        playing = e.channel.key == playback.channelKey,
                        compact = settings.homeRowCompact,
                        showNext = settings.homeRowShowNext,
                        use24h = settings.use24HourClock,
                        onClick = {
                            if (preview?.settings?.previewHomeChannels == true) {
                                if (preview.select(e.channel) { viewModel.playFromHome(e.channel) }) {
                                    viewModel.markFullscreenOpened()
                                    actions.openFullscreen()
                                }
                                return@HomeCard
                            }
                            viewModel.playFromHome(e.channel)
                            if (settings.homeRowOpensGuide) actions.openGuide() else {
                                viewModel.markFullscreenOpened()
                                actions.openFullscreen()
                            }
                        }
                    )
                }
            }
        }
    }
}

/**
 * One channel, drawn like an Upcoming card: the channel's logo where the poster goes, a small pill
 * (LIVE, or NEXT when "show next" is on), the show's name, and the channel with how long is left.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeCard(
    modifier: Modifier = Modifier,
    onFocused: () -> Unit = {},
    entry: LiveTvViewModel.HomeRowEntry,
    now: Long,
    playing: Boolean,
    compact: Boolean,
    showNext: Boolean,
    use24h: Boolean,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val colors = liveCellColors(focused = focused, idle = NuvioTheme.colors.BackgroundElevated)
    val shape = RoundedCornerShape(com.nuvio.tv.livetv.ui.liveCorner())
    val p = entry.now
    Row(
        modifier = modifier
            .width(if (compact) 180.dp else 230.dp)
            .height(if (compact) 54.dp else 72.dp)
            .skinCard(shape, colors.background)
            // A light white outline so cards stand out from the background; the highlight color
            // takes over when a card is highlighted.
            .border(
                if (focused) 2.dp else 1.dp,
                if (focused) colors.border else LiveLook.Tint.copy(alpha = 0.22f),
                shape
            )
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .spokenPlaying(playing)
            .combinedClickable(
                role = Role.Button,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.width(if (compact) 40.dp else 48.dp), contentAlignment = Alignment.Center) {
            // A channel made from a Home list has no logo of its own: show the artwork of what's on it now.
            val art = p?.icon?.takeIf { it.isNotBlank() }
            if (entry.channel.logo.isNullOrBlank() && entry.channel.logoBackup.isNullOrBlank() && art != null) {
                coil3.compose.AsyncImage(
                    model = art,
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.size(if (compact) 34.dp else 42.dp).clip(RoundedCornerShape(6.dp))
                )
            } else {
                ChannelLogo(
                    entry.channel.logo, backup = entry.channel.logoBackup, size = if (compact) 34.dp else 42.dp,
                    // The text beside it is the show when there is one, so the logo says the channel
                    modifier = if (p == null) Modifier else Modifier.semantics { contentDescription = entry.channel.name }
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (playing) {
                    LiveText("● ", modifier = Modifier.clearAndSetSemantics { }, color = NuvioTheme.colors.Error, size = LiveType.Tiny)
                }
                LiveText(
                    p?.title ?: entry.channel.name,
                    color = colors.text, size = LiveType.Body, weight = FontWeight.SemiBold, marquee = focused
                )
            }
            if (!compact) {
                if (p != null) {
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                            .background(LiveLook.Tint.copy(alpha = 0.18f))
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth(p.progress(now)).height(3.dp)
                                .background(if (focused) colors.text else NuvioTheme.colors.Secondary)
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                }
                val sub = if (showNext && entry.next != null) {
                    stringResource(R.string.iptv_home_row_next, formatClock(entry.next.startMs, use24h), entry.next.title)
                } else {
                    listOfNotNull("${entry.channel.number}  ${entry.channel.name}", p?.let { minutesLeftLabel(androidx.compose.ui.platform.LocalContext.current, it.stopMs, now) })
                        .joinToString(" · ")
                }
                LiveText(sub, color = if (focused) colors.text else NuvioTheme.colors.TextSecondary, size = LiveType.Tiny, marquee = focused)
            }
        }
    }
}

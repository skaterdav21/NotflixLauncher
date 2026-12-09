package com.nuvio.tv.livetv.home

import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R

import androidx.compose.ui.input.key.key

import androidx.compose.ui.input.key.onPreviewKeyEvent

import androidx.compose.material.icons.filled.KeyboardArrowUp

import androidx.compose.foundation.layout.size

import androidx.compose.foundation.focusable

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.focus.focusRequester
import kotlinx.coroutines.launch
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.ui.ChannelLogo
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.LiveTvViewModel
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.livetv.ui.liveCellColors
import com.nuvio.tv.livetv.ui.minutesLeftLabel
import com.nuvio.tv.ui.theme.NuvioTheme

/** What the home screen row can do (provided by the navigation, so the home screen needn't know). */
data class LiveTvHomeActions(
    /** True only on Nuvio's real home screen (the same layouts are reused for collections). */
    val onHome: Boolean = false,
    /** The channel is now playing in Live TV: open it full screen. */
    val openFullscreen: () -> Unit = {},
    /** Open the Live TV guide. */
    val openGuide: () -> Unit = {},
    /** Open a game in the Sports page. */
    val openGame: (String) -> Unit = {}
)

val LocalLiveTvHomeActions = compositionLocalOf { LiveTvHomeActions() }

/**
 * Where the Live TV row goes on the home screen: true = above Continue watching, false =
 * below, null = hidden (turned off, or Live TV hidden from the menu).
 */
@Composable
fun rememberLiveTvHomeRowPosition(): Boolean? {
    // Collections reuse the home screen's layouts: the Live TV row belongs on Home only.
    if (!LocalLiveTvHomeActions.current.onHome) return null
    val context = LocalContext.current
    val prefs = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext, com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint::class.java
        ).liveTvPreferences()
    }
    val s by prefs.settings.collectAsStateWithLifecycle(initialValue = null)
    val profiles = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext, com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint::class.java
        ).profileManager()
    }
    val profileId by profiles.activeProfileId.collectAsStateWithLifecycle()
    val settings = s ?: return null
    // On or off per Nuvio profile.
    if (profileId in settings.homeRowHiddenProfiles || !settings.showInSidebar) return null
    // Always above Continue watching (tucked away until you press Up from the top row).
    return true
}

/**
 * The Live TV row is tucked away until you press Up from the top row, and tucks itself away
 * again when the highlight goes back down into your rows. [open] is that state; [available]
 * says whether the row exists at all (so the hint by the top row's title knows to show).
 */
object LiveTvHomeReveal {
    val open = kotlinx.coroutines.flow.MutableStateFlow(false)
    val available = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** Launcher: the one-pixel reveal spot above the top row, while it is on screen. */
    @Volatile internal var catcher: androidx.compose.ui.focus.FocusRequester? = null

    /**
     * Launcher: opens the tucked-away row by giving its reveal spot the highlight directly. A plain "move Up" from
     * the top row could land on the launcher's top-right buttons instead whenever the spot was out of reach (just
     * after the row was put back on screen), which skipped the Live TV row. True when the row was opened.
     */
    fun revealFromBelow(): Boolean {
        if (open.value || !available.value) return false
        val spot = catcher ?: return false
        // The spot opens the row as soon as it has the highlight (its onFocusChanged).
        return runCatching { spot.requestFocus() }.isSuccess
    }
    /** Nuvio's update banner is showing above the page (set by MainActivity). */
    val updateBannerShown = kotlinx.coroutines.flow.MutableStateFlow(false)
}

/** Marks the top row's title: the "Live TV ▲" hint goes right after it. */
val LocalLiveTvHintHere = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * The hint next to the top row's title (or in its place when titles are off): a small pill
 * saying Live TV is one press of Up away. Shown while the row is tucked away.
 */
@Composable
fun LiveTvHomeHint(modifier: Modifier = Modifier) {
    if (!LocalLiveTvHintHere.current) return
    val available by LiveTvHomeReveal.available.collectAsStateWithLifecycle()
    val open by LiveTvHomeReveal.open.collectAsStateWithLifecycle()
    androidx.compose.animation.AnimatedVisibility(
        visible = available && !open,
        enter = androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.fadeOut(),
        modifier = modifier
    ) {
        val shape = androidx.compose.foundation.shape.RoundedCornerShape(50)
        Row(
            modifier = Modifier
                .padding(start = 12.dp)
                .clip(shape)
                .background(Color.White.copy(alpha = 0.10f))
                .border(1.dp, Color.White.copy(alpha = 0.18f), shape)
                .padding(start = 8.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFFE24B4A)))
            Spacer(Modifier.width(6.dp))
            LiveText(stringResource(R.string.iptv_settings_live_tv), size = 12.sp, weight = FontWeight.Medium, color = NuvioTheme.colors.TextPrimary)
            Spacer(Modifier.width(4.dp))
            androidx.tv.material3.Icon(
                androidx.compose.material.icons.Icons.Default.KeyboardArrowUp, contentDescription = null,
                tint = NuvioTheme.colors.TextSecondary, modifier = Modifier.size(14.dp)
            )
        }
    }
}

/**
 * "Live TV" row on Nuvio's home screen: your favorites (or a group) with what's on now. Half
 * the height of Continue watching; OK plays full screen (or opens the guide, by setting).
 * Placed above or below Continue watching; hidden entirely when turned off.
 */
@Composable
fun LiveTvHomeRow(
    above: Boolean,
    /**
     * Modern layout: hide the row while the highlight is elsewhere (that layout scrolls rows
     * above the highlighted one out of view, and a thin sliver of this row stayed visible).
     */
    hideUnlessFocused: Boolean = false,
    /** Line up with the home layout's own rows (Classic 48, Modern 52, Grid 0 as the grid pads). */
    startPadding: androidx.compose.ui.unit.Dp = 48.dp,
    /** The home layout's row-title style, so the title matches the other rows. */
    titleStyle: androidx.compose.ui.text.TextStyle? = null,
    /** Notflix home: its billboard keeps the first focus, so the row must not take it. */
    takeInitialFocus: Boolean = above
) {
    val context = LocalContext.current
    val prefs = remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext, com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint::class.java
        ).liveTvPreferences()
    }
    val s by prefs.settings.collectAsStateWithLifecycle(initialValue = null)
    val settings = s ?: return
    // Off, or not this spot: draw nothing (and don't load Live TV at all).
    val profileId by remember {
        dagger.hilt.android.EntryPointAccessors.fromApplication(
            context.applicationContext, com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint::class.java
        ).profileManager()
    }.activeProfileId.collectAsStateWithLifecycle()
    if (profileId in settings.homeRowHiddenProfiles || !settings.showInSidebar || !above) return
    if (!LocalLiveTvHomeActions.current.onHome) return
    if (HomeRowFocus.homeShownAt == 0L) HomeRowFocus.homeShownAt = android.os.SystemClock.uptimeMillis()
    LiveTvHomeRowContent(settings, takeInitialFocus = takeInitialFocus, startPadding = startPadding, titleStyle = titleStyle, hideUnlessFocused = hideUnlessFocused && above)
}

/** The home screen opens on the Live TV row (when it's on top) once per app start. */
private object HomeRowFocus {
    @Volatile var done = false
    /** When the home screen first appeared this app start (after any profile picker). */
    @Volatile var homeShownAt = 0L
}

/**
 * Picking Home in Nuvio's side menu asks the Live TV row (when it's on top) to take the
 * highlight, instead of Nuvio jumping to Continue watching.
 */
object LiveTvHomeFocus {
    val requests = kotlinx.coroutines.flow.MutableStateFlow(0)
    @Volatile var pending = false
    fun request() {
        pending = true
        requests.value++
    }

    /** When the remote was last used (set by the app's key handling). */
    @Volatile var lastKeyAt = 0L

    /** Whether the Live TV row has the highlight right now, and when it last lost it. */
    @Volatile var rowHasFocus = false
    @Volatile var lostAt = 0L
    @Volatile private var restoreAfterMenu = false

    /** The side menu opened: remember whether it was opened from the Live TV row. */
    fun menuOpened() {
        restoreAfterMenu = rowHasFocus || android.os.SystemClock.uptimeMillis() - lostAt < 700
    }

    /**
     * The side menu closed over Home: Nuvio puts the highlight back on its own rows, which
     * don't include the Live TV row. Only if the menu was opened from the Live TV row does the
     * highlight go back to it; otherwise Nuvio's own choice (the row you were on) stands.
     */
    fun menuClosed() {
        if (restoreAfterMenu) { LiveTvHomeReveal.open.value = true; request() }
        restoreAfterMenu = false
    }
}

@Composable
private fun LiveTvHomeRowContent(
    settings: com.nuvio.tv.livetv.model.LiveTvSettings,
    takeInitialFocus: Boolean,
    startPadding: androidx.compose.ui.unit.Dp,
    titleStyle: androidx.compose.ui.text.TextStyle?,
    hideUnlessFocused: Boolean,
    viewModel: LiveTvHomeRowViewModel = hiltViewModel()
) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val firstCard = remember { androidx.compose.ui.focus.FocusRequester() }
    // Each card's focus handle, and the one you were last on (to come back to it).
    val cardFocus = remember { mutableMapOf<String, androidx.compose.ui.focus.FocusRequester>() }
    var lastFocusedKey by remember { mutableStateOf<String?>(null) }
    val actions = LocalLiveTvHomeActions.current
    val entries by viewModel.homeRow.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    val playback by viewModel.playbackState.collectAsStateWithLifecycle()
    // The hint by the top row's title shows only while there's a row to open.
    androidx.compose.runtime.DisposableEffect(entries.isNotEmpty()) {
        LiveTvHomeReveal.available.value = entries.isNotEmpty()
        onDispose { LiveTvHomeReveal.available.value = false; LiveTvHomeReveal.open.value = false }
    }
    if (entries.isEmpty()) return
    val open by LiveTvHomeReveal.open.collectAsStateWithLifecycle()
    // A one-pixel spot above the top row: Up from the top row lands here, which opens the row. It
    // only exists while the row is tucked away. While it stayed focusable after the row opened, Up
    // from anywhere above it landed on this spot, which then threw the highlight onto the row's
    // first card — the "snapping back to the Live TV row". Once the row is open it is a normal row
    // and Up simply leaves it, so the catcher is disabled.
    var catcherFocused by remember { mutableStateOf(false) }
    var rowHasFocus by remember { mutableStateOf(false) }
    val catcherRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.DisposableEffect(catcherRequester) {
        LiveTvHomeReveal.catcher = catcherRequester
        onDispose { if (LiveTvHomeReveal.catcher === catcherRequester) LiveTvHomeReveal.catcher = null }
    }
    // With an update banner above the page, Up from the Live TV row goes on to the banner.
    val bannerShown by LiveTvHomeReveal.updateBannerShown.collectAsStateWithLifecycle()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .focusRequester(catcherRequester)
            .focusProperties { canFocus = !open && !(bannerShown && rowHasFocus) }
            .onFocusChanged {
                catcherFocused = it.isFocused
                if (it.isFocused) LiveTvHomeReveal.open.value = true
            }
            .focusable()
    )
    androidx.compose.runtime.LaunchedEffect(open, catcherFocused) {
        if (!open || !catcherFocused) return@LaunchedEffect
        kotlinx.coroutines.delay(OPEN_MS.toLong())
        runCatching { listState.scrollToItem(0) }
        runCatching { firstCard.requestFocus() }
    }
    // Home chosen from Nuvio's side menu: the row takes the highlight (after Nuvio's own).
    val focusRequests by LiveTvHomeFocus.requests.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(focusRequests) {
        if (!LiveTvHomeFocus.pending) return@LaunchedEffect
        LiveTvHomeFocus.pending = false
        // Back from the menu: the card you were on (Nuvio restores its own rows first).
        kotlinx.coroutines.delay(250)
        val target = lastFocusedKey?.let { cardFocus[it] }
        runCatching { (target ?: firstCard).requestFocus() }.onFailure { runCatching { firstCard.requestFocus() } }
    }
    val alpha by androidx.compose.animation.core.animateFloatAsState(
        1f, label = "liveRowAlpha"
    )
    LiveTvRowVisibility(open = open, pageList = LocalLiveTvPageListState.current) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // Up leaves the row for what is above it: the update banner, or the TV inputs,
                // Notifications and Settings buttons (see the spot above). Same in every layout.
                .onFocusChanged {
                    if (rowHasFocus && !it.hasFocus) {
                        LiveTvHomeFocus.lostAt = android.os.SystemClock.uptimeMillis()
                        // It used to tuck the row away here, the moment the highlight left it. That
                        // made the row and the one-pixel reveal target above it take turns: the row
                        // closed, the target became focusable again, and Up (or a recomposition
                        // putting the highlight back) reopened it — the highlight appeared to jump
                        // back to the Live TV row on its own. The row now stays open once shown;
                        // it still closes when Home goes away (the DisposableEffect above).
                    }
                    rowHasFocus = it.hasFocus
                    LiveTvHomeFocus.rowHasFocus = it.hasFocus
                }
                .graphicsLayer { this.alpha = alpha }
                // Classic and Grid: no extra padding, so the gaps match Continue Watching's (Modern keeps its own).
                // Modern: the row shares a list item with Continue Watching, so it needs the gap the list puts
                // between its own rows (spacing.xl) below it, or Continue Watching's title sits right under the tiles.
                .padding(
                    top = if (hideUnlessFocused) 6.dp else 0.dp,
                    bottom = if (hideUnlessFocused) NuvioTheme.spacing.xl else 0.dp
                )
        ) {
            Row(
                modifier = Modifier.padding(start = startPadding, end = startPadding, bottom = if (hideUnlessFocused) 14.dp else NuvioTheme.spacing.lg), // Modern: its rows use 14.dp (rowTitleBottom)
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Your own title wins; otherwise the title says what the row holds.
                val title = settings.homeRowTitle.ifBlank {
                    when (settings.homeRowSource) {
                        "recent" -> stringResource(R.string.iptv_settings_recently_watched)
                        "favorites", "" -> stringResource(R.string.iptv_settings_favorites)
                        else -> "Live TV"
                    }
                }
                if (titleStyle != null) {
                    androidx.tv.material3.Text(text = title, style = titleStyle, color = NuvioTheme.colors.TextPrimary)
                } else {
                    LiveText(title, size = 16.sp, weight = FontWeight.SemiBold)
                }
            }
            LazyRow(
                state = listState,
                contentPadding = PaddingValues(start = startPadding, end = maxOf(startPadding, 24.dp)),
                // The same gap as Upcoming and Continue Watching, so the cards line up.
                horizontalArrangement = Arrangement.spacedBy(
                    com.nuvio.tv.ui.components.rememberHomeTile()?.gap ?: 10.dp
                )
            ) {
                itemsIndexed(entries, key = { _, it -> it.channel.key }) { index, e ->
                    val requester = cardFocus.getOrPut(e.channel.key) { androidx.compose.ui.focus.FocusRequester() }
                    HomeCard(
                        modifier = (if (index == 0) Modifier.focusRequester(firstCard) else Modifier).focusRequester(requester),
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
    val shape = RoundedCornerShape(com.nuvio.tv.livetv.ui.liveCorner())
    val p = entry.now
    val next = entry.next
    val cardHeight = if (compact) 64.dp else 88.dp
    // Two tiles wide, like the Upcoming cards; the height stays 88.
    val homeTile = com.nuvio.tv.ui.components.rememberHomeTile()
    val liveTvWidthScale = com.nuvio.tv.ui.components.rememberLiveTvHomeRowScale()
    val cardWidth = (if (compact) (homeTile?.width ?: 260.dp) else (homeTile?.wideWidth ?: 330.dp)) * liveTvWidthScale
    Row(
        modifier = modifier
            .width(cardWidth)
            .height(cardHeight)
            .clip(shape)
            .background(NuvioTheme.colors.BackgroundCard.copy(alpha = 0.92f))
            .border(
                if (focused) 2.dp else 1.dp,
                if (focused) NuvioTheme.colors.FocusRing else Color.White.copy(alpha = 0.12f),
                shape
            )
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Where an Upcoming card has its poster: the channel logo on a dark tile.
        Box(
            modifier = Modifier
                .width(if (compact) 80.dp else 112.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center
        ) {
            // A channel made from a Home list has no logo of its own: show the artwork of what's on it now, filling the
            // tile like an Upcoming poster, instead of an empty box.
            val art = p?.icon?.takeIf { it.isNotBlank() }
            if (entry.channel.logo.isNullOrBlank() && art != null) {
                coil3.compose.AsyncImage(
                    model = art,
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                ChannelLogo(entry.channel.logo, if (compact) 36.dp else 50.dp)
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 12.dp, end = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!compact) {
                    val pill = if (p != null) "LIVE" to Color(0xFF0284C7) else "CH ${entry.channel.number}" to Color(0xFF334155)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(pill.second)
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) {
                        LiveText(
                            pill.first,
                            color = Color.White,
                            size = 10.sp,
                            weight = FontWeight.SemiBold
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }
                if (playing) LiveText("● ", color = NuvioTheme.colors.Error, size = 12.sp)
                LiveText(
                    p?.title ?: entry.channel.name,
                    modifier = Modifier.weight(1f),
                    color = NuvioTheme.colors.TextPrimary,
                    size = if (compact) 14.sp else 16.sp,
                    weight = FontWeight.SemiBold,
                    marquee = focused
                )
            }
            val sub = if (p != null || entry.channel.number != 0) {
                listOfNotNull(
                    "${entry.channel.number}  ${entry.channel.name}",
                    p?.let { minutesLeftLabel(it.stopMs, now) }
                ).joinToString(" · ")
            } else {
                entry.channel.name
            }
            LiveText(sub, color = NuvioTheme.colors.TextSecondary, size = 12.sp, marquee = focused)
            // How far through the show it is: between what's playing and what's next.
            if (!compact && p != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.18f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(p.progress(now))
                            .height(3.dp)
                            .background(NuvioTheme.colors.Secondary)
                    )
                }
            }
            if (!compact && showNext && next != null) {
                LiveText(
                    "Next: ${formatClock(next.startMs, use24h)} ${next.title}",
                    color = NuvioTheme.colors.TextSecondary,
                    size = 12.sp,
                    marquee = focused
                )
            }
        }
    }
}

/** How long the Live TV row takes to slide open / closed on the home screen. */
/**
 * Modern layout: the page's vertical list, so closing the row (the highlight goes down to Continue Watching) can keep the
 * rows below it still on screen while the row gives its space back. Null in the other layouts.
 */
val LocalLiveTvPageListState = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.foundation.lazy.LazyListState?> { null }

/**
 * Shows [content] while [open]. Opening fades in at full height. Closing used to fade and then drop the row's height in
 * one step: the page had already scrolled to the new highlight with the row at full height, so everything below jumped up
 * and then scrolled back. With the page's list available, the row now fades out at full height (the page scrolls to the
 * new highlight meanwhile), then gives its height back gradually while the list is scrolled the other way by the same
 * amount each frame, so nothing on screen moves.
 */
@Composable
private fun LiveTvRowVisibility(
    open: Boolean,
    pageList: androidx.compose.foundation.lazy.LazyListState?,
    content: @Composable () -> Unit
) {
    if (pageList == null) {
        androidx.compose.animation.AnimatedVisibility(
            visible = open,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(OPEN_MS)),
            exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(CLOSE_MS))
        ) { content() }
        return
    }
    var present by remember { mutableStateOf(open) }
    var fullHeightPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var shrink by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val fade by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(if (open) OPEN_MS else CLOSE_MS),
        label = "liveRowFade"
    )
    androidx.compose.runtime.LaunchedEffect(open) {
        if (open) {
            shrink = 0f
            present = true
        } else if (present) {
            // Faded out; the page scrolls to the new highlight meanwhile with the row still at full height.
            kotlinx.coroutines.delay(CLOSE_MS.toLong())
            val total = fullHeightPx.toFloat()
            var done = 0f
            androidx.compose.animation.core.animate(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = androidx.compose.animation.core.tween(CLOSE_MS)
            ) { value, _ ->
                shrink = value
                val step = (value - done) * total
                done = value
                // The rows below move up by what the row gives back; scroll the list back by the same so they stay put.
                // (Measured on a TiVo: the opposite sign doubled the jump and pushed Continue Watching off the top.)
                if (step != 0f) pageList.dispatchRawDelta(-step)
            }
            present = false
        }
    }
    if (present) {
        Box(
            modifier = Modifier
                .clipToBounds()
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    val h = (placeable.height * (1f - shrink)).toInt()
                    layout(placeable.width, h) { placeable.place(0, 0) }
                }
        ) {
            Box(
                modifier = Modifier
                    .onSizeChanged { if (shrink == 0f) fullHeightPx = it.height }
                    .graphicsLayer { alpha = fade }
            ) { content() }
        }
    }
}

private const val OPEN_MS = 280
private const val CLOSE_MS = 220

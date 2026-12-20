package com.nuvio.tv.livetv.home


import com.nuvio.tv.mobile.mobileTap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type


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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.livetv.ui.ChannelLogo
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.LiveTvViewModel
import com.nuvio.tv.livetv.ui.formatClock
import com.nuvio.tv.livetv.ui.liveCellColors
import com.nuvio.tv.livetv.ui.minutesLeftLabel
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.R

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

    /** The one-pixel reveal spot above the top row, while it is on screen. */
    @Volatile internal var catcher: androidx.compose.ui.focus.FocusRequester? = null

    /** Asks the row to open (if it isn't) and take the highlight on its first channel. */
    internal val revealRequests = kotlinx.coroutines.flow.MutableStateFlow(0)

    /**
     * Up from the top row: opens the row and moves the highlight onto it. It doesn't go through the reveal spot,
     * because a "move Up" (or a focus request on the spot) can't reach it when the page has scrolled it out of
     * view, and Up then skipped the row for the top-right buttons. True when the row takes the press.
     */
    fun revealFromBelow(): Boolean {
        if (!available.value || LiveTvHomeFocus.rowHasFocus) return false
        open.value = true
        revealRequests.value++
        return true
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
                // A phone has no Up key: a tap on the hint opens the row.
                .mobileTap(onClick = { LiveTvHomeReveal.revealFromBelow() })
                .clip(shape)
                .background(Color.White.copy(alpha = 0.10f))
                .border(1.dp, Color.White.copy(alpha = 0.18f), shape)
                .padding(start = 8.dp, end = 9.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFFE24B4A)))
            Spacer(Modifier.width(6.dp))
            LiveText(stringResource(R.string.iptv_home_row_live_tv), size = 12.sp, weight = FontWeight.Medium, color = NuvioTheme.colors.TextPrimary)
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
    // A one-pixel spot above the top row (always there): Up from the top row lands here, which
    // opens the row, and the highlight moves straight onto the first channel.
    var catcherFocused by remember { mutableStateOf(false) }
    var rowHasFocus by remember { mutableStateOf(false) }
    // Up from the row leaves it for the top bar: the row stays open, so Down comes back to it.
    var leavingUp by remember { mutableStateOf(false) }
    val catcherRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.DisposableEffect(catcherRequester) {
        LiveTvHomeReveal.catcher = catcherRequester
        onDispose { if (LiveTvHomeReveal.catcher === catcherRequester) LiveTvHomeReveal.catcher = null }
    }
    // With an update banner above the page, Up from the Live TV row goes on to the banner.
    val bannerShown by LiveTvHomeReveal.updateBannerShown.collectAsStateWithLifecycle()
    val catcherLabel = stringResource(R.string.iptv_home_row_live_tv) // TalkBack reads the row's name, not a blank
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .semantics { contentDescription = catcherLabel }
            .focusRequester(catcherRequester)
            .focusProperties { canFocus = !open && !(bannerShown && rowHasFocus) }
            .onFocusChanged {
                catcherFocused = it.isFocused
                if (it.isFocused) LiveTvHomeReveal.open.value = true
            }
            .focusable()
    )
    val revealRequest by LiveTvHomeReveal.revealRequests.collectAsStateWithLifecycle()
    var revealHandled by remember { mutableStateOf(LiveTvHomeReveal.revealRequests.value) }
    androidx.compose.runtime.LaunchedEffect(open, catcherFocused, revealRequest) {
        if (!open || (!catcherFocused && revealRequest == revealHandled)) return@LaunchedEffect
        revealHandled = revealRequest
        // No wait for the fade: the row is already built at full size (see LiveTvRowVisibility), so the page's one
        // scroll to the first channel happens as it fades in. The old 280 ms pause was the delay on the way up.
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
    val heroScope = androidx.compose.runtime.rememberCoroutineScope()
    val heroPageList = LocalLiveTvPageListState.current
    val alpha by androidx.compose.animation.core.animateFloatAsState(
        1f, label = "liveRowAlpha"
    )
    LiveTvRowVisibility(open = open, pageList = LocalLiveTvPageListState.current) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // Up leaves the row for what is above it: the update banner, or the TV inputs,
                // Notifications and Settings buttons (see the spot above). Same in every layout.
                .onPreviewKeyEvent {
                    if (it.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) {
                        // Hero Landing takes Up from this row. In order: the row tucks away, the page settles at its
                        // top, then the highlight goes to the carousel and the page slides down under it. Doing it
                        // all at once left the page half way between the two.
                        if (it.key == androidx.compose.ui.input.key.Key.DirectionUp && com.nuvio.tv.ui.screens.home.HeroLanding.attached) {
                            leavingUp = false
                            heroScope.launch {
                                LiveTvHomeReveal.open.value = false
                                androidx.compose.runtime.withFrameNanos { }
                                androidx.compose.runtime.withFrameNanos { }
                                runCatching { heroPageList?.scrollToItem(0) }
                                com.nuvio.tv.ui.screens.home.HeroLanding.focusHero()
                            }
                            return@onPreviewKeyEvent true
                        }
                        leavingUp = it.key == androidx.compose.ui.input.key.Key.DirectionUp
                    }
                    false
                }
                .onFocusChanged {
                    if (rowHasFocus && !it.hasFocus) {
                        LiveTvHomeFocus.lostAt = android.os.SystemClock.uptimeMillis()
                        // Highlight gone back into your rows (or anywhere else but up): tuck the row away.
                        if (!leavingUp) LiveTvHomeReveal.open.value = false
                    }
                    if (it.hasFocus) leavingUp = false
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
                        else -> stringResource(R.string.iptv_home_row_live_tv)
                    }
                }
                if (titleStyle != null) {
                    androidx.tv.material3.Text(text = title, style = titleStyle, color = NuvioTheme.colors.TextPrimary)
                } else {
                    LiveText(title, size = 16.sp, weight = FontWeight.SemiBold)
                }
            }
            HomeRowScroll(startPadding) {
            LazyRow(
                state = listState,
                contentPadding = PaddingValues(start = startPadding, end = maxOf(startPadding, 24.dp)),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(entries, key = { _, it -> it.channel.key }) { index, e ->
                    val requester = cardFocus.getOrPut(e.channel.key) { androidx.compose.ui.focus.FocusRequester() }
                    HomeCard(
                        // A closed row stays built in Modern (see LiveTvRowVisibility): the remote can't reach its cards then.
                        modifier = (if (index == 0) Modifier.focusRequester(firstCard) else Modifier).focusRequester(requester)
                            .focusProperties { canFocus = open },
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
            .clip(shape)
            .background(colors.background)
            // A light white outline so cards stand out from the background; the highlight color
            // takes over when a card is highlighted.
            .border(
                if (focused) 2.dp else 1.dp,
                if (focused) colors.border else Color.White.copy(alpha = 0.22f),
                shape
            )
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
            .combinedClickable(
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
                ChannelLogo(entry.channel.logo, backup = entry.channel.logoBackup, size = if (compact) 34.dp else 42.dp)
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (playing) {
                    LiveText("● ", color = NuvioTheme.colors.Error, size = 10.sp)
                }
                LiveText(
                    p?.title ?: entry.channel.name,
                    color = colors.text, size = 13.sp, weight = FontWeight.SemiBold, marquee = focused
                )
            }
            if (!compact) {
                if (p != null) {
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.18f))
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
                    listOfNotNull("${entry.channel.number}  ${entry.channel.name}", p?.let { minutesLeftLabel(it.stopMs, now) })
                        .joinToString(" · ")
                }
                LiveText(sub, color = if (focused) colors.text else NuvioTheme.colors.TextSecondary, size = 10.sp, marquee = focused)
            }
        }
    }
}

/** How long the Live TV row takes to slide open / closed on the home screen. */
/**
 * Modern layout: the page's vertical list. Its being there marks Modern, where the row stays built while closed (see
 * LiveTvRowVisibility). Null in the other layouts.
 */
val LocalLiveTvPageListState = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.foundation.lazy.LazyListState?> { null }

/**
 * Modern Home, the row above Continue Watching closing: the page's own layout lets the row's space go at once, so the
 * highlight's scroll is worked out on the final layout, and the page's rows are drawn [offset] lower, easing to 0, so
 * they glide up into the space. Shrinking the row a little each frame instead fought that scroll: a hard close, then
 * the rows overshot and sprang back.
 */
internal object LiveTvRowSlide {
    var fromPx by androidx.compose.runtime.mutableFloatStateOf(0f)
    val progress = androidx.compose.animation.core.Animatable(1f)
    /** Read while drawing (graphicsLayer), so the glide only redraws the page. */
    fun offset() = fromPx * progress.value
}

/**
 * Shows [content] while [open], fading in and out. With the page's list available (Modern), the row stays built while
 * closed, with no height, invisible and its cards not reachable by the remote, so opening doesn't build every card and
 * picture in the frame Up is pressed (the stutter on the way up). Opening is instant; closing glides the page up into
 * the row's space (LiveTvRowSlide). The row is only ever above Continue Watching (see LiveTvHomeRow).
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
    // The row's height while open, kept without recomposing (read in layout, used when it closes).
    val openHeight = remember { IntArray(1) }
    androidx.compose.runtime.SideEffect { LiveTvRowSlide.fromPx = if (open) 0f else openHeight[0].toFloat() }
    androidx.compose.runtime.LaunchedEffect(open) {
        if (open) LiveTvRowSlide.progress.snapTo(1f)
        else LiveTvRowSlide.progress.animateTo(0f, androidx.compose.animation.core.tween(CLOSE_MS))
    }
    Box(
        modifier = Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            if (open) openHeight[0] = placeable.height
            // Closed: no height, drawn just above where it was (the page is drawn lower while it glides).
            layout(placeable.width, if (open) placeable.height else 0) { placeable.place(0, if (open) 0 else -placeable.height) }
        }
    ) {
        Box(Modifier.graphicsLayer { alpha = if (open) 1f else LiveTvRowSlide.progress.value }) { content() }
    }
}

private const val OPEN_MS = 280
private const val CLOSE_MS = 220

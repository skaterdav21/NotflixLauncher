package com.nuvio.tv.ui.screens.home

import androidx.compose.ui.graphics.SolidColor
import com.nuvio.tv.ui.components.underSideMenu
import com.nuvio.tv.ui.components.pageBackground
import androidx.compose.foundation.focusGroup
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.LocalContentFocusRequester
import com.nuvio.tv.LocalOpenSidebar
import com.nuvio.tv.core.player.LocalBackgroundTrailerController
import com.nuvio.tv.domain.model.DiscoverRating
import com.nuvio.tv.mobile.mobileHeroSwipe
import com.nuvio.tv.livetv.home.LiveTvHomeDrawer
import com.nuvio.tv.ui.screens.detail.upgradeTmdbImageUrl
import com.nuvio.tv.ui.theme.NuvioSpacing
import com.nuvio.tv.ui.util.tryRequestFocus

/** The share of the screen's bottom kept for the first row until it has been measured: about one landscape card row. */
private const val HERO_PEEK_FALLBACK = 0.31f

/** Under the first row, so its cards don't touch the screen's edge. */
internal val PEEK_BOTTOM_MARGIN = NuvioSpacing.tokens.lg

/**
 * How much of the first row shows under the hero: all of it, whatever its card style and size. Measured by
 * ModernHomeRowsList, whose rows fill a fixed height at the bottom of the screen.
 */
internal class HeroPeek {
    private var rowPx by mutableIntStateOf(0)
    private var viewportPx by mutableIntStateOf(0)

    /** How far the page is scrolled past the hero: 0 = the hero, 1 = the rows (and always 1 without a hero). */
    var scrolled by mutableStateOf<() -> Float>({ 1f })

    /** How far the Live TV row is open between the hero and the first row (0..1): the full hero then shows above it. */
    var drawerShown by mutableStateOf<() -> Float>({ 0f })

    /** The Live TV row opens right under the full hero, and no channel is previewing in the rows' own hero (set by ModernHomeRowsList). */
    var heroOverDrawer by mutableStateOf(false)

    /**
     * On a phone or tablet the hero and the rows are one page moved by the finger: how far it is scrolled, in px (set by
     * ModernHomeRowsList). Null on a TV, where the highlight moves it ([scrolled]).
     */
    var touchScroll by mutableStateOf<(() -> Float)?>(null)

    /** Back to the hero by touch's own scrolling (a keyboard's Up from the first row). */
    var scrollToHero: () -> Unit = {}

    /** The hero's height, all of the page. */
    var pagePx by mutableIntStateOf(0)

    /** The page is scrolled all the way past the full hero: nothing of it shows. */
    fun pastHero(): Boolean = touchScroll?.let { it() >= pagePx } ?: (scrolled() >= 1f && drawerShown() <= 0f)

    /** How much of the rows' own hero shows. */
    fun rowsHeroAlpha(): Float = if (touchScroll != null) 0f else rowsHeroAlphaAt(scrolled()) * (1f - drawerShown())

    /** Settings › Layout › Center a Short First Row. */
    var centresShortRow by mutableStateOf(false)

    fun measured(rowPx: Int, viewportPx: Int) {
        this.rowPx = rowPx
        this.viewportPx = viewportPx
    }

    /** The bottom of the screen the rows keep while the hero shows: its text stays clear of that. */
    fun heightPx(screenPx: Float, marginPx: Float): Float =
        if (rowPx == 0) screenPx * HERO_PEEK_FALLBACK else minOf(rowPx + marginPx, viewportPx.toFloat())

    /** How far the rows are pushed down while the hero shows; the hero moves the same distance. */
    fun shiftPx(screenPx: Float, marginPx: Float): Float =
        if (rowPx == 0) screenPx * HERO_PEEK_FALLBACK else viewportPx - heightPx(screenPx, marginPx)

    /** Where the rows are now, below their own place. */
    fun rowsOffsetPx(screenPx: Float, marginPx: Float): Float = if (touchScroll != null) 0f else (1f - scrolled()) * shiftPx(screenPx, marginPx)
}

/** Set on the Home page under the full-screen hero only (collections reuse its rows). */
internal val LocalHeroPeek = staticCompositionLocalOf<HeroPeek?> { null }

/** Set around Home's first row only, while [HeroPeek.centresShortRow] is on: the row reads it in [centredUnderHero]. */
internal val LocalCentredRowPeek = compositionLocalOf<HeroPeek?> { null }

/**
 * A first row whose cards don't fill the screen sits in the middle of it under the hero, and slides back to its own
 * place as the page scrolls down to the rows. Only drawn elsewhere: the row's layout and scrolling don't change.
 */
@Composable
internal fun Modifier.centredUnderHero(list: LazyListState): Modifier {
    val peek = LocalCentredRowPeek.current ?: return this
    val away = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    return graphicsLayer { translationX = away * (1f - peek.scrolled()) * list.layoutInfo.shiftToCentre() }
}

/** How far the cards are from the middle of the row; 0 when they don't all fit. */
private fun LazyListLayoutInfo.shiftToCentre(): Float {
    val first = visibleItemsInfo.firstOrNull() ?: return 0f
    if (visibleItemsInfo.size < totalItemsCount) return 0f
    val cards = visibleItemsInfo.last().let { it.offset + it.size } - first.offset
    return ((viewportSize.width - cards) / 2f - (first.offset - viewportStartOffset)).coerceAtLeast(0f)
}

internal const val HERO_SLIDE_MS = 450

/**
 * Focus hand-off between the landing hero and the rows under it. Up from the first row (or from the Live TV
 * row above it) comes back here: see ModernHomeContent's key handler and LiveTvHomeRow.
 */
object HeroLanding {
    internal val requester = FocusRequester()

    @Volatile
    internal var attached = false

    /** Moves the highlight onto the hero. True when it took it. */
    fun focusHero(): Boolean = (attached && requester.tryRequestFocus()).also { if (it) LiveTvHomeDrawer.close() }
}

/**
 * Modern Home with a full-screen hero on top (Settings › Layout › Full Hero Carousel). Home lands on the hero; only the
 * first row shows at the bottom. Down slides the rows up over the hero, Up from the first row slides
 * them back down. Up from the hero reaches the top bar (the gear). With the Live TV row open above the first row, the
 * page stands scrolled by that row's height: the hero's lower part, then Live TV, then the first row.
 *
 * The rows are the normal Modern Home, drawn underneath and pushed down while the hero shows, so everything
 * about them (rows, focus, Live TV above Continue Watching, the hero with its description, full-screen or to
 * the side as the person set it) stays as it was. Coming back from a title lands where Home was left.
 */
@Composable
internal fun HeroLandingHost(
    onOpen: (itemId: String, apiType: String) -> Unit,
    scrollToTopTrigger: Int,
    modifier: Modifier = Modifier,
    /** The round buttons beside Play; null: Play only. */
    actions: HeroTitleActions? = null,
    viewModel: HeroLandingViewModel = hiltViewModel(),
    content: @Composable () -> Unit
) {
    val enabledSetting by viewModel.enabled.collectAsStateWithLifecycle()
    val allSlides by viewModel.slides.collectAsStateWithLifecycle()
    val settled by viewModel.settled.collectAsStateWithLifecycle()
    val mobile = com.nuvio.tv.mobile.rememberIsMobileView()
    val enabled = enabledSetting && !mobile
    val slides = if (enabled) allSlides else emptyList()
    val active = slides.isNotEmpty()

    val peek = viewModel.peek
    val touch = active && com.nuvio.tv.mobile.rememberTouchHome()
    androidx.compose.runtime.DisposableEffect(touch) {
        peek.touchScroll = if (touch) ({ 0f }) else null
        onDispose { peek.touchScroll = null }
    }
    var landing by remember { mutableStateOf(viewModel.landing || scrollToTopTrigger != viewModel.topHandled) }
    var rowsFocused by remember { mutableStateOf(false) }
    var heroFocused by remember { mutableStateOf(false) }
    // Down on the hero asked for the rows. Any other way into them while the hero shows is handed back.
    var downIntent by remember { mutableStateOf(false) }
    var slideIndex by remember { mutableIntStateOf(viewModel.slideIndex) }
    androidx.compose.runtime.SideEffect {
        viewModel.landing = landing
        viewModel.slideIndex = slideIndex
    }
    // The last page change was the remote's: the carousel then waits longer before it moves on by itself.
    var pagedByHand by remember { mutableStateOf(false) }
    val buttons = remember { HeroButtons() }
    val shownItem = slides.getOrNull(slideIndex)?.item
    val shownButtons = listOfNotNull(
        HeroButton.PLAY,
        HeroButton.LIBRARY.takeIf { actions != null && shownItem != null },
        HeroButton.RATE.takeIf { actions?.rating != null && shownItem != null }
    )
    val latestActions by rememberUpdatedState(actions)
    LaunchedEffect(shownItem) { shownItem?.let { latestActions?.onShown?.invoke(it) } }
    val focusManager = LocalFocusManager.current
    // The rows' own way in, straight to the row Home was left on (never the Live TV row above it).
    val rowsRequester = LocalContentFocusRequester.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val nextKey = if (rtl) Key.DirectionLeft else Key.DirectionRight
    val menuKey = if (rtl) Key.DirectionRight else Key.DirectionLeft
    val openSideMenu = LocalOpenSidebar.current

    /** OK on [button], or on the [choice] of rating Rate has opened. */
    fun press(button: HeroButton, choice: DiscoverRating?) {
        val slide = slides.getOrNull(slideIndex) ?: return
        val item = slide.item
        if (item == null || actions == null || button == HeroButton.PLAY) {
            // The page that opens shows this while it loads; left alone it is the first row's picture.
            HeroBackdropState.update(upgradeTmdbImageUrl(slide.backdropUrl))
            onOpen(slide.itemId, slide.apiType)
        } else if (button == HeroButton.LIBRARY) {
            actions.onToggleLibrary(item)
        } else if (choice == null) {
            buttons.openChoices(actions.rating?.invoke(item))
        } else {
            // The rating it already has, picked again, takes it off.
            actions.onRate(item, choice.takeIf { it != actions.rating?.invoke(item) })
            buttons.closeChoices()
        }
    }

    /** What TalkBack and a tap do with the hero: open the title. */
    fun Modifier.heroOpens(): Modifier = semantics(mergeDescendants = true) {
        role = Role.Button
        onClick {
            slides.getOrNull(slideIndex)?.let { onOpen(it.itemId, it.apiType) }
            true
        }
    }

    LaunchedEffect(enabled) { if (enabled) viewModel.refreshIfStale() }

    // While the hero shows, or may be about to, the highlight never touches the rows: whatever asks for one of their
    // cards (Home's start-up, the Home button, the side menu closing) gets the hero, or waits for it.
    // Worked out on the spot: Down sets [downIntent] and moves into the rows in one go.
    val mayShow = !mobile && (active || !settled)
    fun holdRows() = mayShow && landing && !downIntent
    val turnedAway = remember { booleanArrayOf(false) }
    LaunchedEffect(settled, active, landing) {
        // It turned out there is no hero: the rows take the highlight they were kept from.
        if (turnedAway[0] && !active && (settled || !landing)) {
            turnedAway[0] = false
            rowsRequester.tryRequestFocus()
        }
    }

    // The hero is showing (or about to) and the highlight is in the rows, or nowhere yet (Home's own start-up
    // put it in the rows, the sidebar gave it back to them): the hero takes it.
    LaunchedEffect(active, rowsFocused, landing, downIntent) {
        if (!active || !landing || downIntent) return@LaunchedEffect
        repeat(3) {
            withFrameNanos { }
            if (HeroLanding.focusHero()) return@LaunchedEffect
        }
    }
    // The Home button: straight to the hero, before the rows go back to their top (ModernHomeContent). Each press once,
    // so coming back from a title later still lands where Home was left.
    LaunchedEffect(scrollToTopTrigger) {
        if (scrollToTopTrigger == viewModel.topHandled) return@LaunchedEffect
        viewModel.topHandled = scrollToTopTrigger
        landing = true
        downIntent = false
        if (active && !HeroLanding.focusHero()) {
            withFrameNanos { }
            HeroLanding.focusHero()
        }
    }

    // Registered before the rows so Home's own Back (row start, then top) still comes first.
    BackHandler(enabled = active && !landing && rowsFocused) { HeroLanding.focusHero() }

    val showLanding = active && landing
    val overDrawer = active && !landing && peek.heroOverDrawer && LiveTvHomeDrawer.open
    var pageHeightPx by remember { mutableIntStateOf(0) }
    val margin = with(LocalDensity.current) { PEEK_BOTTOM_MARGIN.toPx() }
    val progress by animateFloatAsState(
        targetValue = when {
            showLanding -> 0f
            // By the Live TV row's height, so it sits where the first row did under the hero.
            overDrawer -> (LiveTvHomeDrawer.heightPx / peek.shiftPx(pageHeightPx.toFloat(), margin).coerceAtLeast(1f)).coerceAtMost(1f)
            else -> 1f
        },
        animationSpec = tween(HERO_SLIDE_MS),
        label = "heroLanding" // theme-check: ok: animation debug label, not shown
    )

    // Read while drawing, so the page follows the animation without recomposing every frame.
    val drawerShown by animateFloatAsState(
        targetValue = if (overDrawer) 1f else 0f,
        animationSpec = tween(HERO_SLIDE_MS),
        label = "heroLandingDrawer" // theme-check: ok: animation debug label, not shown
    )
    LaunchedEffect(active) {
        peek.scrolled = if (active) ({ progress }) else ({ 1f })
        peek.drawerShown = if (active) ({ drawerShown }) else ({ 0f })
    }
    val onScreen by remember { derivedStateOf { !peek.pastHero() } }
    // The rows' hero plays its trailer behind the page (BackgroundTrailerLayer): this page must not be painted over it.
    val trailers = LocalBackgroundTrailerController.current
    val trailerBehind by remember(trailers, touch) {
        derivedStateOf { !touch && peek.pastHero() && trailers?.isRenderingFor(HOME_HERO_TRAILER_OWNER) == true }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { pageHeightPx = it.height; peek.pagePx = it.height }
            .mobileHeroSwipe(touch, bottomPx = { pageHeightPx - peek.heightPx(pageHeightPx.toFloat(), margin) - (peek.touchScroll?.invoke() ?: 0f) }) { forward ->
                buttons.closeChoices()
                slideIndex = Math.floorMod(slideIndex + if (forward) 1 else -1, slides.size)
                pagedByHand = true
            }
            .then(if (active && !trailerBehind) Modifier.pageBackground(SolidColor(com.nuvio.tv.ui.theme.NuvioTheme.colors.Background)) else Modifier)
            .onPreviewKeyEvent { event ->
                // Keys before the hero has loaded are the person using the rows: don't take Home over later.
                if (event.type == KeyEventType.KeyDown && !active) landing = false
                false
            }
    ) {
        if (active) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxSize()
                    .graphicsLayer {
                        // Scrolls with the rows, as one page: always solid, never fading in or out by itself.
                        translationY = -(peek.touchScroll?.invoke() ?: (progress * peek.shiftPx(size.height, PEEK_BOTTOM_MARGIN.toPx())))
                        alpha = if (peek.pastHero()) 0f else 1f // scrolled past: not drawn
                    }
                    .focusRequester(HeroLanding.requester)
                    .onFocusChanged {
                        if (it.hasFocus != heroFocused) buttons.reset()
                        heroFocused = it.hasFocus
                        if (it.hasFocus) {
                            landing = true
                            downIntent = false
                            peek.scrollToHero()
                        }
                    }
                    .upToHomeTopBar() // Up reaches the launcher's top bar (HomeTopBarHeader.kt)
                    .onPreviewKeyEvent { event ->
                        when {
                            // An open rating closes on Back, and when the highlight moves off it any way.
                            event.key == Key.Back && buttons.choice != null -> {
                                if (event.type == KeyEventType.KeyUp) buttons.closeChoices()
                                true
                            }
                            event.type == KeyEventType.KeyUp && event.key.isSelectKey() -> {
                                press(buttons.selected, buttons.choice)
                                true
                            }
                            event.type != KeyEventType.KeyDown -> false
                            // Along the buttons first. Then right goes on to the next title, and round again, and left opens the
                            // side menu, asked for outright: a focus search could land on a card of a row scrolled sideways underneath.
                            event.key == nextKey -> {
                                if (!buttons.move(forward = true, shownButtons)) { slideIndex = (slideIndex + 1) % slides.size; pagedByHand = true }
                                true
                            }
                            event.key == menuKey -> { if (!buttons.move(forward = false, shownButtons)) openSideMenu(); true }
                            event.key == Key.DirectionUp -> { buttons.closeChoices(); false }
                            event.key == Key.DirectionDown -> {
                                buttons.closeChoices()
                                downIntent = true
                                if (!rowsRequester.tryRequestFocus() && !focusManager.moveFocus(FocusDirection.Down)) downIntent = false
                                true
                            }
                            else -> false
                        }
                    }
                    .focusable() // theme-check: ok: heroOpens takes the tap
                    // By touch only the part above the rows opens the title (below).
                    .then(if (touch) Modifier else Modifier.heroOpens())
            ) {
                if (touch) Box(Modifier.fillMaxWidth().fillMaxHeight((1f - peek.heightPx(pageHeightPx.toFloat(), margin) / pageHeightPx.coerceAtLeast(1)).coerceIn(0f, 1f)).heroOpens())
                androidx.compose.runtime.DisposableEffect(Unit) {
                    HeroLanding.attached = true
                    onDispose { HeroLanding.attached = false }
                }
                HeroLandingSlides(
                    slides = slides,
                    textBottomPx = { screenPx -> peek.heightPx(screenPx, PEEK_BOTTOM_MARGIN.toPx()) },
                    index = slideIndex.coerceIn(0, slides.lastIndex),
                    onAdvance = { slideIndex = (slideIndex + 1) % slides.size; pagedByHand = false },
                    pagedByHand = pagedByHand,
                    visible = if (touch) onScreen else showLanding || onScreen,
                    touch = touch,
                    focused = heroFocused,
                    buttons = buttons,
                    shownButtons = shownButtons,
                    actions = actions,
                    onPress = if (touch) ({ button, choice -> press(button, choice) }) else null,
                    onPictureShown = viewModel::onPictureShown
                )
                // Blends the picture's bottom edge into the page as it scrolls up.
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .fillMaxHeight(0.3f)
                        .underSideMenu()
                        .graphicsLayer { alpha = ((peek.touchScroll?.let { it() / size.height } ?: progress) * 4f).coerceAtMost(1f) }
                        .background(Brush.verticalGradient(listOf(Color.Transparent, com.nuvio.tv.ui.theme.NuvioTheme.colors.Background)))
                )
            }
            // Covers the hero, all of it, as the rows' own hero comes in over it.
            Box(
                Modifier
                    .fillMaxSize()
                    .underSideMenu()
                    .graphicsLayer { alpha = if (peek.pastHero()) 0f else peek.rowsHeroAlpha() }
                    .background(com.nuvio.tv.ui.theme.NuvioTheme.colors.Background)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { translationY = peek.rowsOffsetPx(size.height, PEEK_BOTTOM_MARGIN.toPx()) }
                .onFocusChanged {
                    rowsFocused = it.hasFocus
                    if (it.hasFocus && downIntent) landing = false
                }
                .focusProperties {
                    onEnter = {
                        if (holdRows()) {
                            turnedAway[0] = true
                            if (heroFocused || !active || !HeroLanding.focusHero()) cancelFocusChange()
                        }
                    }
                }
                .focusGroup()
        ) {
            CompositionLocalProvider(LocalHeroPeek provides peek) { content() }
        }

    }
}

internal fun Key.isSelectKey(): Boolean =
    this == Key.DirectionCenter || this == Key.Enter || this == Key.NumPadEnter

/**
 * How much of Modern Home's own hero picture shows with the page scrolled by [progress] ([HeroPeek.scrolled]): none
 * while the full hero does, and quickly in once the page has nearly scrolled past it.
 */
internal fun rowsHeroAlphaAt(progress: Float): Float = ((progress - 0.6f) / 0.4f).coerceIn(0f, 1f)

/** Fades Modern Home's own hero in and out over the full one, in place: only the rows scroll. */
internal fun Modifier.hiddenUnderHeroLanding(peek: HeroPeek?): Modifier = if (peek == null) this else graphicsLayer {
    alpha = peek.rowsHeroAlpha()
    translationY = -peek.rowsOffsetPx(size.height, PEEK_BOTTOM_MARGIN.toPx())
    compositingStrategy = CompositingStrategy.ModulateAlpha // each part by itself: saves a full-screen buffer
}

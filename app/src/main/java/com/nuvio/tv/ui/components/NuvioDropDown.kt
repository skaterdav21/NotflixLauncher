package com.nuvio.tv.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.mobile.KeepStatusBar
import com.nuvio.tv.mobile.mobileSemanticTap
import com.nuvio.tv.mobile.rememberStatusBarShown
import com.nuvio.tv.sidebarLabelInline
import com.nuvio.tv.sidebarLabelText
import com.nuvio.tv.ui.screens.ambient.AmbientDialogEffect
import com.nuvio.tv.ui.theme.AppColors
import com.nuvio.tv.ui.theme.NuvioMotion
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.util.spokenHeading
import kotlin.math.roundToInt

/*
 * The app's drop-down menu (docs/THEME.md, "Drop-downs"): one shape that closes round the button that opened it and
 * extends from it. A page wraps its button in MenuButton; the menus below drop down from it by themselves.
 */

/** One line of a [NuvioChoiceMenu]; [note] is a short line under it. */
internal class NuvioChoice<T>(val value: T, val label: String, val note: String? = null, val enabled: Boolean = true)

/** A list to pick one thing from (a sort order, a filter): the one in use has the tick, and the highlight when it opens. */
@Composable
internal fun <T> NuvioChoiceMenu(
    title: String,
    choices: List<NuvioChoice<T>>,
    selected: T?,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
    subtitle: String? = null,
) {
    val start = remember { choices.indexOfFirst { it.value == selected }.coerceAtLeast(0) }
    val first = remember { FocusRequester() }
    val inSight = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        repeat(FOCUS_TRIES) {
            if (!first.requestFocusAfterFrames()) return@repeat
            // The highlight can come before the list has its height, and then doesn't scroll it.
            withFrameNanos { }
            inSight.bringIntoView()
            return@LaunchedEffect
        }
    }
    val row: @Composable (Int, NuvioChoice<T>) -> Unit = { i, choice ->
        val on = choice.value == selected
        NuvioMenuRow(
            choice.label, onClick = { onPick(choice.value) },
            modifier = (if (i == start) Modifier.focusRequester(first).bringIntoViewRequester(inSight) else Modifier).semantics { this.selected = on },
            value = "✓".takeIf { on }, description = choice.note, enabled = choice.enabled,
        )
    }
    if (choices.size <= LONG_MENU) NuvioMenuDialog(title = title, subtitle = subtitle, onDismiss = onDismiss) {
        choices.forEachIndexed { i, choice -> row(i, choice) }
    } else NuvioLongMenu(title, onDismiss, rememberLazyListState((start - 2).coerceAtLeast(0)), subtitle) {
        itemsIndexed(choices) { i, choice -> row(i, choice) }
    }
}

/** A menu with more rows than this builds them only as they scroll into view ([NuvioLongMenu]). */
internal const val LONG_MENU = 30
private const val FOCUS_TRIES = 20

/** [NuvioMenuDialog] for a long list. Its width is given, as not all of its rows are there to measure. */
@Composable
internal fun NuvioLongMenu(
    title: String,
    onDismiss: () -> Unit,
    state: LazyListState,
    subtitle: String? = null,
    width: Dp = NuvioMenuWidth,
    modifier: Modifier = Modifier,
    /** Above the rows, and always in sight (filters, a search field). */
    header: @Composable ColumnScope.() -> Unit = {},
    rows: LazyListScope.() -> Unit,
) {
    val from = remember { MenuButtonSpot.take() }
    val list: @Composable ColumnScope.(Dp) -> Unit = { sides ->
        LazyColumn(
            state = state,
            modifier = Modifier.weight(1f, fill = false).then(modifier),
            // Room for the highlighted row, which grows a little.
            contentPadding = PaddingValues(horizontal = sides, vertical = NuvioTheme.spacing.sm),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.skin.parts.menuGap),
            content = rows,
        )
    }
    if (from == null) NuvioDialog(onDismiss = onDismiss, title = title, subtitle = subtitle, width = width) {
        header()
        list(NuvioTheme.spacing.sm)
    } else DropDownFrom(from, title, subtitle, onDismiss, width) {
        Column(Modifier.padding(horizontal = NuvioTheme.skin.parts.panelRoom), content = header)
        list(NuvioTheme.skin.parts.panelRoom)
    }
}

/** The menu of a [MenuButton]. [width] null: as wide as its longest row. */
@Composable
internal fun DropDownFrom(
    from: MenuButtonSpot,
    title: String,
    subtitle: String?,
    onDismiss: () -> Unit,
    width: Dp? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val was = remember { from.bounds }
    DropDownPanel(
        title = title.takeUnless { from.field }.orEmpty(), subtitle = subtitle, anchor = was, onDismiss = onDismiss, width = width,
        corner = if (from.field) NuvioTheme.skin.parts.rowCorner else null, button = { close -> from.Again(was, close) }, content = content,
    )
}

/** The rows of a menu, as wide as the panel; they scroll when there are more than fit. */
@Composable
internal fun ColumnScope.DropDownRows(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier
        .weight(1f, fill = false)
        .verticalScroll(rememberScrollState())
        .padding(horizontal = NuvioTheme.skin.parts.panelRoom, vertical = NuvioTheme.spacing.sm)
        .then(modifier),
    verticalArrangement = Arrangement.spacedBy(NuvioTheme.skin.parts.menuGap),
    content = content,
)

/**
 * The one shape: a panel round [button], which stays at its place on the screen ([anchor], in pixels). It extends to the
 * side with the most room, and down, or up from a button in the lower part of the screen. The [title] goes beside the
 * button, or under it when there is no room or [titleUnder].
 */
@Composable
internal fun DropDownPanel(
    title: String,
    anchor: Rect,
    onDismiss: () -> Unit,
    button: @Composable (close: () -> Unit) -> Unit,
    subtitle: String? = null,
    titleUnder: Boolean = false,
    width: Dp? = null,
    /** The corner of the button, when it isn't round. */
    corner: Dp? = null,
    content: @Composable ColumnScope.() -> Unit,
) = AppColors {
    val page = LocalView.current
    val barHidden = remember(page) { ViewCompat.getRootWindowInsets(page)?.isVisible(WindowInsetsCompat.Type.statusBars()) == false }
    val barShown = rememberStatusBarShown()
    // Back, or a tap on the button or beside the panel: it shrinks back into the button first.
    var closing by remember { mutableStateOf(false) }
    val close = remember { { closing = true } }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        StillWindow(barHidden)
        KeepStatusBar(barShown)
        AmbientDialogEffect(onDismiss)
        // The dialog's own place on the screen, to line the panel up with the page under it.
        var window by remember { mutableStateOf<Rect?>(null) }
        Box(
            Modifier.fillMaxSize()
                .mobileSemanticTap() // A window of its own: by touch nothing in it is highlighted either
                .onGloballyPositioned { window = Rect(it.positionOnScreen(), it.size.toSize()) }
                .pointerInput(Unit) { detectTapGestures { close() } } // Beside the panel
        ) {
            val metrics = LocalView.current.resources.displayMetrics
            val screen = window ?: Rect(0f, 0f, metrics.widthPixels.toFloat(), metrics.heightPixels.toFloat())
            val density = LocalDensity.current
            val gap = with(density) { NuvioTheme.spacing.md.roundToPx() }
            val bar = WindowInsets.navigationBars.getBottom(density)
            val place = remember(screen, anchor, gap, bar) { DropDownPlace(anchor.translate(-screen.topLeft), screen.width.roundToInt(), screen.height.roundToInt() - bar, gap) }
            val shape = RoundedCornerShape(with(density) { (corner?.toPx() ?: (anchor.height / 2)).toDp() + gap.toDp() }.coerceAtMost(MOST_CORNER))
            // Stays as wide as it has been: a row whose value gets shorter ("No Sound" to "Off") must not pull the panel in.
            var widest by remember { mutableIntStateOf(0) }
            val opened = remember { Animatable(0f) }
            LaunchedEffect(closing) {
                opened.animateTo(if (closing) 0f else 1f, tween(NuvioMotion.tokens.durations.fast))
                if (closing) onDismiss()
            }
            val least = with(density) { maxOf(LEAST_WIDTH.roundToPx(), anchor.width.roundToInt() + gap * 2, widest).coerceAtMost(place.screenWidth).toDp() }
            val most = maxOf(least, MOST_WIDTH).coerceAtMost(with(density) { place.screenWidth.toDp() })
            Column(
                Modifier
                    .layout { measurable, _ ->
                        val panel = measurable.measure(Constraints(maxWidth = place.screenWidth, maxHeight = place.tallest))
                        layout(place.screenWidth, place.screenHeight) { panel.place(place.left(panel.width), place.top(panel.height)) }
                    }
                    .graphicsLayer {
                        // It grows out of the button; the button itself never moves.
                        clip = opened.value < 1f
                        if (clip) this.shape = GrowingPanel(place, opened.value, shape)
                        alpha = (opened.value * 3f).coerceAtMost(1f)
                    }
                    .then(if (width != null) Modifier.width(width.coerceIn(least, maxOf(most, width)).coerceAtMost(with(density) { place.screenWidth.toDp() })) else Modifier.widthIn(least, most).width(IntrinsicSize.Max))
                    .onSizeChanged { widest = maxOf(widest, it.width) }
                    .skinPanel(shape, fill = NuvioTheme.colors.BackgroundElevated, borderWidth = NuvioTheme.spacing.hairline)
                    .pointerInput(Unit) { detectTapGestures { } } // Between its rows
            ) {
                val name: @Composable () -> Unit = {
                    if (title.isNotBlank()) Text(
                        sidebarLabelText(title),
                        inlineContent = sidebarLabelInline(NuvioTheme.colors.TextPrimary),
                        style = MaterialTheme.typography.titleLarge,
                        color = NuvioTheme.colors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.spokenHeading(),
                    )
                }
                val more: @Composable () -> Unit = {
                    if (!subtitle.isNullOrBlank()) Text(
                        subtitle, style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary,
                        // The room under it keeps rows that scroll away from being cut off right against the words.
                        modifier = Modifier.padding(horizontal = NuvioTheme.skin.parts.panelRoom, vertical = NuvioTheme.spacing.sm),
                    )
                }
                if (place.up) {
                    Box(Modifier.padding(start = NuvioTheme.skin.parts.panelRoom, end = NuvioTheme.skin.parts.panelRoom, top = NuvioTheme.spacing.lg)) { name() }
                    more()
                    content()
                    DropDownHead(place, false, { button(close) }, {})
                } else {
                    DropDownHead(place, !titleUnder, { button(close) }, name)
                    more()
                    content()
                    Box(Modifier.padding(bottom = NuvioTheme.spacing.sm))
                }
            }
        }
    }
}

/** The button where it was on the page, with the title beside it ([beside]) where that fits, or under it. */
@Composable
private fun DropDownHead(place: DropDownPlace, beside: Boolean, button: @Composable () -> Unit, title: @Composable () -> Unit) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val side = with(LocalDensity.current) { NuvioTheme.skin.parts.panelRoom.roundToPx() }
    Layout(contents = listOf(button, title)) { (buttons, titles), constraints ->
        val gap = place.gap
        val shown = buttons.first().measure(Constraints(maxWidth = place.screenWidth))
        val name = titles.firstOrNull()
        val nameWidth = name?.maxIntrinsicWidth(Constraints.Infinity) ?: 0
        val sideBySide = nameWidth + side + gap * 2 + shown.width
        val mostWide = MOST_WIDTH.roundToPx()
        val stacked = maxOf(shown.width + gap * 2, nameWidth + side * 2)
        val width = if (constraints.hasBoundedWidth) constraints.maxWidth else if (beside && sideBySide <= mostWide) sideBySide else stacked
        // Its own end stays put when the button is another size now (a round one that was showing its name).
        val x = (if (place.atRight) place.button.right.roundToInt() - shown.width else place.button.left.roundToInt()) - place.left(width)
        val y = place.headTop
        val before = x - gap - side
        val after = width - x - shown.width - gap - side
        val fits = name != null && beside && nameWidth <= maxOf(before, after)
        val text = name?.measure(Constraints(maxWidth = (if (fits) maxOf(before, after) else width - side * 2).coerceAtLeast(0)))
        val under = if (text != null && !fits) text.height + gap else 0
        val tall = y + maxOf(shown.height, if (fits) text!!.height else 0) + under + place.headBottom
        layout(width, tall) {
            shown.place(x, y)
            if (text == null) return@layout
            if (fits) text.place(
                // At the panel's edge when the button is at its other end, else right after the button.
                if (before >= after) (if (rtl) x - gap - text.width else side) else x + shown.width + gap,
                y + (shown.height - text.height) / 2,
            ) else text.place(if (rtl) width - side - text.width else side, y + shown.height + gap)
        }
    }
}

/** Where a drop-down goes on a screen of this size, all in pixels: [button] is the button's place on it. */
internal class DropDownPlace(val button: Rect, val screenWidth: Int, val screenHeight: Int, val gap: Int) {
    /** The button is in the right half: the panel's right side is at the button, and it extends to the left. */
    val atRight = button.center.x > screenWidth / 2f
    private val below = screenHeight - button.bottom
    val up = below < screenHeight * LOW && button.top > below
    private val edgeTop = (button.top.roundToInt() - gap).coerceAtLeast(0)
    private val edgeBottom = (button.bottom.roundToInt() + gap).coerceAtMost(screenHeight)

    /** The room over and under the button in its part of the panel; with the rows' own, they are as far from it as from each other. */
    val headTop = if (up) gap / 3 else button.top.roundToInt() - edgeTop
    val headBottom = if (up) edgeBottom - button.bottom.roundToInt() else gap / 3
    val tallest = (if (up) edgeBottom - gap else screenHeight - edgeTop - gap).coerceAtLeast(0)

    fun left(width: Int): Int =
        (if (atRight) button.right.roundToInt() + gap - width else button.left.roundToInt() - gap).coerceIn(0, (screenWidth - width).coerceAtLeast(0))

    fun top(height: Int): Int = if (up) edgeBottom - height else edgeTop

    /** The part of the panel that shows on its way open: from round the button ([share] 0) to all of it (1). */
    fun part(size: Size, share: Float): Rect {
        val at = Offset(left(size.width.roundToInt()).toFloat(), top(size.height.roundToInt()).toFloat())
        val start = button.inflate(gap.toFloat()).translate(-at).intersect(Rect(Offset.Zero, size))
        return lerp(start, Rect(Offset.Zero, size), share)
    }

    private companion object {
        /** Less than this share of the screen under the button is too little for a menu. */
        const val LOW = 0.4f
    }
}

/** The panel's edge while it opens or closes: [share] of the way from round the button to its whole size. */
private class GrowingPanel(private val place: DropDownPlace, private val share: Float, private val whole: RoundedCornerShape) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(place.part(size, share), CornerRadius(whole.topStart.toPx(size, density))))
}

/**
 * Sets up a drop-down's window so nothing on the page moves: Android's own pop-up animation would shrink its copy of
 * the button over the page's, and a status bar the page has hidden ([barHidden]) would come back and push things down.
 */
@Composable
private fun StillWindow(barHidden: Boolean) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    // While composing, before the window is first shown.
    remember(window) {
        window.setWindowAnimations(0)
        if (barHidden) WindowCompat.getInsetsController(window, window.decorView).run {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.statusBars())
        }
        window
    }
}

private val LEAST_WIDTH = 280.dp
private val MOST_WIDTH = 460.dp
private val MOST_CORNER = 40.dp

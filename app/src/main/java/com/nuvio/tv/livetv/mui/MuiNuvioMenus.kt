package com.nuvio.tv.livetv.mui

import com.nuvio.tv.ui.components.LONG_MENU
import com.nuvio.tv.ui.components.NuvioLongMenu
import com.nuvio.tv.ui.components.NuvioActionButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.tv.livetv.modern.ModernPrefs
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuHeading
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/*
 * The menus, pop-ups and panels of the redesigned screens (docs/THEME.md): Nuvio's own dialog, menu rows and
 * buttons, the same as everywhere else in the app. Only the screens behind them have their own look.
 */

/** True inside a Nuvio dialog: the redesign's pills draw as Nuvio buttons there. */
internal val LocalInNuvioDialog = compositionLocalOf { false }

/** The width the redesign's panels were drawn for, in dp. */
private const val DESIGN_WIDTH = 1200f

/** How much smaller the redesign's sizes are on screen (a dialog is a window of its own, so it starts unscaled). */
@Composable
private fun designScale(): Float =
    (LocalConfiguration.current.screenWidthDp / DESIGN_WIDTH * ModernPrefs.sizeFactor).coerceIn(0.5f, 1.6f)

/** The body of a pop-up made of the redesign's parts, at the redesign's size. */
@Composable
private fun DesignBody(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    CompositionLocalProvider(
        LocalDensity provides Density(density.density * designScale(), density.fontScale),
        LocalMuiScaled provides true,
        LocalInNuvioDialog provides true,
        LocalDialogDensity provides density,
        content = content,
    )
}

/** The dialog's own density, for the Nuvio parts inside a [DesignBody]: they keep Nuvio's size. */
private val LocalDialogDensity = compositionLocalOf<Density?> { null }

@Composable
internal fun NuvioSize(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalDensity provides (LocalDialogDensity.current ?: LocalDensity.current), content = content)
}

/** A line of a [MuiMenu]. */
internal class MuiItem(
    val label: String,
    /** A line under the label. */
    val hint: String? = null,
    /** A channel's logo in front of the label. */
    val logo: String? = null,
    /** Hides or removes something. Nuvio's menus say so in words, not in colour. */
    val danger: Boolean = false,
    /** The choice in use: a tick at the row's end. */
    val selected: Boolean = false,
    /** A heading over the rows that follow; never highlighted. */
    val header: Boolean = false,
    /** Not drawn: Nuvio's menus are text only. */
    val icon: ImageVector? = null,
    /** A round country flag (assets/flags file name) in front of the label; "" = a globe. */
    val flag: String? = null,
    val onClick: () -> Unit = {},
)

/** A menu that opens with the highlight past this row starts scrolled to it, so the row is never cut off at the bottom. */
private const val FAR_DOWN = 4

/** A menu of the redesigned screens, drawn as Nuvio's menu ([NuvioMenuDialog]); it drops down from the MenuButton that opened it. */
@Composable
internal fun MuiMenu(
    title: String,
    subtitle: String? = null,
    items: List<MuiItem>,
    onClose: () -> Unit,
    /** A long list with a line under each name (the guide's channels). */
    wide: Boolean = false,
    focusIndex: Int = 0,
    /** Between the name and the rows (filters, a search field). */
    header: (@Composable () -> Unit)? = null,
    top: (@Composable () -> Unit)? = null,
    /** Changing it puts the highlight on [focusIndex] again (a list that has just been worked out). */
    focusKey: Any? = null,
    /** Left / Right anywhere in the menu (tick lists: none / all). Null: Left and Right do nothing. */
    onLeft: (() -> Unit)? = null,
    onRight: (() -> Unit)? = null,
) {
    MuiReturnFocusOnClose()
    val first = remember { FocusRequester() }
    // The first row that can take the highlight, from [focusIndex] on (a heading never can).
    val startAt = (focusIndex.coerceAtLeast(0) until items.size).firstOrNull { !items[it].header }
        ?: items.indexOfFirst { !it.header }.coerceAtLeast(0)
    // Decided once: a menu whose list grows while it is open must not change its window.
    val listed = remember {
        wide || top != null || header != null || items.size > LONG_MENU || startAt > FAR_DOWN || items.any { it.logo != null || it.flag != null }
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (startAt - 3).coerceAtLeast(0))
    LaunchedEffect(items.any { !it.header }, focusKey) {
        if (items.none { !it.header }) return@LaunchedEffect
        delay(40)
        if (listed && listState.layoutInfo.visibleItemsInfo.none { it.index == startAt }) {
            runCatching { listState.scrollToItem((startAt - 3).coerceAtLeast(0)) }
        }
        // A slow TV may take a while to put the menu on screen: keep trying until the highlight is in it.
        repeat(40) {
            if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
            delay(50)
        }
    }
    val sideKeys = if (onLeft == null && onRight == null) Modifier else Modifier.onPreviewKeyEvent { e ->
        val left = e.key == Key.DirectionLeft
        val right = e.key == Key.DirectionRight
        if (!left && !right) return@onPreviewKeyEvent false
        if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
            if (left) onLeft?.invoke() else onRight?.invoke()
        }
        true
    }
    val row: @Composable (Int, MuiItem) -> Unit = { i, item ->
        if (item.header) NuvioMenuHeading(item.label) else NuvioMenuRow(
            label = item.label,
            onClick = item.onClick,
            modifier = if (i == startAt) Modifier.focusRequester(first) else Modifier,
            value = if (item.selected) "✓" else null,
            description = item.hint,
            leading = when {
                item.flag != null -> { { if (item.flag.isEmpty()) MuiGlobe(24.dp) else MuiFlag(item.flag, 24.dp) } }
                item.logo != null -> { { MuiLogo(item.logo, 32.dp, name = item.label) } }
                else -> null
            },
        )
    }
    if (!listed) {
        NuvioMenuDialog(title = title, subtitle = subtitle, onDismiss = onClose) {
            Column(sideKeys, verticalArrangement = Arrangement.spacedBy(NuvioTheme.skin.parts.menuGap)) {
                items.forEachIndexed { i, item -> row(i, item) }
            }
        }
        return
    }
    NuvioLongMenu(
        title, onClose, listState, subtitle, modifier = sideKeys,
        header = {
            if (top != null) DesignBody(top)
            if (header != null) DesignBody(header)
        },
    ) { itemsIndexed(items) { i, item -> row(i, item) } }
}

/** A pop-up of the redesigned screens in Nuvio's dialog: its title, a line under it, and [body]. */
@Composable
internal fun MuiDialogFrame(
    title: String,
    onClose: () -> Unit,
    subtitle: String? = null,
    width: Dp = 520.dp,
    body: @Composable ColumnScope.() -> Unit,
) {
    MuiReturnFocusOnClose()
    NuvioDialog(onDismiss = onClose, title = title, subtitle = subtitle, width = width * designScale() + NuvioTheme.spacing.xl * 2) {
        Box(Modifier.weight(1f, fill = false)) { DesignBody { Column(Modifier.fillMaxWidth(), content = body) } }
    }
}

/** A panel of settings or tools over a redesigned screen, in Nuvio's dialog. */
@Composable
internal fun MuiSidePanel(
    title: String,
    onClose: () -> Unit,
    subtitle: String? = null,
    width: Dp = 560.dp,
    /** False: the body is not scrolled by the panel (it brings its own lazy list, given the room left). */
    scroll: Boolean = true,
    body: @Composable ColumnScope.() -> Unit,
) {
    MuiDialogFrame(title = title, onClose = onClose, subtitle = subtitle, width = width) {
        Column(
            // Room for the focused button, which grows a little: the scroll clips at its edges.
            if (scroll) Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(NuvioTheme.spacing.sm)
            else Modifier.fillMaxWidth(),
            content = body,
        )
    }
}

/** One of a pop-up's buttons, as Nuvio draws them: the theme's colour when [selected]. */
@Composable
internal fun NuvioDialogButton(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    requester: FocusRequester? = null,
    onFocusChange: (Boolean) -> Unit = {},
    onLong: (() -> Unit)? = null,
) = NuvioSize {
    NuvioActionButton(
        text, onClick,
        modifier.then(if (requester != null) Modifier.focusRequester(requester) else Modifier).onFocusChanged { onFocusChange(it.isFocused) },
        primary = selected, onLongClick = onLong,
    )
}

/** A one-line text box in a pop-up: the keyboard's Done or [confirmLabel] saves, Cancel or Back closes. */
@Composable
internal fun MuiNameDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onDone: (String) -> Unit,
    onClose: () -> Unit,
    hint: String? = null,
    placeholder: String = "",
    numeric: Boolean = false,
    secret: Boolean = false,
) {
    var text by remember { mutableStateOf(initial) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { muiTakeFocus(field) }
    MuiDialogFrame(title = title, onClose = onClose, subtitle = hint) {
        NuvioSize {
            com.nuvio.tv.livetv.ui.LiveTextField(
                value = text, onValueChange = { text = it }, hint = placeholder, focusRequester = field,
                password = secret, numeric = numeric, onDone = { onDone(text) },
            )
        }
        Box(Modifier.padding(top = NuvioTheme.spacing.lg)) {
            MuiDialogButtons {
                MuiPill(confirmLabel, selected = false, onClick = { onDone(text) })
                MuiPill(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_cancel), selected = false, onClick = onClose)
            }
        }
    }
}

/** [MuiNameDialog] with Save as its button. */
@Composable
internal fun MuiTextPrompt(
    title: String,
    initial: String,
    onDone: (String) -> Unit,
    onClose: () -> Unit,
    hint: String? = null,
    numeric: Boolean = false,
    secret: Boolean = false,
) = MuiNameDialog(
    title = title, initial = initial, confirmLabel = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_gx_save),
    onDone = onDone, onClose = onClose, hint = hint, numeric = numeric, secret = secret,
)

/** Asks before something that can't be undone; the highlight starts on Cancel, so a stray OK never deletes. */
@Composable
internal fun MuiConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onClose: () -> Unit,
) {
    val cancel = remember { FocusRequester() }
    LaunchedEffect(Unit) { muiTakeFocus(cancel) }
    MuiDialogFrame(title = title, onClose = onClose, subtitle = message) {
        MuiDialogButtons {
            MuiPill(androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_cancel), selected = false, requester = cancel, onClick = onClose)
            MuiPill(confirmLabel, selected = false, onClick = onConfirm)
        }
    }
}

/** A switch in a panel: a Nuvio row with its state at the end. */
@Composable
internal fun MuiSwitchRow(
    label: String, note: String?, on: Boolean, modifier: Modifier = Modifier, requester: FocusRequester? = null, onClick: () -> Unit,
) = MuiValueRow(
    label, androidx.compose.ui.res.stringResource(if (on) com.nuvio.tv.R.string.mui_disp_on else com.nuvio.tv.R.string.mui_disp_off),
    modifier, requester, note, onClick,
)

/** A setting in a panel: a Nuvio row with what it is set to at the end. */
@Composable
internal fun MuiValueRow(
    label: String, value: String?, modifier: Modifier = Modifier, requester: FocusRequester? = null, note: String? = null, onClick: () -> Unit,
) = NuvioSize {
    NuvioMenuRow(
        label = label, onClick = onClick, value = value?.takeIf { it.isNotBlank() }, description = note,
        modifier = modifier.then(if (requester != null) Modifier.focusRequester(requester) else Modifier),
    )
}

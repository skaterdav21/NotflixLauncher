@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.home.HomeGearPins
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.core.apps.InstalledApp
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.textBoxKeys

/**
 * Long-press on an app (a plain press opens it): move it (the Apps page and the Home row share one order; "Move" picks
 * the app up and the D-pad carries it, like Projectivy), or see its system page (Uninstall, Force stop).
 */
@Composable
fun InstalledAppActionsDialog(
    app: InstalledApp,
    canMove: Boolean,
    /** Picks the app up: the D-pad then carries it, OK drops it (see AppMoveMode). Null: no Move button (side menu). */
    onMove: (() -> Unit)?,
    onAppInfo: () -> Unit,
    onRename: (String?) -> Unit,
    /** When given, a "Change icon" button opens the icon picker for this app. */
    iconChooser: com.nuvio.tv.core.apps.AppIconChooser? = null,
    /**
     * When given, a button hides this app from the Home row (or shows it there again, when it is hidden). Callers pass
     * only the hide that fits where the menu was opened: Home's row hides from Home, the Apps page from the Apps page,
     * the gear panel's Apps from there. Elsewhere it is passed only for an app that is hidden, to bring it back.
     */
    onSetHidden: ((Boolean) -> Unit)? = null,
    /** When given, a button hides this app from the Apps page (or shows it there again). It stays in the gear panel's Apps. */
    onSetHiddenOnPage: ((Boolean) -> Unit)? = null,
    /** When given, a button hides this app from the gear panel's Apps (Settings > Hidden apps shows it again). */
    onSetHiddenInGear: ((Boolean) -> Unit)? = null,
    /** When given, a button pins this app to the side menu (or unpins it). */
    onSetPinned: ((Boolean) -> Unit)? = null,
    /** The gear panel's Apps: a button pins this app to the panel's own row of icons (or unpins it). */
    canPinToGear: Boolean = false,
    /** Home's rows: "Change Background" picks what fills Home while this app is highlighted. */
    canChangeBackground: Boolean = false,
    onDismiss: () -> Unit,
    /** Home was pressed: close this and whatever opened it. */
    onHome: () -> Unit = onDismiss
) {
    val context = LocalContext.current
    val first = remember { FocusRequester() }
    var renaming by remember { mutableStateOf(false) }
    var choosingIcon by remember { mutableStateOf(false) }
    var choosingBackground by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    if (renaming) RenameDialog(app = app, onSave = onRename, onDismiss = { renaming = false })
    if (choosingIcon && iconChooser != null) {
        AppIconChoiceDialog(app = app, chooser = iconChooser, onDismiss = { choosingIcon = false })
    }
    if (choosingBackground) AppBackgroundDialog(app = app, onDismiss = { choosingBackground = false })
    NuvioMenuDialog(title = app.label, onDismiss = onDismiss, onHome = onHome) {
        // Move comes first; Rename, always there, when it's the only app.
        val movable = onMove != null && canMove
        if (movable) NuvioMenuRow(stringResource(R.string.app_action_move), modifier = Modifier.focusRequester(first), onClick = { onDismiss(); onMove?.invoke() })
        if (onSetHidden != null) {
            NuvioMenuRow(
                stringResource(if (app.hidden) R.string.app_action_show_on_home else R.string.app_action_hide_from_home),
                onClick = { onDismiss(); onSetHidden(!app.hidden) }
            )
        }
        if (onSetHiddenOnPage != null) {
            NuvioMenuRow(
                stringResource(if (app.hiddenOnPage) R.string.app_action_show_on_page else R.string.app_action_hide_from_page),
                onClick = { onDismiss(); onSetHiddenOnPage(!app.hiddenOnPage) }
            )
        }
        if (onSetHiddenInGear != null && !app.hiddenInGear) {
            NuvioMenuRow(
                stringResource(R.string.app_action_hide_from_gear),
                onClick = { onDismiss(); onSetHiddenInGear(true) }
            )
        }
        if (onSetPinned != null) {
            NuvioMenuRow(
                stringResource(if (app.pinned) R.string.app_action_unpin_from_sidebar else R.string.app_action_pin_to_sidebar),
                onClick = { onDismiss(); onSetPinned(!app.pinned) }
            )
        }
        if (canPinToGear) {
            val pinnedToGear = app.packageName in HomeGearPins.flow(context).collectAsState().value.orEmpty()
            NuvioMenuRow(
                stringResource(if (pinnedToGear) R.string.app_action_unpin_from_gear_panel else R.string.app_action_pin_to_gear_panel),
                onClick = { onDismiss(); HomeGearPins.setPinned(context, app.packageName, !pinnedToGear) }
            )
        }
        NuvioMenuRow(stringResource(R.string.app_action_rename), modifier = if (movable) Modifier else Modifier.focusRequester(first), onClick = { renaming = true })
        if (iconChooser != null) NuvioMenuRow(stringResource(R.string.app_action_change_icon), onClick = { choosingIcon = true })
        if (canChangeBackground) NuvioMenuRow(stringResource(R.string.app_action_change_background), onClick = { choosingBackground = true })
        NuvioMenuRow(stringResource(R.string.app_action_info), onClick = { onDismiss(); onAppInfo() })
    }
}

/** The colours of those buttons, for the other dialogs of the Apps menus. */
@Composable
internal fun appMenuButtonColors() = ButtonDefaults.colors(
    containerColor = NuvioTheme.colors.BackgroundCard,
    contentColor = NuvioTheme.colors.TextPrimary
)

/** Rename: a text box prefilled with the current name; Save keeps it, Reset goes back to the app's own name. */
@Composable
private fun RenameDialog(app: InstalledApp, onSave: (String?) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(app.label) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
    NuvioDialog(onDismiss = onDismiss, title = stringResource(R.string.app_rename_title), width = 460.dp) {
        androidx.compose.foundation.text.BasicTextField(
            value = text,
            onValueChange = { text = it.take(40) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = NuvioTheme.colors.TextPrimary),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(NuvioTheme.colors.TextPrimary),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onSave(text); onDismiss() }),
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(field)
                .skinCard(RoundedCornerShape(10.dp), NuvioTheme.colors.BackgroundCard)
                .padding(14.dp)
                .textBoxKeys()
        )
        NuvioMenuRow(stringResource(R.string.app_rename_save), onClick = { onSave(text); onDismiss() })
        NuvioMenuRow(stringResource(R.string.app_rename_reset), onClick = { onSave(null); onDismiss() })
    }
}

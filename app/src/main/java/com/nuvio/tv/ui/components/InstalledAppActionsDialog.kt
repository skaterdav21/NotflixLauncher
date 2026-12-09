@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.onPreviewKeyEvent
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import com.nuvio.tv.R
import com.nuvio.tv.core.apps.InstalledApp
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Long-press on an app: open it, move it (the Apps page and the Home row share one order; "Move" picks
 * the app up and the D-pad carries it, like Projectivy), or see its system page (Uninstall, Force stop).
 */
@Composable
fun InstalledAppActionsDialog(
    app: InstalledApp,
    canMove: Boolean,
    onOpen: () -> Unit,
    /** Picks the app up: the D-pad then carries it, OK drops it (see AppMoveMode). Null: no Move button (side menu). */
    onMove: (() -> Unit)?,
    onAppInfo: () -> Unit,
    onRename: (String?) -> Unit,
    /** When given, a "Change icon" button opens the icon picker for this app. */
    iconChooser: com.nuvio.tv.core.apps.AppIconChooser? = null,
    /** When given, a button hides this app from the Home row (or shows it there again, when it is hidden). */
    onSetHidden: ((Boolean) -> Unit)? = null,
    /** When given, a button hides this app from the Apps page (or shows it there again). It stays in the gear panel's Apps. */
    onSetHiddenOnPage: ((Boolean) -> Unit)? = null,
    /** When given, a button pins this app to the side menu (or unpins it). */
    onSetPinned: ((Boolean) -> Unit)? = null,
    onDismiss: () -> Unit,
    /** Home was pressed: close this and whatever opened it. */
    onHome: () -> Unit = onDismiss
) {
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
    // The app's own menu look (NuvioDialog, like a poster's options). It also ignores the select key
    // that is still down from the long-press, so letting go doesn't pick the first option.
    NuvioDialog(onDismiss = onDismiss, title = "", width = 420.dp) {
        LauncherPanelHeader(title = app.label)
        // Up to ten buttons: more than fits under the title on a TV, so the list takes what room the dialog has
        // and scrolls (focus carries it) instead of cutting the last buttons off.
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .onPreviewKeyEvent { event ->
                val native = event.nativeKeyEvent
                if (native.keyCode == AndroidKeyEvent.KEYCODE_HOME) {
                    if (native.action == AndroidKeyEvent.ACTION_UP) onHome()
                    return@onPreviewKeyEvent true
                }
                false
            },
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
        ) {
            LauncherRow(stringResource(R.string.app_action_open), icon = Icons.Default.PlayArrow, onClick = { onDismiss(); onOpen() }, modifier = Modifier.focusRequester(first))
            if (onMove != null) LauncherRow(stringResource(R.string.app_action_move), icon = Icons.Default.OpenWith, enabled = canMove, onClick = { onDismiss(); onMove() })
            LauncherRow(stringResource(R.string.app_action_rename), icon = Icons.Default.Edit, onClick = { renaming = true })
            if (iconChooser != null) {
                LauncherRow(stringResource(R.string.app_action_change_icon), icon = Icons.Default.Image, chevron = true, onClick = { choosingIcon = true })
                LauncherRow(stringResource(R.string.app_action_change_background), icon = Icons.Default.Wallpaper, chevron = true, onClick = { choosingBackground = true })
            }
            if (onSetHidden != null) {
                LauncherRow(
                    stringResource(if (app.hidden) R.string.app_action_show_on_home else R.string.app_action_hide_from_home),
                    icon = if (app.hidden) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                    onClick = { onDismiss(); onSetHidden(!app.hidden) }
                )
            }
            if (onSetHiddenOnPage != null) {
                LauncherRow(
                    stringResource(if (app.hiddenOnPage) R.string.app_action_show_on_page else R.string.app_action_hide_from_page),
                    icon = Icons.Default.Apps,
                    onClick = { onDismiss(); onSetHiddenOnPage(!app.hiddenOnPage) }
                )
            }
            if (onSetPinned != null) {
                LauncherRow(
                    stringResource(if (app.pinned) R.string.app_action_unpin_from_menu else R.string.app_action_pin_to_menu),
                    icon = Icons.Default.PushPin,
                    onClick = { onDismiss(); onSetPinned(!app.pinned) }
                )
            }
            LauncherRow(stringResource(R.string.app_action_info), icon = Icons.Default.Info, onClick = { onDismiss(); onAppInfo() })
        }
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
                .clip(RoundedCornerShape(10.dp))
                .background(NuvioTheme.colors.BackgroundCard)
                .padding(14.dp)
        )
        LauncherRow(stringResource(R.string.app_rename_save), icon = Icons.Default.Check, onClick = { onSave(text); onDismiss() })
        LauncherRow(stringResource(R.string.app_rename_reset), icon = Icons.Default.Restore, onClick = { onSave(null); onDismiss() })
    }
}

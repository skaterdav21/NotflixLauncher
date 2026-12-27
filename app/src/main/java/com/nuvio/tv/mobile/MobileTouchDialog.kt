package com.nuvio.tv.mobile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * Compose's [Dialog] with touch for the TV buttons in it. A dialog is a window of its own, so the touch the theme adds
 * to the main window ([mobileSemanticTap]) doesn't reach it. Screens import it as `Dialog`. The plain dialog on a TV.
 */
@Composable
fun MobileTouchDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
) {
    val barShown = rememberStatusBarShown()
    Dialog(onDismissRequest = onDismissRequest, properties = properties) {
        KeepStatusBar(barShown)
        MobileTouchArea(content)
    }
}

/** Touch for the TV buttons in [content], for a window of its own (a popup). Just [content] on a TV. */
@Composable
fun MobileTouchArea(content: @Composable () -> Unit) {
    if (rememberIsPhoneDevice()) Box(Modifier.mobileSemanticTap(), propagateMinConstraints = true) { content() } else content()
}

/**
 * On a phone held sideways, where a TV-sized dialog's last buttons were off the bottom: its content scrolls. It is
 * measured as tall as a TV allows, never endlessly, so lists inside keep working. Goes inside the dialog's frame.
 */
@Composable
fun Modifier.mobileDialogScroll(): Modifier {
    if (!rememberIsPhoneDevice() || LocalConfiguration.current.screenHeightDp.dp >= TV_HEIGHT) return this
    return verticalScroll(rememberScrollState()).heightIn(max = TV_HEIGHT - NuvioTheme.spacing.xxxl)
}

/** How tall a TV's screen is, in the units dialogs are laid out in. */
private val TV_HEIGHT = 540.dp

/** Dialogs are sized for a TV; on a phone one that is wider than the screen keeps clear of its edges. */
@Composable
fun Modifier.mobileDialogMargin(): Modifier =
    if (rememberIsPhoneDevice()) padding(horizontal = NuvioTheme.spacing.lg, vertical = NuvioTheme.spacing.sm) else this

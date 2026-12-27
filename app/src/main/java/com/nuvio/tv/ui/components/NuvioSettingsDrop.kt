package com.nuvio.tv.ui.components

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.toSize
import androidx.tv.material3.Icon
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * A page's settings button that its panel drops down from: put [modifier] on the button and give it [onClick]
 * ([rememberSettingsButton]). The panel ([NuvioSettingsDropDown]) may be drawn anywhere, by the page or above it.
 */
internal class SettingsButtonPlace {
    /** Where the button is on the screen, in pixels. */
    var bounds by mutableStateOf(Rect.Zero)
        private set
    val modifier: Modifier = Modifier.onGloballyPositioned { bounds = Rect(it.positionOnScreen(), it.size.toSize()) }
    var onClick: () -> Unit = {}
        internal set

    companion object {
        private var pressed: SettingsButtonPlace? = null
        internal fun press(place: SettingsButtonPlace) { pressed = place }
        /** The button just pressed, once: a panel opened some other way must not drop from an old one. */
        internal fun take(): SettingsButtonPlace? = pressed.also { pressed = null }
    }
}

@Composable
internal fun rememberSettingsButton(open: () -> Unit): SettingsButtonPlace {
    val current by rememberUpdatedState(open)
    return remember { SettingsButtonPlace().also { it.onClick = { SettingsButtonPlace.press(it); current() } } }
}

/** A page's settings panel, dropping down from the button that opened it; a plain menu when none did. */
@Composable
internal fun NuvioSettingsDropDown(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val button = remember { SettingsButtonPlace.take() }
    if (button == null || button.bounds.isEmpty) {
        NuvioMenuDialog(title = title, onDismiss = onDismiss, suppressFirstKeyUp = false, content = content)
    } else NuvioMenuDropDown(
        title = title, anchor = endCircle(button.bounds, LocalLayoutDirection.current == LayoutDirection.Rtl), onDismiss = onDismiss,
        picture = { Icon(Icons.Default.Settings, contentDescription = null, tint = NuvioTheme.colors.TextPrimary, modifier = Modifier.size(NUVIO_ROUND_ICON)) },
        content = content,
    )
}

/** The round end of a button that also shows its name; the button itself when it is round. */
internal fun endCircle(button: Rect, rtl: Boolean): Rect =
    if (button.width <= button.height) button
    else if (rtl) button.copy(right = button.left + button.height)
    else button.copy(left = button.right - button.height)

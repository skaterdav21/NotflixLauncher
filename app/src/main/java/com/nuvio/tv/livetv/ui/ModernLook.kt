package com.nuvio.tv.livetv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.nuvio.tv.ui.theme.NuvioColorScheme
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * The colours of the TV guide and the Sports hub, for code outside composition: Nuvio's theme, kept up to date by
 * [syncModernLook]. [ModernLook.on] is always true: this is the only look.
 */
internal object ModernLook {
    /** The Modern Interface is the app's only look now (the classic look is being retired). */
    var on by mutableStateOf(true)

    /** Kept for the screens that still ask: the Modern Interface is offered in every build. */
    var available = true

    /** The old on/off switch no longer exists: the look stays on whatever was saved. */
    fun applySwitch(@Suppress("UNUSED_PARAMETER") wanted: Boolean) { on = true }

    fun detectAvailable(@Suppress("UNUSED_PARAMETER") context: android.content.Context) {
        available = true
    }

    internal var colors by mutableStateOf<NuvioColorScheme?>(null)
    private fun of(pick: (NuvioColorScheme) -> Color): Color = colors?.let(pick) ?: Color.Black

    val Background: Color get() = of { it.Background }
    val Card: Color get() = of { it.BackgroundCard }
    /** The selected row. */
    val CardRaised: Color get() = of { it.FocusBackground }
    val Divider: Color get() = of { it.Border }
    /** The LIVE tag. */
    val LiveRed: Color get() = of { it.Error }
    val TextPrimary: Color get() = of { it.TextPrimary }
    val TextSecondary: Color get() = of { it.TextSecondary }
    val TextTertiary: Color get() = of { it.TextTertiary }
    val TextDisabled: Color get() = of { it.TextTertiary.copy(alpha = 0.6f) }

    // Panels over the player: see-through, so the picture still shows behind them.
    val PanelDark: Color get() = of { it.BackgroundElevated.copy(alpha = 0.9f) }
    val PanelMid: Color get() = of { it.BackgroundElevated.copy(alpha = 0.6f) }
}

/** Hands the theme's colours to [ModernLook]. */
@Composable
internal fun syncModernLook() {
    val colors = NuvioTheme.colors
    remember(colors) { ModernLook.colors = colors }
}

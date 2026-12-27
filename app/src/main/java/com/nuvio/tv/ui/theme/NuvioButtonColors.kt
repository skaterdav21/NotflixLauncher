package com.nuvio.tv.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.MaterialTheme

/**
 * Fork: the colours of a Nuvio button (docs/THEME.md section 2): the card colour at rest, white with dark text when
 * focused. They are what the TV Material `Button` behind `NuvioMenuRow` uses, named here so a panel drawn with a
 * `Card` or a `Surface` (the gear panel's tiles and notifications) focuses the same way without colour literals.
 */
object NuvioButtonColors {
    val container: Color @Composable @ReadOnlyComposable get() = NuvioTheme.colors.BackgroundCard
    val content: Color @Composable @ReadOnlyComposable get() = NuvioTheme.colors.TextPrimary
    val focusedContainer: Color @Composable @ReadOnlyComposable get() = NuvioTheme.skin.navFocus?.fill ?: MaterialTheme.colorScheme.onSurface
    val focusedContent: Color @Composable @ReadOnlyComposable get() = NuvioTheme.skin.navFocus?.content ?: MaterialTheme.colorScheme.inverseOnSurface
}

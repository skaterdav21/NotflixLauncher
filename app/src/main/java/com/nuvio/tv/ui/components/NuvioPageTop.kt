package com.nuvio.tv.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.mobile.mobileScrollX
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.contentTextDirection
import com.nuvio.tv.ui.util.spokenHeading

/**
 * The top of a page that has a name instead of a row of tabs (docs/THEME.md, "Shared parts"): [leading] (Back, or the
 * page's icon), the name with [subtitle] under it, what belongs to the name [beside] it (Sort, a choice of days), and the
 * page's buttons at the end. Upright, a phone has no room beside the name: they go on a line of their own under it.
 */
@Composable
fun NuvioPageTop(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    beside: (@Composable RowScope.() -> Unit)? = null,
    actions: (@Composable RowScope.() -> Unit)? = null
) = CompositionLocalProvider(LocalDensity provides (LocalNuvioDensity.current ?: LocalDensity.current)) {
    val upright = rememberIsMobileView()
    val gap = Arrangement.spacedBy(NuvioTheme.spacing.md)
    Column(modifier.fillMaxWidth(), verticalArrangement = gap) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = gap) {
            leading?.invoke()
            // The title and what is beside it share the room the buttons leave, so the buttons stay at the edge.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = gap) {
                Column(Modifier.weight(1f, fill = upright || beside == null)) {
                    Text(
                        text = title,
                        style = (if (upright) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge)
                            .copy(textDirection = title.contentTextDirection()),
                        color = NuvioTheme.colors.TextPrimary,
                        maxLines = if (upright) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.spokenHeading()
                    )
                    if (!subtitle.isNullOrBlank()) Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium.copy(textDirection = subtitle.contentTextDirection()),
                        color = NuvioTheme.colors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = NuvioTheme.spacing.xxs)
                    )
                }
                if (!upright) beside?.invoke(this)
            }
            if (!upright) actions?.invoke(this)
        }
        if (upright && (beside != null || actions != null)) {
            Row(Modifier.mobileScrollX(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = gap) {
                beside?.invoke(this)
                actions?.invoke(this)
            }
        }
    }
}

package com.nuvio.tv.youtube

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/**
 * nuTube's and Music's pop-up: Nuvio's menu ([NuvioMenuDialog]). The highlight lands on the row given [first], and
 * goes back to it when the row it was on goes away (a list that has just loaded).
 */
@Composable
internal fun NuTubeSheet(
    title: String,
    onClose: () -> Unit,
    subtitle: String? = null,
    content: @Composable ColumnScope.(first: FocusRequester) -> Unit,
) {
    val first = remember { FocusRequester() }
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(held) {
        if (held) return@LaunchedEffect
        repeat(40) {
            delay(50)
            if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect
        }
    }
    NuvioMenuDialog(title = title, subtitle = subtitle?.takeIf { it.isNotBlank() }, onDismiss = onClose) {
        Column(
            Modifier.onFocusChanged { held = it.hasFocus },
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
        ) { content(first) }
    }
}

/** A line in a [NuTubeSheet]: its name, what it is set to, a tick when it is the one picked. */
@Composable
internal fun NuTubeSheetRow(
    label: String,
    value: String? = null,
    selected: Boolean = false,
    requester: FocusRequester? = null,
    onClick: () -> Unit,
) = NuvioMenuRow(
    label = label,
    onClick = onClick,
    value = listOfNotNull(value, "\u2713".takeIf { selected }).joinToString("  ").ifBlank { null },
    modifier = if (requester != null) Modifier.focusRequester(requester) else Modifier,
)

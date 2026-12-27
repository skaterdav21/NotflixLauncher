package com.nuvio.tv.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.components.skinPanel
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.launch

/**
 * A phone's menu that slides up from the bottom, in the theme's panel; dragging it down, a tap beside it or Back closes
 * it. [content] gets a `close` that slides it away and then does what was chosen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.(close: (then: () -> Unit) -> Unit) -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val barShown = rememberStatusBarShown()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = Color.Transparent,
        contentColor = NuvioTheme.colors.TextPrimary, // Also decides the clock's colour: light on a dark page
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0) }, // The panel itself goes down behind the phone's own bar
    ) {
        KeepStatusBar(barShown)
        Column(
            Modifier
                .fillMaxWidth()
                .mobileSemanticTap() // A window of its own: the page's doesn't reach it
                .skinPanel(RoundedCornerShape(topStart = NuvioTheme.radii.xl, topEnd = NuvioTheme.radii.xl), border = null)
                .navigationBarsPadding()
                .padding(bottom = NuvioTheme.spacing.sm)
        ) {
            Box(
                Modifier.align(Alignment.CenterHorizontally).padding(vertical = NuvioTheme.spacing.md).size(width = 36.dp, height = 4.dp)
                    .background(NuvioTheme.colors.TextTertiary, RoundedCornerShape(NuvioTheme.radii.full))
            )
            Column(Modifier.verticalScroll(rememberScrollState())) {
                content { then -> scope.launch { state.hide() }.invokeOnCompletion { onDismiss(); then() } }
            }
        }
    }
}

/** A row of a [MobileSheet]: [icon], then [label], with [above] over it when the row has a name of its own. */
@Composable
internal fun MobileSheetRow(label: String, selected: Boolean = false, above: String? = null, onClick: () -> Unit, icon: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .selectable(selected = selected, role = Role.Button, onClick = onClick)
            .padding(horizontal = NuvioTheme.spacing.xl, vertical = NuvioTheme.spacing.sm),
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { icon() }
        Column {
            if (above != null) Text(above, style = MaterialTheme.typography.titleMedium, color = NuvioTheme.colors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                label, style = if (above == null) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall,
                color = if (selected) NuvioTheme.colors.Secondary else if (above == null) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

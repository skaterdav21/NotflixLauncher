package com.nuvio.tv.ui.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.components.GlassFill
import com.nuvio.tv.ui.components.GlassBackdropLayer
import com.nuvio.tv.ui.components.GlassRimColor
import com.nuvio.tv.ui.components.rememberGlassBackdrop
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.screens.player.AddonFilterChips
import com.nuvio.tv.ui.screens.player.StreamItem
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * The sources for a title, listed without leaving the poster.
 *
 * This is the source screen's content in a dialog: the same addon filter across the top and the
 * same source rows below, badges and all, so what is picked to save is decided from the same
 * information as picking something to play. Nothing here fetches again when the filter changes —
 * every addon's answer is kept and the filter only narrows it.
 */
@Composable
internal fun SourcePickerDialog(
    state: SourcePickerState,
    onDismiss: () -> Unit,
    onSelectAddon: (String?) -> Unit,
    onPick: (Stream) -> Unit,
    showFileSizeBadges: Boolean = true,
    showAddonLogo: Boolean = true
) {
    val backdrop = rememberGlassBackdrop()
    val firstSourceFocus = remember { FocusRequester() }
    // Focus goes to the first source once, when the list arrives. Moving across the addon chips
    // keeps focus on the chips; the list just narrows.
    LaunchedEffect(state.loading, state.error) {
        if (!state.loading && state.error == null && state.streams.isNotEmpty()) {
            runCatching { firstSourceFocus.requestFocus() }
        }
    }
    NuvioDialog(
        onDismiss = onDismiss,
        title = state.title,
        subtitle = when {
            state.loading -> stringResource(R.string.source_picker_loading)
            state.error != null -> state.error
            state.streams.isEmpty() -> stringResource(R.string.source_picker_empty)
            else -> stringResource(R.string.source_picker_subtitle)
        },
        // Wide enough that a source row's file name, badges and addon logo don't wrap into a
        // column, but leaves the poster visible behind it.
        width = 640.dp,
        // Without this Android caps the window at its own narrow default and ignores the width.
        usePlatformDefaultWidth = false,
        containerBrush = GlassFill,
        containerBorderColor = GlassRimColor,
        backgroundContent = { GlassBackdropLayer(backdrop) }
    ) {
        if (state.addons.size > 1) {
            AddonFilterChips(
                addons = state.addons,
                selectedAddon = state.selectedAddon,
                onAddonSelected = onSelectAddon
            )
        }

        if (!state.loading && state.error == null) {
            // Capped rather than fixed: a title with two sources gets a short dialog, and a long
            // list scrolls inside the same box instead of running off the screen.
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp),
                // Inset so the focus outline of the first and last card isn't cut off at the edges.
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)
            ) {
                items(state.streams.size) { index ->
                    val stream = state.streams[index]
                    StreamItem(
                        stream = stream,
                        focusRequester = if (index == 0) firstSourceFocus else null,
                        requestInitialFocus = index == 0,
                        showFileSizeBadges = showFileSizeBadges,
                        showAddonLogo = showAddonLogo,
                        onClick = { onPick(stream) }
                    )
                }
            }
        }
    }
}

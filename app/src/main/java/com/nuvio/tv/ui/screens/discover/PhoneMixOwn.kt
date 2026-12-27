package com.nuvio.tv.ui.screens.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.DiscoverPick
import com.nuvio.tv.mobile.discoverEdge
import com.nuvio.tv.ui.components.MenuButton
import com.nuvio.tv.ui.components.NuvioActionButton
import com.nuvio.tv.ui.components.NuvioChoice
import com.nuvio.tv.ui.components.NuvioChoiceMenu
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.components.NuvioPageTop
import com.nuvio.tv.ui.components.pageBackground
import com.nuvio.tv.ui.components.skinCard
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.youtube.tabStripEdgeFade

/**
 * Create Your Own Channel on an upright phone: one row for each choice, showing what is chosen and opening the rest as a
 * menu, then the button, and the shows that would go in. A TV has room for all the choices at once.
 */
@Composable
internal fun PhoneMixOwn(
    lines: List<OwnLine>,
    picks: List<DiscoverPick>,
    note: String?,
    canCreate: Boolean,
    onChoose: (OwnLine, String) -> Unit,
    onCreate: () -> Unit,
    /** Null while nothing is chosen yet. */
    onStartOver: (() -> Unit)?,
) {
    val edge = Modifier.padding(horizontal = discoverEdge())
    Column(Modifier.fillMaxSize().pageBackground().verticalScroll(rememberScrollState()).padding(vertical = NuvioTheme.spacing.lg)) {
        NuvioPageTop(stringResource(R.string.discover_premix_own), edge)
        Spacer(Modifier.height(NuvioTheme.spacing.xl))
        Column(edge, verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) { lines.forEach { ChoiceRow(it) { code -> onChoose(it, code) } } }
        Spacer(Modifier.height(NuvioTheme.spacing.xl))
        FlowRow(edge, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
            NuvioActionButton(stringResource(R.string.discover_premix_mix_it), onCreate, icon = Icons.Default.Shuffle, primary = true, enabled = canCreate)
            if (onStartOver != null) NuvioActionButton(stringResource(R.string.discover_premix_start_over), onStartOver, icon = Icons.Default.Replay)
        }
        if (note != null) Text(note, edge.padding(top = NuvioTheme.spacing.xl), style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
        val strip = rememberLazyListState()
        LaunchedEffect(picks.map { it.key }) { strip.scrollToItem(0) }
        LazyRow(
            state = strip,
            modifier = Modifier.padding(top = NuvioTheme.spacing.md).height(POSTER_HEIGHT).tabStripEdgeFade(strip),
            contentPadding = PaddingValues(horizontal = discoverEdge()),
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
        ) {
            items(picks, key = { it.key }) { pick ->
                AsyncImage(
                    model = pick.poster, contentDescription = pick.name, contentScale = ContentScale.Crop,
                    modifier = Modifier.height(POSTER_HEIGHT).aspectRatio(2f / 3f).skinCard(RoundedCornerShape(NuvioTheme.radii.md), NuvioTheme.colors.BackgroundCard)
                )
            }
        }
    }
}

@Composable
private fun ChoiceRow(line: OwnLine, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = stringResource(line.label)
    val choices = line.options.map { (code, name) -> NuvioChoice(code, stringResource(name)) }
    MenuButton({ open = true }, field = true) { place, press -> NuvioMenuRow(label, press, place, value = choices.firstOrNull { it.value == line.chosen }?.label) }
    if (open) NuvioChoiceMenu(label, choices, line.chosen, onPick = { open = false; onPick(it) }, onDismiss = { open = false })
}

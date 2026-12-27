package com.nuvio.tv.ui.screens.discover

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.core.discover.DiscoverWatch
import com.nuvio.tv.ui.components.NuvioTab

/** The kinds of title the page can show, as the page's main tabs. None is lit while another page is showing ([on] false). */
@Composable
internal fun DiscoverKindTabs(
    watch: DiscoverWatch,
    regional: Boolean,
    countryOn: Boolean,
    on: Boolean,
    tab: (String) -> Modifier,
    onWatch: (DiscoverWatch) -> Unit,
    onCountry: () -> Unit
) {
    DiscoverWatch.entries.forEach { kind ->
        NuvioTab(stringResource(kind.labelRes), on && !countryOn && kind == watch, { onWatch(kind) }, tab(kind.code))
    }
    if (regional) NuvioTab(stringResource(R.string.discover_regional), on && countryOn, onCountry, tab("regional"))
}

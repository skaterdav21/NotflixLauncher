package com.nuvio.tv.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.HomeCardSizeEntryPoint
import com.nuvio.tv.ui.components.CardPage
import com.nuvio.tv.ui.components.OwnCards
import com.nuvio.tv.ui.components.PageCardChoices
import com.nuvio.tv.ui.theme.NuvioTheme
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.launch

/** Settings › Layout › Poster Card: a page picked here can have its own card width and corners instead of Home's. */
@Composable
internal fun PageCardSettings(widths: List<PresetOption>, radii: List<PresetOption>) {
    val context = LocalContext.current
    val layout = remember(context) {
        EntryPointAccessors.fromApplication(context.applicationContext, HomeCardSizeEntryPoint::class.java).layoutPreferences()
    }
    val saved by layout.pageCards.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    var picked by rememberSaveable { mutableStateOf(CardPage.DISCOVER.name) }
    val page = CardPage.valueOf(picked)
    val own = remember(saved, page) { PageCardChoices.decode(saved)[page] ?: OwnCards() }
    fun save(next: OwnCards) { scope.launch { layout.editPageCards { PageCardChoices.with(it, page, next) } } }
    val sameAsHome = PresetOption(stringResource(R.string.page_cards_same), SAME_AS_HOME)

    Text(
        text = stringResource(R.string.page_cards_desc),
        style = MaterialTheme.typography.bodySmall,
        color = NuvioTheme.colors.TextSecondary
    )
    OptionRow(
        title = stringResource(R.string.page_cards_page),
        selectedValue = page.ordinal,
        options = CardPage.entries.map { PresetOption(pageName(it), it.ordinal) },
        onSelected = { picked = CardPage.entries[it].name }
    )
    if (page.sized) OptionRow(
        title = stringResource(R.string.layout_card_width),
        selectedValue = own.width ?: SAME_AS_HOME,
        options = listOf(sameAsHome) + widths,
        onSelected = { width -> save(own.copy(width = width.takeIf { it != SAME_AS_HOME })) }
    )
    OptionRow(
        title = stringResource(R.string.layout_card_radius),
        selectedValue = own.radius ?: SAME_AS_HOME,
        options = listOf(sameAsHome) + radii,
        onSelected = { radius -> save(own.copy(radius = radius.takeIf { it != SAME_AS_HOME })) }
    )
}

@Composable
private fun pageName(page: CardPage): String = when (page) {
    CardPage.DISCOVER -> stringResource(R.string.nav_discover)
    CardPage.SEARCH -> stringResource(R.string.nav_search)
    CardPage.LIBRARY -> stringResource(R.string.nav_library)
    CardPage.LIVE_TV -> stringResource(R.string.iptv_settings_live_tv)
    CardPage.SPORTS -> stringResource(R.string.iptv_settings_sports)
    CardPage.CALENDAR -> stringResource(R.string.nav_calendar)
    CardPage.ON_DEMAND -> stringResource(R.string.iptv_settings_on_demand)
    CardPage.RECORDINGS -> stringResource(R.string.iptv_settings_recordings)
    CardPage.DOWNLOADS -> stringResource(R.string.iptv_od_downloads)
    CardPage.NUTUBE -> com.nuvio.tv.NUTUBE_LABEL
    CardPage.MUSIC -> stringResource(R.string.music_nav_label)
}

private const val SAME_AS_HOME = -1

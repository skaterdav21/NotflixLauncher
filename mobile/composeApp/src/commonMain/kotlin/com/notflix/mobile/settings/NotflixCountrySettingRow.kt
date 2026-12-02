package com.notflix.mobile.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.home.NotflixCountryPreference
import com.notflix.mobile.home.localizedCountryName
import com.nuvio.app.features.settings.SettingsNavigationRow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.extras_country_auto
import nuvio.composeapp.generated.resources.extras_country_subtitle
import nuvio.composeapp.generated.resources.extras_country_title
import org.jetbrains.compose.resources.stringResource

/**
 * Country/region selector for international Top 10 rows ("Automatic" + localized country list).
 */
@Composable
internal fun NotflixCountrySettingRow() {
    val selected by NotflixCountryPreference.selectedCountry.collectAsStateWithLifecycle()
    val deviceLocale = androidx.compose.ui.text.intl.Locale.current
    val localeTag = deviceLocale.toLanguageTag()
    val autoCode = remember(deviceLocale) { NotflixCountryPreference.resolveAutoCountry(deviceLocale.region) }
    val autoCountryName = remember(autoCode, localeTag) { localizedCountryName(autoCode, localeTag) }
    val autoLabel = stringResource(Res.string.extras_country_auto, autoCountryName)

    val options = remember(localeTag) {
        val sorted = NotflixCountryPreference.SUPPORTED_COUNTRIES
            .map { code -> code to localizedCountryName(code, localeTag) }
            .sortedBy { it.second.lowercase() }
            .map { it.first }
        listOf(NotflixCountryPreference.AUTO) + sorted
    }
    val currentLabel = if (selected.isEmpty()) autoLabel else remember(selected, localeTag) {
        localizedCountryName(selected, localeTag)
    }

    var selecting by rememberSaveable { mutableStateOf(false) }
    SettingsNavigationRow(
        title = stringResource(Res.string.extras_country_title),
        description = "$currentLabel · ${stringResource(Res.string.extras_country_subtitle)}",
        isTablet = false,
        onClick = { selecting = true },
    )
    if (selecting) {
        com.notflix.mobile.shell.NotflixChoiceScreen(
            title = stringResource(Res.string.extras_country_title),
            options = options,
            selected = selected,
            label = { code -> if (code.isEmpty()) autoLabel else localizedCountryName(code, localeTag) },
            onSelect = { code -> NotflixCountryPreference.select(code) },
            onBack = { selecting = false },
        )
    }
}

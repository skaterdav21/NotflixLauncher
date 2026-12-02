package com.notflix.mobile.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.appearance.NotflixColors
import com.notflix.mobile.shell.NotflixFullScreen
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.settings.SettingsSwitchRow
import com.nuvio.app.features.profiles.ProfileRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_tv_wikipedia_changes
import nuvio.composeapp.generated.resources.notflix_tv_wikipedia_credit
import nuvio.composeapp.generated.resources.notflix_tv_wikipedia_enabled
import nuvio.composeapp.generated.resources.notflix_tv_wikipedia_english
import nuvio.composeapp.generated.resources.notflix_tv_wikipedia_fetched
import nuvio.composeapp.generated.resources.notflix_tv_wikipedia_help
import nuvio.composeapp.generated.resources.notflix_tv_wikipedia_revision
import nuvio.composeapp.generated.resources.notflix_tv_wikipedia_section
import nuvio.composeapp.generated.resources.notflix_tv_wikipedia_source
import nuvio.composeapp.generated.resources.notflix_tv_wikipedia_spanish
import nuvio.composeapp.generated.resources.notflix_tv_wikipedia_title
import org.jetbrains.compose.resources.stringResource

/** The TV's «Wikipedia extract» switch; it only appears in the build that can read Wikipedia. */
@Composable
internal fun NotflixWikipediaSettingRow(isTablet: Boolean) {
    if (!NotflixWikipediaHtml.available) return
    val revision by NotflixWikipedia.revision.collectAsStateWithLifecycle()
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val enabled = remember(revision, profile) { NotflixWikipedia.enabled() }
    SettingsSwitchRow(
        title = stringResource(Res.string.notflix_tv_wikipedia_enabled),
        description = stringResource(Res.string.notflix_tv_wikipedia_help),
        checked = enabled,
        isTablet = isTablet,
        onCheckedChange = { NotflixWikipedia.setEnabled(it) },
    )
}

/**
 * The TV's `NotflixWikipediaBlock`: plain attributed text (no HTML or active links). «Source and
 * attribution» opens its own screen (promoter's rule: screens, not pop-ups).
 */
@Composable
internal fun NotflixWikipediaBlock(meta: MetaDetails, horizontalPadding: androidx.compose.ui.unit.Dp) {
    val revision by NotflixWikipedia.revision.collectAsStateWithLifecycle()
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val profileId = ProfileRepository.activeProfileId
    val identity = remember(meta.id, meta.type) { WikipediaIdentity.resolve(meta.id, null, meta.type.lowercase().let { if (it == "tv") "series" else it }) }
    val extract by produceState<WikipediaExtract?>(null, identity, revision, profile) {
        value = null
        // Parsing and cache serialization stay off the UI thread; withContext preserves cancellation.
        value = identity?.let { withContext(Dispatchers.Default) { NotflixWikipedia.find(it, profileId) } }
    }
    val shown = extract?.takeIf { identity != null && it.validFor(identity) } ?: return
    var showSource by rememberSaveable(shown.imdbId, shown.revisionId) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = horizontalPadding, vertical = 12.dp).testTag("notflix-wikipedia"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(Res.string.notflix_tv_wikipedia_title), color = NotflixColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Text(
            stringResource(if (shown.language == "en") Res.string.notflix_tv_wikipedia_english else Res.string.notflix_tv_wikipedia_spanish),
            color = NotflixColors.Secondary, fontSize = 11.sp,
        )
        shown.paragraphs.forEach { paragraph ->
            Text(paragraph, color = NotflixColors.Text, fontSize = 13.sp, lineHeight = 18.sp)
        }
        Text(stringResource(Res.string.notflix_tv_wikipedia_credit), color = NotflixColors.Secondary, fontSize = 11.sp)
        Text(
            stringResource(Res.string.notflix_tv_wikipedia_source),
            color = NotflixColors.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable(role = Role.Button) { showSource = true }.padding(vertical = 6.dp)
                .testTag("notflix-wikipedia-source"),
        )
    }
    if (showSource) {
        val date = remember(shown.fetchedAtEpochMs) { isoDateUtc(shown.fetchedAtEpochMs) }
        NotflixFullScreen(title = stringResource(Res.string.notflix_tv_wikipedia_source), onBack = { showSource = false }) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp).testTag("notflix-wikipedia-attribution"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                listOf(
                    stringResource(Res.string.notflix_tv_wikipedia_credit),
                    shown.articleTitle,
                    stringResource(Res.string.notflix_tv_wikipedia_section, shown.section),
                    shown.articleUrl,
                    stringResource(Res.string.notflix_tv_wikipedia_revision, shown.revisionId.toString()),
                    shown.revisionUrl(),
                    stringResource(Res.string.notflix_tv_wikipedia_fetched, date),
                    "CC BY-SA 4.0",
                    NotflixWikipediaPolicy.LICENSE_URL,
                    stringResource(Res.string.notflix_tv_wikipedia_changes),
                ).forEach { Text(it, color = NotflixColors.Text, fontSize = 14.sp, lineHeight = 20.sp) }
            }
        }
    }
}

/** yyyy-MM-dd of an instant in UTC (the TV shows the retrieval date in UTC). */
internal fun isoDateUtc(epochMs: Long): String {
    // Civil date from days since 1970 (Howard Hinnant's algorithm).
    val z = epochMs.floorDiv(86_400_000L) + 719_468
    val era = z.floorDiv(146_097)
    val doe = z - era * 146_097
    val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val d = doy - (153 * mp + 2) / 5 + 1
    val m = if (mp < 10) mp + 3 else mp - 9
    val y = yoe + era * 400 + if (m <= 2) 1 else 0
    return "${y.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
}

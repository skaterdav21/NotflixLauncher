package com.notflix.mobile.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.streams.AUDIO_LANGUAGES
import com.notflix.mobile.streams.NotflixStreamPriorityRepository
import com.notflix.mobile.streams.StreamAutoPlayPriority
import com.notflix.mobile.streams.StreamAutoPlayPriorityConfig
import com.notflix.mobile.streams.StreamAutoPlayQuality
import com.notflix.mobile.shell.NotflixFullScreen
import com.notflix.mobile.shell.NotflixEditorDraft
import com.notflix.mobile.shell.NotflixOpenScreens
import com.nuvio.app.features.profiles.ProfileRepository
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_any_addon_order
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_audio_languages_any
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_audio_languages_desc
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_audio_languages_title
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_cached_only_desc
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_cached_only_title
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_down
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_list_count
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_list_empty
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_list_title
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_priority_desc
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_priority_language
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_priority_quality
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_priority_title
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_quality_1080
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_quality_2160
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_quality_other
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_remove
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_section_addons
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_section_qualities
import nuvio.composeapp.generated.resources.notflix_autoplay_priority_up
import org.jetbrains.compose.resources.stringResource

/**
 * Editor of the direct-Play priority list: ordered add-ons, ordered qualities, ordered audio
 * languages, cached-only and which axis is the outer order. Saves under the TV's keys.
 */
@Composable
internal fun NotflixPriorityDialog(addonNames: List<String>, onDismiss: () -> Unit) {
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val draft = remember(profile) {
        NotflixOpenScreens.priorityDraft?.takeIf { it.isCurrent() } ?: NotflixEditorDraft(
            NotflixStreamPriorityRepository.config().let {
                // A new list starts with the three qualities, best first.
                if (it.qualities.isEmpty() && it.addons.isEmpty()) it.copy(qualities = StreamAutoPlayPriorityConfig.DEFAULT_QUALITIES) else it
            },
        ).also { NotflixOpenScreens.priorityDraft = it }
    }
    var working by draft::working
    val qualityLabels = mapOf(
        StreamAutoPlayQuality.UHD_2160 to stringResource(Res.string.notflix_autoplay_priority_quality_2160),
        StreamAutoPlayQuality.FHD_1080 to stringResource(Res.string.notflix_autoplay_priority_quality_1080),
        StreamAutoPlayQuality.OTHER to stringResource(Res.string.notflix_autoplay_priority_quality_other),
    )
    val languageNames = remember { AUDIO_LANGUAGES.associate { it.code to it.nativeName } }

    // A screen of its own; going back saves, like the TV's side panel. Opening and leaving changes nothing.
    NotflixFullScreen(
        title = stringResource(Res.string.notflix_autoplay_priority_list_title),
        onBack = {
            if (draft.isCurrent() && working != draft.initial) NotflixStreamPriorityRepository.save(working, draft.profileId)
            if (NotflixOpenScreens.priorityDraft === draft) NotflixOpenScreens.priorityDraft = null
            onDismiss()
        },
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OrderedPicker(
                title = stringResource(Res.string.notflix_autoplay_priority_section_addons),
                hint = stringResource(Res.string.notflix_autoplay_priority_any_addon_order),
                all = (addonNames + working.addons).distinct(),
                selected = working.addons,
                label = { it },
                onChange = { working = working.copy(addons = it) },
            )
            OrderedPicker(
                title = stringResource(Res.string.notflix_autoplay_priority_section_qualities),
                hint = null,
                all = StreamAutoPlayPriorityConfig.DEFAULT_QUALITIES,
                selected = working.qualities,
                label = { qualityLabels.getValue(it) },
                onChange = { working = working.copy(qualities = it) },
            )
            OrderedPicker(
                title = stringResource(Res.string.notflix_autoplay_priority_audio_languages_title),
                hint = stringResource(Res.string.notflix_autoplay_priority_audio_languages_any),
                description = stringResource(Res.string.notflix_autoplay_priority_audio_languages_desc),
                all = AUDIO_LANGUAGES.map { it.code },
                selected = working.audioLanguages,
                label = { languageNames[it] ?: it },
                onChange = { working = working.copy(audioLanguages = it) },
                verticalChoices = true,
            )
            if (working.audioLanguages.size > 1) {
                Column {
                    Text(
                        stringResource(Res.string.notflix_autoplay_priority_priority_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        stringResource(Res.string.notflix_autoplay_priority_priority_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                        listOf(
                            StreamAutoPlayPriority.CALIDAD to stringResource(Res.string.notflix_autoplay_priority_priority_quality),
                            StreamAutoPlayPriority.IDIOMA to stringResource(Res.string.notflix_autoplay_priority_priority_language),
                        ).forEach { (value, text) ->
                            FilterChip(
                                selected = working.priority == value,
                                onClick = { working = working.copy(priority = value) },
                                label = { Text(text) },
                            )
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(Res.string.notflix_autoplay_priority_cached_only_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        stringResource(Res.string.notflix_autoplay_priority_cached_only_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = working.cachedOnly, onCheckedChange = { working = working.copy(cachedOnly = it) })
            }
        }
    }
}

/** The chosen items in their order (with ↑ ↓ ✕) and the rest as chips that add one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> OrderedPicker(
    title: String,
    hint: String?,
    all: List<T>,
    selected: List<T>,
    label: (T) -> String,
    onChange: (List<T>) -> Unit,
    description: String? = null,
    max: Int = Int.MAX_VALUE,
    verticalChoices: Boolean = false,
) {
    val up = stringResource(Res.string.notflix_autoplay_priority_up)
    val down = stringResource(Res.string.notflix_autoplay_priority_down)
    val remove = stringResource(Res.string.notflix_autoplay_priority_remove)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        if (description != null) {
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selected.isEmpty() && hint != null) {
            Text(hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        selected.forEachIndexed { index, item ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("${index + 1}. ${label(item)}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                TextButton(
                    enabled = index > 0,
                    modifier = Modifier.semantics { contentDescription = up },
                    onClick = { onChange(selected.toMutableList().also { it.add(index - 1, it.removeAt(index)) }) },
                ) { Text("↑") }
                TextButton(
                    enabled = index < selected.lastIndex,
                    modifier = Modifier.semantics { contentDescription = down },
                    onClick = { onChange(selected.toMutableList().also { it.add(index + 1, it.removeAt(index)) }) },
                ) { Text("↓") }
                TextButton(
                    modifier = Modifier.semantics { contentDescription = remove },
                    onClick = { onChange(selected - item) },
                ) { Text("✕") }
            }
        }
        if (verticalChoices) {
            var showChoices by rememberSaveable { mutableStateOf(false) }
            val remaining = all.filter { it !in selected }
            if (remaining.isNotEmpty()) {
                TextButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = selected.size < max,
                    onClick = { showChoices = true },
                ) { Text("+ $title", Modifier.fillMaxWidth()) }
            }
            if (showChoices) {
                com.notflix.mobile.shell.NotflixChoiceScreen(
                    title = title,
                    options = remaining,
                    selected = null,
                    label = { label(it) },
                    onSelect = { onChange(selected + it) },
                    onBack = { showChoices = false },
                )
            }
        } else FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            all.filter { it !in selected }.forEach { item ->
                FilterChip(
                    selected = false,
                    enabled = selected.size < max,
                    onClick = { onChange(selected + item) },
                    label = { Text(label(item)) },
                )
            }
        }
    }
}

/** The row under the mode picker: how many rules the saved list expands to. */
@Composable
internal fun NotflixPriorityRow(isTablet: Boolean, onClick: () -> Unit) {
    val revision by NotflixStreamPriorityRepository.revision.collectAsStateWithLifecycle()
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val count = remember(revision, profile) { NotflixStreamPriorityRepository.rules().size }
    com.nuvio.app.features.settings.SettingsNavigationRow(
        title = stringResource(Res.string.notflix_autoplay_priority_list_title),
        description = if (count == 0) {
            stringResource(Res.string.notflix_autoplay_priority_list_empty)
        } else {
            stringResource(Res.string.notflix_autoplay_priority_list_count, count)
        },
        isTablet = isTablet,
        onClick = onClick,
    )
}

@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import android.content.Context
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.tv.material3.ExperimentalTvMaterial3Api
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.DebridStreamPreferences
import com.nuvio.tv.domain.model.DebridStreamSortCriterion
import com.nuvio.tv.domain.model.DebridStreamSortDirection
import com.nuvio.tv.domain.model.DebridStreamSortKey

@Composable
internal fun streamMaxResultsLabel(value: Int): String {
    return if (value <= 0) {
        stringResource(R.string.debrid_stream_max_results_all)
    } else {
        stringResource(R.string.debrid_stream_max_results_count, value)
    }
}

@Composable
internal fun sortProfileLabel(value: DebridSortProfile): String {
    return when (value) {
        DebridSortProfile.ORIGINAL -> stringResource(R.string.debrid_stream_sort_original)
        DebridSortProfile.BEST_QUALITY -> stringResource(R.string.debrid_stream_sort_best_quality)
        DebridSortProfile.LARGEST -> stringResource(R.string.debrid_stream_sort_largest)
        DebridSortProfile.SMALLEST -> stringResource(R.string.debrid_stream_sort_smallest)
        DebridSortProfile.AUDIO -> stringResource(R.string.debrid_stream_sort_best_audio)
        DebridSortProfile.LANGUAGE -> stringResource(R.string.debrid_stream_sort_language)
    }
}

internal fun LazyListScope.debridRuleRows(
    preferences: DebridStreamPreferences,
    context: Context,
    row: LazyListScope.(DebridStreamPicker, String, String?, String) -> Unit
) {
    row(
        DebridStreamPicker.PREFERRED_RESOLUTIONS,
        context.getString(R.string.debrid_picker_preferred_resolutions_title),
        context.getString(R.string.debrid_picker_preferred_resolutions_subtitle),
        selectionCountLabel(preferences.preferredResolutions, context)
    )
    row(
        DebridStreamPicker.REQUIRED_RESOLUTIONS,
        context.getString(R.string.debrid_picker_required_resolutions_title),
        context.getString(R.string.debrid_picker_required_resolutions_subtitle),
        selectionCountLabel(preferences.requiredResolutions, context)
    )
    row(
        DebridStreamPicker.EXCLUDED_RESOLUTIONS,
        context.getString(R.string.debrid_picker_excluded_resolutions_title),
        context.getString(R.string.debrid_picker_excluded_resolutions_subtitle),
        selectionCountLabel(preferences.excludedResolutions, context)
    )
    row(
        DebridStreamPicker.PREFERRED_QUALITIES,
        context.getString(R.string.debrid_picker_preferred_qualities_title),
        context.getString(R.string.debrid_picker_preferred_qualities_subtitle),
        selectionCountLabel(preferences.preferredQualities, context)
    )
    row(
        DebridStreamPicker.REQUIRED_QUALITIES,
        context.getString(R.string.debrid_picker_required_qualities_title),
        context.getString(R.string.debrid_picker_required_qualities_subtitle),
        selectionCountLabel(preferences.requiredQualities, context)
    )
    row(
        DebridStreamPicker.EXCLUDED_QUALITIES,
        context.getString(R.string.debrid_picker_excluded_qualities_title),
        context.getString(R.string.debrid_picker_excluded_qualities_subtitle),
        selectionCountLabel(preferences.excludedQualities, context)
    )
    row(
        DebridStreamPicker.PREFERRED_VISUAL_TAGS,
        context.getString(R.string.debrid_picker_preferred_visual_tags_title),
        context.getString(R.string.debrid_picker_preferred_visual_tags_subtitle),
        selectionCountLabel(preferences.preferredVisualTags, context)
    )
    row(
        DebridStreamPicker.REQUIRED_VISUAL_TAGS,
        context.getString(R.string.debrid_picker_required_visual_tags_title),
        context.getString(R.string.debrid_picker_required_visual_tags_subtitle),
        selectionCountLabel(preferences.requiredVisualTags, context)
    )
    row(
        DebridStreamPicker.EXCLUDED_VISUAL_TAGS,
        context.getString(R.string.debrid_picker_excluded_visual_tags_title),
        context.getString(R.string.debrid_picker_excluded_visual_tags_subtitle),
        selectionCountLabel(preferences.excludedVisualTags, context)
    )
    row(
        DebridStreamPicker.PREFERRED_AUDIO_TAGS,
        context.getString(R.string.debrid_picker_preferred_audio_tags_title),
        context.getString(R.string.debrid_picker_preferred_audio_tags_subtitle),
        selectionCountLabel(preferences.preferredAudioTags, context)
    )
    row(
        DebridStreamPicker.REQUIRED_AUDIO_TAGS,
        context.getString(R.string.debrid_picker_required_audio_tags_title),
        context.getString(R.string.debrid_picker_required_audio_tags_subtitle),
        selectionCountLabel(preferences.requiredAudioTags, context)
    )
    row(
        DebridStreamPicker.EXCLUDED_AUDIO_TAGS,
        context.getString(R.string.debrid_picker_excluded_audio_tags_title),
        context.getString(R.string.debrid_picker_excluded_audio_tags_subtitle),
        selectionCountLabel(preferences.excludedAudioTags, context)
    )
    row(
        DebridStreamPicker.PREFERRED_AUDIO_CHANNELS,
        context.getString(R.string.debrid_picker_preferred_audio_channels_title),
        context.getString(R.string.debrid_picker_preferred_audio_channels_subtitle),
        selectionCountLabel(preferences.preferredAudioChannels, context)
    )
    row(
        DebridStreamPicker.REQUIRED_AUDIO_CHANNELS,
        context.getString(R.string.debrid_picker_required_audio_channels_title),
        context.getString(R.string.debrid_picker_required_audio_channels_subtitle),
        selectionCountLabel(preferences.requiredAudioChannels, context)
    )
    row(
        DebridStreamPicker.EXCLUDED_AUDIO_CHANNELS,
        context.getString(R.string.debrid_picker_excluded_audio_channels_title),
        context.getString(R.string.debrid_picker_excluded_audio_channels_subtitle),
        selectionCountLabel(preferences.excludedAudioChannels, context)
    )
    row(
        DebridStreamPicker.PREFERRED_ENCODES,
        context.getString(R.string.debrid_picker_preferred_encodes_title),
        context.getString(R.string.debrid_picker_preferred_encodes_subtitle),
        selectionCountLabel(preferences.preferredEncodes, context)
    )
    row(
        DebridStreamPicker.REQUIRED_ENCODES,
        context.getString(R.string.debrid_picker_required_encodes_title),
        context.getString(R.string.debrid_picker_required_encodes_subtitle),
        selectionCountLabel(preferences.requiredEncodes, context)
    )
    row(
        DebridStreamPicker.EXCLUDED_ENCODES,
        context.getString(R.string.debrid_picker_excluded_encodes_title),
        context.getString(R.string.debrid_picker_excluded_encodes_subtitle),
        selectionCountLabel(preferences.excludedEncodes, context)
    )
    row(
        DebridStreamPicker.PREFERRED_LANGUAGES,
        context.getString(R.string.debrid_picker_preferred_languages_title),
        context.getString(R.string.debrid_picker_preferred_languages_subtitle),
        selectionCountLabel(preferences.preferredLanguages, context)
    )
    row(
        DebridStreamPicker.REQUIRED_LANGUAGES,
        context.getString(R.string.debrid_picker_required_languages_title),
        context.getString(R.string.debrid_picker_required_languages_subtitle),
        selectionCountLabel(preferences.requiredLanguages, context)
    )
    row(
        DebridStreamPicker.EXCLUDED_LANGUAGES,
        context.getString(R.string.debrid_picker_excluded_languages_title),
        context.getString(R.string.debrid_picker_excluded_languages_subtitle),
        selectionCountLabel(preferences.excludedLanguages, context)
    )
    row(
        DebridStreamPicker.REQUIRED_RELEASE_GROUPS,
        context.getString(R.string.debrid_picker_required_release_groups_title),
        context.getString(R.string.debrid_picker_required_release_groups_subtitle),
        selectionCountLabel(preferences.requiredReleaseGroups, context)
    )
    row(
        DebridStreamPicker.EXCLUDED_RELEASE_GROUPS,
        context.getString(R.string.debrid_picker_excluded_release_groups_title),
        context.getString(R.string.debrid_picker_excluded_release_groups_subtitle),
        selectionCountLabel(preferences.excludedReleaseGroups, context)
    )
}

internal fun selectionCountLabel(values: List<*>, context: Context): String {
    return if (values.isEmpty()) {
        context.getString(R.string.debrid_selection_count_any)
    } else {
        context.resources.getQuantityString(
            R.plurals.debrid_selection_count_value,
            values.size,
            values.size
        )
    }
}

internal fun sizeRangeLabel(preferences: DebridStreamPreferences, context: Context): String {
    return sizeRangeLabel(preferences.sizeMinGb, preferences.sizeMaxGb, context)
}

internal fun sizeRangeLabel(minGb: Int, maxGb: Int, context: Context): String {
    return when {
        minGb <= 0 && maxGb <= 0 -> context.getString(R.string.debrid_size_range_any)
        minGb <= 0 -> context.getString(R.string.debrid_size_range_up_to, maxGb)
        maxGb <= 0 -> context.getString(R.string.debrid_size_range_min_plus, minGb)
        else -> context.getString(R.string.debrid_size_range_min_max, minGb, maxGb)
    }
}

internal fun sortProfileFor(criteria: List<DebridStreamSortCriterion>): DebridSortProfile {
    val normalized = criteria.map { it.key to it.direction }
    val bestQuality = DebridStreamSortCriterion.defaultOrder.map { it.key to it.direction }
    val legacyQuality = listOf(
        DebridStreamSortKey.RESOLUTION to DebridStreamSortDirection.DESC,
        DebridStreamSortKey.QUALITY to DebridStreamSortDirection.DESC,
        DebridStreamSortKey.SIZE to DebridStreamSortDirection.DESC
    )
    return when {
        normalized.isEmpty() -> DebridSortProfile.ORIGINAL
        normalized == bestQuality || normalized == legacyQuality -> DebridSortProfile.BEST_QUALITY
        normalized == listOf(DebridStreamSortKey.SIZE to DebridStreamSortDirection.DESC) -> DebridSortProfile.LARGEST
        normalized == listOf(DebridStreamSortKey.SIZE to DebridStreamSortDirection.ASC) -> DebridSortProfile.SMALLEST
        normalized.take(2) == listOf(
            DebridStreamSortKey.AUDIO_TAG to DebridStreamSortDirection.DESC,
            DebridStreamSortKey.AUDIO_CHANNEL to DebridStreamSortDirection.DESC
        ) -> DebridSortProfile.AUDIO
        normalized.firstOrNull() == DebridStreamSortKey.LANGUAGE to DebridStreamSortDirection.DESC -> DebridSortProfile.LANGUAGE
        else -> DebridSortProfile.BEST_QUALITY
    }
}

@Composable
internal fun sortProfileLabel(criteria: List<DebridStreamSortCriterion>): String {
    return sortProfileLabel(sortProfileFor(criteria))
}

internal fun sortCriteriaForProfile(profile: DebridSortProfile): List<DebridStreamSortCriterion> {
    return when (profile) {
        DebridSortProfile.ORIGINAL -> DebridStreamSortCriterion.originalOrder
        DebridSortProfile.BEST_QUALITY -> DebridStreamSortCriterion.defaultOrder
        DebridSortProfile.LARGEST -> listOf(DebridStreamSortCriterion(DebridStreamSortKey.SIZE, DebridStreamSortDirection.DESC))
        DebridSortProfile.SMALLEST -> listOf(DebridStreamSortCriterion(DebridStreamSortKey.SIZE, DebridStreamSortDirection.ASC))
        DebridSortProfile.AUDIO -> listOf(
            DebridStreamSortCriterion(DebridStreamSortKey.AUDIO_TAG, DebridStreamSortDirection.DESC),
            DebridStreamSortCriterion(DebridStreamSortKey.AUDIO_CHANNEL, DebridStreamSortDirection.DESC),
            DebridStreamSortCriterion(DebridStreamSortKey.RESOLUTION, DebridStreamSortDirection.DESC),
            DebridStreamSortCriterion(DebridStreamSortKey.QUALITY, DebridStreamSortDirection.DESC),
            DebridStreamSortCriterion(DebridStreamSortKey.SIZE, DebridStreamSortDirection.DESC)
        )
        DebridSortProfile.LANGUAGE -> listOf(
            DebridStreamSortCriterion(DebridStreamSortKey.LANGUAGE, DebridStreamSortDirection.DESC),
            DebridStreamSortCriterion(DebridStreamSortKey.RESOLUTION, DebridStreamSortDirection.DESC),
            DebridStreamSortCriterion(DebridStreamSortKey.QUALITY, DebridStreamSortDirection.DESC),
            DebridStreamSortCriterion(DebridStreamSortKey.SIZE, DebridStreamSortDirection.DESC)
        )
    }
}

internal enum class DebridSortProfile {
    ORIGINAL,
    BEST_QUALITY,
    LARGEST,
    SMALLEST,
    AUDIO,
    LANGUAGE
}

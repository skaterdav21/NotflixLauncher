package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.ui.components.NuvioChoiceMenu
import com.nuvio.tv.ui.components.NuvioChoice
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R

/** Display resources are independent of the persisted enum names and shuffle seed. */
@StringRes
internal fun vodSortLabelResource(sort: VodSort): Int = when (sort) {
    VodSort.DEFAULT -> R.string.iptv_vod_sort_provider_order
    VodSort.NAME_AZ -> R.string.iptv_vod_sort_name_az
    VodSort.NAME_ZA -> R.string.iptv_vod_sort_name_za
    VodSort.NEWEST -> R.string.iptv_vod_sort_newest
    VodSort.OLDEST -> R.string.iptv_vod_sort_oldest
    VodSort.RECENTLY_ADDED -> R.string.iptv_vod_sort_recently_added
    VodSort.RATING -> R.string.iptv_vod_sort_highest_rated
    VodSort.SHUFFLE -> R.string.iptv_vod_sort_shuffle
}

/** What each sort does, under its name in the list. */
@StringRes
internal fun vodSortHintResource(sort: VodSort): Int = when (sort) {
    VodSort.DEFAULT -> R.string.iptv_vod_sort_provider_order_hint
    VodSort.NAME_AZ -> R.string.iptv_vod_sort_name_az_hint
    VodSort.NAME_ZA -> R.string.iptv_vod_sort_name_za_hint
    VodSort.NEWEST -> R.string.iptv_vod_sort_newest_hint
    VodSort.OLDEST -> R.string.iptv_vod_sort_oldest_hint
    VodSort.RECENTLY_ADDED -> R.string.iptv_vod_sort_recently_added_hint
    VodSort.RATING -> R.string.iptv_vod_sort_highest_rated_hint
    VodSort.SHUFFLE -> R.string.iptv_vod_sort_shuffle_hint
}

/** The label for a saved sort ("SHUFFLE:123" -> "Shuffle"), or null when none is saved. */
@androidx.compose.runtime.Composable
internal fun sortLabel(saved: String?): String? = VodSort.parse(saved)?.first?.let { stringResource(vodSortLabelResource(it)) }

/**
 * The sort list (See all, Manage VOD Groups, Settings). [useDefaultLabel]: an extra first choice
 * that goes back to the default sort ("Default (A–Z)"); picking it gives null.
 */
@Composable
internal fun VodSortPicker(
    title: String,
    current: VodSort?,
    useDefaultLabel: String? = null,
    onPick: (VodSort?) -> Unit,
    onDismiss: () -> Unit
) {
    val choices: List<VodSort?> = (if (useDefaultLabel != null) listOf<VodSort?>(null) else emptyList()) + VodSort.entries
    NuvioChoiceMenu(
        title = title,
        choices = choices.map { sort ->
            NuvioChoice(
                sort, if (sort != null) stringResource(vodSortLabelResource(sort)) else useDefaultLabel.orEmpty(),
                stringResource(if (sort != null) vodSortHintResource(sort) else R.string.iptv_vod_sort_default_hint)
            )
        },
        selected = current, onPick = onPick, onDismiss = onDismiss
    )
}

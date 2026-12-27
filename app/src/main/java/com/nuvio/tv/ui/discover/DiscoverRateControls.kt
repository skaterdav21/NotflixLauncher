@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.discover

import com.nuvio.tv.ui.components.NuvioButtonSurface
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.DiscoverRating
import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@StringRes
fun DiscoverRating.labelRes(): Int = when (this) {
    DiscoverRating.NOT_FOR_ME -> R.string.discover_rate_not_for_me
    DiscoverRating.LIKE -> R.string.discover_rate_like
    DiscoverRating.LOVE -> R.string.discover_rate_love
}

@Composable
fun DiscoverRatingIcon(rating: DiscoverRating?, size: Dp, modifier: Modifier = Modifier) {
    when (rating) {
        DiscoverRating.NOT_FOR_ME -> Icon(Icons.Default.ThumbDown, null, modifier.size(size))
        DiscoverRating.LOVE -> Box(modifier.width(size * 1.32f)) {
            Icon(
                Icons.Default.ThumbUp,
                null,
                Modifier.size(size).offset(x = size * 0.32f).alpha(0.55f),
                tint = LocalContentColor.current
            )
            Icon(Icons.Default.ThumbUp, null, Modifier.size(size))
        }
        else -> Icon(Icons.Default.ThumbUp, null, modifier.size(size))
    }
}

@Composable
fun DiscoverRateChip(
    rating: DiscoverRating,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    /** The thumb over the name instead of before it: a name in a third of a dialog was cut off. */
    stacked: Boolean = false
) {
    val requester = if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier
    if (stacked) NuvioButtonSurface(
        onClick, modifier.then(requester), selected = selected, lift = false,
        contentPadding = PaddingValues(horizontal = NuvioTheme.spacing.sm, vertical = NuvioTheme.spacing.sm)
    ) {
        Column(
            Modifier.weight(1f).align(Alignment.CenterVertically),
            verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            DiscoverRatingIcon(rating, 20.dp)
            Text(
                stringResource(rating.labelRes()), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
    } else NuvioButtonSurface(onClick, modifier.then(requester), selected = selected, lift = false) { ChipContent(rating, 18.dp, MaterialTheme.typography.labelLarge) }
}

@Composable
private fun ChipContent(rating: DiscoverRating, icon: Dp, style: androidx.compose.ui.text.TextStyle) {
    DiscoverRatingIcon(rating, icon)
    Spacer(Modifier.width(8.dp))
    Text(stringResource(rating.labelRes()), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** The line of three in a dialog: long-press menu, the question after a film, Your thumbs. */
@Composable
fun DiscoverRateRow(
    current: DiscoverRating?,
    onRate: (DiscoverRating?) -> Unit,
    modifier: Modifier = Modifier,
    firstFocus: FocusRequester? = null
) {
    Row(
        modifier = modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        DiscoverRating.entries.forEach { rating ->
            DiscoverRateChip(
                rating = rating,
                selected = current == rating,
                onClick = { onRate(if (current == rating) null else rating) },
                modifier = Modifier.weight(1f).fillMaxHeight(),
                stacked = true,
                focusRequester = firstFocus.takeIf { rating == (current ?: DiscoverRating.LIKE) }
            )
        }
    }
}

@StringRes
fun discoverRatingLabelRes(rating: DiscoverRating): Int = rating.labelRes()

/** Long-press menu line; the rating feature's switch hides it with the rest. */
@Composable
fun DiscoverPosterRateLine(
    title: com.nuvio.tv.domain.model.DiscoverTitle,
    addonBaseUrl: String? = null,
    aliasId: String? = null,
    onDone: () -> Unit = {},
    viewModel: DiscoverRatingViewModel = androidx.hilt.navigation.compose.hiltViewModel()
) {
    if (!com.nuvio.tv.domain.model.DiscoverFeature.available) return
    val profile = viewModel.profile.collectAsStateWithLifecycle().value
    if (!profile.settings.ratingsEnabled) return
    val saved by androidx.compose.runtime.produceState(title, title, addonBaseUrl) {
        value = viewModel.savedTitle(title, addonBaseUrl)
    }
    val aliases = setOfNotNull(title.id, aliasId?.takeIf(String::isNotBlank)) - saved.id
    DiscoverRateRow(
        current = profile.rating(saved.id) ?: aliases.firstNotNullOfOrNull(profile::rating),
        onRate = {
            viewModel.setRatingMerging(saved, aliases, it)
            onDone()
        }
    )
}

/** A labelled button that follows both looks. */
@Composable
fun DiscoverPageButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    com.nuvio.tv.ui.screens.discover.DiscoverChip(label, onClick, modifier)
}

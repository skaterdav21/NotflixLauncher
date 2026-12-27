package com.nuvio.tv.ui.screens.detail

import com.nuvio.tv.ui.components.skinControlShape
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.DiscoverFeature
import com.nuvio.tv.domain.model.DiscoverRating
import com.nuvio.tv.domain.model.DiscoverTitle
import com.nuvio.tv.mobile.mobileTap
import com.nuvio.tv.ui.discover.DiscoverRateChip
import com.nuvio.tv.ui.discover.DiscoverRatingIcon
import com.nuvio.tv.ui.discover.DiscoverRatingViewModel
import com.nuvio.tv.ui.discover.labelRes
import com.nuvio.tv.ui.theme.NuvioTheme

/** Discover's Rate button on a details page. [aliasId] is the id the page was opened with. Nothing when rating is off. */
@Composable
internal fun DiscoverDetailRating(
    title: DiscoverTitle,
    aliasId: String?,
    onFocused: () -> Unit,
    viewModel: DiscoverRatingViewModel = hiltViewModel()
) {
    val rate = rememberDetailRate(title, aliasId, viewModel) ?: return
    DiscoverRateAction(rating = rate.rating, onRate = rate.set, onFocused = onFocused)
}

/** A title's Discover rating, and setting it. */
internal class DetailRate(val rating: DiscoverRating?, val set: (DiscoverRating?) -> Unit)

/** [DetailRate] for [title], also kept under [aliasId]; null when rating is off. */
@Composable
internal fun rememberDetailRate(title: DiscoverTitle, aliasId: String?, viewModel: DiscoverRatingViewModel = hiltViewModel()): DetailRate? {
    if (!DiscoverFeature.available) return null
    val profile = viewModel.profile.collectAsStateWithLifecycle().value
    if (!profile.settings.ratingsEnabled) return null
    val aliases = setOfNotNull(aliasId?.takeIf(String::isNotBlank)) - title.id
    return DetailRate(profile.rating(title.id) ?: aliases.firstNotNullOfOrNull(profile::rating)) { viewModel.setRatingMerging(title, aliases, it) }
}

private enum class RatePhase { CLOSED, OPENING, OPEN, CLOSING }

/**
 * The Rate button opens its three choices in place. While focus moves between the two, both stay
 * composed for a frame with the outgoing one at no width, so focus never falls out of the row.
 * The choices stay open until one is picked or Back is pressed.
 */
@Composable
private fun DiscoverRateAction(
    rating: DiscoverRating?,
    onRate: (DiscoverRating?) -> Unit,
    onFocused: () -> Unit
) {
    var phase by remember { mutableStateOf(RatePhase.CLOSED) }
    val buttonFocus = remember { FocusRequester() }
    val choiceFocus = remember { FocusRequester() }
    val initial = rating ?: DiscoverRating.LIKE

    LaunchedEffect(phase) {
        when (phase) {
            RatePhase.OPENING -> {
                withFrameNanos { }
                runCatching { choiceFocus.requestFocus() }
                phase = RatePhase.OPEN
            }
            RatePhase.CLOSING -> {
                withFrameNanos { }
                runCatching { buttonFocus.requestFocus() }
                phase = RatePhase.CLOSED
            }
            else -> Unit
        }
    }

    if (phase != RatePhase.OPEN) {
        Box(if (phase == RatePhase.OPENING) Modifier.width(0.dp).clipToBounds() else Modifier) {
            DiscoverRateButton(rating, buttonFocus, onClick = { phase = RatePhase.OPENING }, onFocused = onFocused)
        }
    }
    if (phase != RatePhase.CLOSED) {
        val startKey = if (LocalLayoutDirection.current == LayoutDirection.Rtl) Key.DirectionRight else Key.DirectionLeft
        Row(
            modifier = (if (phase == RatePhase.CLOSING) Modifier.width(0.dp).clipToBounds() else Modifier)
                .background(NuvioTheme.colors.TextPrimary.copy(alpha = 0.09f), skinControlShape())
                .onFocusChanged { state ->
                    if (!state.hasFocus && phase == RatePhase.OPEN) phase = RatePhase.CLOSED
                    if (state.hasFocus) onFocused()
                }
                .onPreviewKeyEvent { event ->
                    if (event.nativeKeyEvent.keyCode != AndroidKeyEvent.KEYCODE_BACK) return@onPreviewKeyEvent false
                    if (event.nativeKeyEvent.action == AndroidKeyEvent.ACTION_UP) phase = RatePhase.CLOSING
                    true
                }
                .focusGroup()
                .focusProperties {
                    up = FocusRequester.Cancel
                    down = FocusRequester.Cancel
                },
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DiscoverRating.entries.forEach { choice ->
                DiscoverRateChip(
                    rating = choice,
                    selected = rating == choice,
                    onClick = {
                        onRate(if (rating == choice) null else choice)
                        phase = RatePhase.CLOSING
                    },
                    focusRequester = choiceFocus.takeIf { choice == initial },
                    modifier = Modifier
                        .focusProperties { if (choice == DiscoverRating.entries.last()) end = FocusRequester.Cancel }
                        .then(
                            if (choice == DiscoverRating.entries.first()) Modifier.onKeyEvent { it.key == startKey } else Modifier
                        )
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun DiscoverRateButton(rating: DiscoverRating?, focusRequester: FocusRequester, onClick: () -> Unit, onFocused: () -> Unit) {
    val label = stringResource(rating?.labelRes() ?: R.string.discover_rate)
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .focusRequester(focusRequester)
            .size(NuvioTheme.spacing.xxxl)
            .mobileTap(onClick = onClick) // A finger tap in the mobile view
            .onFocusChanged { if (it.isFocused) onFocused() }
            .focusProperties { up = FocusRequester.Cancel }
            .semantics { contentDescription = label },
        colors = IconButtonDefaults.colors(
            containerColor = if (rating != null) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.BackgroundCard,
            focusedContainerColor = heroActionFocusFill(),
            contentColor = if (rating != null) NuvioTheme.colors.Background else NuvioTheme.colors.TextPrimary,
            focusedContentColor = heroActionFocusInk()
        ),
        border = IconButtonDefaults.border(
            focusedBorder = heroActionRing()
        ),
        shape = IconButtonDefaults.shape(shape = skinControlShape()),
        scale = IconButtonDefaults.scale(focusedScale = NuvioTheme.skin.parts.buttonLift)
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { DiscoverRatingIcon(rating, 20.dp) }
    }
}

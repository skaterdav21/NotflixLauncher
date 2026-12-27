package com.nuvio.tv.ui.screens.home

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.AnimatedContent
import com.nuvio.tv.ui.components.GLASS_BUTTON_ALPHA
import com.nuvio.tv.ui.components.skinControlRing
import com.nuvio.tv.ui.components.skinControlShape
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.DiscoverFeature
import com.nuvio.tv.domain.model.DiscoverRating
import com.nuvio.tv.domain.model.DiscoverTitle
import com.nuvio.tv.ui.discover.DiscoverRatingIcon
import com.nuvio.tv.ui.discover.DiscoverRatingViewModel
import com.nuvio.tv.ui.discover.labelRes
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.rememberRawSvgPainter

private val BUTTON_HEIGHT = 32.dp

/** How long Rate takes to open out into its choices, and to close. */
private const val RATE_MS = 280

/** The hero's buttons, left to right. */
internal enum class HeroButton { PLAY, LIBRARY, RATE }

/** What the round buttons beside Play do for a title. */
internal class HeroTitleActions(
    val inLibrary: (MetaPreview) -> Boolean,
    val onToggleLibrary: (MetaPreview) -> Unit,
    /** Null while rating is turned off: no Rate button. */
    val rating: ((MetaPreview) -> DiscoverRating?)?,
    val onRate: (MetaPreview, DiscoverRating?) -> Unit,
    /** The title came on show: look up its library state and the id its rating is kept under. */
    val onShown: suspend (MetaPreview) -> Unit
)

/** Library and rating for the hero's titles, the same ones a poster's long-press menu uses. */
@Composable
internal fun rememberHeroTitleActions(
    viewModel: HomeViewModel,
    uiState: HomeUiState,
    ratings: DiscoverRatingViewModel = hiltViewModel()
): HeroTitleActions {
    val profile by ratings.profile.collectAsStateWithLifecycle()
    // The id a title's rating is kept under, which can differ from the catalog's.
    val saved = remember { mutableStateMapOf<String, DiscoverTitle>() }
    val membership = uiState.posterLibraryMembership
    return remember(viewModel, ratings, profile, membership) {
        HeroTitleActions(
            inLibrary = { membership[homeItemStatusKey(it.id, it.apiType)] == true },
            onToggleLibrary = { viewModel.togglePosterLibrary(it, it.sourceAddonBaseUrl) },
            rating = if (!DiscoverFeature.available || !profile.settings.ratingsEnabled) null
            else ({ item -> saved[item.id]?.let { profile.rating(it.id) } ?: profile.rating(item.id) }),
            onRate = { item, rating ->
                val title = saved[item.id] ?: item.toDiscoverTitle()
                ratings.setRatingMerging(title, setOf(item.id) - title.id, rating)
            },
            onShown = { item ->
                viewModel.refreshPosterLibraryStatus(item)
                if (item.id !in saved) saved[item.id] = ratings.savedTitle(item.toDiscoverTitle(), item.sourceAddonBaseUrl)
            }
        )
    }
}

private fun MetaPreview.toDiscoverTitle() = DiscoverTitle(id, apiType, name, poster)

/**
 * Which hero button is highlighted. The hero itself holds the focus, so this is what Left and Right move: along the
 * buttons, then (Right) on to the next title or (Left) out to the side menu.
 */
internal class HeroButtons {
    var selected by mutableStateOf(HeroButton.PLAY)
        private set

    /** The rating highlighted while the three choices are open; null while they are closed. */
    var choice by mutableStateOf<DiscoverRating?>(null)
        private set

    fun reset() {
        selected = HeroButton.PLAY
        choice = null
    }

    fun openChoices(current: DiscoverRating?) { choice = current ?: DiscoverRating.LIKE }

    fun closeChoices() { choice = null }

    /**
     * Moves the highlight one step along [shown] (or the open choices; past the first or last of them they close and it
     * moves on from Rate). False at the end of the buttons.
     */
    fun move(forward: Boolean, shown: List<HeroButton>): Boolean {
        val step = if (forward) 1 else -1
        choice?.let {
            choice = DiscoverRating.entries.getOrNull(it.ordinal + step)
            if (choice != null) return true
        }
        selected = shown.getOrNull(shown.indexOf(selected) + step) ?: return false
        return true
    }
}

/** Play, then a round Add to Library and a round Rate, which opens its three choices in place. */
@Composable
internal fun HeroLandingButtons(
    buttons: HeroButtons,
    shown: List<HeroButton>,
    focused: Boolean,
    inLibrary: Boolean,
    rating: DiscoverRating?,
    /** What a finger on one does (a phone or tablet); null on a TV. */
    onPress: ((HeroButton, DiscoverRating?) -> Unit)? = null
) {
    fun touch(button: HeroButton, choice: DiscoverRating? = null) =
        if (onPress == null) Modifier else Modifier.semantics(mergeDescendants = true) { role = Role.Button; onClick { onPress(button, choice); true } }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
        shown.forEach { button ->
            val highlighted = focused && buttons.selected == button && buttons.choice == null
            when (button) {
                HeroButton.PLAY -> HeroPill(highlighted, touch(button)) {
                    Image(
                        painter = rememberRawSvgPainter(rawIconRes = R.raw.ic_player_play),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(LocalContentColor.current),
                        modifier = Modifier.size(14.dp)
                    )
                    HeroPillLabel(stringResource(R.string.hero_play))
                }
                HeroButton.LIBRARY -> HeroCircle(
                    highlighted,
                    stringResource(if (inLibrary) R.string.hero_remove_from_library else R.string.hero_add_to_library),
                    touch(button)
                ) { Icon(if (inLibrary) Icons.Default.Check else Icons.Default.Add, null, Modifier.size(18.dp)) }
                // The circle opens out into its three choices, and closes back into it.
                HeroButton.RATE -> AnimatedContent(
                    targetState = buttons.choice != null,
                    transitionSpec = { heroRateMotion(clip = true) },
                    contentAlignment = Alignment.CenterStart,
                    label = "heroRate" // theme-check: ok: animation debug label, not shown
                ) { open ->
                    if (open) Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
                        DiscoverRating.entries.forEach { choice ->
                            HeroPill(focused && buttons.choice == choice, touch(button, choice), marked = rating == choice) {
                                DiscoverRatingIcon(choice, 14.dp)
                                HeroPillLabel(stringResource(choice.labelRes()))
                            }
                        }
                    } else HeroCircle(highlighted, stringResource(rating?.labelRes() ?: R.string.discover_rate), touch(button), marked = rating != null) {
                        DiscoverRatingIcon(rating, 15.dp)
                    }
                }
            }
        }
    }
}

/** How Rate opens out into its choices and closes back. [clip] false leaves room for what is drawn past its edges. */
internal fun AnimatedContentTransitionScope<*>.heroRateMotion(clip: Boolean): ContentTransform =
    (fadeIn(tween(RATE_MS)) + slideInHorizontally(tween(RATE_MS)) { -it / 4 })
        .togetherWith(fadeOut(tween(RATE_MS / 2)))
        .using(SizeTransform(clip = clip) { _, _ -> tween(RATE_MS, easing = FastOutSlowInEasing) })

@Composable
private fun HeroPillLabel(text: String) =
    Text(text = text, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), maxLines = 1)

@Composable
private fun HeroCircle(highlighted: Boolean, description: String, modifier: Modifier = Modifier, marked: Boolean = false, content: @Composable RowScope.() -> Unit) =
    HeroPill(highlighted, modifier.semantics { contentDescription = description }, marked, PaddingValues(), content)

/**
 * Looks like a button; the hero itself takes the focus and the OK press, so this only shows it: solid and ringed while
 * highlighted, glass otherwise. [marked]: the rating already given, in the accent colour.
 */
@Composable
private fun HeroPill(
    highlighted: Boolean,
    modifier: Modifier = Modifier,
    marked: Boolean = false,
    padding: PaddingValues = PaddingValues(start = 14.dp, end = 18.dp),
    content: @Composable RowScope.() -> Unit
) {
    val fill by animateColorAsState(
        NuvioTheme.colors.TextPrimary.copy(alpha = if (highlighted) 1f else GLASS_BUTTON_ALPHA),
        label = "heroLandingButton" // theme-check: ok: animation debug label, not shown
    )
    val ring = NuvioTheme.spacing.xxs
    val corner = NuvioTheme.skin.parts.controlCorner
    Row(
        modifier = modifier
            .height(BUTTON_HEIGHT)
            .widthIn(min = BUTTON_HEIGHT)
            // The fill stops under the middle of the ring: right up to its edge, the white showed through as a jagged line.
            .drawBehind {
                val inset = if (highlighted) ring.toPx() / 2f else 0f
                val body = Size(size.width - inset * 2, size.height - inset * 2)
                drawRoundRect(fill, Offset(inset, inset), body, CornerRadius(minOf(body.height / 2f, (corner.toPx() - inset).coerceAtLeast(0f))))
            }
            .border(if (highlighted) skinControlRing(NuvioTheme.spacing.xxs) else BorderStroke(NuvioTheme.spacing.xxs, Color.Transparent), skinControlShape())
            .padding(padding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm, Alignment.CenterHorizontally)
    ) {
        CompositionLocalProvider(
            LocalContentColor provides when {
                highlighted -> NuvioTheme.colors.Background
                marked -> NuvioTheme.colors.Secondary
                else -> NuvioTheme.colors.TextPrimary
            }
        ) { content() }
    }
}

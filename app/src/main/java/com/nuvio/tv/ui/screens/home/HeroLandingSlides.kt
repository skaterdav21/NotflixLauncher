package com.nuvio.tv.ui.screens.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.ImdbRatingSourceLabel
import com.nuvio.tv.ui.screens.ambient.AmbientSlide
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.rememberRawSvgPainter
import kotlinx.coroutines.delay

private const val AUTO_ADVANCE_MS = 9_000L
private const val FADE_MS = 600
private val START_PADDING = 52.dp

/** The hero runs under the first row (HeroLanding.kt): text and dots stay clear of that strip. */
private val OVERLAP_INSET = 44.dp

/**
 * The hero landing's picture and text: the backdrop, the title (logo when there is one), genres and rating, a
 * Play pill and page dots. Deliberately light, like the standby screen: no synopsis. Focus lives on the Box
 * around it (HeroLanding.kt), which also opens the title on OK.
 */
@Composable
internal fun HeroLandingSlides(
    slides: List<AmbientSlide>,
    index: Int,
    onIndexChange: (Int) -> Unit,
    advancing: Boolean,
    focused: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val slide = slides[index]

    // The next picture is fetched while this one shows.
    LaunchedEffect(index, slides) {
        slides.getOrNull((index + 1) % slides.size)?.let { next ->
            context.imageLoader.enqueue(ImageRequest.Builder(context).data(next.backdropUrl).build())
        }
    }
    LaunchedEffect(index, slides.size, advancing) {
        if (!advancing || slides.size < 2) return@LaunchedEffect
        delay(AUTO_ADVANCE_MS)
        onIndexChange((index + 1) % slides.size)
    }

    Box(modifier = modifier.fillMaxSize()) {
        Crossfade(
            targetState = slide,
            animationSpec = tween(FADE_MS),
            label = "heroLandingSlide", // theme-check: ok: animation debug label, not shown
            modifier = Modifier.fillMaxSize()
        ) { current ->
            Box(Modifier.fillMaxSize()) {
                AsyncImage(
                    model = ImageRequest.Builder(context).data(current.backdropUrl).crossfade(false).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    // Mostly top-aligned, so faces near the top of the art are not cut off.
                    alignment = BiasAlignment(0f, -0.85f),
                    modifier = Modifier.fillMaxSize()
                )
                val background = NuvioTheme.colors.Background
                // Darkens the bottom (text) and the left edge (the sidebar), and melts into the rows below.
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0.5f to Color.Transparent,
                            0.8f to background.copy(alpha = 0.8f),
                            0.97f to background,
                            1f to background
                        )
                    )
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.horizontalGradient(
                            0f to background.copy(alpha = 0.6f),
                            0.5f to Color.Transparent
                        )
                    )
                )
                HeroLandingText(current, focused)
            }
        }
        HeroLandingDots(
            count = slides.size,
            selected = index,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = START_PADDING, bottom = NuvioTheme.spacing.lg + OVERLAP_INSET)
        )
    }
}

@Composable
private fun HeroLandingText(slide: AmbientSlide, focused: Boolean) {
    var logoFailed by remember(slide.logoUrl) { mutableStateOf(false) }
    val showLogo = !slide.logoUrl.isNullOrBlank() && !logoFailed
    val meta = remember(slide.genres) { slide.genres.joinToString(separator = " • ") }

    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = START_PADDING, top = 150.dp, bottom = OVERLAP_INSET)
                .widthIn(max = 560.dp)
        ) {
            if (showLogo) {
                AsyncImage(
                    model = slide.logoUrl,
                    contentDescription = slide.title,
                    contentScale = ContentScale.Fit,
                    alignment = Alignment.CenterStart,
                    onError = { logoFailed = true },
                    modifier = Modifier.heightIn(max = 120.dp).widthIn(max = 420.dp)
                )
            } else {
                Text(
                    text = slide.title,
                    style = MaterialTheme.typography.displaySmall,
                    color = NuvioTheme.colors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.size(NuvioTheme.spacing.md))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.titleMedium,
                        color = NuvioTheme.colors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                slide.rating?.let { rating ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
                        ImdbRatingSourceLabel(
                            logoModifier = Modifier.size(NuvioTheme.spacing.xl),
                            textStyle = MaterialTheme.typography.labelMedium,
                            textColor = NuvioTheme.colors.TextSecondary
                        )
                        Text(
                            text = rating,
                            style = MaterialTheme.typography.titleMedium,
                            color = NuvioTheme.colors.TextSecondary
                        )
                    }
                }
            }
            Spacer(Modifier.size(NuvioTheme.spacing.lg))
            HeroLandingPlayPill(focused)
        }
    }
}

/** Looks like a button; the hero itself takes the focus and the OK press, so this only shows it. */
@Composable
private fun HeroLandingPlayPill(focused: Boolean) {
    val shape = RoundedCornerShape(percent = 50)
    val playPainter = rememberRawSvgPainter(rawIconRes = R.raw.ic_player_play)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(NuvioTheme.colors.TextPrimary)
            .then(if (focused) Modifier.border(NuvioTheme.focusRing.border(1.5.dp), shape) else Modifier)
            .padding(horizontal = NuvioTheme.spacing.lg, vertical = NuvioTheme.spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)
    ) {
        Image(
            painter = playPainter,
            contentDescription = null,
            modifier = Modifier.size(NuvioTheme.spacing.lg)
        )
        Text(
            text = stringResource(R.string.hero_play),
            style = MaterialTheme.typography.labelLarge,
            color = NuvioTheme.colors.Background
        )
    }
}

@Composable
private fun HeroLandingDots(count: Int, selected: Int, modifier: Modifier = Modifier) {
    if (count < 2) return
    val description = stringResource(R.string.hero_landing_page_indicator, selected + 1, count)
    Row(
        modifier = modifier.semantics { contentDescription = description },
        horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(count) { dot ->
            Box(
                Modifier
                    .size(4.dp)
                    .clip(CircleShape)
                    .background(if (dot == selected) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextTertiary)
            )
        }
    }
}

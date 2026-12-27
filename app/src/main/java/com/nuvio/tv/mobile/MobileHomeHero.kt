package com.nuvio.tv.mobile

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.HeroAgeRatingStatusBadges
import com.nuvio.tv.ui.components.MDBListRatingsRow
import com.nuvio.tv.ui.components.heroAgeRatingBadgeText
import com.nuvio.tv.ui.components.rememberHeroStatusBadgeText
import com.nuvio.tv.ui.screens.home.HeroBackdropState
import com.nuvio.tv.ui.screens.home.HeroImdbMeta
import com.nuvio.tv.ui.screens.home.HeroLogoRow
import com.nuvio.tv.ui.screens.home.HeroPreview
import com.nuvio.tv.ui.screens.home.PhoneHeroTitle
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.localizedGenreLabel
import com.nuvio.tv.ui.util.spokenButton
import kotlin.math.abs
import kotlinx.coroutines.delay

/** What of a title's ratings the hero shows (Settings › Integrations). */
internal class MobileHeroRatings(val shown: Boolean, val mdbList: Boolean, val order: List<String>)

/**
 * The top of Home on an upright phone or tablet: one title at a time, its picture framed on its subject and fading into
 * the page, with everything about it centred under it. The picture is no taller than the hero, so the rows below have
 * the plain page behind them. [titles] are the ones it goes through and [turn] is where it is.
 */
@Composable
internal fun MobileHomeHero(
    titles: List<PhoneHeroTitle>,
    turn: MobileHeroTurn,
    ratings: MobileHeroRatings,
    height: Dp,
    onOpen: (PhoneHeroTitle) -> Unit,
    modifier: Modifier = Modifier,
) {
    val page by remember(turn) { derivedStateOf { turn.page } }
    val shown = titles.getOrNull(turn.indexOf(page)) ?: return
    // The page a title opens shows this picture while it loads.
    LaunchedEffect(shown.backdrop) { shown.backdrop?.let(HeroBackdropState::update) }
    Box(modifier.fillMaxWidth().height(height)) {
        // The ones either side are kept ready, so a swipe has them at once.
        val near = if (titles.size > 1) listOf(page - 1, page + 1, page) else listOf(page)
        near.forEach { at ->
            key(at) {
                val title = titles[turn.indexOf(at)]
                val ready = title.readyShare()
                HeroPicture(title.backdrop, visible = { nearness(turn, at) * ready() }, slide = { at - turn.position })
            }
        }
        HeroShade()
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.widthIn(max = 480.dp).fillMaxWidth()) {
                near.forEach { at ->
                    key(at) {
                        val title = titles[turn.indexOf(at)]
                        val ready = title.readyShare()
                        HeroText(
                            title.preview, ratings, logoHeight = min(96.dp, height * 0.2f),
                            Modifier
                                .align(Alignment.BottomCenter)
                                .graphicsLayer {
                                    alpha = (2f * nearness(turn, at) - 1f).coerceAtLeast(0f) * ready() // One has gone before the other comes: two at once can't be read
                                    translationX = (at - turn.position) * size.width * TEXT_SLIDE
                                }
                                .then(if (at == page) Modifier else Modifier.clearAndSetSemantics {})
                        )
                    }
                }
            }
            if (shown.opens) HeroButton(Modifier.padding(top = 16.dp)) { onOpen(shown) }
            if (titles.size > 1) HeroDots(titles.size, turn.indexOf(page), Modifier.padding(top = 14.dp))
        }
    }
}

/** 1 for the title in the middle, 0 for one a whole swipe away. */
private fun nearness(turn: MobileHeroTurn, page: Int): Float = (1f - abs(turn.position - page)).coerceIn(0f, 1f)

@Composable
private fun PhoneHeroTitle.readyShare(): () -> Float {
    // Its details are on their way: shown once they are here, so the picture and logo don't change under your eyes.
    val waited by produceState(false, preview.title) { delay(DETAILS_LATE_MS); value = true }
    val share = animateFloatAsState(if (loading && !waited) 0f else 1f, label = "mobileHeroReady") // theme-check: ok: animation debug label, not shown
    return { share.value }
}

@Composable
private fun HeroPicture(url: String?, visible: () -> Float, slide: () -> Float) {
    val focus = rememberBackdropFocusState(url)
    AsyncImage(
        model = url,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        alignment = focus.focusedAlignment(Alignment.TopCenter),
        onSuccess = { focus.onImageLoaded(it.result.image) },
        onError = { focus.onImageFailed() },
        modifier = Modifier.fillMaxSize().graphicsLayer {
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = visible() * focus.revealAlpha
            translationX = slide() * size.width * PICTURE_SLIDE
        }
    )
}

/** Dark behind the clock and, from the middle down, into the page's own colour, so the text reads over any picture. */
@Composable
private fun BoxScope.HeroShade() {
    val page = NuvioTheme.colors.Background
    Box(
        Modifier.matchParentSize().background(
            remember(page) {
                Brush.verticalGradient(
                    0f to page.copy(alpha = 0.45f), 0.16f to page.copy(alpha = 0f),
                    0.28f to page.copy(alpha = 0.05f), 0.48f to page.copy(alpha = 0.6f), 0.66f to page.copy(alpha = 0.88f), 0.88f to page, 1f to page
                )
            }
        )
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroText(preview: HeroPreview, ratings: MobileHeroRatings, logoHeight: Dp, modifier: Modifier) {
    val context = LocalContext.current
    val line = MaterialTheme.typography.labelMedium
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        var noLogo by remember(preview.logo) { mutableStateOf(false) }
        if (!preview.logo.isNullOrBlank() && !noLogo) {
            AsyncImage(
                model = preview.logo,
                contentDescription = preview.title,
                contentScale = ContentScale.Fit,
                alignment = Alignment.BottomCenter,
                onError = { noLogo = true },
                modifier = Modifier.padding(bottom = 4.dp).height(logoHeight).fillMaxWidth(0.72f)
            )
        } else if (preview.title.isNotBlank()) {
            Text(
                preview.title, style = MaterialTheme.typography.headlineLarge, color = NuvioTheme.colors.TextPrimary,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis
            )
        }
        val about = remember(preview, context) {
            listOfNotNull(
                preview.contentTypeText, preview.genres.firstOrNull()?.takeIf { it.isNotBlank() }?.let { localizedGenreLabel(context, it) },
                preview.runtimeText, preview.yearText, preview.secondaryHighlightText
            ).filter { it.isNotBlank() }.joinToString("  •  ") { it.replace(' ', '\u00A0') } // A line breaks between two of them, not inside a date
        }
        if (about.isNotBlank()) {
            Text(about, style = line, color = NuvioTheme.colors.TextPrimary, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        preview.discoverReason?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = line.copy(fontWeight = FontWeight.SemiBold), color = NuvioTheme.colors.TextPrimary, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val age = heroAgeRatingBadgeText(preview.ageRatingText)
        val status = rememberHeroStatusBadgeText(preview.statusText, preview.isSeries)
        val language = preview.languageText?.trim()?.takeIf { it.isNotBlank() }
        val mdbList = preview.mdbListRatings?.takeIf { ratings.shown && ratings.mdbList && !it.isEmpty() }
        val imdb = preview.imdbText?.takeIf { ratings.shown && mdbList == null && it.isNotBlank() }
        if (age != null || status != null || language != null || mdbList != null || imdb != null) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (age != null || status != null) HeroAgeRatingStatusBadges(age, status, line, NuvioTheme.colors.TextPrimary)
                language?.let { Text(it, style = line, color = NuvioTheme.colors.TextPrimary, maxLines = 1) }
                imdb?.let { HeroImdbMeta(it, line, NuvioTheme.colors.TextPrimary, logoSize = NuvioTheme.spacing.xl, spacing = NuvioTheme.spacing.xs) }
                mdbList?.let { MDBListRatingsRow(it, maxItems = 3, order = ratings.order) }
            }
        }
        if (preview.logos.isNotEmpty()) HeroLogoRow(preview.logos, 1f)
    }
}

@Composable
private fun HeroButton(modifier: Modifier, onOpen: () -> Unit) {
    val label = stringResource(R.string.hero_view_details)
    Box(
        modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(NuvioTheme.colors.TextPrimary)
            .mobileTap(onClick = onOpen)
            .spokenButton(label, onOpen)
            .padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = NuvioTheme.colors.Background, fontWeight = FontWeight.SemiBold)
    }
}

/** One dot a title; the one showing is a longer bar. */
@Composable
private fun HeroDots(count: Int, index: Int, modifier: Modifier) {
    Row(modifier, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
        repeat(count) { i ->
            val on by animateFloatAsState(if (i == index) 1f else 0f, label = "mobileHeroDot") // theme-check: ok: animation debug label, not shown
            Box(Modifier.size(width = 6.dp + 14.dp * on, height = 6.dp).clip(CircleShape).background(NuvioTheme.colors.TextPrimary.copy(alpha = 0.35f + 0.65f * on)))
        }
    }
}

/** How much of its width the picture, and the text over it, move by in one swipe; the rest of the turn is a fade. */
private const val PICTURE_SLIDE = 0.12f
private const val TEXT_SLIDE = 0.3f

/** A title whose details haven't come by now is shown with what its card knows. */
private const val DETAILS_LATE_MS = 2_500L

package com.nuvio.tv.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.nuvio.tv.ui.theme.NuvioTheme

/* Discover's pages (`ui/screens/discover`) on a phone: narrower edges, text across the whole width, and pages that scroll. */

/** The page's edges at the sides. */
@Composable
internal fun discoverEdge(): Dp = mobileDp(NuvioTheme.spacing.screen.overscanHorizontal, 20.dp)

/** The page's edges at the top and bottom. */
@Composable
internal fun discoverEdgeTall(): Dp = if (rememberIsCompact()) NuvioTheme.spacing.md else NuvioTheme.spacing.screen.overscanVertical

/** The part of the width text takes: a TV keeps the picture at the end clear, an upright phone has no room beside it. */
@Composable
internal fun discoverWidth(tv: Float): Float = if (rememberIsMobileView()) 1f else tv

/** A page that fits a TV's height scrolls on a phone, which is shorter sideways. */
@Composable
internal fun Modifier.mobilePageScroll(): Modifier = if (rememberIsCompact()) verticalScroll(rememberScrollState()) else this

/**
 * The picture at the top of an upright phone's page: up behind the clock, over [share] of the height, framed on its
 * subject and fading into the plain page, where the words are.
 */
@Composable
internal fun BoxScope.MobileDiscoverBackdrop(url: String?, share: Float) {
    val context = LocalContext.current
    val page = NuvioTheme.colors.Background
    val focus = rememberBackdropFocusState(url)
    val model = remember(context, url) { url?.let { ImageRequest.Builder(context).data(it).crossfade(true).build() } }
    Box(Modifier.matchParentSize().behindStatusBar()) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(share)) {
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = focus.focusedAlignment(Alignment.TopCenter),
                onSuccess = { focus.onImageLoaded(it.result.image) },
                onError = { focus.onImageFailed() },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = focus.revealAlpha }
            )
            Box(
                Modifier.fillMaxSize().background(
                    remember(page) {
                        Brush.verticalGradient(
                            // Dark enough at the top for the two tab rows, also over a light picture.
                            0f to page.copy(alpha = .78f), .2f to page.copy(alpha = .62f), .34f to page.copy(alpha = .1f), .42f to page.copy(alpha = .1f),
                            .62f to page.copy(alpha = .66f), .8f to page.copy(alpha = .92f), 1f to page
                        )
                    }
                )
            )
        }
    }
}

/** [start] and [end] beside each other, or one under the other on an upright phone. [fill]: start takes the room end leaves. */
@Composable
internal fun MobileTwoLines(
    modifier: Modifier,
    gap: Dp,
    align: Alignment.Vertical = Alignment.CenterVertically,
    fill: Boolean = false,
    start: @Composable () -> Unit,
    end: @Composable () -> Unit,
) {
    if (rememberIsMobileView()) Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(gap)) { start(); end() }
    else Row(modifier, verticalAlignment = align) { if (fill) Box(Modifier.weight(1f)) { start() } else start(); end() }
}

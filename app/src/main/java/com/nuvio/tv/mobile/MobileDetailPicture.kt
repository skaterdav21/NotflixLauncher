package com.nuvio.tv.mobile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * The title page's picture on an upright phone or tablet: across the top of the page, framed on its subject, with the
 * plain page under it. It moves up with the page, so nothing is ever read over it but the logo at its foot.
 */

/** The room the logo (or name) and the genres take at the picture's foot. */
internal val MOBILE_DETAIL_NAME_ROOM = 148.dp

/** How tall that picture is. */
@Composable
internal fun mobileDetailPictureHeight(): Dp {
    val screen = LocalConfiguration.current
    return minOf(screen.screenWidthDp.dp * 1.33f, screen.screenHeightDp.dp * 0.6f)
}

/** The picture itself. [scroll]: how far the page has moved up, in pixels. [focus] frames it. */
@Composable
internal fun MobileDetailPicture(
    request: ImageRequest,
    focus: BackdropFocusState = rememberBackdropFocusState(request.data as? String),
    visible: () -> Float = { 1f },
    scroll: () -> Int = { 0 },
    onLoaded: () -> Unit = {},
) {
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        alignment = focus.focusedAlignment(Alignment.TopCenter),
        onSuccess = { focus.onImageLoaded(it.result.image); onLoaded() },
        onError = { focus.onImageFailed() },
        modifier = Modifier.fillMaxWidth().height(mobileDetailPictureHeight()).graphicsLayer {
            compositingStrategy = CompositingStrategy.ModulateAlpha
            alpha = visible() * focus.revealAlpha
            translationY = -scroll().toFloat()
        }
    )
}

/** Dark behind the clock, clear over the subject, then into the page's own colour, which covers everything below the picture. */
@Composable
internal fun MobileDetailShade(visible: () -> Float = { 1f }, scroll: () -> Int = { 0 }) {
    val page = NuvioTheme.colors.Background
    val height = mobileDetailPictureHeight()
    Box(
        Modifier.fillMaxSize().drawBehind {
            val shown = visible()
            if (shown <= 0f) return@drawBehind
            val tall = height.toPx()
            val top = -scroll().toFloat()
            val shade = Brush.verticalGradient(
                0f to page.copy(alpha = 0.45f), 0.2f to page.copy(alpha = 0f), 0.45f to page.copy(alpha = 0.04f),
                0.66f to page.copy(alpha = 0.45f), 0.84f to page.copy(alpha = 0.86f), 1f to page,
                startY = top, endY = top + tall
            )
            drawRect(shade, topLeft = Offset(0f, top), size = Size(size.width, size.height - top), alpha = shown)
        }
    )
}

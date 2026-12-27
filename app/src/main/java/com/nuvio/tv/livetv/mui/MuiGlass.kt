package com.nuvio.tv.livetv.mui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nuvio.tv.core.performance.PerformanceMode
import com.nuvio.tv.ui.components.LocalPageUnderMenu
import com.nuvio.tv.ui.components.blurredArt
import com.nuvio.tv.ui.components.skinPanelAround
import com.nuvio.tv.ui.components.underSideMenu
import com.nuvio.tv.ui.theme.NuvioTheme

/*
 * What Glass adds to Live TV and Sports (NuvioSkin.litPages): the page is lit by what is highlighted, and the guide's
 * lists stand on glass panels. Nothing here moves anything, and Classic draws none of it.
 */

/** What lights the page: the highlighted show's picture in the guide, the highlighted game's teams on Sports. */
internal object MuiStage {
    var art by mutableStateOf<String?>(null)
    var home by mutableStateOf(Color.Transparent)
        private set
    var away by mutableStateOf(Color.Transparent)
        private set

    fun teams(home: Color, away: Color) {
        this.home = home
        this.away = away
    }
}

/** The page is painted plainly: no lit pages in this theme, a background colour of the user's own, or pure black. */
@Composable
private fun plainPage(): Boolean = !NuvioTheme.skin.litPages || Mui.backdropOn || Mui.page == null

/** The guide tells the page which picture to show; it goes when the guide does. */
@Composable
internal fun GuideStageArt(poster: String?) {
    // Moving on to a show without a picture keeps the last one, so the page doesn't blink.
    LaunchedEffect(poster) { if (!poster.isNullOrBlank()) MuiStage.art = poster }
    DisposableEffect(Unit) { onDispose { MuiStage.art = null } }
}

/** The highlighted show's picture behind the guide, blurred once and dimmed. */
@Composable
internal fun GuideBackdropArt() {
    if (plainPage() || PerformanceMode.active.value) return
    val context = LocalContext.current
    val url = MuiStage.art
    val picture by produceState<ImageBitmap?>(null, url) { value = url?.let { blurredArt(context, it) } ?: value.takeIf { url != null } }
    Crossfade(picture, Modifier.fillMaxSize().underSideMenu(), tween(ART_FADE_MS), label = "guideArt") { art -> // theme-check: ok: an animation name, not shown
        if (art != null) Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = ART_ALPHA)
    }
}

/** The highlighted game's two team colours, shining in from the sides of the Sports page. */
@Composable
internal fun Modifier.teamLight(): Modifier {
    if (plainPage()) return this
    val left by animateColorAsState(MuiStage.home, tween(ART_FADE_MS), label = "teamLeft") // theme-check: ok: an animation name, not shown
    val right by animateColorAsState(MuiStage.away, tween(ART_FADE_MS), label = "teamRight") // theme-check: ok: an animation name, not shown
    val under = LocalPageUnderMenu.current
    return drawBehind {
        val from = -under.toPx()
        val reach = size.width * 0.5f
        fun light(color: Color, x: Float) {
            if (color.alpha == 0f) return
            drawRect(
                Brush.radialGradient(
                    listOf(color.copy(alpha = color.alpha * TEAM_LIGHT), color.copy(alpha = 0f)),
                    center = Offset(x, size.height * 0.2f), radius = reach.coerceAtLeast(1f)
                ),
                topLeft = Offset(from, 0f), size = Size(size.width - from, size.height)
            )
        }
        light(left, from)
        light(right, size.width)
    }
}

/** The glass panel one of the guide's lists stands on around its content. The lists reach the screen's bottom: they end a little higher, so the panel's lower edge shows. */
@Composable
internal fun Modifier.guidePanel(): Modifier =
    (if (NuvioTheme.skin.panel != null && !NuvioTheme.colors.blackSurfaces) padding(bottom = PANEL_OUT * 2) else this).skinPanelAround(RoundedCornerShape(20.dp), PaddingValues(start = PANEL_OUT, end = PANEL_OUT, bottom = PANEL_OUT))

/** The empty edge between the group list and the guide: wider where both stand on a panel. */
internal val guideGroupsGap @Composable get() = if (NuvioTheme.skin.panel != null) PANEL_OUT * 3 else 10.dp

private val PANEL_OUT = 8.dp
private const val ART_FADE_MS = 450
private const val ART_ALPHA = 0.42f
private const val TEAM_LIGHT = 0.42f

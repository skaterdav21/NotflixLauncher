package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.ui.components.underSideMenu
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.State
import androidx.compose.animation.animateColorAsState
import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntSize
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.crossfade
import coil3.toBitmap
import com.nuvio.tv.ui.screens.ambient.AmbientMotion
import com.nuvio.tv.ui.screens.ambient.AmbientSlide
import com.nuvio.tv.ui.screens.ambient.applyAmbientMotion
import com.nuvio.tv.ui.screens.ambient.nextAmbientMotion
import com.nuvio.tv.ui.screens.detail.upgradeTmdbImageUrl
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** The new picture fades in over the old one, which stays solid underneath: the art never dips to black. */
private const val PICTURE_FADE_MS = 700

/** Paging quickly: only the title you stop on gets its picture. */
private const val SETTLE_MS = 150L

/** A picture rests this long before it starts to move, then takes this long to cross its path, and back. */
private const val DRIFT_REST_MS = 1_200L
private const val DRIFT_TRAVEL_MS = 18_000L

/** The drift moves a few pixels a second: every other frame is as smooth, for half the drawing. */
private const val DRIFT_STEP_MS = 24L

/** The one request for a slide's picture, so fetching it ahead and showing it share the same copy. */
internal fun heroPictureRequest(context: Context, slide: AmbientSlide, light: Boolean): ImageRequest =
    ImageRequest.Builder(context)
        .data(upgradeTmdbImageUrl(slide.backdropUrl)) // w1280, never TMDB's "original" (up to 4K)
        .size(if (light) 960 else 1280, if (light) 540 else 720)
        .crossfade(false)
        .build()

/** One picture on screen, with its own fade, drift and colour. */
@Stable
private class HeroPicture(val slideId: String, val image: ImageBitmap, val glow: ImageBitmap?, val motion: AmbientMotion, fadeIn: Boolean) {
    val shown = Animatable(if (fadeIn) 0f else 1f)
    val drift = mutableFloatStateOf(0f)
}

/**
 * The full-screen hero's artwork: a picture that slowly zooms and pans, crossfading to the next, under a fade that
 * keeps the text readable and a faint glow in the picture's own colour. After Vesper Home's HeroWall (see
 * HeroLandingShade.kt), moving the way the standby screen does (AmbientMotion.kt).
 *
 * Kept cheap for 2 GB boxes: pictures are decoded at the size they are needed, the shading is painted once, and the
 * drift and fades only change layers, so nothing is measured, recomposed or drawn again for them.
 *
 * @param visible the hero is on screen. Hidden, nothing moves.
 * @param light a small box or Performance Mode: smaller pictures, no glow, and nothing kept while the hero is away.
 * @param moving pictures zoom and pan; off, they only crossfade.
 * @param onAccent the shown picture's colour, for the text over it; null when it has none.
 */
@Composable
internal fun HeroLandingArt(
    slide: AmbientSlide,
    visible: Boolean,
    light: Boolean,
    moving: Boolean,
    context: Context,
    onAccent: (Color?) -> Unit,
    /** The first picture is up, or couldn't be loaded. */
    onPictureShown: () -> Unit,
    modifier: Modifier = Modifier
) {
    val background = NuvioTheme.colors.Background
    val fade by produceState<ImageBitmap?>(null, background) {
        value = withContext(Dispatchers.Default) { bakeHeroFade(background) }
    }
    // Bottom to top; more than one only while the top one fades in.
    val pictures = remember { mutableStateListOf<HeroPicture>() }
    var smooth by remember { mutableStateOf(true) }
    // Let go of while the hero was away: back at once, as part of the page scrolling in.
    var letGo by remember { mutableStateOf(false) }

    LaunchedEffect(slide.id, visible) {
        if (!visible) {
            if (light && pictures.isNotEmpty()) {
                pictures.clear() // the rows want the memory; it comes back from the image cache
                letGo = true
            }
            return@LaunchedEffect
        }
        if (pictures.lastOrNull()?.slideId == slide.id) return@LaunchedEffect
        if (pictures.isNotEmpty()) delay(SETTLE_MS)
        // Until the new picture is ready the old one stays. One that can't be loaded leaves it there.
        val image = loadHeroBitmap(context, slide, light) ?: return@LaunchedEffect onPictureShown()
        val color = loadHeroColor(context, upgradeTmdbImageUrl(slide.backdropUrl))
        val glow = if (light || color == null) null else withContext(Dispatchers.Default) { bakeHeroGlow(heroGlowColor(color)) }
        // One fade at a time: never more than two pictures are drawn, or held.
        snapshotFlow { pictures.size }.first { it <= 1 }
        pictures += HeroPicture(slide.id, image, glow, nextAmbientMotion(pictures.lastOrNull()?.motion), fadeIn = !letGo)
        letGo = false
        onPictureShown()
        onAccent(color?.let { Color(heroAccent(it)) })
    }

    Box(modifier.fillMaxSize().underSideMenu().clipToBounds()) {
        pictures.forEach { picture ->
            key(picture) {
                LaunchedEffect(picture) {
                    picture.shown.animateTo(1f, tween(PICTURE_FADE_MS, easing = LinearEasing))
                    while (pictures.firstOrNull().let { it != null && it !== picture }) pictures.removeAt(0)
                }
                LaunchedEffect(picture, visible, smooth, moving) {
                    if (visible && smooth && moving) driftHeroPicture(picture.drift.floatValue, { picture.drift.floatValue = it }) { smooth = false }
                }
                Image(
                    bitmap = picture.image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = BiasAlignment(0f, -0.85f), // mostly from the top, so faces there are not cut off
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        alpha = picture.shown.value
                        applyAmbientMotion(picture.motion, picture.drift.floatValue)
                    }
                )
            }
        }
        Box(
            Modifier.fillMaxSize().drawBehind {
                val area = IntSize(size.width.toInt(), size.height.toInt())
                fade?.let { drawImage(it, dstSize = area) }
                pictures.forEachIndexed { i, picture ->
                    // The old glow leaves as the new one arrives, in step with the pictures.
                    val above = pictures.getOrNull(i + 1)?.shown?.value ?: 0f
                    picture.glow?.let { drawImage(it, dstSize = area, alpha = picture.shown.value * (1f - above)) }
                }
            }
        )
    }
}

private suspend fun loadHeroBitmap(context: Context, slide: AmbientSlide, light: Boolean): ImageBitmap? =
    (context.imageLoader.execute(heroPictureRequest(context, slide, light)) as? SuccessResult)?.image?.toBitmap()?.asImageBitmap()

/** The picture's own colour, read from a thumbnail of it (the full picture's pixels may be out of reach on the GPU). */
private suspend fun loadHeroColor(context: Context, url: String?): Int? {
    val request = ImageRequest.Builder(context)
        .data(url)
        .size(HERO_COLOR_SAMPLE_WIDTH, HERO_COLOR_SAMPLE_WIDTH * 9 / 16)
        .allowHardware(false)
        .crossfade(false)
        .build()
    val result = context.imageLoader.execute(request) as? SuccessResult ?: return null
    return withContext(Dispatchers.Default) {
        val bitmap = result.image.toBitmap()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        heroArtColor(pixels)
    }
}

/** The colour the carousel would give text over the picture at [url]; it eases from one picture's to the next. */
@Composable
internal fun rememberHeroAccent(url: String?): State<Color> {
    val context = LocalContext.current
    var color by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(url) { color = url?.let { loadHeroColor(context, it) }?.let { Color(heroAccent(it)) } }
    return animateColorAsState(color ?: NuvioTheme.colors.TextPrimary, label = "heroAccent") // theme-check: ok: animation debug label, not shown
}

/** Where a picture is along its path, [travelledMs] after it began to move: eased there and back, without end. */
internal fun heroDriftAt(travelledMs: Float): Float {
    val turn = (travelledMs / DRIFT_TRAVEL_MS) % 2f
    return smoothStep(0f, 1f, if (turn <= 1f) turn else 2f - turn)
}

/**
 * Moves a picture until cancelled. It starts from rest at [from]; [onStruggling] is called once when this box can't
 * keep up, and the pictures then stay still.
 */
private suspend fun driftHeroPicture(from: Float, set: (Float) -> Unit, onStruggling: () -> Unit) {
    // Stopped part of the way (the hero was away): carry on from there rather than jump back.
    val headStart = DRIFT_TRAVEL_MS * inverseSmoothStep(from)
    delay(DRIFT_REST_MS)
    val pace = HeroDriftPace()
    var travelled = headStart
    var last = withFrameNanos { it }
    while (true) {
        delay(DRIFT_STEP_MS)
        val now = withFrameNanos { it }
        val stepMs = (now - last) / 1_000_000f
        last = now
        if (pace.tooSlow(stepMs)) {
            onStruggling()
            return
        }
        travelled += stepMs.coerceAtMost(100f)
        set(heroDriftAt(travelled))
    }
}

/** The x in 0..1 where [smoothStep] gives [value]. */
internal fun inverseSmoothStep(value: Float): Float =
    0.5f - kotlin.math.sin(kotlin.math.asin((1f - 2f * value.coerceIn(0f, 1f))) / 3f)

/** Notices a box that can't draw the drift: over the last [WINDOW] steps, more than a third came late. */
internal class HeroDriftPace {
    private var steps = 0
    private var late = 0

    fun tooSlow(stepMs: Float): Boolean {
        steps++
        if (stepMs > LATE_MS) late++
        if (steps < WINDOW) return false
        val struggling = late * 3 > WINDOW
        steps = 0
        late = 0
        return struggling
    }

    companion object {
        const val WINDOW = 90 // about three seconds
        const val LATE_MS = 67f // a step is 33 ms when all is well
    }
}

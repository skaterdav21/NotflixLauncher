package com.nuvio.tv.ui.screens.home

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import com.nuvio.tv.core.apps.AppBackgroundStore
import com.nuvio.tv.core.apps.AppsRowBackdropStore
import com.nuvio.tv.core.apps.InstalledApp
import com.nuvio.tv.livetv.ui.drawGuideBackdrop
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * While an app on the Home Apps row has the highlight, Home's background changes: a soft glow in the theme's
 * colours (the default), the app's own artwork blurred and dimmed, or the user's wallpaper. It fades away again
 * when the highlight leaves the row.
 * Fork file. The two Apps-row tiles call [reportAppsRowFocus]; HomeScreen makes one call to [AppsRowBackdrop],
 * placed behind the rows.
 */
object AppsRowFocus {
    data class Focus(val app: InstalledApp, val loadImage: suspend (InstalledApp) -> Bitmap?)

    private val _current = MutableStateFlow<Focus?>(null)
    val current: StateFlow<Focus?> = _current.asStateFlow()

    /** Just whether any app has the highlight: changes only on entering or leaving the row, not on every app. */
    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    fun set(focus: Focus) {
        _current.value = focus
        _active.value = true
    }

    /** The backdrop is fully faded in and opaque, so what's under it needn't be drawn. Read only while drawing. */
    var covering by mutableStateOf(false)
        internal set

    /** Clears the focus, but only if it is still [packageName]'s (the next tile may already have taken it). */
    fun clearIf(packageName: String) {
        if (_current.value?.app?.packageName == packageName) {
            _current.value = null
            _active.value = false
        }
    }
}

/** Put on an Apps-row tile's modifier: tells [AppsRowBackdrop] which app has the highlight. */
@Composable
fun Modifier.reportAppsRowFocus(app: InstalledApp, loadImage: suspend (InstalledApp) -> Bitmap?): Modifier {
    DisposableEffect(app.packageName) {
        onDispose { AppsRowFocus.clearIf(app.packageName) }
    }
    return this.onFocusChanged { state ->
        if (state.hasFocus) AppsRowFocus.set(AppsRowFocus.Focus(app, loadImage)) else AppsRowFocus.clearIf(app.packageName)
    }
}

/** Skips drawing this (Modern Home's hero) while the Apps-row backdrop fully covers it. */
fun Modifier.hiddenUnderAppsRowBackdrop(): Modifier = drawWithContent { if (!AppsRowFocus.covering) drawContent() }

/** Put in a branch that draws an opaque backdrop: reports [AppsRowFocus.covering] once [alpha] is full. */
@Composable
private fun ReportCovering(alpha: androidx.compose.runtime.State<Float>) {
    LaunchedEffect(alpha) {
        androidx.compose.runtime.snapshotFlow { alpha.value >= 1f }.collect { AppsRowFocus.covering = it }
    }
    DisposableEffect(Unit) { onDispose { AppsRowFocus.covering = false } }
}

/**
 * [coverHero]: also paints an opaque black base (Modern Home, where a hero picture sits behind). Returns whether an
 * app is highlighted. The picture itself is drawn in its own composable: a composable that returns a value has no
 * scope of its own, so every state read in here would recompose the whole Home screen around it (once per frame
 * of the fade, and once per app passed on the row: the lag on reaching the Apps row).
 */
@Composable
fun AppsRowBackdrop(coverHero: Boolean = false): Boolean {
    AppsRowBackdropLayer(coverHero)
    return AppsRowFocus.active.collectAsState().value
}

@Composable
private fun AppsRowBackdropLayer(coverHero: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    AppsRowBackdropStore.ensureLoaded(context)
    AppBackgroundStore.ensureLoaded(context)
    val mode by AppsRowBackdropStore.mode.collectAsState()
    val savedWallpaper by AppsRowBackdropStore.wallpaper.collectAsState()
    val ownBackgrounds by AppBackgroundStore.files.collectAsState()
    val showIcon = mode == com.nuvio.tv.core.apps.AppsBackdropMode.ARTWORK
    // Custom with no picture chosen yet shows the glow.
    val wallpaperName = savedWallpaper?.takeIf { mode == com.nuvio.tv.core.apps.AppsBackdropMode.CUSTOM }
    val active by AppsRowFocus.active.collectAsState()
    // The fade is read only while drawing (graphicsLayer), so it doesn't recompose anything.
    val alpha = animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        // Quick in, so the last show's picture is barely seen on the way into the row; slower out.
        animationSpec = tween(durationMillis = if (active) 200 else 450),
        label = "appsRowBackdrop"
    )
    val focus by AppsRowFocus.current.collectAsState()
    // Keep showing the last app while the picture fades out. Switch to another app's picture only once the highlight
    // has rested on it: scrolling along the row used to load and fade in a picture for every app passed on the way.
    var shown by remember { mutableStateOf<AppsRowFocus.Focus?>(null) }
    LaunchedEffect(focus?.app?.packageName) {
        val next = focus ?: return@LaunchedEffect
        if (shown != null) kotlinx.coroutines.delay(250)
        shown = next
    }
    val current = shown
    // A background picked for this app (its long-press menu) wins over everything else.
    val ownName = current?.app?.packageName?.let { ownBackgrounds[it] }
    if (ownName == null && !showIcon && wallpaperName == null) {
        // Neither the app's artwork nor a picture: a dim version of the Live TV guide's glow in the theme's colours,
        // instead of leaving the last show's picture behind the apps. Painted once into a half-size picture (as the
        // guide does), then only copied: drawn straight from its six full-screen gradients every frame, it took about
        // 100 ms a frame on the Onn (gfxinfo). Faded per draw so the fade needs no full-screen buffer.
        // Built here, not with the guide's resolveBackdrop: that turns plain black on black themes.
        val colors = com.nuvio.tv.ui.theme.NuvioTheme.colors
        val style = remember(colors.Secondary, colors.SecondaryVariant) { glowStyle(colors.Secondary, colors.SecondaryVariant) }
        ReportCovering(alpha) // The glow's base colour is opaque
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    this.alpha = alpha.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .drawWithCache {
                    val w = size.width.toInt().coerceAtLeast(1)
                    val h = size.height.toInt().coerceAtLeast(1)
                    val bw = (w / 2).coerceAtLeast(1)
                    val bh = (h / 2).coerceAtLeast(1)
                    val glow = ImageBitmap(bw, bh)
                    CanvasDrawScope().draw(this, layoutDirection, Canvas(glow), Size(bw.toFloat(), bh.toFloat())) {
                        drawGuideBackdrop(style, bw.toFloat(), bh.toFloat())
                        drawRect(Color.Black.copy(alpha = GLOW_DIM))
                    }
                    onDrawBehind { drawImage(glow, dstSize = IntSize(w, h)) }
                }
        )
        return
    }
    val picture by produceState<Bitmap?>(initialValue = null, ownName, wallpaperName) {
        value = (ownName ?: wallpaperName)?.let { AppsRowBackdropStore.loadWallpaper(context, it) }
    }
    val bitmap by produceState<Bitmap?>(initialValue = null, current?.app?.packageName, current?.app?.iconKey, showIcon, ownName) {
        value = if (current != null && showIcon && ownName == null) current.loadImage(current.app) else null
    }
    // A picture (the app's own, or the Apps row's) replaces the app's artwork.
    val art = picture ?: bitmap ?: return
    if (coverHero) ReportCovering(alpha) // Opaque only over its black base
    // No blur and no layers: on Android 12+ (Google TV) a full-screen blur, inside two full-screen alpha buffers, was
    // redrawn every frame of the fade and of the page's scroll on and off the row, which the Onn's GPU can't keep up
    // with (the slow move to and from the row). The enlarged artwork is soft already, as it always was on Android 11.
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                this.alpha = alpha.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .then(if (coverHero) Modifier.background(Color.Black) else Modifier)
    ) {
        Image(
            bitmap = art.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = 0.85f,
            modifier = Modifier.fillMaxSize()
        )
        // Darker toward the bottom, where the rows and their names are.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.15f), Color.Black.copy(alpha = 0.6f))
                    )
                )
        )
    }
}

/** The guide's "auto" backdrop key for these theme colours (as in 1.2.5 beta 8). */
private fun glowStyle(a: Color, b: Color): String {
    fun key(c: Color) = androidx.compose.ui.graphics.lerp(c, Color.Black, 0.25f).toArgb().toLong() and 0xFFFFFFFFL
    return "auto:${key(a)}:${key(b)}"
}

/** How much the glow is darkened toward black: the guide's own glow is brighter than Nuvio's black pages. */
private const val GLOW_DIM = 0.5f

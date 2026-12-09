package com.nuvio.tv.ui.screens.home

import android.graphics.Bitmap
import android.os.Build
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.nuvio.tv.core.apps.AppBackgroundStore
import com.nuvio.tv.core.apps.AppsRowBackdropStore
import com.nuvio.tv.core.apps.InstalledApp
import com.nuvio.tv.livetv.ui.drawGuideBackdrop
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Launcher: while an app on the Home Apps row has the highlight, Home's background changes: a soft glow in the theme's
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
        animationSpec = tween(durationMillis = 450),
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
        // instead of leaving the last show's picture behind the apps. Drawn by the GPU straight from its gradients (no
        // picture painted on the main thread each time the row is reached), dimmed toward Nuvio's black, and faded
        // per draw so the fade needs no full-screen buffer.
        // Built here, not with the guide's resolveBackdrop: that turns plain black on black themes.
        val colors = com.nuvio.tv.ui.theme.NuvioTheme.colors
        val style = remember(colors.Secondary, colors.SecondaryVariant) { glowStyle(colors.Secondary, colors.SecondaryVariant) }
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    this.alpha = alpha.value
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .drawWithCache {
                    onDrawBehind {
                        drawGuideBackdrop(style, size.width, size.height)
                        drawRect(Color.Black.copy(alpha = GLOW_DIM))
                    }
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
    // A picture (the app's own, or the Apps row's) replaces the app's artwork; it is not blurred.
    val art = picture ?: bitmap ?: return
    val isPicture = picture != null
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha.value }
            .then(if (coverHero) Modifier.background(Color.Black) else Modifier)
    ) {
        Image(
            bitmap = art.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            // Blur works on Android 12 and up; older versions just show the enlarged, soft picture.
            modifier = Modifier
                .fillMaxSize()
                .then(if (!isPicture && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(5.dp) else Modifier)
                .alpha(0.85f)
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

package com.nuvio.tv.youtube

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import com.nuvio.tv.mobile.MobileMode
import com.nuvio.tv.music.InAppMusic
import com.nuvio.tv.ui.components.findActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Phone: what makes an upright nuTube video and the small window look like one picture that moves, though the player's
 * page and the window are two players. Pulled down, the video passes over a copy of the page it was opened from, and the
 * window starts with the video's last picture ([frame]) in the place it was let go. Opened again, the window itself grows
 * to the video's place at the top and stays there until the player's own picture plays.
 *
 * Everything here runs on the main thread.
 */
object NuTubeHandoff {
    /** The page under the player, as it last looked; null when there is none to show. */
    internal var page by mutableStateOf<ImageBitmap?>(null)
        private set
    private var pageRoute: String? = null

    /** The video that is on its way to the window: the window shows before its sound is handed over. */
    var shrinking by mutableStateOf<String?>(null)
        private set
    /** The video whose window grows to its place in the upright player. */
    var growing by mutableStateOf<String?>(null)
        private set
    /** The last picture of [frameOf], for the window until it has its own. */
    internal var frame by mutableStateOf<ImageBitmap?>(null)
        private set
    private var frameOf: String? = null
    private val scope: CoroutineScope by lazy { CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate) }
    private var giveUp: Job? = null

    fun frameFor(videoId: String): ImageBitmap? = frame.takeIf { frameOf == videoId }

    /** The window has its own picture. */
    fun frameDone(videoId: String) { if (frameOf == videoId) { frame = null; frameOf = null } }

    private fun works(context: Context) = MobileMode.isPhoneDevice(context) && NuTubeUpright.enabled(context) &&
        context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT

    /** The page changed. A video opening over a page keeps a copy of that page, which is still what the screen shows. */
    fun onRoute(context: Context, from: String?, to: String?, nuTubeVideo: Boolean) {
        val wasPlayer = from.isPlayer()
        if (!to.isPlayer()) {
            grown()
            if (shrinking == null) forgetPage()
            return
        }
        if (wasPlayer) return
        // Opened from the window, a copy would have the window in it: the one from before does, of the same page.
        if (growing != null && pageRoute == from) return
        forgetPage()
        val activity = context.findActivity()
        if (!nuTubeVideo || growing != null || activity == null || !works(context)) return
        pageRoute = from
        scope.launch {
            copyWindow(activity)?.let { if (pageRoute == from) page = it }
            Log.d(TAG, "page under the video kept: ${page != null}")
        }
    }

    private fun forgetPage() { page = null; pageRoute = null }

    /** The upright video was pulled down to the small window: it carries on there. */
    fun toWindow(context: Context, activity: Activity?, videoId: String?, playing: Boolean, carryOn: ((NuTubeBackground.CarryOn) -> Unit)?) {
        NuTubeBackground.shrunk(context, playing)
        shrink(activity, videoId) { carryOn?.invoke(NuTubeBackground.CarryOn.WINDOW) }
    }

    /** The upright video has arrived where the window sits: the window takes over from it, then [leave] closes the player. */
    fun shrink(activity: Activity?, videoId: String?, leave: () -> Unit) {
        if (activity == null || videoId == null) { leave(); return }
        scope.launch {
            frame = videoPicture(activity)
            frameOf = videoId
            shrinking = videoId
            // On screen before the player goes.
            delay(DRAWN_MS)
            leave()
            giveUp?.cancel()
            giveUp = scope.launch {
                // Nothing to carry on after all (the video's very end).
                withTimeoutOrNull(CARRY_MS) { NuTubeBackground.videoId.first { it == videoId } }
                delay(PAGE_MS)
                shrinking = null
                // Kept while the window is there: the video can go back into the player over the same page.
                if (NuTubeBackground.videoId.value == null && !NuTubeBackground.currentRoute.isPlayer()) forgetPage()
            }
        }
    }

    /** The window's full-screen button. True when the window grows into the upright player. */
    fun grow(context: Context, videoId: String): Boolean {
        if (!works(context)) return false
        shrinking = null
        growing = videoId
        InAppMusic.playAlongside(true)
        return true
    }

    /** The player plays: the window is no longer needed. */
    fun grown() {
        if (growing == null) return
        growing = null
        InAppMusic.playAlongside(false)
    }

    /** Where the player of [videoId] starts when it takes over from its window: a moment ahead, for the time it takes to load. */
    fun startOf(videoId: String?): Long? =
        if (videoId == null || videoId != growing || videoId == NuTubeLiveWindow.videoId) null else InAppMusic.currentPositionMs().takeIf { it > 0L }?.plus(LOADING_MS)

    private fun String?.isPlayer() = this?.startsWith("player") == true

    private const val LOADING_MS = 1_500L
    private const val DRAWN_MS = 40L
    private const val CARRY_MS = 1_500L
    /** The copy of the page stays this long, until the page itself is drawn. */
    private const val PAGE_MS = 450L
}

/** The page under an upright video, seen while the video is pulled away from it. */
internal fun Modifier.nuTubePageUnder(): Modifier = composed {
    var at by remember { mutableStateOf(Offset.Zero) }
    onGloballyPositioned { at = it.positionInWindow() }.drawBehind {
        val pulled = NuTubeShrink.amount
        val page = NuTubeHandoff.page
        if (pulled > 0f && page != null) {
            drawPage(page, at)
            drawRect(Color.Black, alpha = (1f - pulled) * PAGE_DIM) // theme-check: ok: a shade over the page, not a colour of it
        }
    }
}

/** The same copy, over the page while it is built again under the small window; then it fades into the page itself. */
@Composable
internal fun BoxScope.NuTubePageCopy() {
    val showing = NuTubeHandoff.shrinking != null
    val last = remember { mutableStateOf<ImageBitmap?>(null) }
    val alpha = remember { Animatable(0f) }
    if (showing) last.value = NuTubeHandoff.page
    LaunchedEffect(showing) {
        if (showing) alpha.snapTo(1f) else if (last.value != null) {
            alpha.animateTo(0f, tween(FADE_MS))
            last.value = null
        }
    }
    val page = last.value ?: return
    var at by remember { mutableStateOf(Offset.Zero) }
    Canvas(Modifier.matchParentSize().onGloballyPositioned { at = it.positionInWindow() }.graphicsLayer { this.alpha = if (showing) 1f else alpha.value }) {
        drawPage(page, at)
    }
}

private fun DrawScope.drawPage(page: ImageBitmap, at: Offset) = translate(-at.x, -at.y) { drawImage(page) }

private const val PAGE_DIM = 0.6f
private const val FADE_MS = 150

private suspend fun copyWindow(activity: Activity): ImageBitmap? {
    val decor = activity.window.decorView
    if (decor.width <= 0 || decor.height <= 0) return null
    val copy = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
    return copied { PixelCopy.request(activity.window, copy, it, Handler(Looper.getMainLooper())) }?.let { copy.asImageBitmap() }
}

/** What the player's own surface shows now. */
private suspend fun videoPicture(activity: Activity): ImageBitmap? {
    val surface = activity.window.decorView.surfaces().maxByOrNull { it.width * it.height } ?: return null
    if (surface.width <= 0 || surface.height <= 0) return null
    val copy = Bitmap.createBitmap(surface.width, surface.height, Bitmap.Config.ARGB_8888)
    return copied { PixelCopy.request(surface, copy, it, Handler(Looper.getMainLooper())) }?.let { copy.asImageBitmap() }
}

/** Runs one PixelCopy; null when it failed or took too long. It throws while there is no surface to copy. */
private suspend fun copied(start: (PixelCopy.OnPixelCopyFinishedListener) -> Unit): Unit? = withTimeoutOrNull(COPY_MS) {
    suspendCancellableCoroutine { done ->
        runCatching {
            start {
                if (it != PixelCopy.SUCCESS) Log.w(TAG, "no copy of the screen: $it")
                if (done.isActive) done.resume(if (it == PixelCopy.SUCCESS) Unit else null)
            }
        }.onFailure {
            Log.w(TAG, "no copy of the screen", it)
            if (done.isActive) done.resume(null)
        }
    }
}

private const val TAG = "NuTubeHandoff"
private const val COPY_MS = 600L

private fun View.surfaces(): List<SurfaceView> = when {
    !isShown -> emptyList()
    this is SurfaceView -> listOf(this)
    this is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).surfaces() }
    else -> emptyList()
}

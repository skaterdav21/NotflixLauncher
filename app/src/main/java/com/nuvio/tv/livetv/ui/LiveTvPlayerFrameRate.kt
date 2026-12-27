package com.nuvio.tv.livetv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.size
import androidx.compose.ui.input.key.key
import kotlinx.coroutines.delay

/**
 * Match frame rate: while the player is on screen, asks the TV for a display mode whose refresh
 * rate fits the video (24 → 24 Hz, 25 → 50 Hz, 30 → 60 Hz…). [restore] ("On start/stop"): puts
 * the original mode back when the player closes; otherwise ("On start") the TV stays switched.
 * With [matchResolution] the TV's resolution follows the picture too (the smallest size that fits it, never below 720p),
 * and a changed resolution is always put back when the player closes, so the guide and Home aren't left at 720p.
 */
@Composable
internal fun MatchFrameRate(
    enabled: Boolean,
    fps: Float,
    restore: Boolean,
    channelKey: String? = null,
    matchResolution: Boolean = false,
    videoWidth: Int = 0,
    videoHeight: Int = 0,
    diagnostics: () -> String = { "" },
    pause: () -> Boolean = { false },
    resume: (Boolean) -> Unit = {}
) {
    if (com.nuvio.tv.mobile.rememberIsPhoneDevice()) return // PhonePicture.kt
    val context = androidx.compose.ui.platform.LocalContext.current
    val activity = remember(context) {
        var c: android.content.Context? = context
        while (c is android.content.ContextWrapper && c !is android.app.Activity) c = c.baseContext
        c as? android.app.Activity
    } ?: return
    val originalMode = remember { activity.window.attributes.preferredDisplayModeId }
    val restoreNow = androidx.compose.runtime.rememberUpdatedState(restore)
    // Set once this player has changed the TV's resolution (not just its refresh rate).
    val resolutionChanged = remember { booleanArrayOf(false) }
    DisposableEffect(Unit) {
        onDispose {
            if (!restoreNow.value && !resolutionChanged[0]) return@onDispose
            val attrs = activity.window.attributes
            if (attrs.preferredDisplayModeId != originalMode) {
                attrs.preferredDisplayModeId = originalMode
                activity.window.attributes = attrs
            }
        }
    }
    // Say why nothing happened, so the Start-Up Report shows which part is missing.
    val fpsNow = androidx.compose.runtime.rememberUpdatedState(fps)
    val diagnosticsNow = androidx.compose.runtime.rememberUpdatedState(diagnostics)
    LaunchedEffect(enabled, channelKey) {
        if (!enabled) return@LaunchedEffect
        delay(20_000)
        if (fpsNow.value <= 0f) com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
            "Match frame rate: still waiting for usable frame timing; will retry while playing (" + diagnosticsNow.value() + ")"
        )
    }
    // The per-channel stabilizer has already normalized and confirmed the rate.
    val target = fps
    LaunchedEffect(enabled, target, channelKey, matchResolution, videoWidth, videoHeight) {
        if (!enabled || target <= 0f) return@LaunchedEffect
        // The picture size is needed to pick a resolution; it arrives with the first frames.
        if (matchResolution && (videoWidth <= 0 || videoHeight <= 0)) return@LaunchedEffect
        val fps = target
        // The window's own display (what the switch applies to).
        @Suppress("DEPRECATION")
        val display = activity.window?.decorView?.display ?: activity.windowManager.defaultDisplay ?: return@LaunchedEffect
        val current = display.mode
        val candidates = display.supportedModes.filter {
            it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight
        }
        // With Match resolution: the sizes that hold the picture (never under 720p), smallest first. A picture bigger
        // than anything the display offers stays at the current size.
        val resolutionGroups: List<List<android.view.Display.Mode>> =
            if (matchResolution) {
                display.supportedModes
                    .filter { it.physicalWidth >= videoWidth && it.physicalHeight >= videoHeight && it.physicalHeight >= 720 }
                    .groupBy { it.physicalWidth to it.physicalHeight }
                    .entries.sortedBy { it.key.first.toLong() * it.key.second }
                    .map { it.value }
                    .ifEmpty { listOf(candidates) }
            } else listOf(candidates)
        // The refresh rates that show every frame for the same time: a whole multiple of the
        // frame rate (25 fps: 25, 50, 75 Hz; 29.97 fps: 59.94 Hz). Close enough counts, but an
        // exact match wins (59.94 over 60 Hz for 29.97 fps, which otherwise skips a frame every
        // 16 seconds). Of those, the highest up to 60 Hz: sports at 25 fps are usually
        // interlaced and move 50 times a second, so 25 Hz stuttered where 50 Hz is smooth.
        fun error(refresh: Float): Float = (1..4).minOf { k -> kotlin.math.abs(refresh - fps * k) }
        // The first (smallest) size that has a refresh rate that fits.
        val best = resolutionGroups.firstNotNullOfOrNull { group ->
            group.filter { error(it.refreshRate) <= 0.6f }.sortedWith(
                compareBy<android.view.Display.Mode>(
                    { if (error(it.refreshRate) < 0.02f) 0 else 1 },
                    { if (it.refreshRate <= 61f) 0 else 1 },
                    { -it.refreshRate }
                )
            ).firstOrNull()
        }
        if (best == null) {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                "Match frame rate: video %.3f fps, but at %dx%d this box only offers ".format(fps, current.physicalWidth, current.physicalHeight) +
                    candidates.map { it.refreshRate }.distinct().sorted().joinToString(", ") { "%.2f Hz".format(it) } +
                    " (other resolutions: " + display.supportedModes.size + " modes in all)"
            )
            return@LaunchedEffect
        }
        if (best.modeId == current.modeId) {
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Match frame rate: video %.3f fps, display already at %.3f Hz".format(fps, current.refreshRate))
            return@LaunchedEffect
        }
        if (best.physicalWidth != current.physicalWidth || best.physicalHeight != current.physicalHeight) {
            resolutionChanged[0] = true
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                "Match resolution: video %dx%d, display %dx%d → %dx%d".format(
                    videoWidth, videoHeight, current.physicalWidth, current.physicalHeight, best.physicalWidth, best.physicalHeight
                )
            )
        }
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
            "Match frame rate: video %.3f fps, display %.3f Hz → %.3f Hz".format(fps, current.refreshRate, best.refreshRate)
        )
        // Paused while the TV switches, then on again once it has (or after a few seconds).
        val wasPlaying = pause()
        fun ask() {
            val attrs = activity.window.attributes
            attrs.preferredDisplayModeId = best.modeId
            activity.window.attributes = attrs
        }
        fun now(): android.view.Display.Mode? = activity.window?.decorView?.display?.mode
        try {
            ask()
            var switched = false
            var stable = 0
            for (i in 0 until 40) {
                delay(100)
                if (now()?.let { it.modeId == best.modeId || kotlin.math.abs(it.refreshRate - best.refreshRate) < 0.05f } == true) {
                    if (++stable >= 3) { switched = true; break }
                } else stable = 0
            }
            if (!switched) {
                // Asked once more: some boxes miss a request made while the picture is busy.
                ask()
                for (i in 0 until 30) {
                    delay(100)
                    if (now()?.modeId == best.modeId) { switched = true; break }
                }
            }
            if (!switched) {
                val after = now()
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                    "Match frame rate: asked for %.3f Hz but the display stayed at %.3f Hz (the box didn't switch: check its own display settings, e.g. Match content frame rate)".format(best.refreshRate, after?.refreshRate ?: 0f)
                )
            }
        } finally {
            resume(wasPlaying)
        }
    }
}

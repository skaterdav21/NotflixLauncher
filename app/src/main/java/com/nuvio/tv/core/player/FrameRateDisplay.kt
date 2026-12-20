package com.nuvio.tv.core.player

import android.app.Activity
import android.os.Build
import android.util.Log
import android.view.Display
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import com.nuvio.tv.core.player.FrameRateUtils.DisplayModeSpec
import com.nuvio.tv.core.player.FrameRateUtils.DisplayModeSwitchResult

internal fun FrameRateUtils.matchesTargetRefresh(refreshRate: Float, target: Float): Boolean {
    val tolerance = max(REFRESH_MATCH_MIN_TOLERANCE_HZ, target * 0.003f)
    return abs(refreshRate - target) <= tolerance
}
internal fun FrameRateUtils.pickBestForTarget(modes: List<DisplayModeSpec>, target: Float): DisplayModeSpec? {
    if (target <= 0f) return null
    val closest = modes.minByOrNull { abs(it.refreshRate - target) } ?: return null
    return if (matchesTargetRefresh(closest.refreshRate, target)) closest else null
}
internal fun FrameRateUtils.refreshError(refreshRate: Float, target: Float): Float = abs(refreshRate - target) / target
internal fun FrameRateUtils.refreshWeight(refresh: Float, fps: Float): Float {
    if (fps <= 0f || refresh <= 0f) return Float.MAX_VALUE
    val div = refresh / fps
    if (div < 0.5f) return (fps - refresh) / fps

    val candidateRatios = floatArrayOf(1.0f, 2.0f, 2.5f, 3.0f, 4.0f, 5.0f, 6.0f)
    var minCadenceError = Float.MAX_VALUE
    for (m in candidateRatios) {
        val err = abs(div / m - 1f)
        if (err < minCadenceError) {
            minCadenceError = err
        }
    }

    var weight = minCadenceError

    val isCinemaOrNtscContent = fps in 23.5f..24.5f || fps in 29.5f..30.5f || fps in 59.5f..60.5f
    val isPalRefresh = abs(refresh - 25.0f) <= 0.1f || abs(refresh - 50.0f) <= 0.1f
    if (isCinemaOrNtscContent && isPalRefresh) {
        weight += 0.5f
    }

    if (refresh > 60f && div > 1f) {
        weight += div / 10000f
    }
    return weight
}
internal fun FrameRateUtils.recordOriginalMode(display: Display) {
    if (originalModeId == null) {
        originalModeId = display.mode.modeId
    }
}
/**
 * Refine ambiguous cinema rates for the current display capabilities.
 * Useful when probe reports ~24.x but panel supports both 23.976 and 24.000.
 */
fun FrameRateUtils.refineFrameRateForDisplay(
    activity: Activity,
    detectedFps: Float,
    prefer23976Near24: Boolean = false
): Float {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return detectedFps
    if (detectedFps !in 23.5f..24.5f) return detectedFps

    return try {
        val window = activity.window ?: return detectedFps
        val display = window.decorView.display ?: return detectedFps
        val activeMode = display.mode
        val sameSizeModes = display.supportedModes.filter {
            it.physicalWidth == activeMode.physicalWidth &&
                it.physicalHeight == activeMode.physicalHeight
        }.map { it.toSpec() }
        if (sameSizeModes.isEmpty()) return detectedFps

        val has23976 = pickBestForTarget(sameSizeModes, NTSC_FILM_FPS) != null
        val has24 = pickBestForTarget(sameSizeModes, CINEMA_24_FPS) != null

        when {
            has23976 && has24 -> {
                if (prefer23976Near24) {
                    NTSC_FILM_FPS
                } else if (abs(detectedFps - NTSC_FILM_FPS) <= abs(detectedFps - CINEMA_24_FPS)) {
                    NTSC_FILM_FPS
                } else {
                    CINEMA_24_FPS
                }
            }
            has23976 -> NTSC_FILM_FPS
            has24 -> CINEMA_24_FPS
            else -> detectedFps
        }
    } catch (_: Exception) {
        detectedFps
    }
}
internal fun FrameRateUtils.chooseBestModeForFrameRate(
    activeMode: DisplayModeSpec,
    modes: List<DisplayModeSpec>,
    frameRate: Float
): DisplayModeSpec {
    val modeExact = pickBestForTarget(modes, frameRate)
    val modeDouble = pickBestForTarget(modes, frameRate * 2f)
    val modePulldown = pickBestForTarget(modes, frameRate * 2.5f)
    val pulldownError = modePulldown?.let { refreshError(it.refreshRate, frameRate * 2.5f) } ?: Float.MAX_VALUE
    // Lowest clean multiple first (24 fps: 72, 96, 120, 144 Hz), before 3:2 pulldown at 60 Hz,
    // but only when it matches the frame rate at least as closely as the pulldown mode does.
    val modeMultiple = CLEAN_REFRESH_MULTIPLES.firstNotNullOfOrNull { multiple ->
        val target = frameRate * multiple
        pickBestForTarget(modes, target)
            ?.takeIf { refreshError(it.refreshRate, target) <= pulldownError + REFRESH_ERROR_SLACK }
    }
    val modeFallback = modes.minByOrNull { refreshWeight(it.refreshRate, frameRate) }
    return modeExact ?: modeDouble ?: modeMultiple ?: modePulldown ?: modeFallback ?: activeMode
}
internal fun FrameRateUtils.hasValidVideoSize(videoWidth: Int?, videoHeight: Int?): Boolean {
    return (videoWidth ?: 0) > 0 && (videoHeight ?: 0) > 0
}
internal fun FrameRateUtils.normalizedSize(width: Int, height: Int): Pair<Int, Int> {
    return if (width >= height) width to height else height to width
}
internal fun FrameRateUtils.resolutionCandidateGroups(
    modes: List<DisplayModeSpec>,
    videoWidth: Int,
    videoHeight: Int
): List<List<DisplayModeSpec>> {
    if (modes.isEmpty()) return emptyList()
    val (targetWidth, targetHeight) = normalizedSize(videoWidth, videoHeight)

    fun area(mode: DisplayModeSpec): Long {
        val (normalizedWidth, normalizedHeight) = normalizedSize(mode.width, mode.height)
        return normalizedWidth.toLong() * normalizedHeight.toLong()
    }

    fun fits(mode: DisplayModeSpec): Boolean {
        val (modeWidth, modeHeight) = normalizedSize(mode.width, mode.height)
        return modeWidth >= targetWidth && modeHeight >= targetHeight
    }

    // Never below 720p when the display offers 720p or larger.
    val eligible = modes.filter { min(it.width, it.height) >= RESOLUTION_MATCH_MIN_SHORT_SIDE }
        .ifEmpty { modes }
    val fitting = eligible.filter { fits(it) }
    if (fitting.isNotEmpty()) {
        return fitting.groupBy { area(it) }.toSortedMap().values.toList()
    }

    val maxArea = eligible.maxOf { area(it) }
    return listOf(eligible.filter { area(it) == maxArea })
}
internal fun FrameRateUtils.selectDisplayMode(
    modes: List<DisplayModeSpec>,
    activeMode: DisplayModeSpec,
    frameRate: Float,
    videoWidth: Int?,
    videoHeight: Int?,
    resolutionMatchingEnabled: Boolean
): DisplayModeSpec? {
    if (resolutionMatchingEnabled && hasValidVideoSize(videoWidth, videoHeight)) {
        val sizeGroups = resolutionCandidateGroups(
            modes = modes,
            videoWidth = videoWidth ?: activeMode.width,
            videoHeight = videoHeight ?: activeMode.height
        )
        if (sizeGroups.isEmpty()) return null
        // Frame rate first: the smallest size that shows the rate exactly or doubled.
        for (group in sizeGroups) {
            (pickBestForTarget(group, frameRate) ?: pickBestForTarget(group, frameRate * 2f))
                ?.let { return it }
        }
        return chooseBestModeForFrameRate(activeMode, sizeGroups.first(), frameRate)
    }

    val sameSizeModes = modes.filter {
        it.width == activeMode.width && it.height == activeMode.height
    }
    if (sameSizeModes.isEmpty()) return null
    if (!resolutionMatchingEnabled && sameSizeModes.size <= 1) return null
    return chooseBestModeForFrameRate(activeMode, sameSizeModes, frameRate)
}
suspend fun FrameRateUtils.matchFrameRateAndWait(
    activity: Activity,
    frameRate: Float,
    videoWidth: Int? = null,
    videoHeight: Int? = null,
    resolutionMatchingEnabled: Boolean = false
): DisplayModeSwitchResult? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
    if (frameRate <= 0f) return null

    val switchPlan = withContext(Dispatchers.Main) {
        val window = activity.window ?: return@withContext null
        val display = window.decorView.display ?: return@withContext null
        val activeMode = display.mode
        val supportedModes = display.supportedModes.toList()

        val selected = selectDisplayMode(
            modes = supportedModes.map { it.toSpec() },
            activeMode = activeMode.toSpec(),
            frameRate = frameRate,
            videoWidth = videoWidth,
            videoHeight = videoHeight,
            resolutionMatchingEnabled = resolutionMatchingEnabled
        )
        val modeBest = selected?.let { spec ->
            supportedModes.firstOrNull { it.modeId == spec.modeId }
                ?: activeMode.takeIf { it.modeId == spec.modeId }
        }
        if (modeBest == null) {
            return@withContext Pair<Display.Mode?, DisplayModeSwitchResult?>(
                null,
                DisplayModeSwitchResult(activeMode)
            )
        }
        recordOriginalMode(display)
        if (modeBest.modeId == activeMode.modeId) {
            Log.d(TAG, "Display already at optimal rate ${activeMode.refreshRate}Hz for ${frameRate}fps")
            return@withContext Pair<Display.Mode?, DisplayModeSwitchResult?>(
                null,
                DisplayModeSwitchResult(activeMode)
            )
        }

        Log.d(
            TAG,
            "Switching display mode: ${activeMode.refreshRate}Hz -> ${modeBest.refreshRate}Hz " +
                "(video ${frameRate}fps)"
        )

        val layoutParams = window.attributes
        layoutParams.preferredDisplayModeId = modeBest.modeId
        window.attributes = layoutParams
        Pair(modeBest, null)
    } ?: return null

    val immediateResult = switchPlan.second
    if (immediateResult != null) return immediateResult

    val expectedMode = switchPlan.first ?: return null
    var stablePolls = 0
    var lastMode: Display.Mode? = null
    val start = System.currentTimeMillis()

    while (System.currentTimeMillis() - start < SWITCH_TIMEOUT_MS) {
        val mode = withContext(Dispatchers.Main) {
            activity.window?.decorView?.display?.mode
        } ?: break

        lastMode = mode
        val modeStable =
            mode.modeId == expectedMode.modeId ||
                matchesTargetRefresh(mode.refreshRate, expectedMode.refreshRate)
        if (modeStable) {
            stablePolls += 1
            if (stablePolls >= SWITCH_REQUIRED_STABLE_POLLS) {
                Log.d(
                    TAG,
                    "Display mode switch stabilized at ${mode.refreshRate}Hz (modeId=${mode.modeId})"
                )
                return DisplayModeSwitchResult(mode)
            }
        } else {
            stablePolls = 0
        }
        delay(SWITCH_POLL_INTERVAL_MS)
    }

    val fallbackMode = lastMode ?: expectedMode
    Log.w(
        TAG,
        "Display mode polling timed out after ${SWITCH_TIMEOUT_MS}ms, using ${fallbackMode.refreshRate}Hz"
    )
    return DisplayModeSwitchResult(fallbackMode)
}
fun FrameRateUtils.cleanupDisplayListener() {
    // Kept for API compatibility with existing call sites.
}
fun FrameRateUtils.clearOriginalDisplayMode() {
    originalModeId = null
}
fun FrameRateUtils.restoreOriginalDisplayMode(activity: Activity): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
    val targetModeId = originalModeId ?: return false

    return try {
        val window = activity.window ?: return false
        val display = window.decorView.display ?: return false
        if (display.mode.modeId == targetModeId) {
            originalModeId = null
            true
        } else {
            cleanupDisplayListener()
            val layoutParams = window.attributes
            layoutParams.preferredDisplayModeId = targetModeId
            window.attributes = layoutParams
            originalModeId = null
            true
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to restore display mode", e)
        false
    }
}

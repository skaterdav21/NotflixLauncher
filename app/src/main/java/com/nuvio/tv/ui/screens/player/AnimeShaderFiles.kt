/*
 * Ported from NuvioMobile-Enhanced (https://github.com/luqmanfadlli/NuvioMobile-Enhanced), GPL-3.0.
 * The Anime4K shaders in assets/anime4k are from the Anime4K project (MIT); see assets/licenses.
 */
package com.nuvio.tv.ui.screens.player

import android.content.Context
import android.os.Build
import android.util.Log
import android.view.WindowManager
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Anime4K shaders for libmpv. mpv reads the GLSL files itself; this copies them out of the APK and lists them in the
 * order the passes run: line sharpen (Restore, Darken, Thin), then CNN upscale, then the final line sharpen.
 */
internal object AnimeShaderFiles {
    private const val ASSET_DIR = "anime4k"
    private const val RESTORE_SHADER = "Anime4K_Restore_CNN_S.glsl"
    private const val DARKEN_SHADER = "Anime4K_Darken_HQ.glsl"
    private const val THIN_SHADER = "Anime4K_Thin_HQ.glsl"
    private const val UPSCALE_SHADER = "Anime4K_Upscale_CNN_x2_S.glsl"
    private const val FINAL_SHARPEN_SHADER = "Nuvio_Line_Sharpen.glsl"
    private const val UPSCALE_CONDITION = "//!WHEN OUTPUT.w MAIN.w / 1.200 > OUTPUT.h MAIN.h / 1.200 > *"
    internal const val MINIMUM_LONG_SIDE = 2560
    internal const val MINIMUM_SHORT_SIDE = 1440

    /** The mpv `glsl-shaders` value for the chosen options, or empty when neither is on. */
    fun mpvShaderValue(context: Context, upscale: Boolean, lineSharpen: Boolean): String {
        val names = buildList {
            if (lineSharpen) addAll(listOf(RESTORE_SHADER, DARKEN_SHADER, THIN_SHADER))
            if (upscale) add(UPSCALE_SHADER)
            if (lineSharpen) add(FINAL_SHARPEN_SHADER)
        }
        return names.mapNotNull { name -> runCatching { copyOut(context, name) }.getOrNull() }
            .joinToString(":")
    }

    private fun copyOut(context: Context, name: String): String {
        val source = context.assets.open("$ASSET_DIR/$name").bufferedReader().use { it.readText() }
        val bytes = (if (name == UPSCALE_SHADER) withMinimumUpscaleTarget(source) else source).toByteArray()
        val directory = File(context.filesDir, ASSET_DIR).apply { mkdirs() }
        val file = File(directory, name)
        if (!file.exists() || !file.readBytes().contentEquals(bytes)) {
            file.writeBytes(bytes)
        }
        return file.absolutePath
    }

    /** The CNN upscale only runs when the picture is smaller than 2560x1440 (either orientation). */
    internal fun withMinimumUpscaleTarget(source: String): String {
        val condition = "$UPSCALE_CONDITION " +
            "$MINIMUM_LONG_SIDE MAIN.w / 1.200 > $MINIMUM_SHORT_SIDE MAIN.h / 1.200 > * + " +
            "$MINIMUM_SHORT_SIDE MAIN.w / 1.200 > $MINIMUM_LONG_SIDE MAIN.h / 1.200 > * + 0 >"
        return source.replace(UPSCALE_CONDITION + "\n", condition + "\n")
    }

    /**
     * The ExoPlayer video effect for the same two options: the passes run on the GPU as a Media3 GlEffect.
     * Empty when neither option is on. On a device that can't run the shaders, AnimeShaderEffect passes frames through.
     */
    @UnstableApi
    fun exoVideoEffects(context: Context, upscale: Boolean, lineSharpen: Boolean): List<Effect> {
        if (!upscale && !lineSharpen) return emptyList()
        return runCatching {
            val (longSide, shortSide) = displaySize(context)
            val passes = orderedPasses(context, upscale, lineSharpen)
            listOf<Effect>(
                AnimeShaderEffect(
                    passes = passes.ordered,
                    sharpenPasses = passes.sharpen,
                    upscalePasses = passes.upscale,
                    displayLongSide = longSide,
                    displayShortSide = shortSide,
                ),
            )
        }.getOrElse { error ->
            Log.w("AnimeShaderFiles", "Unable to prepare anime shaders for ExoPlayer", error)
            emptyList()
        }
    }

    private class OrderedPasses(
        val ordered: List<MpvUserShaderPass>,
        val sharpen: List<MpvUserShaderPass>,
        val upscale: List<MpvUserShaderPass>,
    )

    private fun orderedPasses(context: Context, upscale: Boolean, lineSharpen: Boolean): OrderedPasses {
        val restore = if (lineSharpen) {
            parsedShader(context, RESTORE_SHADER) + parsedShader(context, DARKEN_SHADER) + parsedShader(context, THIN_SHADER)
        } else {
            emptyList()
        }
        val upscalePasses = if (upscale) parsedShader(context, UPSCALE_SHADER) else emptyList()
        val finalSharpen = if (lineSharpen) parsedShader(context, FINAL_SHARPEN_SHADER) else emptyList()
        return OrderedPasses(
            ordered = restore + upscalePasses + finalSharpen,
            sharpen = restore + finalSharpen,
            upscale = upscalePasses,
        )
    }

    private val parsedShaders = mutableMapOf<String, List<MpvUserShaderPass>>()

    @Synchronized
    private fun parsedShader(context: Context, name: String): List<MpvUserShaderPass> =
        parsedShaders.getOrPut(name) { MpvUserShaderParser.parse(shaderSource(context, name)) }

    private fun shaderSource(context: Context, name: String): String {
        val source = context.assets.open("$ASSET_DIR/$name").bufferedReader().use { it.readText() }
        return if (name == UPSCALE_SHADER) withMinimumUpscaleTarget(source) else source
    }

    /** The screen's full size in pixels, long side first (what the upscale aims at). */
    private fun displaySize(context: Context): Pair<Int, Int> {
        val (width, height) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = context.getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds
            if (bounds != null) {
                bounds.width() to bounds.height()
            } else {
                context.resources.displayMetrics.let { it.widthPixels to it.heightPixels }
            }
        } else {
            context.resources.displayMetrics.let { it.widthPixels to it.heightPixels }
        }
        return max(width, height) to min(width, height)
    }
}

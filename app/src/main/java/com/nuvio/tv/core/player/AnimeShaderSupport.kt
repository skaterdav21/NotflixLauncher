package com.nuvio.tv.core.player

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLSurface
import android.opengl.GLES20

/**
 * Whether this box's GPU can run the Anime 4K shaders on the ExoPlayer path. Read once on a throwaway
 * OpenGL ES context and cached until [reset]. Call [probe] off the main thread.
 *
 * "May be slow" is a guess from the GPU name, not a measurement: a check can show the shaders can run,
 * not that they will keep up with playback.
 */
object AnimeShaderSupport {

    enum class Level { SUPPORTED, MAY_BE_SLOW, UNSUPPORTED }

    data class Report(val level: Level, val renderer: String?, val glVersion: String?)

    private val lock = Any()

    @Volatile private var cached: Report? = null

    fun reset() {
        cached = null
    }

    fun probe(): Report {
        cached?.let { return it }
        return synchronized(lock) {
            cached ?: classify(readGpu()).also { cached = it }
        }
    }

    private class GpuInfo(val renderer: String, val version: String, val extensions: String)

    private fun classify(info: GpuInfo?): Report {
        if (info == null) return Report(Level.UNSUPPORTED, renderer = null, glVersion = null)
        val level = when {
            !glSupports(info) -> Level.UNSUPPORTED
            SLOW_RENDERER.containsMatchIn(info.renderer) -> Level.MAY_BE_SLOW
            else -> Level.SUPPORTED
        }
        return Report(level, renderer = info.renderer.ifBlank { null }, glVersion = info.version.ifBlank { null })
    }

    /** Same rule AnimeShaderEffect uses: OpenGL ES 3.2, or 3.0/3.1 with a float color buffer extension. */
    private fun glSupports(info: GpuInfo): Boolean {
        val match = Regex("OpenGL ES (\\d+)\\.(\\d+)").find(info.version) ?: return false
        val major = match.groupValues[1].toInt()
        val minor = match.groupValues[2].toInt()
        if (major < 3) return false
        if (major > 3 || minor >= 2) return true
        return "GL_EXT_color_buffer_half_float" in info.extensions ||
            "GL_EXT_color_buffer_float" in info.extensions
    }

    /**
     * Creates a 1x1 pbuffer context, reads the GPU strings and tears the context down. The EGL display is
     * not terminated because the player's own GL context may share it.
     */
    private fun readGpu(): GpuInfo? {
        val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (display == EGL14.EGL_NO_DISPLAY) return null
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return null
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        var context: EGLContext = EGL14.EGL_NO_CONTEXT
        try {
            val configAttributes = intArrayOf(
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val count = IntArray(1)
            if (!EGL14.eglChooseConfig(display, configAttributes, 0, configs, 0, 1, count, 0) || count[0] == 0) {
                return null
            }
            val config = configs[0] ?: return null
            surface = EGL14.eglCreatePbufferSurface(
                display,
                config,
                intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE),
                0,
            )
            if (surface == EGL14.EGL_NO_SURFACE) return null
            context = EGL14.eglCreateContext(
                display,
                config,
                EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE),
                0,
            )
            if (context == EGL14.EGL_NO_CONTEXT) return null
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return null
            return GpuInfo(
                renderer = GLES20.glGetString(GLES20.GL_RENDERER).orEmpty(),
                version = GLES20.glGetString(GLES20.GL_VERSION).orEmpty(),
                extensions = GLES20.glGetString(GLES20.GL_EXTENSIONS).orEmpty(),
            )
        } catch (e: Exception) {
            return null
        } finally {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
        }
    }

    /**
     * GPUs that report OpenGL ES 3 but are usually too slow for the CNN upscale: Mali-4xx and Mali-T (older
     * Midgard), low-end Mali-G3x/G5x, Adreno 3xx to 5xx, and PowerVR SGX. A guess from the name only.
     */
    private val SLOW_RENDERER = Regex(
        "Mali-(4\\d\\d|T\\d+|G31|G51|G52)|Adreno \\(TM\\) ?[345]\\d\\d|PowerVR SGX",
        RegexOption.IGNORE_CASE,
    )
}

package com.nuvio.tv.launcher

import android.content.Context
import java.io.File

/**
 * Launcher: the built-in VLC player is optional. The build leaves VLC's native library out (app/build.gradle.kts,
 * `includeVlc`), which saves tens of MB; nothing picks VLC on its own (Auto and the error fallback use ExoPlayer
 * and mpv). This looks for the library in the installed app, so everything follows the build: when it is left
 * out, a saved "VLC" choice plays with Auto and VLC is not offered in Settings. The external player option (the
 * VLC app) is separate and unaffected.
 */
object LauncherVlc {
    @Volatile private var bundled: Boolean? = null

    fun isBundled(context: Context): Boolean = bundled ?: File(context.applicationInfo.nativeLibraryDir, "libvlc.so").exists().also { bundled = it }
}

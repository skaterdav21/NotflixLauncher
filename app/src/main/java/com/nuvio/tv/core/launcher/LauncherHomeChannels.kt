package com.nuvio.tv.core.launcher

/**
 * Nuvio One publishes rows to the TV's own Home screen (Continue Watching, and Live TV's Sports, Favorite and
 * Recently Watched channels). With this app as the launcher nothing ever shows them, yet building them ran on every
 * trip to another app, at boot and on a timer, drawing a picture per card. Their receivers, job and image provider
 * are removed in src/launcher/AndroidManifest.xml; the hooks below stop the rest.
 */
object LauncherHomeChannels {
    /** False: the TV's own Home screen rows are never built. Checked first thing by Nuvio One's publishers. */
    fun publish(): Boolean = false
}

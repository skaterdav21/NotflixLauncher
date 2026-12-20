package com.nuvio.tv.updater

import android.os.Build

/** How an update gets installed. */
internal enum class UpdateInstallRoute {
    /** Android's installer screen. */
    SYSTEM_INSTALLER,
    /** The app's own install session, without the compiled profile. */
    SESSION,
    /** The app's own install session with the compiled profile (Optimize Updates During Install). */
    SESSION_OPTIMIZED,
}

/**
 * From Android 13 an update through Android's installer screen counts as a local file, which puts the
 * restricted-settings block back on the app and switches off the Home button override set up from the phone
 * (Chromecast, Google TV Streamer). The app's own session marks it as an update from its own releases
 * ([ApkInstaller.install]), so from Android 13 every update goes that way; Optimize only adds the profile.
 */
internal fun updateInstallRoute(sdkInt: Int, optimize: Boolean): UpdateInstallRoute = when {
    sdkInt >= Build.VERSION_CODES.P && optimize -> UpdateInstallRoute.SESSION_OPTIMIZED
    sdkInt >= Build.VERSION_CODES.TIRAMISU -> UpdateInstallRoute.SESSION
    else -> UpdateInstallRoute.SYSTEM_INSTALLER
}

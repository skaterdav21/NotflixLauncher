package com.nuvio.tv.updater

import android.content.Context
import android.util.Log
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.launcher.StartPageReturn
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first

/**
 * Updates for a launcher that is never closed (owner, Dec 20). The app checks when it starts and every 12 hours,
 * but a launcher hardly ever starts, and a TV in standby often misses the 12-hour job, so:
 * - waking from standby checks again (at most every [MIN_GAP_MS]). With the banner on, that's the usual check
 *   (banner, background download); with only automatic installs on, the background check and download.
 * - going into standby with automatic installs on and an update already downloaded installs it about a minute
 *   later, if the screen is still off. Android's "device idle", which that install waited for, can take hours on a
 *   TV, or never come before it's woken again.
 */
internal object UpdateOnWake {
    private const val TAG = "UpdateOnWake"
    private const val MIN_GAP_MS = 30 * 60_000L

    suspend fun watch(context: Context, preferences: UpdatePreferences, downloads: UpdateDownloadStore, check: () -> Unit) {
        StartPageReturn.screenOn.drop(1).collect { on ->
            val banner = preferences.updateBannerEnabled.first()
            val auto = preferences.autoInstallEnabled.first()
            if (!banner && !auto) return@collect
            if (on) {
                val sinceLast = System.currentTimeMillis() - preferences.lastCheckAtMs.first()
                if (sinceLast in 0 until MIN_GAP_MS) return@collect
                if (BuildConfig.IS_DEBUG_BUILD) { Log.d(TAG, "Woke: would check for updates (not in a debug build)"); return@collect }
                Log.d(TAG, "Woke from standby: checking for updates")
                if (banner) check() else UpdateJobService.scheduleCheckNow(context)
            } else if (auto && downloads.pendingInstall() != null) {
                Log.d(TAG, "Standby with an update downloaded: installing it shortly")
                UpdateJobService.scheduleStandbyInstall(context)
            }
        }
    }
}

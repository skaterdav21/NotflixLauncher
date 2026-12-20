package com.nuvio.tv.core.launcher

import android.os.StrictMode
import com.nuvio.tv.BuildConfig

/**
 * Debug builds log disk and network use on the main thread (logcat tag `StrictMode`), for the clean-up plan's
 * Step 3 report (docs/CLEANUP_PLAN.md). Log only: nothing is stopped or slowed. Checks IS_DEBUG_BUILD, not
 * BuildConfig.DEBUG, because debug builds are only debuggable with -Pdebuggable.
 */
object DebugStrictMode {
    fun install() {
        if (!BuildConfig.IS_DEBUG_BUILD) return
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build()
        )
    }
}

package com.notflix.mobile.updater

import com.notflix.mobile.streams.NotflixProfileStorage

internal actual fun notflixUpdatedInstall(): Boolean = runCatching {
    val context = NotflixProfileStorage.appContext ?: return false
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    info.firstInstallTime != info.lastUpdateTime
}.getOrDefault(false)

package com.nuvio.app.features.updater

import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.updates_not_available
import org.jetbrains.compose.resources.getString
import platform.Foundation.NSBundle
import platform.Foundation.NSUserDefaults

actual object AppUpdaterPlatform {
    private const val IGNORED_TAG_KEY = "app_updater_ignored_tag"
    private const val CHANNEL_KEY = "app_updater_channel"
    private val defaults get() = NSUserDefaults.standardUserDefaults

    actual val isSupported: Boolean = true
    actual val isDebugBuild: Boolean
        get() = NSBundle.mainBundle.bundleIdentifier?.endsWith(".debug") == true

    actual fun getSupportedAbis(): List<String> = emptyList()

    actual fun getIgnoredTag(): String? = defaults.stringForKey(IGNORED_TAG_KEY)

    actual fun setIgnoredTag(tag: String?) {
        if (tag == null) defaults.removeObjectForKey(IGNORED_TAG_KEY)
        else defaults.setObject(tag, forKey = IGNORED_TAG_KEY)
    }

    actual fun getUpdateChannel(): String? = defaults.stringForKey(CHANNEL_KEY)

    actual fun setUpdateChannel(channel: String) {
        defaults.setObject(channel, forKey = CHANNEL_KEY)
    }

    actual fun deleteDownloadedApk(path: String) = Unit

    actual suspend fun downloadApk(
        assetUrl: String,
        assetName: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long?) -> Unit,
    ): Result<String> = Result.failure(IllegalStateException(getString(Res.string.updates_not_available)))

    actual fun canRequestPackageInstalls(): Boolean = false

    actual fun openUnknownSourcesSettings() = Unit

    actual fun installDownloadedApk(path: String): Result<Unit> =
        Result.failure(IllegalStateException(runBlocking { getString(Res.string.updates_not_available) }))
}

package com.nuvio.tv.mobile

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.nuvio.tv.MainActivity
import com.nuvio.tv.R
import com.nuvio.tv.core.player.ExternalPlaybackKeepAliveService

/**
 * A service's sign-in page on a phone or tablet, in a browser tab on top of the app. While it's open the app stays
 * connected (Android cuts an app's internet soon after it leaves the screen), so the sign-in arrives as soon as it is
 * approved and [comeBack] can close the tab. Whoever waits for the sign-in calls that; the screen calls [returned].
 */
internal object SignInPage {
    @Volatile private var open = false

    /** Opens [url] with [code] copied, ready to paste. [context] is the screen's, so the tab opens in the app's own task. */
    fun open(context: Context, url: String, code: String? = null) {
        if (code != null) runCatching {
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(code, code))
        }
        val page = Uri.parse(url)
        ExternalPlaybackKeepAliveService.start(context, R.string.debrid_device_auth_waiting)
        // Straight to the browser: youtube.com would otherwise open the YouTube app, which can't be closed from here.
        open = runCatching { context.startActivity(tab(page).setPackage(browser(context))) }
            .recoverCatching { context.startActivity(tab(page)) }.isSuccess
        if (!open) ExternalPlaybackKeepAliveService.stop(context)
    }

    /** The sign-in arrived or failed: closes the page if it is still in front, back to the screen that opened it. */
    fun comeBack(context: Context) {
        if (!open) return
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }
        returned(context)
    }

    /** The app is in front again, or nobody waits for the sign-in any more. */
    fun returned(context: Context) {
        if (!open) return
        open = false
        ExternalPlaybackKeepAliveService.stop(context)
    }

    /** A Custom Tab, which any browser without them opens as a normal page. */
    private fun tab(page: Uri) = Intent(Intent.ACTION_VIEW, page)
        .putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })

    private fun browser(context: Context): String? =
        Intent(Intent.ACTION_VIEW, Uri.parse("https://")).addCategory(Intent.CATEGORY_BROWSABLE)
            .resolveActivityInfo(context.packageManager, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)
            ?.packageName?.takeIf { it != "android" } // No default browser: Android asks which.
}

package com.nuvio.tv.mobile

import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Whether a phone's page shows its status bar now: asked by the page, for the [KeepStatusBar] in the window it opens. */
@Composable
internal fun rememberStatusBarShown(): Boolean {
    val page = LocalView.current
    val phone = rememberIsPhoneDevice()
    return remember(page, phone) { phone && ViewCompat.getRootWindowInsets(page)?.isVisible(WindowInsetsCompat.Type.statusBars()) == true }
}

/**
 * First in a dialog's content. The app's theme is full screen, for the TV, and a dialog takes that over: on a phone the
 * status bar went away as one opened, and the page under it moved up by its height. With [shown] the bar stays.
 */
@Composable
internal fun KeepStatusBar(shown: Boolean) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    // While composing, before the window is first shown.
    remember(window) { window.also { if (shown) it.clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN) } }
}

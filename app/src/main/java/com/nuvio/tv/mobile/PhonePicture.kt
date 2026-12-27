package com.nuvio.tv.mobile

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalContext
import com.nuvio.tv.data.local.FrameRateMatchingMode
import com.nuvio.tv.data.local.PlayerSettings

/*
 * Picture settings made for a TV's screen and decoder. They reach a phone with the TV's setup (Setup Sync, the Nuvio
 * profile, a restored backup), where they can leave the sound playing over a black picture. A phone goes without them,
 * whatever is saved, and its Settings don't list them. The saved values stay as they are, for the TV.
 */

/** Whether this is a phone or a tablet, for a settings store; false where the device can't be read (a test's stand-in). */
internal fun isPhoneStore(context: Context): Boolean = runCatching { MobileMode.isPhoneDevice(context) }.getOrDefault(false)

/** These settings as a phone plays with them: no tunneled playback, and its screen's refresh rate and resolution left alone. */
internal fun PlayerSettings.withoutTvPicture(phone: Boolean): PlayerSettings =
    if (!phone) this else copy(
        tunnelingEnabled = false,
        frameRateMatchingMode = FrameRateMatchingMode.OFF,
        resolutionMatchingEnabled = false,
    )

/**
 * Live TV full screen on a phone: leaving the app while a channel is [playing] keeps it in Android's own small window,
 * as films do ([rememberMobilePictureInPicture]). [onSmall] puts the player's bar away. True while the window is up.
 */
@Composable
internal fun rememberLivePictureInPicture(playing: Boolean, onSmall: () -> Unit): Boolean {
    val context = LocalContext.current
    val activity = androidx.compose.runtime.remember(context) {
        generateSequence(context) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()
    }
    if (!rememberIsPhoneDevice()) return false
    val small = rememberMobilePictureInPicture(activity, playing)
    val latest = androidx.compose.runtime.rememberUpdatedState(onSmall)
    androidx.compose.runtime.LaunchedEffect(small) { if (small) latest.value() }
    return small
}

/** Nothing of this shows while [hidden]: the controls over a video that plays in Android's small window. */
internal fun Modifier.goneWhile(hidden: Boolean): Modifier = if (hidden) drawWithContent { } else this

package com.nuvio.tv.core.launcher

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import androidx.navigation.NavHostController
import com.nuvio.tv.core.deeplink.AreaLink
import com.nuvio.tv.launcher.AreaLinks
import com.nuvio.tv.livetv.model.LiveUserState
import com.nuvio.tv.livetv.startup.LiveTvStartupEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.first

/** Button Mapper's Previous Channel. */
internal object PreviousChannelButton {

    /**
     * Gives the screen showing a press of a TV remote's own "last channel" button, which Live TV's player and guide
     * answer. False when no screen took it. Straight to the window: through the activity, a "last channel" button
     * that is itself mapped would come back here.
     */
    fun press(activity: Activity): Boolean {
        val now = SystemClock.uptimeMillis()
        val taken = activity.window.superDispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_LAST_CHANNEL, 0))
        activity.window.superDispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_LAST_CHANNEL, 0))
        return taken
    }

    /** Anywhere else no channel is on, so the one before is the last one watched: full screen, or the guide if there is none. */
    suspend fun openLastWatched(context: Context, nav: NavHostController) {
        val user = EntryPointAccessors.fromApplication(context.applicationContext, LiveTvStartupEntryPoint::class.java)
            .liveTvPreferences().userState.first()
        AreaLinks.open(context, nav, AreaLink.LiveTv(link(user)))
    }

    fun link(user: LiveUserState): String {
        val key = user.lastChannelKey?.takeIf { it !in user.hiddenChannels } ?: return GUIDE
        return "$GUIDE/channel/" + Uri.encode(key)
    }

    private const val GUIDE = "nuvio://livetv"
}

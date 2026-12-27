package com.nuvio.tv.youtube

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.player.DialogButton
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.tryRequestFocus

private const val COUNTDOWN_SECONDS = 60

/**
 * "Are you still watching?": when autoplay is about to start another video and the remote hasn't been touched for
 * the time set in Settings, nuTube stops at the end of the video and asks, so it doesn't play all night.
 */
object NuTubeStillWatching {
    private const val PREFS = "nutube_still_watching"
    private const val KEY_HOURS = "ask_after_hours"

    /** The choices in Settings, in hours; 0 never asks. */
    val choices = listOf(0, 1, 2, 3, 4)
    private const val DEFAULT_HOURS = 2

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun hours(context: Context): Int = prefs(context).getInt(KEY_HOURS, DEFAULT_HOURS)
    fun setHours(context: Context, hours: Int) = prefs(context).edit().putInt(KEY_HOURS, hours).apply()

    /** Whether the next autoplay should ask first: nobody has pressed a button for longer than the setting. */
    fun shouldAsk(context: Context): Boolean {
        val hours = hours(context)
        if (hours <= 0) return false
        val lastKey = com.nuvio.tv.livetv.home.LiveTvHomeFocus.lastKeyAt
        val idleMs = android.os.SystemClock.uptimeMillis() - lastKey
        return lastKey > 0L && idleMs >= hours * 3_600_000L
    }

    @Composable
    fun label(hours: Int): String =
        if (hours <= 0) stringResource(R.string.nutube_still_watching_never)
        else androidx.compose.ui.res.pluralStringResource(R.plurals.nutube_still_watching_after, hours, hours)
}

/**
 * The question itself, worded and timed like the main player's (upstream's) prompt: Play carries on with the next
 * video, Exit leaves the player, and with no answer it exits by itself after a minute.
 */
@Composable
fun NuTubeStillWatchingDialog(onKeepWatching: () -> Unit, onStop: () -> Unit) {
    val keep = remember { FocusRequester() }
    var secondsLeft by remember { mutableIntStateOf(COUNTDOWN_SECONDS) }
    LaunchedEffect(Unit) {
        while (secondsLeft > 0) {
            kotlinx.coroutines.delay(1_000L)
            secondsLeft--
        }
        onStop()
    }
    NuvioDialog(
        onDismiss = onStop,
        title = stringResource(R.string.still_watching_title),
        subtitle = stringResource(R.string.still_watching_countdown, secondsLeft)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
            DialogButton(
                text = stringResource(R.string.still_watching_continue),
                onClick = onKeepWatching,
                isPrimary = true,
                modifier = Modifier.focusRequester(keep)
            )
            DialogButton(
                text = stringResource(R.string.still_watching_exit),
                onClick = onStop,
                isPrimary = false
            )
        }
    }
    LaunchedEffect(Unit) { keep.tryRequestFocus() }
}

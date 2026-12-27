package com.nuvio.tv.music

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.livetv.mui.MuiItem
import com.nuvio.tv.livetv.mui.MuiMenu

/** Whether this profile has seen Music's welcome. */
internal object MusicFirstRun {
    private const val PREFS = "nuvio_music_first_run"
    private const val KEY_SEEN = "seen"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(library.name(PREFS), Context.MODE_PRIVATE)

    fun seen(context: Context): Boolean = prefs(context).getBoolean(KEY_SEEN, false)

    fun markSeen(context: Context) = prefs(context).edit().putBoolean(KEY_SEEN, true).apply()
}

/** Shown once, the first time Music opens with nothing in it: connect an account now, or not. */
@Composable
internal fun MusicWelcome(onYouTube: () -> Unit, onSpotify: () -> Unit, onSkip: () -> Unit) = MuiMenu(
    title = stringResource(R.string.music_welcome_title),
    subtitle = stringResource(R.string.music_welcome_subtitle),
    items = listOf(
        MuiItem(stringResource(R.string.music_welcome_youtube), hint = stringResource(R.string.music_welcome_youtube_hint), onClick = onYouTube),
        MuiItem(stringResource(R.string.music_welcome_spotify), hint = stringResource(R.string.music_spotify_about), onClick = onSpotify),
        MuiItem(stringResource(R.string.music_welcome_skip), hint = stringResource(R.string.music_welcome_skip_hint), onClick = onSkip)
    ),
    wide = true,
    onClose = onSkip
)

package com.nuvio.tv.core.player

import android.media.AudioManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.audio.AudioFocusRequestCompat
import androidx.media3.common.audio.AudioManagerCompat

/** What a trailer or preview's player says it plays. Its sound is asked for by [rememberBorrowedSound], not by the player. */
internal val PreviewAudioAttributes: AudioAttributes =
    AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()

/**
 * While [active] (a trailer or preview playing with sound), whatever else is playing pauses: Music, a nuTube video or
 * Live TV in the small window, another app. It carries on by itself afterwards. True while the sound is ours; stay
 * silent when it isn't (another app has taken it).
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun rememberBorrowedSound(active: Boolean, lifecycleOwner: LifecycleOwner): Boolean {
    val context = LocalContext.current.applicationContext
    var ours by remember { mutableStateOf(false) }
    LifecycleResumeEffect(active, lifecycleOwner = lifecycleOwner) {
        val manager = context.getSystemService(AudioManager::class.java)
        // "Transient" is what makes the others come back: a player that loses the sound for good stays paused.
        val request = if (active && manager != null) {
            AudioFocusRequestCompat.Builder(AudioManagerCompat.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(PreviewAudioAttributes)
                .setOnAudioFocusChangeListener { change -> ours = change == AudioManager.AUDIOFOCUS_GAIN }
                .build()
        } else {
            null
        }
        if (request != null) {
            ours = AudioManagerCompat.requestAudioFocus(manager, request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        onPauseOrDispose {
            ours = false
            if (request != null) AudioManagerCompat.abandonAudioFocusRequest(manager, request)
        }
    }
    return ours
}

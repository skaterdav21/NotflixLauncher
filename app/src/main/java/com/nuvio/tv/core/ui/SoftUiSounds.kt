package com.nuvio.tv.core.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import androidx.annotation.RawRes
import com.nuvio.tv.R
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The app's own quiet interface sounds: rounded low tones without the sharp edge of Android's system clicks.
 * Everything runs on one background thread, so a slow audio output can never hold up the remote or a scroll,
 * and a sound that can't be played is simply skipped.
 */
object SoftUiSounds {
    enum class Tone(@param:RawRes internal val resource: Int) { MOVE(R.raw.ui_move), SELECT(R.raw.ui_select) }

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "ui-sounds").apply { isDaemon = true } }
    private val busy = AtomicBoolean(false)
    // Only touched on [worker].
    private var pool: SoundPool? = null
    private val ids = mutableMapOf<Tone, Int>()

    /** Loads the sounds ahead of the first press. Safe to call again. */
    fun prepare(context: Context) {
        val app = context.applicationContext
        worker.execute { runCatching { load(app) }.onFailure { Log.w("SoftUiSounds", "Couldn't load", it) } }
    }

    fun play(context: Context, tone: Tone, volume: Float) {
        if (!busy.compareAndSet(false, true)) return // The last one is still on its way out: don't queue up behind it.
        val app = context.applicationContext
        worker.execute {
            try {
                runCatching { load(app).play(ids.getValue(tone), volume, volume, 1, 0, 1f) }
            } finally {
                busy.set(false)
            }
        }
    }

    private fun load(app: Context): SoundPool = pool ?: SoundPool.Builder()
        .setMaxStreams(2)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
        )
        .build()
        .also { created ->
            Tone.entries.forEach { ids[it] = created.load(app, it.resource, 1) }
            pool = created
        }
}

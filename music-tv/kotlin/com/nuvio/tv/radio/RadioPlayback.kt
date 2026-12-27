package com.nuvio.tv.radio

import android.content.Context
import android.util.Log
import androidx.media3.common.Metadata
import androidx.media3.extractor.metadata.icy.IcyInfo
import com.nuvio.tv.music.InAppMusic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Plays radio stations through Music's player, so the notification, the remote's media keys,
 * the Now Playing card and the Home pill all work for radio as they do for music.
 * The stations of the row or list a station was picked from become the queue: Next and Previous
 * move between them.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object RadioPlayback {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun play(context: Context, stations: List<RadioStation>, index: Int) {
        val station = stations.getOrNull(index) ?: return
        RadioLibrary.init(context)
        RadioLogos.init(context)
        RadioLibrary.recordPlayed(station)
        val app = context.applicationContext
        scope.launch {
            // Opens Music first when it's closed; its files can fail to open on some devices.
            try {
                InAppMusic.playQueue(app, stations.map { it.copy(logoUrl = RadioLogos.logoFor(it)).toSong() }, index)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Exception) {
                Log.w("RadioPlayback", "couldn't play ${station.name}", e)
                return@launch
            }
            RadioBrowserApi.countClick(station.id)
        }
    }

    /** The song now on air, from the stream's ICY metadata ("Artist - Title"), or null. */
    fun liveTitle(metadata: Metadata): String? {
        for (i in 0 until metadata.length()) {
            val entry = metadata.get(i)
            if (entry is IcyInfo) return entry.title?.trim()?.takeIf { it.isNotBlank() && it != "-" }
        }
        return null
    }
}

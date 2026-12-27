package com.nuvio.tv.livetv.ui

import com.nuvio.tv.R
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.LiveChannel
import android.content.Context
import androidx.annotation.StringRes
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.data.archiveCovers
import com.nuvio.tv.livetv.model.GuideListings
import androidx.collection.MutableScatterSet
import com.nuvio.tv.livetv.data.BackgroundWork
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.buffer

/** Record a show from the guide (or cancel it if it's already set). */
fun LiveTvViewModel.toggleScheduled(channel: LiveChannel, program: EpgProgram, onResult: (String) -> Unit = com.nuvio.tv.livetv.record.LiveTvNotice::show) {
    if (scheduler.isScheduled(channel.key, program)) {
        scheduler.cancel(channel.key, program.startMs)
        onResult(vmText(R.string.iptv_vm_rec_cancelled))
        return
    }
    // On now, on a channel without catch-up: record it now (sharing the connection if you're
    // watching it). With catch-up, the whole show is saved from catch-up after it ends.
    val now = System.currentTimeMillis()
    if (channel.catchup == null && now >= program.startMs && now < program.stopMs && recorder.activeFor(channel.key) == null) {
        if (LiveTvRepository.isPlaceholderTitle(program.title)) toggleRecording(channel, onResult)
        else startRecording(channel, program.stopMs + settings.value.recordPostMinutes.coerceAtLeast(0) * 60_000L, program, onResult)
        return
    }
    onResult(scheduler.add(channel, program))
}
/** Record every airing of this show on this channel (or stop that). Returns a message. */
fun LiveTvViewModel.toggleSeries(channel: LiveChannel, program: EpgProgram, newOnly: Boolean = false): String {
    scheduler.seriesFor(channel.key, titleMarks(program.title).title)?.let {
        scheduler.removeSeries(it.id)
        return vmText(R.string.iptv_vm_series_stopped, it.title)
    }
    return scheduler.addSeries(channel, program, newOnly)
}
fun LiveTvViewModel.isSeries(channel: LiveChannel, program: EpgProgram): Boolean =
    scheduler.seriesFor(channel.key, titleMarks(program.title).title) != null
/**
 * Record the show on now on [channel] (or stop the recording running on it). Recording
 * starts from now and runs to 5 minutes past the show's end (an hour with no guide). If
 * you're watching this channel, you carry on watching from the recording, so one connection
 * to the provider does both. Reports preparation and completion without blocking the UI.
 */
fun LiveTvViewModel.toggleRecording(channel: LiveChannel, onResult: (String) -> Unit = com.nuvio.tv.livetv.record.LiveTvNotice::show) {
    recorder.activeFor(channel.key)?.let { running ->
        recorder.stop(running.id)
        onResult(vmText(R.string.iptv_vm_rec_stopped))
        return
    }
    resolveRecordingProgram(channel) { show ->
        val stop = show?.let { it.stopMs + settings.value.recordPostMinutes.coerceAtLeast(0) * 60_000L }
            ?: (System.currentTimeMillis() + 60 * 60_000L)
        startRecording(channel, stop, show, onResult)
    }
}
/** When "until the show ends" stops: the show on now's end plus Keep Recording After. Null with no listing. */
fun LiveTvViewModel.showEndStopMs(channel: LiveChannel): Long? {
    val now = System.currentTimeMillis()
    val show = currentProgram(channel.key, now)?.takeIf { !LiveTvRepository.isPlaceholderTitle(it.title) } ?: return null
    if (show.stopMs <= now) return null
    return show.stopMs + settings.value.recordPostMinutes.coerceAtLeast(0) * 60_000L
}

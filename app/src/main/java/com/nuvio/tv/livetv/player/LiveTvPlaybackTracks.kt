package com.nuvio.tv.livetv.player

import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import com.nuvio.tv.R
import com.nuvio.tv.livetv.model.ChannelPlacement
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

fun LiveTvPlaybackController.seekBy(ms: Long) {
    val p = _player ?: return
    p.seekTo((p.currentPosition + ms).coerceAtLeast(0))
}

/** Jump to an absolute spot in a video / own-timeline stream (the scrub bar). */
internal fun LiveTvPlaybackController.seekToMs(positionMs: Long) {
    val p = _player ?: return
    val d = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: Long.MAX_VALUE
    p.seekTo(positionMs.coerceIn(0L, d))
}
/** Captions are showing (a text track is selected and text isn't switched off). */
fun LiveTvPlaybackController.captionsOn(): Boolean {
    val p = _player ?: return false
    if (C.TRACK_TYPE_TEXT in p.trackSelectionParameters.disabledTrackTypes) return false
    return tracksOf(C.TRACK_TYPE_TEXT).any { it.selected }
}
internal fun LiveTvPlaybackController.saveCaptionChoice(option: LiveTrackOption?) {
    // A stream choice, shared by every spot the channel appears in: kept on the original.
    val key = currentChannel?.key?.let { ChannelPlacement.baseKeyOf(it) } ?: return
    val saved = when {
        option == null -> "off"
        option.kind != null -> "on|cc"
        else -> "on|sub|" + option.label
    }
    channelCaptions = channelCaptions + (key to saved)
    onCaptionsChosen?.invoke(key, saved)
}
/** Puts the saved choice back once the channel's tracks are known (see [saveCaptionChoice]). */
internal fun LiveTvPlaybackController.applySavedCaptions(saved: String) {
    if (saved.startsWith("off")) {
        if (captionsOn()) selectTrack(C.TRACK_TYPE_TEXT, null)
        return
    }
    val all = tracksOf(C.TRACK_TYPE_TEXT)
    val wantsCc = saved.startsWith("on|cc")
    val label = saved.removePrefix("on|sub|")
    val now = if (captionsOn()) all.firstOrNull { it.selected } else null
    // Already showing the right kind (the other copy of the captions counts too).
    if (now != null && (if (wantsCc) now.kind != null else now.kind == null && now.label == label)) return
    val pick = if (wantsCc) primaryCaption(all) else all.firstOrNull { it.kind == null && it.label == label }
    if (pick == null) return
    selectTrack(C.TRACK_TYPE_TEXT, pick)
    if (pick.kind != null) watchCaptions()
}
/** One press: captions off if on; otherwise on, with the first available track. */
fun LiveTvPlaybackController.toggleCaptions(): Boolean {
    captionsHandled = true // your choice for this channel stands
    captionWatch?.cancel()
    return if (captionsOn()) { selectTrack(C.TRACK_TYPE_TEXT, null); saveCaptionChoice(null); false }
    else {
        val all = tracksOf(C.TRACK_TYPE_TEXT)
        val pick = subtitleTracks().firstOrNull()
        // For the report: what the stream offers and what has been seen carrying text.
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
            "Captions: " + (pick?.let { "turned on \"${it.label}\"" } ?: "nothing to turn on") +
                "; caption tracks in the stream: " + (all.joinToString(", ") { it.kind ?: (it.label) }.ifBlank { "none" }) +
                "; seen with text: " + (LiveCaptions.found.value.joinToString(", ").ifBlank { if (LiveCaptions.watching()) "none yet" else "not checked" })
        )
        pick ?: return false
        selectTrack(C.TRACK_TYPE_TEXT, pick)
        saveCaptionChoice(pick)
        if (pick.kind != null) watchCaptions()
        true
    }
}
/** Picked in the Subtitles menu: that track stays, no switching to the other copy. */
fun LiveTvPlaybackController.pickSubtitle(option: LiveTrackOption?) {
    captionsHandled = true
    captionWatch?.cancel()
    selectTrack(C.TRACK_TYPE_TEXT, option)
    saveCaptionChoice(option)
}
/**
 * Captions switched on: if the copy picked shows nothing for 10 s while the other copy of the
 * same captions (the old kind or the digital kind) is carrying text, switch to that one.
 */
internal fun LiveTvPlaybackController.watchCaptions() {
    captionWatch?.cancel()
    captionWatch = scope.launch {
        repeat(12) { step ->
            delay(5_000)
            if (!captionsOn()) return@launch
            val all = tracksOf(C.TRACK_TYPE_TEXT)
            val kind = all.firstOrNull { it.selected }?.kind ?: return@launch
            val found = LiveCaptions.found.value
            if (kind in found) return@launch // working
            if (step < 1) return@repeat
            val other = all.firstOrNull {
                it.kind != null && it.kind != kind &&
                    it.kind in setOf(LiveCaptions.CC1, LiveCaptions.DIGITAL) && it.kind in found
            }
            if (other != null) {
                com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Captions: nothing on ${kind.uppercase()}, switched to ${other.kind?.uppercase()}")
                selectTrack(C.TRACK_TYPE_TEXT, other)
                return@launch
            }
        }
    }
}
/**
 * The closed-captions track to offer first: CC1, or the digital copy when only that one has
 * text. Null when the channel has no captions inside the video.
 */
internal fun LiveTvPlaybackController.primaryCaption(all: List<LiveTrackOption>): LiveTrackOption? {
    val cea = all.filter { it.kind != null }
    if (cea.isEmpty()) return null
    val found = LiveCaptions.found.value
    return cea.firstOrNull { it.kind == LiveCaptions.CC1 && (found.isEmpty() || LiveCaptions.CC1 in found) }
        ?: cea.firstOrNull { it.kind == LiveCaptions.DIGITAL && LiveCaptions.DIGITAL in found }
        ?: cea.firstOrNull { it.kind in found }
        ?: cea.firstOrNull { it.kind == LiveCaptions.CC1 }
        ?: cea.first()
}
/** Other caption tracks this channel really carries (the CC menu's "More caption tracks"). */
fun LiveTvPlaybackController.moreCaptionTracks(): List<LiveTrackOption> {
    val all = tracksOf(C.TRACK_TYPE_TEXT)
    val primary = primaryCaption(all)
    val found = LiveCaptions.found.value
    return all.filter { it.kind != null && it != primary && (it.kind in found || it.selected) }
}
/** For an empty Subtitles menu: why. */
fun LiveTvPlaybackController.captionsNote(): String? = when {
    subtitleTracks().isNotEmpty() || moreCaptionTracks().isNotEmpty() -> null
    else -> text(R.string.iptv_pl_no_captions)
}
/** Stream Info: which captions the channel carries. */
fun LiveTvPlaybackController.captionsInfo(): String {
    val found = LiveCaptions.found.value
    if (found.isNotEmpty()) return LiveCaptions.summaryRes(found).joinToString(", ") { context.getString(it) }
    val subs = tracksOf(C.TRACK_TYPE_TEXT).filter { it.kind == null }
    if (subs.isNotEmpty()) return subs.joinToString(", ") { it.label }
    return when {
        LiveCaptions.noneFound() -> "None found in this stream"
        LiveCaptions.watching() -> "Checking…"
        tracksOf(C.TRACK_TYPE_TEXT).isEmpty() -> "None"
        else -> "Not checked for this stream type"
    }
}
/**
 * The sound of what's playing for the info bar badge: the kind when it's surround from Dolby
 * or DTS, and the channels ("DD+ 5.1", "DOLBY 5.1", "ATMOS", "DTS 5.1", "5.1", "STEREO").
 */
fun LiveTvPlaybackController.audioBadge(): String? {
    val f = _player?.audioFormat ?: return null
    val chans = when (val c = f.channelCount) {
        1 -> "MONO"
        2 -> "STEREO"
        6 -> "5.1"
        8 -> "7.1"
        in 3..16 -> "${c}CH"
        else -> null
    }
    val mime = f.sampleMimeType.orEmpty()
    val codecs = f.codecs.orEmpty().lowercase()
    val kind = when {
        mime == MimeTypes.AUDIO_E_AC3_JOC || codecs.contains("joc") -> return "ATMOS"
        mime == MimeTypes.AUDIO_E_AC3 -> "DD+"
        mime == MimeTypes.AUDIO_AC3 -> "DOLBY"
        mime == MimeTypes.AUDIO_AC4 -> "AC-4"
        mime.startsWith("audio/vnd.dts") -> "DTS"
        else -> null
    }
    return when {
        kind != null && chans != null && chans != "STEREO" && chans != "MONO" -> "$kind $chans"
        kind != null && chans == null -> kind
        else -> chans
    }
}
/** The audio track playing, short ("English 5.1"), for the panel. */
fun LiveTvPlaybackController.audioLabel(): String = tracksOf(C.TRACK_TYPE_AUDIO).firstOrNull { it.selected }?.label?.take(18) ?: "Audio"
/** Picked in the Audio menu: plays it, and it's used every time this channel plays. */
fun LiveTvPlaybackController.pickAudio(option: LiveTrackOption) {
    audioHandled = true
    selectTrack(C.TRACK_TYPE_AUDIO, option)
    // A stream choice, shared by every spot the channel appears in: kept on the original.
    val key = currentChannel?.key?.let { ChannelPlacement.baseKeyOf(it) } ?: return
    // Its place in the list too: streams often have several tracks with the same name and no
    // language ("AAC 2ch" twice), and the name alone picked the first of them every time.
    val position = tracksOf(C.TRACK_TYPE_AUDIO).indexOfFirst { it.groupIndex == option.groupIndex && it.trackIndex == option.trackIndex }
    val saved = listOf(option.language.orEmpty(), option.label, option.channels.toString(), position.toString()).joinToString("|")
    channelAudio = channelAudio + (key to saved)
    _player?.let { p ->
        // Later streams on this channel (catch-up, a reconnect) start in this language too.
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setPreferredAudioLanguage(option.language)
            .build()
    }
    onAudioChosen?.invoke(key, saved)
}
/**
 * The saved audio choice, once this channel's tracks are known. The language is already
 * asked for; this also picks the same track among several in that language (stereo or 5.1,
 * main or audio description), by its label and number of channels.
 */
internal fun LiveTvPlaybackController.applySavedAudio() {
    val key = currentChannel?.key ?: return
    val options = tracksOf(C.TRACK_TYPE_AUDIO)
    if (options.isEmpty()) return
    // Checked every time the tracks change, not just once per channel: a reconnect or a
    // catch-up brings new tracks, and the player went back to the stream's default audio.
    audioHandled = true
    val parts = channelAudio[ChannelPlacement.baseKeyOf(key)]?.split('|') ?: return
    val lang = parts.getOrNull(0).orEmpty()
    val label = parts.getOrNull(1).orEmpty()
    val chans = parts.getOrNull(2)?.toIntOrNull() ?: 0
    val position = parts.getOrNull(3)?.toIntOrNull() ?: -1
    fun sameLang(o: LiveTrackOption) = lang.isNotBlank() && o.language != null &&
        java.util.Locale.forLanguageTag(o.language).language == java.util.Locale.forLanguageTag(lang).language
    val sameName = options.filter { it.label == label }
    val pick = when {
        sameName.size == 1 -> sameName[0]
        // Several with that name: the one in the same place as before.
        sameName.size > 1 -> options.getOrNull(position)?.takeIf { it.label == label } ?: sameName[0]
        else -> options.firstOrNull { sameLang(it) && it.channels == chans }
            ?: options.firstOrNull { sameLang(it) }
            ?: options.getOrNull(position)?.takeIf { lang.isBlank() && (chans == 0 || it.channels == chans) }
    } ?: return
    if (!pick.selected) selectTrack(C.TRACK_TYPE_AUDIO, pick)
}
/**
 * The Subtitles menu: ordinary subtitle tracks, plus one closed-captions entry (the others
 * are under "More caption tracks"). No captions entry once 20 s of watching found none.
 */
fun LiveTvPlaybackController.subtitleTracks(): List<LiveTrackOption> {
    val all = tracksOf(C.TRACK_TYPE_TEXT)
    val primary = primaryCaption(all)
    // Closed captions stay on offer even when none have been seen yet (some streams carry
    // them in ways the check misses): just labelled so.
    val shown = primary?.let { if (LiveCaptions.noneFound() && !it.selected) it.copy(label = context.getString(com.nuvio.tv.R.string.iptv_player_captions_none_seen, it.label)) else it }
    val subs = all.filter { it.kind == null }
    return when {
        shown == null -> subs
        // Captions seen carrying text (or switched on): first, for the CC button.
        LiveCaptions.found.value.isNotEmpty() || shown.selected -> listOf(shown) + subs
        // None seen yet: after the stream's own subtitles, still there to pick.
        else -> subs + shown
    }
}
fun LiveTvPlaybackController.selectTrack(type: Int, option: LiveTrackOption?) {
    val p = _player ?: return
    val builder = p.trackSelectionParameters.buildUpon()
    if (option == null) {
        builder.setTrackTypeDisabled(type, true)
    } else {
        val group = p.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        builder.setTrackTypeDisabled(type, false)
        builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, option.trackIndex))
    }
    p.trackSelectionParameters = builder.build()
}
internal fun LiveTvPlaybackController.tracksOf(type: Int): List<LiveTrackOption> {
    val p = _player ?: return emptyList()
    val out = mutableListOf<LiveTrackOption>()
    p.currentTracks.groups.forEachIndexed { gi, group: Tracks.Group ->
        if (group.type != type) return@forEachIndexed
        for (ti in 0 until group.length) {
            if (!group.isTrackSupported(ti)) continue
            val f = group.getTrackFormat(ti)
            val kind = LiveCaptions.kindOf(f)
            val captions = kind?.let { context.getString(LiveCaptions.labelRes(it)) }
            val parts = listOfNotNull(
                captions ?: f.label,
                f.language?.let { java.util.Locale.forLanguageTag(it).displayLanguage.ifBlank { it } },
                f.sampleMimeType?.takeIf { captions == null }?.substringAfter('/')?.uppercase(),
                if (f.channelCount > 0) "${f.channelCount}ch" else null
            )
            out += LiveTrackOption(
                gi, ti, parts.distinct().joinToString(" · ").ifBlank { "Track ${out.size + 1}" }, group.isTrackSelected(ti), kind,
                language = f.language, channels = f.channelCount.coerceAtLeast(0)
            )
        }
    }
    return out
}

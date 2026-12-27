package com.nuvio.tv.radio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import com.nuvio.tv.music.MusicPalette
import com.nuvio.tv.music.MusicType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R

/**
 * Now Playing's Info for a radio station: the station, what's on
 * air, its country, genres, stream quality and website. Laid out like Now Playing's own Info panel.
 */
@Composable
internal fun RadioNowPlayingInfo(song: Song?, modifier: Modifier = Modifier) {
    // Played stations are in Recently Played, so the station is always found there (read so it updates).
    val recents by RadioLibrary.recents.collectAsState()
    val onAir by RadioSongLike.onAir.collectAsState()
    val id = song?.videoId?.removePrefix(RadioStation.ID_PREFIX)
    val station = id?.let { recents.firstOrNull { s -> s.id == it } ?: RadioLibrary.find(it) }
    // Details the station doesn't give are left out, not shown as a dash or "UNKNOWN".
    val quality = listOfNotNull(
        station?.codec?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) },
        station?.bitrate?.takeIf { it > 0 }?.let { "$it kbps" }
    ).joinToString(" \u00b7 ")
    val fields = listOf(
        stringResource(R.string.radio_info_station) to (station?.name ?: song?.title),
        stringResource(R.string.radio_info_on_air) to onAir?.takeIf { it.songId == song?.videoId }?.text,
        stringResource(R.string.radio_info_country) to station?.place,
        stringResource(R.string.radio_info_genres) to station?.tags?.take(4)?.joinToString(", "),
        stringResource(R.string.radio_info_quality) to quality,
        stringResource(R.string.radio_info_website) to station?.homepage?.substringAfter("://")?.substringBefore('/')?.removePrefix("www.")
    ).mapNotNull { (label, value) -> value?.takeIf { it.isNotBlank() }?.let { label to it } }
    Column(modifier.fillMaxSize().padding(top = 2.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        fields.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                pair.forEach { (label, value) ->
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = label.uppercase(),
                            color = MusicPalette.textMuted,
                            fontSize = MusicType.Tiny,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = value,
                            color = MusicPalette.textSecondary,
                            fontSize = MusicType.Small,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/** Now Playing's stand-in for the seek bar on a station: a dot and "Live", as a stream has no length. */
@Composable
internal fun RadioLiveBar() {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Spacer(Modifier.size(8.dp).clip(CircleShape).background(MusicPalette.accent))
        Text(
            text = stringResource(R.string.radio_live).uppercase(),
            color = MusicPalette.text,
            fontSize = MusicType.Tiny,
            fontWeight = FontWeight.Bold
        )
    }
}

/** Whether the song on air on [station] is in Liked Songs. */
@Composable
internal fun rememberRadioLiked(station: Song?): Boolean {
    val library = com.nuvio.tv.music.MusicRuntime.open.collectAsState().value?.musicLibrary ?: return false
    val liked by library.liked.collectAsState()
    val onAir by RadioSongLike.onAir.collectAsState()
    return androidx.compose.runtime.remember(station?.videoId, onAir, liked) {
        onAir?.takeIf { it.songId == station?.videoId }?.let { RadioSongLike.parse(it.text) }
            ?.let { com.nuvio.tv.core.media.NowPlayingLike.findAll(liked, it) }?.isNotEmpty() == true
    }
}

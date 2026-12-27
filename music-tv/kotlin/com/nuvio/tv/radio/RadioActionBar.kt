package com.nuvio.tv.radio

import com.nuvio.tv.ui.components.MenuButton
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.mobile.mobileScrollX
import com.nuvio.tv.music.InAppMusic
import com.nuvio.tv.music.MusicButton
import com.nuvio.tv.music.MusicHomePin
import com.nuvio.tv.music.MusicHomePins
import com.nuvio.tv.music.MusicPalette
import com.nuvio.tv.music.MusicPlaylistPicker
import com.nuvio.tv.music.MusicRoundButton
import com.nuvio.tv.music.MusicType

/**
 * The Radio tab's top line: the country, then the station playing and its buttons (favorite, pin), then the song on
 * air and its buttons (like, add to a playlist).
 */
@Composable
internal fun RadioActionBar(countryCode: String, playing: RadioStation?, onPickCountry: () -> Unit) {
    val context = LocalContext.current
    remember(context) { MusicHomePins.init(context) }
    val favorites by RadioLibrary.favorites.collectAsState()
    val pins by MusicHomePins.pins.collectAsState()
    val playback by InAppMusic.state.collectAsState()
    val onAirNow by RadioSongLike.onAir.collectAsState()
    val likeBusy by RadioSongLike.busy.collectAsState()
    val onAir = onAirNow?.takeIf { it.songId == playback.song?.videoId }?.text
    var picking by remember { mutableStateOf(false) }

    Row(
        Modifier.fillMaxWidth().mobileScrollX(fade = true).padding(horizontal = 26.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MenuButton(onPickCountry) { place, open ->
            MusicButton(stringResource(R.string.radio_country_button, RadioLibrary.countryName(countryCode)), open, place, icon = Icons.Default.Public)
        }
        if (playing != null) {
            BarDivider()
            BarText(playing.name, playing.place, Modifier.weight(1f, fill = false))
            val saved = favorites.any { it.id == playing.id }
            MusicRoundButton(
                icon = if (saved) Icons.Default.Star else Icons.Default.StarBorder,
                label = stringResource(if (saved) R.string.radio_unfavorite_station else R.string.radio_favorite_station),
                active = saved,
                onClick = { RadioLibrary.toggleFavorite(playing) }
            )
            val pin = MusicHomePin.of(playing)
            val pinned = pins.any { it.key == pin.key }
            MusicRoundButton(
                icon = Icons.Default.PushPin,
                label = stringResource(if (pinned) R.string.music_menu_unpin else R.string.music_pin_to_home),
                active = pinned,
                onClick = { MusicHomePins.toggle(context, pin) }
            )
        }
        if (onAir != null) {
            BarDivider()
            BarText(onAir, stringResource(R.string.radio_on_air_label), Modifier.weight(1f, fill = false))
            val liked = rememberRadioLiked(playback.song)
            MusicRoundButton(
                icon = if (liked || likeBusy) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                label = stringResource(if (liked) R.string.music_menu_unlike else R.string.radio_like_song_button),
                active = liked || likeBusy,
                onClick = { RadioSongLike.toggleOnAir(context, playback.song) }
            )
            MenuButton({ picking = true }) { place, open ->
                MusicRoundButton(Icons.Default.PlaylistAdd, stringResource(R.string.music_p2_add_to_playlist), open, place)
            }
        }
    }
    if (picking) MusicPlaylistPicker(
        onPick = { RadioSongLike.saveOnAir(context, playback.song, it); picking = false },
        onClose = { picking = false }
    )
}

@Composable
private fun BarText(line: String, under: String, modifier: Modifier) {
    Column(modifier) {
        Text(line, color = MusicPalette.text, fontSize = MusicType.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(under, color = MusicPalette.textMuted, fontSize = MusicType.Tiny, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun BarDivider() {
    Box(Modifier.width(1.dp).height(26.dp).background(MusicPalette.border))
}

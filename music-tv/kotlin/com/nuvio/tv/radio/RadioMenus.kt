package com.nuvio.tv.radio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.core.media.NowPlaying
import com.nuvio.tv.livetv.ui.TextInputDialog
import com.nuvio.tv.music.InAppMusic
import com.nuvio.tv.music.MusicHomePin
import com.nuvio.tv.music.MusicPinRow
import com.nuvio.tv.music.MusicPlaylistPicker
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.screens.home.HomeGearPins
import com.nuvio.tv.youtube.NuTubeSheet
import com.nuvio.tv.youtube.NuTubeSheetRow

/** Hold OK on a station: Play, favorite, collections, pins, and for the one playing the song on air. */
@Composable
internal fun RadioStationMenu(station: RadioStation, onPlay: () -> Unit, onClose: () -> Unit, fromHome: Boolean = false) {
    val context = LocalContext.current
    remember(context) { prepareRadio(context) }
    val favorites by RadioLibrary.favorites.collectAsState()
    val playback by InAppMusic.state.collectAsState()
    val gearPins by remember(context) { HomeGearPins.flow(context) }.collectAsState()
    var picking by remember { mutableStateOf(false) }
    var collections by remember { mutableStateOf(false) }
    // The song on air, when this station is the one playing and says what is on.
    val song = playback.song?.takeIf { it.videoId == RadioStation.ID_PREFIX + station.id }?.takeIf { RadioSongLike.onAirFor(it) != null }
    if (collections) {
        RadioCollectionsMenu(station, onClose)
        return
    }
    if (picking) {
        MusicPlaylistPicker(onPick = { RadioSongLike.saveOnAir(context, song, it); onClose() }, onClose = onClose)
        return
    }
    NuTubeSheet(title = station.name, subtitle = station.subtitle.ifBlank { null }, onClose = onClose) { first ->
        NuTubeSheetRow(stringResource(R.string.music_action_play), requester = first, onClick = { onClose(); onPlay() })
        val saved = favorites.any { it.id == station.id }
        NuTubeSheetRow(
            stringResource(if (saved) R.string.radio_unfavorite_station else R.string.radio_favorite_station),
            onClick = { onClose(); RadioLibrary.toggleFavorite(station) }
        )
        NuTubeSheetRow(stringResource(R.string.radio_collection_add), onClick = { collections = true })
        if (song != null) {
            NuTubeSheetRow(
                stringResource(if (rememberRadioLiked(song)) R.string.music_menu_unlike else R.string.music_menu_on_air_like),
                onClick = { onClose(); RadioSongLike.toggleOnAir(context, song) }
            )
            NuTubeSheetRow(stringResource(R.string.music_menu_on_air_to_playlist), onClick = { picking = true })
        }
        MusicPinRow(MusicHomePin.of(station), onClose)
        val gearId = RadioGearPins.idOf(station)
        val pinned = gearId in gearPins.orEmpty()
        NuTubeSheetRow(
            stringResource(if (pinned) R.string.app_action_unpin_from_gear_panel else R.string.app_action_pin_to_gear_panel),
            onClick = {
                onClose()
                RadioGearPins.setPinned(context, station, !pinned)
            }
        )
        if (fromHome) NuTubeSheetRow(stringResource(R.string.music_menu_open_in_radio), onClick = { onClose(); NowPlaying.openRadio() })
    }
}

/** Your collections for [station]: OK puts it in one or takes it out, hold OK renames or deletes the collection. */
@Composable
internal fun RadioCollectionsMenu(station: RadioStation, onClose: () -> Unit) {
    val collections by RadioCollections.all.collectAsState()
    var naming by remember { mutableStateOf<RadioCollection?>(null) }
    var creating by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf<RadioCollection?>(null) }
    if (creating || naming != null) {
        RadioCollectionNameDialog(naming, station, onDone = { creating = false; naming = null })
        return
    }
    managing?.let { c ->
        RadioCollectionMenu(c, onRename = { managing = null; naming = c }, onClose = { managing = null })
        return
    }
    NuTubeSheet(
        title = stringResource(R.string.radio_collection_menu_title),
        subtitle = stringResource(R.string.radio_collection_menu_hint, station.name),
        onClose = onClose
    ) { first ->
        NuTubeSheetRow(stringResource(R.string.radio_collection_new), requester = first, onClick = { creating = true })
        collections.forEach { c ->
            NuvioMenuRow(
                label = c.name,
                value = "\u2713".takeIf { c.stations.any { it.id == station.id } }, // theme-check: ok: a tick
                onClick = { RadioCollections.toggle(c.id, station) },
                onLongClick = { managing = c }
            )
        }
    }
}

/** Rename or delete [collection]. */
@Composable
internal fun RadioCollectionMenu(collection: RadioCollection, onRename: () -> Unit, onClose: () -> Unit, onOpen: (() -> Unit)? = null) {
    NuTubeSheet(title = collection.name, onClose = onClose) { first ->
        if (onOpen != null) NuTubeSheetRow(stringResource(R.string.music_lib_open), requester = first, onClick = { onClose(); onOpen() })
        NuTubeSheetRow(stringResource(R.string.radio_collection_rename), requester = first.takeIf { onOpen == null }, onClick = onRename)
        NuTubeSheetRow(stringResource(R.string.radio_collection_delete), onClick = { onClose(); RadioCollections.delete(collection.id) })
    }
}

/** Names a new collection (with [station] in it), or renames [editing]. */
@Composable
internal fun RadioCollectionNameDialog(editing: RadioCollection?, station: RadioStation?, onDone: () -> Unit) {
    val count = RadioCollections.all.collectAsState().value.size
    TextInputDialog(
        title = stringResource(if (editing == null) R.string.radio_collection_new else R.string.radio_collection_rename),
        initial = editing?.name ?: stringResource(R.string.radio_collection_default_name, count + 1),
        hint = stringResource(R.string.radio_collection_name_hint),
        confirmLabel = stringResource(R.string.radio_collection_save),
        onDismiss = onDone,
        onConfirm = { name ->
            if (name.isNotBlank()) {
                if (editing == null) RadioCollections.create(name, station) else RadioCollections.rename(editing.id, name)
            }
            onDone()
        }
    )
}

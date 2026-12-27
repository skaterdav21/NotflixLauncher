package com.nuvio.tv.radio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import com.music.bitchord.data.model.Song
import com.nuvio.tv.mobile.behindStatusBar
import com.nuvio.tv.music.MusicPalette

/**
 * Now Playing's background for the station [song]: the same glow and notes as on Home, darker at the
 * bottom, the notes softer behind the text ([RadioGlow]).
 */
@Composable
internal fun RadioNowPlayingBackdrop(song: Song) {
    val context = LocalContext.current
    remember(context) { RadioGlow.init(context) }
    val id = song.videoId.removePrefix(RadioStation.ID_PREFIX)
    val picture by produceState<String?>(initialValue = null, id) {
        value = RadioGlow.playerGlowOf(RadioStation(id, song.title, song.localUri.orEmpty(), song.thumbnailUrl), song.thumbnailUrl.orEmpty())
    }
    AsyncImage(model = picture, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().behindStatusBar())
    Box(
        Modifier
            .fillMaxSize()
            .behindStatusBar()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MusicPalette.background.copy(alpha = 0.15f),
                        MusicPalette.background.copy(alpha = 0.45f),
                        MusicPalette.background.copy(alpha = 0.9f)
                    )
                )
            )
    )
}

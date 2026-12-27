package com.nuvio.tv.music

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nuvio.tv.mobile.rememberIsCompact
import com.nuvio.tv.mobile.rememberIsPhoneDevice

/**
 * The sizes Now Playing uses for the screen it is on (but for an upright phone's, [NowPlayingUpright]). [scrolls]: the screen is too short, so its details scroll.
 * [below]: the song and its buttons go along the bottom, under the artwork and the lyrics (a tablet on its side).
 */
internal class NowPlayingSizes(val art: Dp, val sidePadding: Dp, val panel: Dp, val scrolls: Boolean, val below: Boolean = false)

/** A phone on its side is never this tall, so there is room for the lyrics over the song. */
private const val TABLET_HEIGHT_DP = 600

@Composable
internal fun rememberNowPlayingSizes(): NowPlayingSizes = when {
    rememberIsPhoneDevice() && !rememberIsCompact() && LocalConfiguration.current.screenHeightDp >= TABLET_HEIGHT_DP ->
        NowPlayingSizes(art = 440.dp, sidePadding = 40.dp, panel = 0.dp, scrolls = false, below = true)
    rememberIsCompact() -> NowPlayingSizes(art = 220.dp, sidePadding = 32.dp, panel = 280.dp, scrolls = true)
    else -> NowPlayingSizes(art = 300.dp, sidePadding = 40.dp, panel = 160.dp, scrolls = false)
}

/**
 * Now Playing's two halves. On a TV the song (its [artwork] over its [details]) is at the left and the [panel] (lyrics,
 * Up Next) takes the whole height at the right. An upright phone has a layout of its own ([NowPlayingUpright]); a sideways
 * one is too short for the song's half, so only the artwork stays at the left there. A tablet on its side has the
 * height for the song along the bottom, with the artwork and the lyrics side by side over it.
 */
@Composable
internal fun NowPlayingHalves(
    modifier: Modifier,
    sizes: NowPlayingSizes,
    artwork: @Composable (Modifier) -> Unit,
    details: @Composable (Modifier) -> Unit,
    panel: @Composable (Modifier) -> Unit,
) {
    val scroll = rememberScrollState()
    val under = Modifier.fillMaxWidth().height(sizes.panel)
    when {
        sizes.scrolls -> Row(modifier, horizontalArrangement = Arrangement.spacedBy(48.dp - LINK_ROOM), verticalAlignment = Alignment.CenterVertically) {
            // A little wider than the artwork: the record peeks out at its side.
            artwork(Modifier.width(sizes.art * 1.07f).fillMaxHeight())
            // What scrolls is cut at its edges: the artist's link starts a little before the rest.
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(scroll).padding(start = LINK_ROOM)) {
                details(Modifier.fillMaxWidth())
                panel(under)
            }
        }
        sizes.below -> Column(modifier, verticalArrangement = Arrangement.spacedBy(20.dp)) {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                // The artwork sits midway between the top bar and the song, and the lyrics' tabs start level with it.
                val top = ((maxHeight - sizes.art) / 2).coerceAtLeast(0.dp)
                Row(Modifier.fillMaxSize().padding(top = top), horizontalArrangement = Arrangement.spacedBy(48.dp)) {
                    artwork(Modifier.weight(0.4f).fillMaxHeight())
                    panel(Modifier.weight(0.6f).fillMaxHeight())
                }
            }
            details(Modifier.fillMaxWidth())
        }
        else -> Row(modifier, horizontalArrangement = Arrangement.spacedBy(48.dp)) {
            Column(Modifier.weight(0.46f).fillMaxHeight()) {
                artwork(Modifier.fillMaxWidth().weight(1f))
                Spacer(Modifier.height(14.dp))
                details(Modifier.fillMaxWidth())
            }
            panel(Modifier.weight(0.54f).fillMaxHeight())
        }
    }
}

@file:OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.ui.components.overlayEdge
import com.nuvio.tv.ui.components.overlayShape
import com.nuvio.tv.ui.components.NUVIO_OVERLAY_HEIGHT
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import com.nuvio.tv.ui.components.skinControlRing
import com.nuvio.tv.ui.theme.NuvioButtonColors
import com.nuvio.tv.core.media.NowPlaying
import com.nuvio.tv.core.media.NowPlayingInfo
import com.nuvio.tv.launcher.NowPlayingControl
import com.nuvio.tv.launcher.NowPlayingControls
import com.nuvio.tv.core.media.rememberNowPlayingHeart
import com.nuvio.tv.ui.theme.NuvioTheme

/**
 * What the gear panel's Now Playing card shows, or null: what Home's card has, or whatever else is playing now (the
 * app the panel is open over). Something paused from the panel stays, so it can be played again.
 */
@Composable
internal fun rememberGearNowPlaying(): NowPlayingInfo? {
    // Home does this too, but may not have been opened yet when the panel opens over another app.
    val context = LocalContext.current
    LaunchedEffect(Unit) { NowPlaying.attachInApp(context) }
    val card by NowPlaying.card.collectAsStateWithLifecycle()
    val current by NowPlaying.current.collectAsStateWithLifecycle()
    val heard = remember { mutableSetOf<String>() }
    current?.let { if (it.isPlaying) heard += it.packageName }
    return card ?: current?.takeIf { it.packageName in heard }
}

/** The measures of a [NowPlayingBar]: the gear panel's, and the smaller one that fits Home's top bar. */
internal enum class NowPlayingBarSize(val height: Dp, val art: Dp, val button: Dp, val icon: Dp, val gap: Dp, val side: Dp) {
    PANEL(64.dp, 40.dp, 38.dp, 20.dp, 6.dp, 12.dp),
    TOP_BAR(NUVIO_OVERLAY_HEIGHT, 26.dp, 26.dp, 16.dp, 4.dp, 6.dp)
}

/** The gear panel's Now Playing, over its pins and tiles. */
@Composable
internal fun GearNowPlayingTile(now: NowPlayingInfo, onOpen: () -> Unit) =
    NowPlayingBar(now, NowPlayingBarSize.PANEL, onOpen, Modifier.fillMaxWidth())

/**
 * What's playing, on Home and in the gear panel: the song (OK opens its player), then the controls picked in
 * Settings > Launcher > Now Playing. The highlight is only on the part it is on. Home's floats over the artwork, so it is
 * see-through (the theme's overlay values) with the top bar's own highlight; the panel's looks like the panel's tiles.
 */
@Composable
internal fun NowPlayingBar(
    now: NowPlayingInfo,
    size: NowPlayingBarSize,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    songModifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val panel = size == NowPlayingBarSize.PANEL
    val shape = if (panel) RoundedCornerShape(PANEL_CORNER) else overlayShape()
    val controls by remember { NowPlayingControls.shown(context) }.collectAsStateWithLifecycle()
    val heart = if (NowPlayingControl.FAVORITE in controls) rememberNowPlayingHeart(now) else null
    val previous = NowPlayingControl.PREVIOUS in controls && now.canSkipPrevious
    val play = NowPlayingControl.PLAY in controls
    val next = NowPlayingControl.NEXT in controls && now.canSkipNext
    Row(
        modifier
            .height(size.height)
            .background(if (panel) NuvioButtonColors.container else NuvioTheme.skin.overlayButton, shape)
            .then(if (panel) Modifier else Modifier.border(overlayEdge(), shape))
            .padding(end = if (previous || play || next || heart != null) size.gap + NuvioTheme.spacing.xxs else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(size.gap)
    ) {
        Card(
            onClick = onOpen,
            onLongClick = onLongClick,
            modifier = songModifier.then(if (panel) Modifier.weight(1f) else Modifier).fillMaxHeight(),
            shape = CardDefaults.shape(shape),
            colors = barColors(panel, Color.Transparent),
            border = CardDefaults.border(focusedBorder = barFocus(panel, shape)),
            scale = CardDefaults.scale(focusedScale = 1f)
        ) {
            Row(
                Modifier.fillMaxHeight().padding(horizontal = size.side),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (panel) 10.dp else 8.dp)
            ) {
                NowPlayingArt(now, size.art)
                Column(if (panel) Modifier else Modifier.widthIn(max = 220.dp)) {
                    val type = MaterialTheme.typography
                    Text(
                        now.title,
                        style = if (panel) type.titleSmall else type.labelMedium.copy(lineHeight = type.labelMedium.fontSize * TIGHT_LINE),
                        color = LocalContentColor.current,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        now.subtitle.ifBlank { now.appLabel },
                        style = if (panel) type.labelSmall else type.labelSmall.copy(lineHeight = type.labelSmall.fontSize * TIGHT_LINE),
                        color = LocalContentColor.current.copy(alpha = 0.7f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        if (previous) ControlButton(size, Icons.Default.SkipPrevious, R.string.now_playing_previous, NowPlaying::skipPrevious)
        if (play) ControlButton(
            size,
            if (now.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
            if (now.isPlaying) R.string.now_playing_pause else R.string.now_playing_play,
            NowPlaying::playPause
        )
        if (next) ControlButton(size, Icons.Default.SkipNext, R.string.now_playing_next, NowPlaying::skipNext)
        heart?.let {
            ControlButton(
                size,
                if (it.liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                if (it.liked) R.string.music_menu_unlike else R.string.music_menu_like,
                it.toggle
            )
        }
    }
}

/** The gear panel's bars: this and the pins. */
internal val PANEL_CORNER = 18.dp

/** Two lines of text have to fit Home's low top bar. */
private const val TIGHT_LINE = 1.2f

@Composable
private fun barColors(panel: Boolean, container: Color) = CardDefaults.colors(
    containerColor = container,
    contentColor = if (panel) NuvioButtonColors.content else NuvioTheme.skin.overlayInk,
    focusedContainerColor = if (panel) NuvioButtonColors.focusedContainer else NuvioTheme.colors.FocusBackground,
    focusedContentColor = if (panel) NuvioButtonColors.focusedContent else NuvioTheme.skin.overlayInk
)

@Composable
private fun barFocus(panel: Boolean, shape: Shape): Border =
    if (panel) Border.None else Border(skinControlRing(NuvioTheme.spacing.xxs), shape = shape)

@Composable
private fun ControlButton(size: NowPlayingBarSize, icon: ImageVector, label: Int, onClick: () -> Unit) {
    val panel = size == NowPlayingBarSize.PANEL
    Card(
        onClick = onClick,
        shape = CardDefaults.shape(CircleShape),
        // A shade lighter than the bar, so each button shows on it.
        colors = barColors(panel, if (panel) NuvioButtonColors.content.copy(alpha = 0.12f) else NuvioTheme.skin.overlayRaised),
        border = CardDefaults.border(focusedBorder = barFocus(panel, CircleShape)),
        scale = CardDefaults.scale(focusedScale = 1.05f)
    ) {
        Box(Modifier.size(size.button), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = stringResource(label), tint = LocalContentColor.current, modifier = Modifier.size(size.icon))
        }
    }
}

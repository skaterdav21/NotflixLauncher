package com.nuvio.tv.ui.screens.home

import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.media.NowPlaying
import com.nuvio.tv.core.media.NowPlayingInfo
import com.nuvio.tv.ui.theme.NuvioTheme
import kotlinx.coroutines.delay

/**
 * Launcher: the stock Android TV home's "Now playing" card, in Home's top bar beside Notifications: what is playing in
 * the background (another app such as Spotify, Nuvio's own Music, or a OneTube video carried on as audio). One card:
 * the song (OK opens the app on its player; Music: its page; OneTube: the video again), play/pause, and next.
 * Holding OK on the song stops the audio and closes the card.
 *
 * On a hold, the card stays on screen until OK is let go: if it vanished while OK was still down, the highlight would
 * jump to the next top bar button and the release would press it (as with the Home Music pill).
 */
@Composable
fun HomeNowPlayingCard(modifier: Modifier = Modifier, focusRequester: FocusRequester? = null) {
    val context = LocalContext.current
    // Can be switched off in Settings → Menu & Features → Now Playing.
    val cardOn by remember { com.nuvio.tv.launcher.LauncherNowPlayingSettings.cardOnHome(context) }.collectAsStateWithLifecycle()
    val info by NowPlaying.card.collectAsStateWithLifecycle()
    var releasing by remember { mutableStateOf(false) }
    LaunchedEffect(releasing) {
        if (releasing) {
            delay(8_000) // safety: never keep the card for good
            releasing = false
        }
    }
    val visible = (info != null && cardOn) || releasing
    // The last thing shown stays on the card while it fades out.
    var last by remember { mutableStateOf<NowPlayingInfo?>(null) }
    if (info != null && cardOn) last = info
    AnimatedVisibility(
        visible = visible,
        modifier = modifier.onPreviewKeyEvent { event ->
            val ok = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
            if (releasing && ok && event.type == KeyEventType.KeyUp) releasing = false
            false
        },
        enter = fadeIn(tween(FADE_MS)),
        exit = fadeOut(tween(FADE_MS))
    ) {
        last?.let {
            NowPlayingCardBody(it, focusRequester, onStop = {
                releasing = true
                NowPlaying.stopPlaying(context)
            })
        }
    }
}

private const val FADE_MS = 450

@Composable
private fun NowPlayingCardBody(now: NowPlayingInfo, focusRequester: FocusRequester?, onStop: () -> Unit) {
    val context = LocalContext.current
    // A glass card holding three buttons: the song (opens the app), play/pause and next. Focus outlines only the
    // button it is on, like the top bar's other buttons, so it is always clear which one OK will press.
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.35f))
            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)), RoundedCornerShape(10.dp))
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        NowPlayingCardButton(
            onClick = { openPlayingApp(context, now) },
            onLongClick = onStop,
            modifier = Modifier.fillMaxHeight().then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
        ) {
            Row(
                modifier = Modifier.fillMaxHeight().padding(start = 1.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier.size(26.dp).clip(RoundedCornerShape(6.dp)).background(Color.White.copy(alpha = 0.10f)),
                    contentAlignment = Alignment.Center
                ) {
                    val art = now.art
                    if (art != null) {
                        Image(bitmap = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else if (now.artUrl != null) {
                        coil3.compose.AsyncImage(model = now.artUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else {
                        Icon(Icons.Default.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                }
                Column(modifier = Modifier.widthIn(max = 220.dp)) {
                    Text(
                        text = now.title,
                        color = Color.White,
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = now.subtitle.ifBlank { now.appLabel },
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        NowPlayingCardButton(onClick = NowPlaying::playPause, modifier = Modifier.size(30.dp), filled = true) {
            Icon(
                if (now.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = stringResource(if (now.isPlaying) R.string.now_playing_pause else R.string.now_playing_play),
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }
        if (now.canSkipNext) {
            NowPlayingCardButton(onClick = NowPlaying::skipNext, modifier = Modifier.size(30.dp), filled = true) {
                Icon(Icons.Default.SkipNext, contentDescription = stringResource(R.string.now_playing_next), tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** One button in the card, with the top bar buttons' focus: the focus colour and ring around just this button. */
@Composable
internal fun NowPlayingCardButton(
    onClick: () -> Unit,
    modifier: Modifier,
    onLongClick: (() -> Unit)? = null,
    filled: Boolean = false,
    content: @Composable () -> Unit
) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(7.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (filled) Color.White.copy(alpha = 0.08f) else Color.Transparent,
            focusedContainerColor = NuvioTheme.colors.FocusBackground,
            pressedContainerColor = NuvioTheme.colors.FocusBackground
        ),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, NuvioTheme.colors.FocusRing))
        )
    ) {
        // Buttons centre their icon in the whole square; the song part keeps its own width.
        Box(if (filled) Modifier.fillMaxSize() else Modifier.fillMaxHeight(), contentAlignment = Alignment.Center) { content() }
    }
}

private fun openPlayingApp(context: Context, now: NowPlayingInfo) {
    // Nuvio's own Music opens its page; a OneTube video opens again where the sound got to.
    if (now.source != com.nuvio.tv.core.media.NowPlayingSource.EXTERNAL) {
        NowPlaying.openInApp(now)
        return
    }
    NowPlaying.open(context, now.packageName) {
        val pm = context.packageManager
        val intent = pm.getLeanbackLaunchIntentForPackage(now.packageName) ?: pm.getLaunchIntentForPackage(now.packageName)
        intent != null && runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }
}

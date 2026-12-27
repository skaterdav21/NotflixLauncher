/*
 * Nuvio One by zoga2o3-ops and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicPartyScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music


import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import com.nuvio.tv.ui.components.pageBackground
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.widthIn
import com.nuvio.tv.mobile.mobileDp
import com.nuvio.tv.mobile.rememberIsMobileView
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.tryRequestFocus
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.music.bitchord.data.model.Song
import com.nuvio.tv.core.util.knownText
import com.nuvio.tv.ui.util.spokenHeading

/**
 * The TV half of Party Mode: hosts the phone page, shows the QR code, and gives the
 * host the final say over additions and the queue.
 */
@Composable
internal fun MusicPartyScreen(onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val party by MusicPartyManager.state.collectAsState()
    val playback by MusicPlayer.state.collectAsState()
    val startFocus = remember { FocusRequester() }
    val controlsFocus = remember { FocusRequester() }
    val windowInfo = LocalWindowInfo.current

    BackHandler(onBack = onClose)

    // The overlay's dialog window takes focus after its content composes; wait for that
    // rather than guessing a delay, then hand the remote to the main action.
    LaunchedEffect(party.running, windowInfo) {
        snapshotFlow { windowInfo.isWindowFocused }.collect { focused ->
            if (focused) {
                withFrameNanos { }
                (if (party.running) controlsFocus else startFocus).tryRequestFocus()
            }
        }
    }

    Box(Modifier.fillMaxSize().pageBackground(NuvioTheme.colors.Page)) {
        Column(Modifier.fillMaxSize().padding(horizontal = mobileDp(40.dp, 20.dp), vertical = mobileDp(20.dp, 12.dp))) {
            MusicPageHeader(
                title = stringResource(R.string.music_sidebar_party),
                subtitle = stringResource(R.string.music_party_everyone),
                onBack = onClose,
                actions = if (party.running) ({ PartyLivePill(locked = party.locked) }) else null
            )

            Spacer(Modifier.height(18.dp))

            if (!party.running) {
                PartyStartContent(
                    error = party.error,
                    startFocus = startFocus,
                    onStart = { MusicPartyManager.start(context) }
                )
            } else {
                PartyActiveContent(
                    party = party,
                    playback = playback,
                    controlsFocus = controlsFocus,
                    onLock = { MusicPartyManager.setLocked(!party.locked) },
                    onToggleApproval = {
                        MusicPartyManager.setRequireApproval(!party.requireApproval)
                    },
                    onApprove = { MusicPartyManager.approvePending(it) },
                    onReject = { MusicPartyManager.rejectPending(it) },
                    onSkip = { MusicPlayer.next() },
                    onClearUpNext = {
                        MusicPlayer.clearUpcoming()
                        MusicPartyManager.clearAdditions()
                    },
                    onEnd = { MusicPartyManager.stop() }
                )
            }
        }
    }
}

@Composable
private fun PartyStartContent(
    error: String?,
    startFocus: FocusRequester,
    onStart: () -> Unit
) {
    val upright = rememberIsMobileView()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 700.dp).verticalScroll(rememberScrollState()).padding(NuvioTheme.spacing.md),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(MusicPalette.accentSoft),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Groups,
                    contentDescription = null,
                    tint = MusicPalette.accent,
                    modifier = Modifier.size(42.dp)
                )
            }
            Spacer(Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.music_party_start_title),
                color = MusicPalette.text,
                fontFamily = MusicDisplay,
                fontSize = MusicType.Display,
                lineHeight = MusicType.HeadingLine,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.spokenHeading()
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.music_party_start_help),
                color = MusicPalette.textSecondary,
                fontSize = MusicType.Body,
                lineHeight = MusicType.BodyLine,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(Modifier.height(24.dp))
            val steps: @Composable (Modifier) -> Unit = { width ->
                PartyStep("1", stringResource(R.string.music_party_step_scan), stringResource(R.string.music_party_step_scan_help), width)
                PartyStep("2", stringResource(R.string.nav_search), stringResource(R.string.music_party_step_search_help), width)
                PartyStep("3", stringResource(R.string.music_party_step_add), stringResource(R.string.music_party_step_add_help), width)
            }
            if (upright) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { steps(Modifier.fillMaxWidth()) }
            else Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) { steps(Modifier.weight(1f).fillMaxHeight()) }
            Spacer(Modifier.height(28.dp))
            MusicButton(
                icon = Icons.Default.Groups,
                label = stringResource(R.string.music_party_start_button),
                modifier = Modifier.focusRequester(startFocus),
                onClick = onStart
            )
            error?.let {
                Spacer(Modifier.height(16.dp))
                PartyNotice(icon = Icons.Default.WifiOff, text = knownText(it), error = true)
            }
        }
    }
}

@Composable
private fun PartyActiveContent(
    party: MusicPartyState,
    playback: MusicPlayerStore.State,
    controlsFocus: FocusRequester,
    onLock: () -> Unit,
    onToggleApproval: () -> Unit,
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit,
    onSkip: () -> Unit,
    onClearUpNext: () -> Unit,
    onEnd: () -> Unit
) {
    val now = playback.queue.getOrNull(playback.index) ?: playback.song
    val upNext = if (playback.queue.isEmpty() || playback.index < 0) {
        emptyList()
    } else {
        playback.queue.drop(playback.index + 1)
    }
    val head: @Composable () -> Unit = {
        Column {
            MusicPair(
                gap = 16.dp,
                vertical = Alignment.CenterVertically,
                first = { width -> PartyJoinCard(party, width) },
                second = { width ->
                    PartyNowPlaying(
                        song = now,
                        isPlaying = playback.isPlaying,
                        positionMs = playback.positionMs,
                        durationMs = playback.durationMs,
                        addedBy = now?.videoId?.let { MusicPartyManager.addedBy(it) },
                        // Beside the join card, as tall as it.
                        modifier = if (rememberIsMobileView()) width else width.heightIn(min = 160.dp)
                    )
                }
            )
            Spacer(Modifier.height(14.dp))
            MusicActions {
                MusicButton(
                    icon = if (party.locked) Icons.Default.LockOpen else Icons.Default.Lock,
                    label = if (party.locked) stringResource(R.string.music_party_unlock)
                    else stringResource(R.string.music_party_lock),
                    modifier = Modifier.focusRequester(controlsFocus),
                    onClick = onLock
                )
                MusicButton(
                    icon = Icons.Default.FactCheck,
                    label = if (party.requireApproval) stringResource(R.string.music_party_approval_on)
                    else stringResource(R.string.music_party_approval_off),
                    onClick = onToggleApproval
                )
                MusicButton(
                    icon = Icons.Default.SkipNext,
                    label = stringResource(R.string.music_party_skip),
                    onClick = onSkip
                )
                MusicButton(
                    icon = Icons.Default.DeleteSweep,
                    label = stringResource(R.string.music_party_clear_up_next),
                    onClick = onClearUpNext
                )
                MusicButton(
                    icon = Icons.Default.StopCircle,
                    label = stringResource(R.string.music_party_end),
                    onClick = onEnd
                )
            }
            Spacer(Modifier.height(14.dp))
            if (party.pending.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.music_party_requests),
                        color = MusicPalette.text,
                        fontFamily = MusicDisplay,
                        fontSize = MusicType.Large,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.spokenHeading()
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = party.pending.size.toString(),
                        color = MusicPalette.accent,
                        fontSize = MusicType.Small,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = stringResource(R.string.music_party_approve_decline),
                        color = MusicPalette.textMuted,
                        fontSize = MusicType.Tiny
                    )
                }
                Spacer(Modifier.height(6.dp))
                party.pending.take(3).forEach { request ->
                    PartyPendingRow(
                        request = request,
                        onApprove = { onApprove(request.id) },
                        onReject = { onReject(request.id) }
                    )
                    Spacer(Modifier.height(5.dp))
                }
                if (party.pending.size > 3) {
                    Text(
                        text = stringResource(R.string.music_party_more_waiting, party.pending.size - 3),
                        color = MusicPalette.textMuted,
                        fontSize = MusicType.Tiny,
                        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp)
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.music_p2_up_next),
                    color = MusicPalette.text,
                    fontFamily = MusicDisplay,
                    fontSize = MusicType.Large,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.spokenHeading()
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = upNext.size.toString(),
                    color = MusicPalette.textMuted,
                    fontSize = MusicType.Small
                )
                Spacer(Modifier.weight(1f))
                if (upNext.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.music_party_select_trash),
                        color = MusicPalette.textMuted,
                        fontSize = MusicType.Tiny
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
    val empty: @Composable (Modifier) -> Unit = {
        Box(it, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = MusicPalette.textMuted,
                    modifier = Modifier.size(34.dp)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (now == null) {
                        stringResource(R.string.music_party_waiting_first)
                    } else {
                        stringResource(R.string.music_party_nothing_queued)
                    },
                    color = MusicPalette.textSecondary,
                    fontSize = MusicType.Body
                )
            }
        }
    }
    val queueRow: @Composable (Int, Song) -> Unit = { index, song ->
        PartyQueueRow(
                song = song,
                onPlay = {
                    MusicPlayer.jumpTo(playback.index + 1 + index)
                },
                onRemove = {
                    if (MusicPlayer.removeUpcoming(song.videoId)) {
                        MusicPartyManager.forgetAddition(song.videoId)
                    }
                }
            )
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item { head() }
        if (upNext.isEmpty()) item { empty(Modifier.fillMaxWidth().padding(vertical = 20.dp)) }
        itemsIndexed(upNext, key = { index, song -> "${song.videoId}#$index" }) { index, song -> queueRow(index, song) }
    }
}

/** How guests join: the QR code, the address under it in words, and whether the party is open. */
@Composable
private fun PartyJoinCard(party: MusicPartyState, modifier: Modifier) {
    val bitmap = rememberMusicQr(party.url)
    Row(
        modifier.musicPanel(16.dp).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Box(
            Modifier.size(132.dp).clip(RoundedCornerShape(12.dp)).background(MusicLook.QrPaper).padding(9.dp),
            contentAlignment = Alignment.Center
        ) {
            if (bitmap != null) Image(
                bitmap = bitmap,
                contentDescription = stringResource(R.string.music_party_qr),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            ) else Icon(
                Icons.Default.QrCode2,
                contentDescription = null,
                tint = MusicPalette.background,
                modifier = Modifier.size(64.dp)
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.music_party_scan_join),
                color = MusicPalette.text,
                fontSize = MusicType.Title,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = party.url ?: stringResource(R.string.music_party_connect_wifi),
                color = if (party.url == null) MusicPalette.error else MusicPalette.textMuted,
                fontSize = MusicType.Small,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(10.dp))
            PartyStatusCard(locked = party.locked, additions = party.additions, urlMissing = party.url == null)
        }
    }
}

@Composable
private fun PartyStatusCard(locked: Boolean, additions: Int, urlMissing: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (locked) MusicPalette.error.copy(alpha = 0.13f) else MusicPalette.accentSoft)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(
                    when {
                        urlMissing -> MusicPalette.error
                        locked -> MusicPalette.error
                        else -> MusicPalette.accent
                    }
                )
        )
        Text(
            text = when {
                urlMissing -> stringResource(R.string.music_party_no_network)
                locked -> stringResource(R.string.music_party_locked_status)
                else -> stringResource(R.string.music_party_open_guests)
            },
            color = if (locked) MusicPalette.error else MusicPalette.text,
            fontSize = MusicType.Small,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.weight(1f))
        Text(
            text = stringResource(R.string.music_party_added_count, additions),
            color = MusicPalette.textMuted,
            fontSize = MusicType.Tiny
        )
    }
}

@Composable
private fun PartyNowPlaying(
    song: Song?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    addedBy: String?,
    modifier: Modifier = Modifier
) {
    Row(
        modifier
            .fillMaxWidth()
            .musicPanel(16.dp)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        MusicArtwork(
            url = song?.thumbnailUrl,
            modifier = Modifier.size(92.dp),
            cornerRadius = 12.dp,
            iconSize = 30.dp,
            artworkPx = 480
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = when {
                    song == null -> stringResource(R.string.music_party_waiting_upper)
                    isPlaying -> stringResource(R.string.music_p2_now_playing)
                    else -> stringResource(R.string.music_party_paused_upper)
                },
                color = if (song == null) MusicPalette.textMuted else MusicPalette.accent,
                fontSize = MusicType.Tiny,
                letterSpacing = MusicType.LabelSpacing,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = song?.title ?: stringResource(R.string.music_party_waiting_first),
                color = MusicPalette.text,
                fontSize = MusicType.Large,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = song?.artist ?: stringResource(R.string.music_party_queue_starts),
                color = MusicPalette.textSecondary,
                fontSize = MusicType.Small,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (addedBy != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.music_party_added_by, addedBy),
                    color = MusicPalette.textMuted,
                    fontSize = MusicType.Tiny
                )
            }
            if (song != null) {
                Spacer(Modifier.height(8.dp))
                PartyProgress(
                    progress = if (durationMs > 0L) {
                        (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                )
            }
        }
    }
}

@Composable
private fun PartyProgress(progress: Float) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(50))
            .background(MusicPalette.surfaceRaised)
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress)
                .height(4.dp)
                .background(MusicPalette.accent)
        )
    }
}

@Composable
private fun PartyPendingRow(
    request: PartyPendingRequest,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(58.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(MusicPalette.surface)
            .border(1.dp, MusicPalette.accent.copy(alpha = 0.28f), RoundedCornerShape(11.dp))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        MusicArtwork(
            url = request.song.thumbnailUrl,
            modifier = Modifier.size(38.dp),
            cornerRadius = 7.dp,
            iconSize = 15.dp,
            artworkPx = 160
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = request.song.title,
                color = MusicPalette.text,
                fontSize = MusicType.Small,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = buildString {
                    append(request.song.artist)
                    if (request.guestName.isNotBlank()) append(" · ${request.guestName}")
                },
                color = MusicPalette.textSecondary,
                fontSize = MusicType.Tiny,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        MusicRoundButton(
            icon = Icons.Default.Check,
            label = stringResource(R.string.music_party_approve, request.song.title),
            onClick = onApprove
        )
        MusicRoundButton(
            icon = Icons.Default.Close,
            label = stringResource(R.string.music_party_decline, request.song.title),
            onClick = onReject
        )
    }
}


@Composable
private fun PartyQueueRow(
    song: Song,
    onPlay: () -> Unit,
    onRemove: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val addedBy = MusicPartyManager.addedBy(song.videoId)
    Row(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .musicHighlight(focused, RoundedCornerShape(11.dp), MusicPalette.surface)
            .onFocusChanged { focused = it.isFocused }
            .clickable(role = Role.Button, onClick = onPlay)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        MusicArtwork(
            url = song.thumbnailUrl,
            modifier = Modifier.size(42.dp),
            cornerRadius = 7.dp,
            iconSize = 16.dp,
            artworkPx = 160
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = song.title,
                color = MusicPalette.text,
                fontSize = MusicType.Body,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = buildString {
                    append(song.artist)
                    if (!addedBy.isNullOrBlank()) append(" · " + stringResource(R.string.music_party_added_by, addedBy))
                },
                color = MusicPalette.textSecondary,
                fontSize = MusicType.Tiny,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        song.durationText?.takeIf { it.isNotBlank() }?.let {
            Text(text = it, color = MusicPalette.textMuted, fontSize = MusicType.Tiny)
        }
        MusicRoundButton(Icons.Default.Delete, stringResource(R.string.music_party_remove_queue), onRemove)
    }
}


@Composable
private fun PartyStep(number: String, title: String, detail: String, modifier: Modifier) {
    Column(
        modifier
            .musicPanel(14.dp)
            .padding(14.dp)
    ) {
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .background(MusicPalette.accentSoft),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = number,
                color = MusicPalette.accent,
                fontSize = MusicType.Small,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(9.dp))
        Text(
            text = title,
            color = MusicPalette.text,
            fontSize = MusicType.Body,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = detail,
            color = MusicPalette.textSecondary,
            fontSize = MusicType.Small,
            lineHeight = MusicType.SmallLine
        )
    }
}

@Composable
private fun PartyLivePill(locked: Boolean) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (locked) MusicPalette.error.copy(alpha = 0.13f) else MusicPalette.accentSoft)
            .border(
                1.dp,
                if (locked) MusicPalette.error.copy(alpha = 0.4f)
                else MusicPalette.accent.copy(alpha = 0.3f),
                RoundedCornerShape(50)
            )
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Box(
            Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(if (locked) MusicPalette.error else MusicPalette.accent)
        )
        Text(
            text = if (locked) stringResource(R.string.music_party_locked_upper) else stringResource(R.string.music_party_live_upper),
            color = if (locked) MusicPalette.error else MusicPalette.accent,
            fontSize = MusicType.Tiny,
            letterSpacing = MusicType.LabelSpacing,
            fontWeight = FontWeight.Bold
        )
    }
}


@Composable
private fun PartyNotice(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    error: Boolean = false
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (error) MusicPalette.error.copy(alpha = 0.2f) else MusicPalette.accentSoft)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (error) MusicPalette.error else MusicPalette.accent,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = text,
            color = if (error) MusicPalette.error else MusicPalette.textSecondary,
            fontSize = MusicType.Small
        )
    }
}

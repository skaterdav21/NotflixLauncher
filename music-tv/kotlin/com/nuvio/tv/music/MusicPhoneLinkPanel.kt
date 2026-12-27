/*
 * Nuvio One by zoga2o3-ops and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicPhoneLinkPanel.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.nuvio.tv.ui.util.tryRequestFocus

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.nuvio.tv.ui.components.NuvioDialog
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QrCode2
import com.nuvio.tv.core.util.knownText

/**
 * A reusable "scan this on your phone" panel for the simpler integrations.
 *
 * The manual form stays on the screen underneath; this panel is only the phone shortcut.
 */
@Composable
internal fun MusicPhoneLinkPanel(
    target: MusicPhoneTarget,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val state by MusicPhoneSetup.state.collectAsState()
    val closeFocus = remember { FocusRequester() }

    LaunchedEffect(target) {
        MusicPhoneSetup.start(context, target)
        withFrameNanos { }
        closeFocus.tryRequestFocus()
    }
    DisposableEffect(Unit) {
        onDispose { MusicPhoneSetup.stop() }
    }

    NuvioDialog(
        onDismiss = onClose,
        title = stringResource(R.string.music_phone_link_target, target.label),
        subtitle = stringResource(R.string.music_phone_scan_help),
        suppressFirstKeyUp = false
    ) {
        Column(
            Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            val qr = rememberMusicQr(state.url)
            Box(
                Modifier
                    .size(200.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MusicLook.QrPaper)
                    .padding(12.dp),
                contentAlignment = Alignment.Center
            ) {
                if (qr != null) {
                    Image(
                        bitmap = qr,
                        contentDescription = stringResource(R.string.music_phone_qr),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        Icons.Default.QrCode2,
                        contentDescription = null,
                        tint = MusicPalette.background,
                        modifier = Modifier.size(84.dp)
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = state.url ?: state.error?.let { knownText(it) } ?: stringResource(R.string.music_phone_starting),
                color = if (state.error != null) MusicPalette.error else MusicPalette.textMuted,
                fontSize = MusicType.Tiny,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            if (target == MusicPhoneTarget.SPOTIFY) MusicSpotifyImportText()
            state.message?.let {
                Spacer(Modifier.height(8.dp))
                Text(text = knownText(it), color = MusicPalette.accent, fontSize = MusicType.Small)
            }
            state.error?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = knownText(it),
                    color = MusicPalette.error,
                    fontSize = MusicType.Small,
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = stringResource(R.string.music_phone_wifi_help),
                color = MusicPalette.textMuted,
                fontSize = MusicType.Tiny,
                textAlign = TextAlign.Center
            )
        }
        MusicActions {
            MusicButton(
                icon = Icons.Default.QrCode2,
                label = if (state.error != null) stringResource(R.string.music_show_new_qr)
                else stringResource(R.string.music_new_qr),
                onClick = { MusicPhoneSetup.start(context, target) }
            )
            MusicButton(
                icon = Icons.Default.Close,
                label = stringResource(R.string.music_done),
                modifier = Modifier.focusRequester(closeFocus),
                onClick = onClose
            )
        }
    }
}

/*
 * Nuvio One by zoga2o3-ops and contributors. Original source and history
 * https://github.com/zoga2o3-ops/Nuvio-One/blob/54951ad0aca957299fea1d38f13b76e08097ff60/app/src/main/java/com/nuvio/tv/music/MusicAccountScreen.kt
 * Adapted for Nuvio + IPTV on 2026-12-16. See MEDIA_CREDITS.md.
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.music

import com.nuvio.tv.ui.components.pageBackground
import com.nuvio.tv.ui.util.tryRequestFocus

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Logout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.mobile.MobileSignIn
import com.nuvio.tv.mobile.mobileDp
import com.nuvio.tv.mobile.rememberIsPhoneDevice
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.nuvio.tv.ui.util.spokenChosen
import com.nuvio.tv.ui.util.spokenHeading
import com.nuvio.tv.youtube.YouTubeAccountState

/** The Music section's YouTube account panel, using the same TV device-code sign-in as YouTube. */
@Composable
internal fun MusicAccountScreen(
    account: YouTubeAccountState,
    onClose: () -> Unit,
    onSignIn: () -> Unit,
    onCheckSignIn: () -> Unit,
    onCancelSignIn: () -> Unit,
    onSelectAccount: (Int) -> Unit,
    onAddAccount: () -> Unit,
    onSignOut: () -> Unit
) {
    BackHandler(onBack = onClose)

    val firstActionFocus = remember { FocusRequester() }

    Box(Modifier.fillMaxSize().pageBackground(NuvioTheme.colors.Page)) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = mobileDp(40.dp, 20.dp), vertical = mobileDp(20.dp, 12.dp))
                .then(if (account.code != null && rememberIsPhoneDevice()) Modifier else Modifier.verticalScroll(rememberScrollState()))
        ) {
            MusicPageHeader(
                title = stringResource(R.string.music_account_title),
                subtitle = when {
                    account.code != null -> stringResource(R.string.music_account_waiting_approval)
                    account.signedIn -> account.accountName ?: stringResource(R.string.music_account_fallback)
                    else -> stringResource(R.string.music_account_not_signed_in)
                },
                onBack = onClose,
                modifier = Modifier.onPreviewKeyEvent { event ->
                    event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown && firstActionFocus.tryRequestFocus()
                }
            )

            Spacer(Modifier.height(18.dp))

            when {
                account.code != null -> SignInCodePanel(account, onCheckSignIn, onCancelSignIn, firstActionFocus)
                account.signedIn -> AccountsPanel(
                    account = account,
                    onSelectAccount = onSelectAccount,
                    onAddAccount = onAddAccount,
                    onSignOut = onSignOut,
                    firstActionFocus = firstActionFocus
                )
                else -> SignedOutPanel(account.error, onSignIn, firstActionFocus)
            }
        }
    }
}

@Composable
private fun SignInCodePanel(
    account: YouTubeAccountState,
    onReturn: () -> Unit,
    onCancel: () -> Unit,
    firstActionFocus: FocusRequester
) {
    val qr = rememberMusicQr(account.activateLink)
    LaunchedEffect(Unit) {
        withFrameNanos { }
        firstActionFocus.tryRequestFocus()
    }

    if (rememberIsPhoneDevice()) {
        Box(Modifier.fillMaxWidth(), Alignment.TopCenter) {
            MobileSignIn(
                title = stringResource(R.string.music_p2_sign_in_to_youtube_music), site = "YouTube", link = account.activateLink,
                code = account.code.orEmpty(), onReturn = onReturn, onCancel = onCancel
            )
        }
        return
    }

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(48.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        qr?.let {
            Image(
                bitmap = it,
                contentDescription = stringResource(R.string.music_account_qr),
                modifier = Modifier.size(260.dp).clip(RoundedCornerShape(12.dp))
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(
                text = stringResource(R.string.music_p2_sign_in_to_youtube_music),
                color = MusicPalette.text,
                fontSize = MusicType.Large,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.spokenHeading()
            )
            Text(
                text = if (qr != null) {
                    stringResource(R.string.music_account_scan_or_go, account.url)
                } else {
                    stringResource(R.string.music_account_go_and_enter, account.url)
                },
                color = MusicPalette.textSecondary,
                fontSize = MusicType.Title
            )
            Text(
                text = account.code.orEmpty(),
                color = MusicPalette.text,
                fontSize = MusicType.Display,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = stringResource(R.string.music_account_waiting_approve),
                color = MusicPalette.textMuted,
                fontSize = MusicType.Body
            )
            AccountAction(
                icon = Icons.Default.Close,
                label = stringResource(R.string.action_cancel),
                firstFocus = firstActionFocus,
                onClick = onCancel
            )
        }
    }
}

@Composable
private fun AccountsPanel(
    account: YouTubeAccountState,
    onSelectAccount: (Int) -> Unit,
    onAddAccount: () -> Unit,
    onSignOut: () -> Unit,
    firstActionFocus: FocusRequester
) {
    LaunchedEffect(account.accounts.size, account.accountName) {
        withFrameNanos { }
        firstActionFocus.tryRequestFocus()
    }

    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        account.accounts.forEachIndexed { index, item ->
            AccountAction(
                icon = if (item.selected) Icons.Default.Check else Icons.Default.AccountCircle,
                label = item.name,
                detail = item.detail,
                selected = item.selected,
                firstFocus = if (index == 0) firstActionFocus else null,
                onClick = { onSelectAccount(item.id) }
            )
        }
        Spacer(Modifier.height(8.dp))
        AccountAction(
            icon = Icons.Default.Add,
            label = stringResource(R.string.music_account_add),
            firstFocus = if (account.accounts.isEmpty()) firstActionFocus else null,
            onClick = onAddAccount
        )
        AccountAction(
            icon = Icons.Default.Logout,
            label = stringResource(R.string.music_account_sign_out_youtube),
            onClick = onSignOut
        )
    }
}

@Composable
private fun SignedOutPanel(
    error: String?,
    onSignIn: () -> Unit,
    firstActionFocus: FocusRequester
) {
    LaunchedEffect(Unit) {
        withFrameNanos { }
        firstActionFocus.tryRequestFocus()
    }

    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.music_p2_sign_in_to_youtube_music),
            color = MusicPalette.text,
            fontSize = MusicType.Headline,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.spokenHeading()
        )
        Text(
            text = stringResource(R.string.music_account_follow_google),
            color = MusicPalette.textSecondary,
            fontSize = MusicType.Title
        )
        error?.let {
            Text(it, color = MusicPalette.error, fontSize = MusicType.Body)
        }
        Spacer(Modifier.height(4.dp))
        AccountAction(
            icon = Icons.Default.AccountCircle,
            label = stringResource(R.string.music_account_tv_code),
            firstFocus = firstActionFocus,
            onClick = onSignIn
        )
    }
}

/**
 * One focus target for a menu action. Up/Down are handled explicitly so the panel works on
 * Fire TV even though it lives inside a scroll container.
 */
@Composable
private fun AccountAction(
    icon: ImageVector,
    label: String,
    detail: String? = null,
    selected: Boolean = false,
    firstFocus: FocusRequester? = null,
    onClick: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier)
            .height(64.dp)
            .musicHighlight(focused, RoundedCornerShape(12.dp), if (selected) MusicPalette.accentSoft else MusicPalette.surfaceRaised)
            .onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionCenter, Key.Enter -> {
                        onClick()
                        true
                    }
                    Key.DirectionUp -> {
                        focusManager.moveFocus(FocusDirection.Up)
                        true
                    }
                    Key.DirectionDown -> {
                        focusManager.moveFocus(FocusDirection.Down)
                        true
                    }
                    else -> false
                }
            }
            .spokenChosen(selected)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (selected && !focused) MusicPalette.accent else MusicPalette.textSecondary,
            modifier = Modifier.size(24.dp)
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = label,
                color = MusicPalette.text,
                fontSize = MusicType.Title,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            detail?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    color = MusicPalette.textSecondary,
                    fontSize = MusicType.Small,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (selected) {
            Text(
                text = stringResource(R.string.music_account_current),
                color = MusicPalette.accent,
                fontSize = MusicType.Small,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}


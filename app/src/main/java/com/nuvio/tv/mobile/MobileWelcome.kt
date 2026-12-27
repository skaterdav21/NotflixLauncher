package com.nuvio.tv.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.LauncherLogo
import com.nuvio.tv.ui.components.NuvioButtonSurface
import com.nuvio.tv.ui.components.promoGlowBackground
import com.nuvio.tv.ui.screens.account.AccountUiState
import com.nuvio.tv.ui.screens.account.AuthEmailLoginForm
import com.nuvio.tv.ui.screens.setup.PromoSlogan
import com.nuvio.tv.ui.screens.setup.promoCard
import com.nuvio.tv.ui.theme.LocalNuvioColors
import com.nuvio.tv.ui.theme.NuvioColorScheme
import com.nuvio.tv.ui.theme.NuvioSkins
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.theme.ThemeColors
import com.nuvio.tv.ui.util.spokenHeading

/**
 * Nuvio sign-in on a phone or tablet, in the look of the TV setup's first screen (PhoneSetupPage) without its QR code:
 * there is no other phone to scan it with. On the [firstRun] it opens with a choice, sign in or just use the app;
 * from Settings it opens on the form. [onLeave] skips the sign-in, or goes back to Settings.
 */
@Composable
internal fun MobileWelcome(
    uiState: AccountUiState,
    firstRun: Boolean,
    /** Someone's own server that signs in with an email address and a password; a Nuvio account uses Nuvio's page. */
    emailLogin: Boolean,
    onSignIn: (String, String) -> Unit,
    onStartLink: () -> Unit,
    onReturn: () -> Unit,
    onCancelLink: () -> Unit,
    onLeave: () -> Unit
) {
    var form by rememberSaveable { mutableStateOf(!firstRun) }
    fun closeForm() { onCancelLink(); form = false }
    BackHandler(enabled = firstRun && form) { closeForm() }

    MobilePromoPage {
        Column(Modifier.promoCard(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(
                stringResource(R.string.mobile_welcome_title), style = MaterialTheme.typography.headlineMedium,
                color = NuvioTheme.colors.TextPrimary, textAlign = TextAlign.Center, modifier = Modifier.spokenHeading()
            )
            if (form) {
                if (emailLogin) AuthEmailLoginForm(uiState, onSignIn, remember { FocusRequester() })
                else MobileLinkSignIn(uiState, onStartLink, onReturn)
            } else {
                Text(stringResource(R.string.mobile_welcome_body), style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary, textAlign = TextAlign.Center)
                WideTouchButton(stringResource(R.string.auth_email_sign_in), primary = true) { form = true }
            }
        }
        val leave: () -> Unit = if (firstRun && form) ::closeForm else onLeave
        WideTouchButton(stringResource(if (form) R.string.auth_qr_back else R.string.wizard_skip), onClick = leave)
    }
}

/** A first-run page on a phone or tablet: the logo and slogan, with [card] beside them, or under them held upright. */
@Composable
internal fun MobilePromoPage(card: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().promoGlowBackground().safeDrawingPadding()) {
        val beside = maxWidth >= 640.dp && maxWidth > maxHeight
        val brandRoom = if (beside) maxWidth - 80.dp - 32.dp - CARD_WIDTH else minOf(maxWidth - 48.dp, 420.dp)
        if (beside) Row(
            Modifier.fillMaxSize().padding(horizontal = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.weight(1f)) { Brand(brandRoom) }
            Scrolling(Modifier.width(CARD_WIDTH)) { card() }
        } else Scrolling(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
            Column(Modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Brand(brandRoom)
                Spacer(Modifier.height(16.dp))
                card()
            }
        }
    }
}

/** In the middle when it fits; scrolls when it doesn't (a phone sideways, or with the keyboard up). */
@Composable
private fun Scrolling(modifier: Modifier, content: @Composable () -> Unit) {
    BoxWithConstraints(modifier) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically)
        ) { content() }
    }
}

/** The logo and slogan, in the largest type that keeps each half of the slogan on one line in [room]. */
@Composable
private fun Brand(room: Dp) {
    val type = MaterialTheme.typography
    Column {
        LauncherLogo(Modifier.height(if (room >= WIDE_ROOM) 72.dp else 56.dp))
        Spacer(Modifier.height(if (room >= WIDE_ROOM) 28.dp else 20.dp))
        PromoSlogan(if (room >= WIDE_ROOM) type.displayLarge else if (room >= 340.dp) type.displayMedium else type.headlineLarge.copy(fontWeight = FontWeight.Bold))
    }
}

/**
 * The app's button, as wide as its place and tall enough for a thumb; a long name takes a second line. [primary]: white
 * with dark ink in every theme, as on the TV setup's page; white ink on some accents (Ocean, Emerald) is too faint here.
 */
@Composable
internal fun WideTouchButton(text: String, primary: Boolean = false, onClick: () -> Unit) {
    val skin = NuvioTheme.skin.id
    val colors = if (primary) remember(skin) { NuvioColorScheme(ThemeColors.White, skin = NuvioSkins.of(skin, ThemeColors.White)) } else LocalNuvioColors.current
    CompositionLocalProvider(LocalNuvioColors provides colors) {
        NuvioButtonSurface(onClick, Modifier.fillMaxWidth(), primary = primary, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)) {
            Text(text, Modifier.weight(1f), textAlign = TextAlign.Center)
        }
    }
}

private val CARD_WIDTH = 380.dp
private val WIDE_ROOM = 420.dp

package com.nuvio.tv.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.components.OpenLinkButton
import com.nuvio.tv.R
import com.nuvio.tv.domain.model.AppSkin
import com.nuvio.tv.mobile.MobileThemeMaker
import com.nuvio.tv.mobile.rememberIsCompact
import com.nuvio.tv.mobile.rememberIsPhoneDevice
import com.nuvio.tv.ui.components.NuvioActionButton
import com.nuvio.tv.ui.components.NuvioButtonLook
import com.nuvio.tv.ui.components.nuvioRowLook
import com.nuvio.tv.ui.components.nuvioTileLook
import com.nuvio.tv.ui.components.skinPanel
import com.nuvio.tv.ui.components.pageBackground
import com.nuvio.tv.ui.theme.NuvioComponents
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.theme.SkinPreview
import com.nuvio.tv.ui.util.tryRequestFocus

/** The code to scan, beside a sample in the theme sent last, so whoever is making one sees each change on the TV. */
@Composable
internal fun ThemeUploadPage(state: ThemeUpload, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val done = remember { FocusRequester() }
    LaunchedEffect(Unit) { done.tryRequestFocus() }
    SkinPreview(state.added ?: AppSkin.CLASSIC) {
        val upright = rememberIsCompact()
        Box(Modifier.fillMaxSize().pageBackground(), contentAlignment = Alignment.Center) {
            if (upright) Column(
                Modifier.verticalScroll(rememberScrollState()).padding(NuvioTheme.spacing.xl),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xl)
            ) {
                Code(state, onClose, done, Modifier.fillMaxWidth())
                Sample(Modifier.fillMaxWidth())
            } else Row(
                Modifier.padding(horizontal = NuvioTheme.spacing.xxxl, vertical = NuvioTheme.spacing.xl),
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xxxl),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Code(state, onClose, done, Modifier.weight(1f))
                Sample(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Code(state: ThemeUpload, onClose: () -> Unit, done: FocusRequester, modifier: Modifier) =
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)) {
        Text(
            state.problem ?: stringResource(R.string.my_themes_scan),
            style = MaterialTheme.typography.bodyLarge, color = NuvioTheme.colors.TextPrimary, textAlign = TextAlign.Center
        )
        if (state.code != null) Image(state.code.asImageBitmap(), stringResource(R.string.cd_qr_code), Modifier.size(200.dp))
        if (state.address != null) Text(state.address, style = MaterialTheme.typography.bodyLarge, color = NuvioTheme.colors.TextSecondary)
        // Its place is kept, so nothing moves when the first theme arrives.
        Text(
            state.added?.let { stringResource(R.string.my_themes_added, it.theme.name) }.orEmpty(),
            style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextPrimary, textAlign = TextAlign.Center, minLines = 2, maxLines = 2
        )
        Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
            // A phone or tablet can't scan its own screen: the page opens in the app.
            if (state.address != null && rememberIsPhoneDevice()) {
                var making by rememberSaveable { mutableStateOf(false) }
                NuvioActionButton(stringResource(R.string.layout_open), { making = true }, primary = true)
                if (making) MobileThemeMaker("http://127.0.0.1:${state.address.substringAfterLast(':')}", onClose = { making = false })
            } else if (state.address != null) OpenLinkButton(state.address)
            NuvioActionButton(stringResource(R.string.collections_editor_done), onClose, Modifier.focusRequester(done))
        }
    }

/** Drawn only: the parts that show a theme best. */
@Composable
private fun Sample(modifier: Modifier) = Column(
    modifier.clearAndSetSemantics { }.skinPanel(RoundedCornerShape(NuvioTheme.skin.parts.dialogCorner)).padding(NuvioTheme.skin.parts.panelRoom),
    verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)
) {
    val tile = NuvioComponents.tokens.posterCard
    Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        NuvioButtonLook(stringResource(R.string.my_themes_web_buttons), false)
        NuvioButtonLook(stringResource(R.string.my_themes_web_buttons), true)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)) {
        for (lit in listOf(false, true)) Box(
            Modifier.weight(1f).height(tile.width * 0.75f)
                .nuvioTileLook(lit, RoundedCornerShape(tile.cornerRadius), NuvioTheme.colors.BackgroundCard)
        ) {
            Text(stringResource(R.string.my_themes_web_card), Modifier.padding(NuvioTheme.spacing.md), color = NuvioTheme.colors.TextPrimary, style = MaterialTheme.typography.bodyMedium)
        }
    }
    for (lit in listOf(false, true)) Column(
        Modifier.fillMaxWidth().nuvioRowLook(lit, rest = NuvioTheme.colors.BackgroundCard).padding(NuvioTheme.spacing.md)
    ) {
        Text(stringResource(R.string.my_themes_web_rows), color = NuvioTheme.colors.TextPrimary, style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.my_themes_web_quiet), color = NuvioTheme.colors.TextSecondary, style = MaterialTheme.typography.bodySmall)
    }
}

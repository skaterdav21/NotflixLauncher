package com.nuvio.tv.youtube

import com.nuvio.tv.ui.components.openLinkLabel
import com.nuvio.tv.ui.components.openLink
import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.tv.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.core.qr.QrCodeGenerator
import com.nuvio.tv.ui.util.spokenHeading

@Composable
internal fun SignInPanel(account: YouTubeAccountState, onReturn: () -> Unit, onCancel: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val qr = remember(account.activateLink) {
        account.activateLink?.let { link ->
            runCatching { QrCodeGenerator.generate(link, 480, margin = 1).asImageBitmap() }.getOrNull()
        }
    }
    if (com.nuvio.tv.mobile.rememberIsMobileView() || com.nuvio.tv.mobile.rememberIsPhoneDevice()) { // YouTube's page opens by itself on a phone, no QR
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            com.nuvio.tv.mobile.MobileSignIn(stringResource(R.string.nutube_sign_in_title), "YouTube", account.activateLink, account.code.orEmpty(), onReturn, onCancel)
        }
        return
    }
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Row(horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically) {
            qr?.let {
                Image(it, contentDescription = stringResource(R.string.nutube_qr_sign_in), modifier = Modifier.size(260.dp).clip(RoundedCornerShape(NuvioTheme.radii.md)))
            }
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(R.string.nutube_sign_in_title), style = androidx.tv.material3.MaterialTheme.typography.headlineSmall, color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextPrimary, modifier = Modifier.spokenHeading())
                Text(
                    if (qr != null) stringResource(R.string.nutube_scan_code_hint, account.url)
                    else stringResource(R.string.nutube_phone_code_hint, account.url),
                    style = androidx.tv.material3.MaterialTheme.typography.bodyLarge,
                    color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextSecondary
                )
                Text(account.code.orEmpty(), style = androidx.tv.material3.MaterialTheme.typography.displaySmall, color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextPrimary)
                Text(stringResource(R.string.nutube_waiting_approval), style = androidx.tv.material3.MaterialTheme.typography.bodyMedium, color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
                    TabChip(stringResource(R.string.action_cancel), selected = false, onClick = onCancel)
                    account.activateLink?.let { link -> TabChip(openLinkLabel(account.url), selected = false, onClick = { context.openLink(link, account.code) }) }
                }
            }
        }
    }
}

/**
 * Search suggestions (or, before you type, your recent searches) as a row of tags under the search box, as SmartTube
 * shows them; the page stays visible below. Up goes back to the box, Down to the page.
 */
@Composable
internal fun SuggestionRow(
    items: List<String>,
    recent: Boolean,
    first: FocusRequester,
    upFocusRequester: FocusRequester?,
    downFocusRequester: FocusRequester?,
    onPick: (String) -> Unit,
    onClearHistory: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.padding(top = HEADER_GAP - HEADER_LINE_SLACK), verticalArrangement = Arrangement.spacedBy(HEADER_GAP)) {
        Text(
            if (recent) stringResource(R.string.nutube_recent_searches) else stringResource(R.string.nutube_suggestions),
            style = androidx.tv.material3.MaterialTheme.typography.labelMedium,
            color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextSecondary,
            modifier = Modifier.padding(start = CARD_EDGE)
        )
        androidx.compose.foundation.lazy.LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = CARD_EDGE),
            horizontalArrangement = Arrangement.spacedBy(com.nuvio.tv.ui.theme.NuvioTheme.spacing.md)
        ) {
            itemsIndexed(items) { i, text ->
                TabChip(
                    text,
                    selected = false,
                    focusRequester = if (i == 0) first else null,
                    upFocusRequester = upFocusRequester,
                    downFocusRequester = downFocusRequester,
                    lift = false,
                    second = true
                ) { onPick(text) }
            }
            if (recent) item {
                TabChip(
                    stringResource(R.string.nutube_clear_search_history),
                    selected = false,
                    upFocusRequester = upFocusRequester,
                    downFocusRequester = downFocusRequester,
                    lift = false,
                    second = true,
                    onClick = onClearHistory
                )
            }
        }
    }
}

@Composable
internal fun Message(
    title: String,
    detail: String?,
    action: String?,
    upFocusRequester: FocusRequester? = null,
    onAction: () -> Unit
) {
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = androidx.tv.material3.MaterialTheme.typography.headlineSmall, color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextPrimary, textAlign = TextAlign.Center, modifier = Modifier.spokenHeading())
            detail?.let { Text(it, style = androidx.tv.material3.MaterialTheme.typography.bodyLarge, color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextSecondary, textAlign = TextAlign.Center) }
            if (action != null) TabChip(action, selected = true, upFocusRequester = upFocusRequester, onClick = onAction)
        }
    }
}

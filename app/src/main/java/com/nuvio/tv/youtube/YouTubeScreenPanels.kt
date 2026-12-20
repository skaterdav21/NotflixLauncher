package com.nuvio.tv.youtube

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
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.sp
import com.nuvio.tv.R
import com.nuvio.tv.core.qr.QrCodeGenerator

@Composable
internal fun SignInPanel(account: YouTubeAccountState, onCancel: () -> Unit) {
    val qr = remember(account.activateLink) {
        account.activateLink?.let { link ->
            runCatching { QrCodeGenerator.generate(link, 480, margin = 1).asImageBitmap() }.getOrNull()
        }
    }
    if (com.nuvio.tv.mobile.rememberIsMobileView()) { // Code boxes and a tappable link on a phone, no QR
        Box(Modifier.fillMaxSize(), Alignment.Center) {
            com.nuvio.tv.mobile.MobileSignIn(stringResource(R.string.onetube_sign_in_title), stringResource(R.string.onetube_phone_code_hint, account.url), account.url, account.activateLink, account.code.orEmpty(), stringResource(R.string.onetube_waiting_approval), stringResource(R.string.action_cancel), onCancel)
        }
        return
    }
    Box(Modifier.fillMaxSize(), Alignment.Center) {
        Row(horizontalArrangement = Arrangement.spacedBy(48.dp), verticalAlignment = Alignment.CenterVertically) {
            qr?.let {
                Image(it, contentDescription = stringResource(R.string.onetube_qr_sign_in), modifier = Modifier.size(260.dp).clip(RoundedCornerShape(12.dp)))
            }
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(stringResource(R.string.onetube_sign_in_title), style = androidx.tv.material3.MaterialTheme.typography.headlineSmall, color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextPrimary)
                Text(
                    if (qr != null) stringResource(R.string.onetube_scan_code_hint, account.url)
                    else stringResource(R.string.onetube_phone_code_hint, account.url),
                    style = androidx.tv.material3.MaterialTheme.typography.bodyLarge,
                    color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextSecondary
                )
                Text(account.code.orEmpty(), style = androidx.tv.material3.MaterialTheme.typography.displaySmall, color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextPrimary)
                Text(stringResource(R.string.onetube_waiting_approval), style = androidx.tv.material3.MaterialTheme.typography.bodyMedium, color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextSecondary)
                TabChip(stringResource(R.string.action_cancel), selected = false, onClick = onCancel)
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
    Column(modifier.padding(start = CARD_EDGE - CHIP_FOCUS_GAP, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            if (recent) stringResource(R.string.onetube_recent_searches) else stringResource(R.string.onetube_suggestions),
            style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
            color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextSecondary,
            modifier = Modifier.padding(start = CHIP_FOCUS_GAP)
        )
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(items) { i, text ->
                TabChip(
                    text,
                    selected = false,
                    focusRequester = if (i == 0) first else null,
                    upFocusRequester = upFocusRequester,
                    downFocusRequester = downFocusRequester
                ) { onPick(text) }
            }
            if (recent) item {
                TabChip(
                    stringResource(R.string.onetube_clear_search_history),
                    selected = false,
                    upFocusRequester = upFocusRequester,
                    downFocusRequester = downFocusRequester,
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
            Text(title, style = androidx.tv.material3.MaterialTheme.typography.headlineSmall, color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextPrimary, textAlign = TextAlign.Center)
            detail?.let { Text(it, style = androidx.tv.material3.MaterialTheme.typography.bodyLarge, color = com.nuvio.tv.ui.theme.NuvioTheme.colors.TextSecondary, textAlign = TextAlign.Center) }
            if (action != null) TabChip(action, selected = true, upFocusRequester = upFocusRequester, onClick = onAction)
        }
    }
}

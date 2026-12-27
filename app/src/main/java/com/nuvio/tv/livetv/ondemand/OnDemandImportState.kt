package com.nuvio.tv.livetv.ondemand

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nuvio.tv.R
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.LiveType
import com.nuvio.tv.livetv.ui.MenuItem
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.theme.NuvioTheme

/** The import says why On Demand is empty: it's still running, or it failed. */
internal fun OnDemandStatus.explains(): Boolean = loading || !message.isNullOrBlank()

/** On Demand with nothing in it yet because of the import: how far it is, or what went wrong and Retry. */
@Composable
internal fun OnDemandImportState(status: OnDemandStatus, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (status.loading) LoadingIndicator()
        status.message?.let {
            LiveText(it, size = LiveType.Title, color = NuvioTheme.colors.TextSecondary, maxLines = 6, align = TextAlign.Center)
        }
        if (!status.loading) MenuItem(stringResource(R.string.action_retry), Modifier.width(220.dp), onClick = onRetry)
    }
}

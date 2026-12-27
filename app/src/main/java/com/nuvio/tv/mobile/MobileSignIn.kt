package com.nuvio.tv.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading

/**
 * Phone sign-in with a code (nuTube and Music): [link] opens by itself with the [code] copied ([SignInPage]), and this
 * page waits under it. [onReturn] looks at once whether the sign-in was approved, when someone comes back by hand.
 */
@Composable
internal fun MobileSignIn(title: String, site: String, link: String?, code: String, onReturn: () -> Unit, onCancel: () -> Unit) {
    val context = LocalContext.current
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val open = { if (link != null) SignInPage.open(context, link, code) }
    LaunchedEffect(link) {
        if (link != null && opened != code) {
            opened = code
            open()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (opened != null) { // Not when the page is first shown
            SignInPage.returned(context)
            onReturn()
        }
    }
    DisposableEffect(Unit) { onDispose { SignInPage.returned(context) } }
    Column(
        Modifier.widthIn(max = 420.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            title, Modifier.spokenHeading(), style = MaterialTheme.typography.headlineSmall,
            color = NuvioTheme.colors.TextPrimary, textAlign = TextAlign.Center
        )
        Text(
            stringResource(R.string.nutube_phone_code_copied, site), style = MaterialTheme.typography.bodyLarge,
            color = NuvioTheme.colors.TextSecondary, textAlign = TextAlign.Center
        )
        Box(
            Modifier.fillMaxWidth().background(NuvioTheme.colors.BackgroundCard, NuvioTheme.shapes.button)
                .border(1.dp, NuvioTheme.colors.Border, NuvioTheme.shapes.button).padding(16.dp),
            contentAlignment = Alignment.Center
        ) { Text(code, style = MaterialTheme.typography.headlineMedium, color = NuvioTheme.colors.TextPrimary, textAlign = TextAlign.Center) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            LoadingIndicator(Modifier.size(20.dp))
            Text(stringResource(R.string.nutube_waiting_approval), style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
        }
        WideTouchButton(stringResource(R.string.button_mapper_open_page, site), primary = true, onClick = open)
        WideTouchButton(stringResource(R.string.action_cancel), onClick = onCancel)
    }
}

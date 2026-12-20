@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.setup

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.launcher.DebuggingStatus
import com.nuvio.tv.core.launcher.TvFamily
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.tryRequestFocus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The TV's developer switches, as the pre-flight checklist reads them. */
private data class Switches(val devOptions: Boolean, val debugging: Boolean)

/** Same reading as the phone page's status (PhonePairingSession), so both agree on what is done. */
private fun readSwitches(context: Context): Switches {
    val debugging = if (DebuggingStatus.usesWirelessDebugging(context)) {
        DebuggingStatus.wirelessDebuggingOn(context) || DebuggingStatus.networkDebuggingOpen()
    } else {
        DebuggingStatus.networkDebuggingOpen()
    }
    return Switches(DebuggingStatus.developerOptionsOn(context) || debugging, debugging)
}

/**
 * Pre-flight checklist on the setup's first screen: walks a new user through turning on Developer options, then this
 * TV's debugging switch, one page each, with a button to the right Settings screen. Each page moves on by itself
 * once its switch is on (checked every second), then the last page sends them back to the QR code.
 */
@Composable
internal fun PreflightChecklist(onClose: () -> Unit) {
    val context = LocalContext.current
    val family = remember { DebuggingStatus.family(context) }
    val switches by produceState(Switches(false, false)) {
        while (true) {
            value = withContext(Dispatchers.IO) { readSwitches(context) }
            delay(1_000)
        }
    }
    // 0: Developer options, 1: debugging, 2: ready. Never goes back by itself, so a slow reading can't bounce the page.
    var page by remember { mutableIntStateOf(0) }
    // Moves on by itself only when a switch turns on while its page is open, so Back to a done page stays there.
    val onArrival = remember(page) { switches }
    LaunchedEffect(switches) {
        if (page == 0 && switches.devOptions && !onArrival.devOptions) page = 1
        if (page == 1 && switches.debugging && !onArrival.debugging) page = 2
    }
    val back: () -> Unit = { if (page > 0) page-- else onClose() }
    BackHandler { back() }

    val primary = remember(page) { FocusRequester() }
    LaunchedEffect(page) { delay(150); repeat(8) { if (primary.tryRequestFocus()) return@LaunchedEffect; delay(150) } }

    val place = stringResource(
        when (family) {
            TvFamily.FIRE_TV -> R.string.preflight_place_fire
            TvFamily.GOOGLE_TV -> R.string.preflight_place_google
            TvFamily.SHIELD, TvFamily.ANDROID_TV -> R.string.preflight_place_android
        }
    )
    val buildItem = stringResource(
        when (family) {
            TvFamily.FIRE_TV -> R.string.preflight_build_fire
            TvFamily.GOOGLE_TV -> R.string.preflight_build_google
            TvFamily.SHIELD, TvFamily.ANDROID_TV -> R.string.preflight_build_android
        }
    )
    val debugName = stringResource(
        when {
            DebuggingStatus.usesWirelessDebugging(context) -> R.string.preflight_debug_wireless
            family == TvFamily.FIRE_TV -> R.string.preflight_debug_adb
            else -> R.string.preflight_debug_network
        }
    )

    TwoPaneLayout(
        left = {
            Text(stringResource(R.string.preflight_title), style = MaterialTheme.typography.displaySmall, color = NuvioTheme.colors.TextPrimary)
            Spacer(Modifier.height(24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PreflightRow(stringResource(R.string.preflight_item_dev), switches.devOptions, page == 0)
                PreflightRow(debugName, switches.debugging, page == 1)
            }
        },
        right = {
            when (page) {
                0 -> PreflightPage(
                    step = 1,
                    title = stringResource(R.string.preflight_dev_title),
                    body = stringResource(R.string.preflight_dev_body, place, buildItem),
                    button = stringResource(R.string.preflight_open_about),
                    focus = primary,
                    onOpen = { openAbout(context, family) },
                    onNext = { page = 1 },
                    onBack = back
                )
                1 -> PreflightPage(
                    step = 2,
                    title = stringResource(R.string.preflight_debug_title, debugName),
                    body = stringResource(R.string.preflight_debug_body, place, debugName) +
                        if (family == TvFamily.FIRE_TV) "\n\n" + stringResource(R.string.preflight_debug_fire_note) else "",
                    button = stringResource(R.string.preflight_open_developer),
                    focus = primary,
                    onOpen = { openDeveloperOptions(context, family) },
                    onNext = { page = 2 },
                    onBack = back
                )
                else -> {
                    val ready = switches.devOptions && switches.debugging
                    Text(
                        stringResource(if (ready) R.string.preflight_ready_title else R.string.preflight_not_ready_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = NuvioTheme.colors.TextPrimary
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(if (family == TvFamily.FIRE_TV) R.string.preflight_ready_body_fire else R.string.preflight_ready_body),
                        style = MaterialTheme.typography.bodyLarge,
                        color = NuvioTheme.colors.TextSecondary
                    )
                    Spacer(Modifier.height(28.dp))
                    Button(onClick = onClose, modifier = Modifier.fillMaxWidth().focusRequester(primary)) {
                        Text(stringResource(R.string.preflight_back_to_code))
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = { page = 0 }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.preflight_start_over))
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = back, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.setup_back))
                    }
                }
            }
        }
    )
}

@Composable
private fun PreflightPage(
    step: Int,
    title: String,
    body: String,
    button: String,
    focus: FocusRequester,
    onOpen: () -> Unit,
    onNext: () -> Unit,
    onBack: () -> Unit
) {
    Text(stringResource(R.string.setup_flow_step_of, step, 2), style = MaterialTheme.typography.labelLarge, color = NuvioTheme.colors.TextSecondary)
    Spacer(Modifier.height(8.dp))
    Text(title, style = MaterialTheme.typography.headlineMedium, color = NuvioTheme.colors.TextPrimary)
    Spacer(Modifier.height(12.dp))
    Text(body, style = MaterialTheme.typography.bodyLarge, color = NuvioTheme.colors.TextSecondary)
    Spacer(Modifier.height(24.dp))
    Button(onClick = onOpen, modifier = Modifier.fillMaxWidth().focusRequester(focus)) { Text(button) }
    Spacer(Modifier.height(10.dp))
    OutlinedButton(onClick = onNext, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.preflight_already_on)) }
    Spacer(Modifier.height(10.dp))
    OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.setup_back)) }
    Spacer(Modifier.height(16.dp))
    Text(stringResource(R.string.preflight_auto_hint), style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary)
}

@Composable
private fun PreflightRow(label: String, done: Boolean, current: Boolean) {
    val color = if (done || current) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (done) "✓" else if (current) "●" else "○",
            style = MaterialTheme.typography.titleMedium,
            color = if (done) NuvioTheme.colors.Success else color,
            modifier = Modifier.width(32.dp)
        )
        Text(label, style = MaterialTheme.typography.titleMedium, color = color)
    }
}

/** The page with the "press OK 7 times" item. Fire TV: My Fire TV (About is one row in). */
private fun openAbout(context: Context, family: TvFamily) {
    val tries = if (family == TvFamily.FIRE_TV) {
        listOf(Intent("com.amazon.device.settings.action.DEVICE"), Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
    } else {
        listOf(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
    }
    openFirst(context, tries + Intent(Settings.ACTION_SETTINGS))
}

private fun openDeveloperOptions(context: Context, family: TvFamily) {
    val tries = buildList {
        add(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
        if (family == TvFamily.FIRE_TV) add(Intent("com.amazon.device.settings.action.DEVICE"))
        add(Intent(Settings.ACTION_SETTINGS))
    }
    openFirst(context, tries)
}

private fun openFirst(context: Context, intents: List<Intent>) {
    intents.firstOrNull { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess }
}

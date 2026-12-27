@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.setup

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Check
import androidx.tv.material3.ButtonDefaults
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.launcher.DebuggingStatus
import com.nuvio.tv.core.launcher.PhonePairingSession
import com.nuvio.tv.core.launcher.TvFamily
import com.nuvio.tv.ui.components.LoadingIndicator
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private enum class CheckMark { WAITING, CHECKING, ON, OFF }

/** Which row the checklist has got to; each one gets a moment on screen, so its result can be seen arriving. */
private const val CHECK_DEV = 0
private const val CHECK_DEBUGGING = 1
private const val CHECK_PAIRING = 2
private const val READY = 3

private const val CHECK_MS = 900L
private const val READY_MS = 2_200L
private const val READY_FADE_MS = 180

/**
 * "Check TV Settings" over the setup's first screen, when debugging being off stops the phone or from the "?": looks at Developer options and this TV's debugging switch by
 * itself, one after the other. One that is on gets a check; one that is off says how to switch it on, with a button to
 * the right Settings screen, and is looked at again every second, so coming back from Settings carries on without a
 * press. While the phone waits for a pairing code, that shows as a third line. With everything on it says so and closes.
 */
@Composable
internal fun PreflightChecklist(session: PhonePairingSession, onClose: () -> Unit) {
    val context = LocalContext.current
    val family = remember { DebuggingStatus.family(context) }
    val switches by produceState<PhonePairingSession.Switches?>(null) {
        while (true) {
            value = withContext(Dispatchers.IO) { session.readSwitches() }
            delay(1_000)
        }
    }
    val phoneSeen by session.phoneSeen.collectAsStateWithLifecycle()
    val setup by session.state.collectAsStateWithLifecycle()
    // Latched, so the line stays (and gets its check) once the code has been typed.
    var askedForCode by remember { mutableStateOf(false) }
    val needsCode = setup is PhonePairingSession.State.NeedsCode
    LaunchedEffect(needsCode) { if (needsCode) askedForCode = true }

    var at by remember { mutableIntStateOf(CHECK_DEV) }
    val passed = when (at) {
        CHECK_DEV -> switches?.devOptions
        CHECK_DEBUGGING -> switches?.debugging
        CHECK_PAIRING -> !needsCode
        else -> null
    }
    // The first look at each row takes a moment, for the loader; after that a switch that is off shows how to turn it on.
    var looked by remember(at) { mutableStateOf(false) }
    LaunchedEffect(at, passed) {
        if (passed == null) return@LaunchedEffect
        if (!looked) { delay(CHECK_MS); looked = true }
        if (passed) { delay(CHECK_MS); at++ }
    }
    LaunchedEffect(at) { if (at == READY) { delay(READY_MS); onClose() } }

    fun mark(row: Int): CheckMark = when {
        row < at -> CheckMark.ON
        row > at -> CheckMark.WAITING
        !looked || passed == null -> CheckMark.CHECKING
        else -> if (passed) CheckMark.ON else CheckMark.OFF
    }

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

    val focus = remember { FocusRequester() }
    val rowOff = at < READY && mark(at) == CheckMark.OFF
    // The Settings button takes the focus as it appears; until then it is on Close.
    LaunchedEffect(at == READY, rowOff, at) { if (at < READY) focus.requestFocusAfterFrames() }

    val finished by animateFloatAsState(if (at == READY) 1f else 0f, tween(READY_FADE_MS), label = "preflightReady") // theme-check: ok: animation label
    NuvioDialog(onDismiss = onClose, title = stringResource(R.string.setup_check_tv), width = 560.dp, containerBrush = PROMO_PANEL, containerBorderColor = PROMO_EDGE) {
        // The checklist keeps its place while "ready" fades in over it, so the window never changes size.
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            Column(
                Modifier.fillMaxWidth().graphicsLayer { alpha = 1f - finished; clip = false }
                    .then(if (at == READY) Modifier.clearAndSetSemantics {} else Modifier),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
            ) {
                PreflightRow(
                    mark(CHECK_DEV), stringResource(R.string.preflight_item_dev),
                    body = stringResource(R.string.preflight_dev_body, place, buildItem),
                    button = stringResource(R.string.preflight_open_about), focus = focus,
                    onOpen = { openAbout(context, family) }
                )
                PreflightRow(
                    mark(CHECK_DEBUGGING), debugName,
                    body = stringResource(R.string.preflight_debug_body, place, debugName) +
                        if (family == TvFamily.FIRE_TV) " " + stringResource(R.string.preflight_debug_fire_note) else "",
                    button = stringResource(R.string.preflight_open_developer), focus = focus,
                    onOpen = { openDeveloperOptions(context, family) }
                )
                if (askedForCode) {
                    PreflightRow(
                        mark(CHECK_PAIRING), stringResource(R.string.preflight_item_pairing),
                        body = stringResource(R.string.preflight_pairing_body, place),
                        button = stringResource(R.string.preflight_open_developer), focus = focus,
                        onOpen = { openDeveloperOptions(context, family) }
                    )
                }
                Button(
                    onClick = onClose,
                    modifier = Modifier.align(Alignment.End).then(if (rowOff) Modifier else Modifier.focusRequester(focus)),
                    scale = ButtonDefaults.scale(focusedScale = 1.04f)
                ) {
                    Text(stringResource(R.string.self_setup_close))
                }
            }
            if (at == READY) Row(
                Modifier.fillMaxWidth().graphicsLayer { alpha = finished },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.lg)
            ) {
                AllSetCheck(64.dp)
                Column(verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xs)) {
                    Text(stringResource(R.string.preflight_ready_title), style = MaterialTheme.typography.headlineMedium, color = NuvioTheme.colors.TextPrimary)
                    Text(
                        stringResource(
                            when {
                                askedForCode -> R.string.preflight_ready_body_paired
                                family == TvFamily.FIRE_TV -> if (phoneSeen) R.string.preflight_debug_fire_note else R.string.preflight_ready_body_fire
                                phoneSeen -> R.string.preflight_ready_body_paired
                                else -> R.string.preflight_ready_body
                            }
                        ),
                        style = MaterialTheme.typography.bodyLarge,
                        color = NuvioTheme.colors.TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun PreflightRow(mark: CheckMark, name: String, body: String, button: String, focus: FocusRequester, onOpen: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md)) {
        AnimatedContent(
            targetState = mark,
            transitionSpec = { (fadeIn() + scaleIn(initialScale = .5f)) togetherWith fadeOut() },
            modifier = Modifier.size(MARK)
        ) {
            when (it) {
                CheckMark.WAITING -> Spacer(Modifier.size(MARK))
                CheckMark.CHECKING -> LoadingIndicator(Modifier.size(MARK))
                CheckMark.ON -> Icon(Icons.Default.Check, contentDescription = null, tint = NuvioTheme.colors.Success, modifier = Modifier.size(MARK))
                CheckMark.OFF -> Icon(Icons.Default.Warning, contentDescription = null, tint = NuvioTheme.colors.Warning, modifier = Modifier.size(MARK))
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.sm)) {
            Text(
                when (mark) {
                    CheckMark.WAITING -> name
                    CheckMark.CHECKING -> stringResource(R.string.preflight_checking, name)
                    CheckMark.ON -> stringResource(R.string.preflight_is_on, name)
                    CheckMark.OFF -> stringResource(R.string.preflight_is_off, name)
                },
                style = MaterialTheme.typography.titleMedium,
                color = if (mark == CheckMark.WAITING) NuvioTheme.colors.TextSecondary else NuvioTheme.colors.TextPrimary,
                modifier = Modifier.padding(top = NuvioTheme.spacing.xxs)
            )
            if (mark == CheckMark.OFF) {
                Text(body, style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.TextSecondary)
                Button(onClick = onOpen, modifier = Modifier.focusRequester(focus), scale = ButtonDefaults.scale(focusedScale = 1.04f)) { Text(button) }
            }
        }
    }
}

private val MARK = 28.dp

/** The phone setup page's "You're all set" mark (LauncherSetupPage.kt): a white check on its violet to blue circle. */
@Composable
internal fun AllSetCheck(size: Dp) {
    Box(
        Modifier.size(size).background(Brush.linearGradient(ALL_SET_COLORS), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(size * 0.6f)) // theme-check: ok: the phone page's own colours
    }
}

internal val ALL_SET_COLORS = listOf(Color(0xFF7A3FF0), Color(0xFF3FD1E8)) // theme-check: ok: the phone page's own colours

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

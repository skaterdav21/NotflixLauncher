package com.nuvio.tv.ui.screens.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.core.media.SleepTimer
import com.nuvio.tv.core.media.rememberSleepTimerMinutesLeft
import com.nuvio.tv.ui.components.NuvioMenuDialog
import com.nuvio.tv.ui.components.NuvioMenuRow
import com.nuvio.tv.ui.util.tryRequestFocus

/** What the Sleep Timer tile shows under its name: the time left, or Off. */
@Composable
internal fun sleepTimerTileValue(): String =
    rememberSleepTimerMinutesLeft()?.let { stringResource(R.string.sleep_timer_left, it) } ?: stringResource(R.string.music_mx_off)

/** The Sleep Timer tile's menu: how long until everything pauses. Opens on what it's set to. */
@Composable
internal fun GearSleepTimerMenu(onDismiss: () -> Unit, onHome: () -> Unit) {
    val context = LocalContext.current
    val current = SleepTimer.running(context).collectAsState().value?.minutes
    val opened = remember { current }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.tryRequestFocus() }
    NuvioMenuDialog(
        title = stringResource(R.string.music_settings_sleep_timer),
        subtitle = stringResource(R.string.sleep_timer_desc),
        onDismiss = onDismiss,
        onHome = onHome,
        suppressFirstKeyUp = false
    ) {
        (listOf(null) + SleepTimer.OPTIONS).forEach { minutes ->
            NuvioMenuRow(
                minutes?.let { stringResource(R.string.sleep_timer_minutes, it) } ?: stringResource(R.string.music_mx_off),
                onClick = { SleepTimer.set(context, minutes); onDismiss() },
                modifier = if (minutes == opened) Modifier.focusRequester(first) else Modifier,
                value = if (minutes == current) "\u2713" else null
            )
        }
    }
}

package com.nuvio.tv.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/**
 * Signed out, nuTube's tabs showed "Sign in to see …" in the middle with a button the remote didn't land on, and the
 * sign-in card (code and QR) only came after finding "Sign in" in the header's far corner. When [needed] (the page
 * would show that message), sign-in starts by itself so the card shows straight away. Once per visit: after Cancel the
 * message and its button stay. Until the code arrives the page keeps its spinner. Called by nuTube's screen.
 */
@Composable
fun NuTubeAutoSignIn(needed: Boolean, code: String?, failed: Boolean, start: () -> Unit) {
    var started by remember { mutableStateOf(false) }
    var sawCode by remember { mutableStateOf(false) }
    if (code != null) sawCode = true
    // No code and no error either: stop the spinner, so the page's message and its Sign in button show.
    var gaveUp by remember { mutableStateOf(false) }
    LaunchedEffect(started) {
        if (started) {
            delay(CODE_WAIT_MS)
            gaveUp = true
        }
    }
    // From the moment the message would show until the code arrives, the page keeps its spinner instead (no flash of
    // the message). After a Cancel, or if sign-in fails, the page shows what it would anyway.
    NuTubeAutoSignInState.covering = (needed && !started) || (started && !sawCode && code == null && !failed && !gaveUp)
    DisposableEffect(Unit) { onDispose { NuTubeAutoSignInState.covering = false } }
    LaunchedEffect(needed) {
        if (needed && !started) {
            started = true
            start()
        }
    }
}

private const val CODE_WAIT_MS = 20_000L

/** Read by nuTube's page: keep its loading spinner while the automatic sign-in is getting its code. */
object NuTubeAutoSignInState {
    var covering by mutableStateOf(false)
}

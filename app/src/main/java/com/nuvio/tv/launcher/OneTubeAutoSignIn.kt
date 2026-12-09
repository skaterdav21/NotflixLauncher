package com.nuvio.tv.launcher

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/**
 * Signed out, OneTube's tabs showed "Sign in to see …" in the middle with a button the remote didn't land on, and the
 * sign-in card (code and QR) only came after finding "Sign in" in the header's far corner. When [needed] (the page
 * would show that message), sign-in starts by itself so the card shows straight away. Once per visit: after Cancel the
 * message and its button stay. Until the code arrives the page keeps its spinner. Called by OneTube's screen.
 */
@Composable
fun OneTubeAutoSignIn(needed: Boolean, code: String?, failed: Boolean, start: () -> Unit) {
    var started by remember { mutableStateOf(false) }
    var sawCode by remember { mutableStateOf(false) }
    if (code != null) sawCode = true
    // From the moment the message would show until the code arrives, the page keeps its spinner instead (no flash of
    // the message). After a Cancel, or if sign-in fails, the page shows what it would anyway.
    OneTubeAutoSignInState.covering = (needed && !started) || (started && !sawCode && code == null && !failed)
    DisposableEffect(Unit) { onDispose { OneTubeAutoSignInState.covering = false } }
    LaunchedEffect(needed) {
        if (needed && !started) {
            started = true
            start()
        }
    }
}

/** Read by OneTube's page: keep its loading spinner while the automatic sign-in is getting its code. */
object OneTubeAutoSignInState {
    var covering by mutableStateOf(false)
}

package com.nuvio.tv.ui.screens.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/**
 * Launcher: true once a card has kept focus for [delayMs]. Collection cards start their animated GIF on focus, and
 * moving along a row started (then cancelled) a download and decode on every card passed. With this, only the card
 * the user stops on plays its GIF.
 */
@Composable
internal fun rememberSettledFocus(isFocused: Boolean, delayMs: Long = 450L): Boolean {
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(isFocused) {
        settled = false
        if (isFocused) {
            delay(delayMs)
            settled = true
        }
    }
    return isFocused && settled
}

/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.mediaextras

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.music.bitchord.data.model.Song
import com.nuvio.tv.R
import com.nuvio.tv.music.InAppMusic
import android.util.Log
import com.nuvio.tv.music.MusicErrorState
import com.nuvio.tv.music.MusicViewModel
import com.nuvio.tv.youtube.YouTubeAccountViewModel
import kotlinx.coroutines.*

/** Navigation owns the UI. The enabled profile owns music playback and downloads. */
@Composable
internal fun FullMusicScreen(session: MusicSession, onOpenVideo: (Song) -> Unit) {
    val app = LocalContext.current.applicationContext
    var failed by remember(session) { mutableStateOf(false) }
    var ready by remember(session) { mutableStateOf(false) }
    var attempt by remember(session) { mutableIntStateOf(0) }
    LaunchedEffect(session, attempt) {
        failed = false
        try {
            InAppMusic.open(app, session.profile)
            ready = true
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            Log.w("Music", "could not open", e)
            failed = true
        }
    }
    // Kept while a music video plays over the page, so Back finds the tab, album or search that was open.
    val pages = viewModel<MusicPages>()
    val owner = remember(session) { pages.ownerFor(session) }
    if (failed) {
        MusicErrorState(stringResource(R.string.media_music_open_failed), onRetry = { attempt++ })
        return
    }
    if (!ready) {
        // Usually too short to notice, so the page's own background; the loader only if it takes a while.
        var slow by remember(session, attempt) { mutableStateOf(false) }
        LaunchedEffect(session, attempt) { delay(SLOW_MS); slow = true }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { if (slow) com.nuvio.tv.ui.components.LoadingIndicator() }
        return
    }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
        val vm = viewModel<MusicViewModel> { MusicViewModel(app) }
        val account = viewModel<YouTubeAccountViewModel> { YouTubeAccountViewModel(app) }
        com.nuvio.tv.music.MusicScreen(vm, account, onOpenVideo)
    }
}

/** The Music page's view models, one profile's at a time, for as long as the page is open or under another one. */
internal class MusicPages : ViewModel() {
    private var session: MusicSession? = null
    private var store = ViewModelStore()

    fun ownerFor(session: MusicSession): ViewModelStoreOwner {
        if (this.session !== session) {
            store.clear()
            store = ViewModelStore()
            this.session = session
        }
        val own = store
        return object : ViewModelStoreOwner { override val viewModelStore = own }
    }

    override fun onCleared() = store.clear()
}

/** Music opening for longer than this shows the loader. */
private const val SLOW_MS = 1_000L

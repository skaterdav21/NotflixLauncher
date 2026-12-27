/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
package com.nuvio.tv.mediaextras

import android.content.Context
import com.nuvio.tv.music.InAppMusic
import com.nuvio.tv.music.MusicRuntime

/** Music as the navigation sees it: whose it is, and pausing or closing it. [InAppMusic] opens it, on first use. */
internal class MusicSession(private val app: Context, val profile: Int) {
    /** This profile's Music, once something has opened it. */
    val online: MusicRuntime?
        get() = MusicRuntime.current?.takeIf { it.profile == profile }

    fun pause() { online?.musicPlayer?.pauseForVideo() }

    fun close() { online?.close(app) }
}

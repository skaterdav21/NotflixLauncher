package com.nuvio.tv.core.util

import android.content.Context
import com.nuvio.tv.ui.components.launcherLogoPng

/**
 * The launcher logo as a PNG for the web-config pages, or null when it can't be drawn.
 * Drawing it takes a moment, so read it off the main thread (the pages' servers do).
 */
fun Context.readAppLogoBytes(): ByteArray? = launcherLogoPng(this, LOGO_WIDTH_PX)

/** Three times its size on the widest page, for sharp phone screens. */
private const val LOGO_WIDTH_PX = 660

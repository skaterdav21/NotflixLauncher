package com.nuvio.tv.music

import android.content.Context
import android.util.Base64
import com.nuvio.tv.core.util.readAppLogoBytes

/** One of Music's pages for a phone, from the assets, with the launcher logo drawn into it. Call off the main thread. */
internal fun musicPhonePage(context: Context, asset: String): String {
    val html = context.assets.open(asset).bufferedReader().use { it.readText() }
    val logo = context.readAppLogoBytes()?.let { "data:image/png;base64," + Base64.encodeToString(it, Base64.NO_WRAP) }
    return html.replace("{{logo}}", logo.orEmpty())
}

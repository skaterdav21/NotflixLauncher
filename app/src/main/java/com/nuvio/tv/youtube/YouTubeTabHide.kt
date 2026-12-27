package com.nuvio.tv.youtube

import android.content.Context
import android.widget.Toast
import com.nuvio.tv.R

/**
 * Holding OK on a tab hides it from the strip, and a toast says where it comes back: Settings › nuTube ›
 * Visible Tabs (the same switch, [YouTubeSettings.setTabVisible]). The last tab showing can't be hidden.
 *
 * Returns the tabs now showing, or null when nothing was hidden.
 */
internal fun hideTabFromStrip(context: Context, tab: YtTab, showing: List<YtTab>): List<YtTab>? {
    if (showing.size <= 1) {
        Toast.makeText(context, R.string.nutube_tab_last_one, Toast.LENGTH_SHORT).show()
        return null
    }
    YouTubeSettings.setTabVisible(context, tab, false)
    // Android's longest toast is about 3.5 s, too short to read the way back: the same one queued twice stays ~7 s.
    val text = context.getString(R.string.nutube_tab_hidden_toast, context.getString(tab.titleRes))
    repeat(2) { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
    return YouTubeSettings.visibleTabs(context)
}

package com.nuvio.tv.youtube

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.flow.update

/**
 * Channels pinned from their page's header (NuTubeChannelPage.kt). They sit in the Pinned line under the tabs,
 * with pinned playlists, so a favourite channel is one press from the top of nuTube. Not the launcher's side menu:
 * that's for the whole TV, and it would fill up with channels. Kept in the order they were pinned.
 */
object NuTubePinnedChannels {
    data class Pin(val id: String, val name: String)

    private const val PREFS = "nutube_pinned_channels"
    private const val KEY = "pins"

    /** Goes up on every change, so the Pinned line and the header's button redraw. */
    var changes by mutableIntStateOf(0)
        private set

    /** After a sync or restore wrote the file. */
    fun reload() { changes++ }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(ctx: Context): List<Pin> =
        prefs(ctx).getString(KEY, null).orEmpty().lines().mapNotNull { line ->
            line.split('\t', limit = 2).takeIf { it.size == 2 && it[0].isNotBlank() }?.let { Pin(it[0], it[1]) }
        }

    fun isPinned(ctx: Context, id: String) = all(ctx).any { it.id == id }

    /** Pins the channel, or takes it off when it's already there; returns whether it's pinned now. */
    fun toggle(ctx: Context, id: String, name: String): Boolean {
        val now = all(ctx)
        val pinned = now.none { it.id == id }
        save(ctx, if (pinned) now + Pin(id, name.replace('\t', ' ').replace('\n', ' ')) else now.filterNot { it.id == id })
        return pinned
    }

    fun unpin(ctx: Context, id: String) = save(ctx, all(ctx).filterNot { it.id == id })

    private fun save(ctx: Context, pins: List<Pin>) {
        prefs(ctx).edit().putString(KEY, pins.joinToString("\n") { "${it.id}\t${it.name}" }).apply()
        changes++
    }
}

/**
 * Home rows you've hidden from a card's menu ("Hide this row"). YouTube names its rows, and the same name is hidden
 * each time Home loads; the ones it makes up for the day ("Winter Nature Views") just stop coming back. They return
 * from Settings › nuTube › Hidden Home Rows.
 */
object NuTubeHiddenRows {
    private const val PREFS = "nutube_hidden_rows"
    private const val KEY = "titles"

    var changes by mutableIntStateOf(0)
        private set

    /** After a sync or restore wrote the file. */
    fun reload() { changes++ }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** As they were named when hidden, for the settings list. */
    fun all(ctx: Context): List<String> =
        (prefs(ctx).getStringSet(KEY, null) ?: emptySet()).sortedBy { it.lowercase() }

    /** The test Home's rows go through: one read per batch of rows. */
    fun matcher(ctx: Context): (String) -> Boolean {
        val hidden = all(ctx).map { it.trim().lowercase() }.toSet()
        return { title -> title.trim().lowercase() in hidden }
    }

    fun hide(ctx: Context, title: String) = save(ctx, all(ctx).toSet() + title.trim())

    fun show(ctx: Context, title: String) = save(ctx, all(ctx).filterNot { it.equals(title, ignoreCase = true) }.toSet())

    private fun save(ctx: Context, titles: Set<String>) {
        prefs(ctx).edit().putStringSet(KEY, titles).apply()
        changes++
    }
}

/** The card menu's Hide this row: the row goes from Home now, and each time Home loads. */
internal fun YouTubeViewModel.menuHideRow() {
    val title = menuRowTitle ?: return
    NuTubeHiddenRows.hide(context, title)
    _state.update { s -> s.copy(rows = s.rows.filterNot { it.title.equals(title, ignoreCase = true) }) }
    closeMenu()
    android.widget.Toast.makeText(context, com.nuvio.tv.R.string.nutube_hide_row_toast, android.widget.Toast.LENGTH_LONG).show()
}

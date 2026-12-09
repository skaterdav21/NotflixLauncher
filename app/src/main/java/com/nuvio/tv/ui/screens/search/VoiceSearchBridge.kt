package com.nuvio.tv.ui.screens.search

import android.app.SearchManager
import android.content.Intent
import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Notflix Launcher: searches that come from outside the search screen.
 *
 * - Google Assistant / Android TV search ("search for Dune on Notflix Launcher"): the
 *   android.intent.action.SEARCH and Google SEARCH_ACTION intents, with the words in "query".
 * - Nuvio Remote and any ADB tool:
 *   `am start -n <package>/com.nuvio.tv.MainActivity -a android.intent.action.SEARCH --es query "dune"`,
 *   or `--ez voice true` (no query) to open Search with the TV's microphone listening.
 * - The Search / voice key on the remote while the app is open: opens Search and listens.
 *
 * MainActivity opens the Search page when [openSearch] is set; the search screen then takes the
 * query (and runs it) or starts listening, once.
 */
object VoiceSearchBridge {
    private const val GMS_SEARCH_ACTION = "com.google.android.gms.actions.SEARCH_ACTION"

    /** Set when Search should open; MainActivity navigates and clears it. */
    val openSearch = MutableStateFlow(false)

    /** Words to search for, waiting for the search screen. */
    val query = MutableStateFlow<String?>(null)

    /** The search screen should start the microphone. */
    val listen = MutableStateFlow(false)

    /** Reads a search intent. Returns true when it was one (Search will open). */
    fun capture(intent: Intent?): Boolean {
        intent ?: return false
        val isSearchAction = intent.action == Intent.ACTION_SEARCH || intent.action == GMS_SEARCH_ACTION
        val words = (intent.getStringExtra(SearchManager.QUERY) ?: intent.getStringExtra("search"))
            ?.trim()?.takeIf { it.isNotEmpty() }
        val voice = intent.getBooleanExtra("voice", false)
        if (!isSearchAction && words == null && !voice) return false
        if (words != null) query.value = words else if (voice || isSearchAction) listen.value = true
        openSearch.value = true
        return true
    }

    /** The remote's Search or voice key: open Search with the microphone on. */
    fun onKey(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code != KeyEvent.KEYCODE_SEARCH && code != KeyEvent.KEYCODE_VOICE_ASSIST) return false
        if (event.action == KeyEvent.ACTION_UP && event.repeatCount == 0) {
            listen.value = true
            openSearch.value = true
        }
        return true
    }

    fun consumeQuery(): String? = query.value.also { query.value = null }

    fun consumeListen(): Boolean = listen.value.also { listen.value = false }
}

package com.nuvio.tv.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nuvio.tv.LocalRootContentInset
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.livetv.calendar.CalendarEntryPoint
import com.nuvio.tv.livetv.calendar.SideMenuPages
import com.nuvio.tv.music.MusicPlayer
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Small fixes for Nuvio One code the launcher depends on, each reached by a one-line hook (LAUNCHER_TOUCHPOINTS.md)
 * until Nuvio One fixes it.
 */

/** Curio is switched on in Menu & Features. Its Rate buttons elsewhere follow the switch. */
@Composable
fun rememberCurioOn(): Boolean {
    val context = LocalContext.current
    val hidden = remember(context) {
        EntryPointAccessors.fromApplication(context.applicationContext, CalendarEntryPoint::class.java)
            .liveTvPreferences().settings.map { SideMenuPages.CURIO !in SideMenuPages.hidden(it.sideMenuHidden) }
            .distinctUntilChanged()
    }
    return hidden.collectAsState(initial = true).value
}

/**
 * Curio beside the side menu, as Home has it. Curio paints its own purple ground, so a little room in the menu's own
 * color, then a fade into Curio, instead of its purple meeting the menu's edge in a hard line.
 */
@Composable
fun CurioMenuRoom(content: @Composable () -> Unit) {
    val inset = LocalRootContentInset.current
    if (inset == 0.dp) return content()
    val menu = NuvioTheme.colors.Background
    Box(Modifier.fillMaxSize().padding(start = inset)) {
        Box(Modifier.fillMaxSize().padding(start = CURIO_GAP)) { content() }
        Box(
            Modifier.fillMaxHeight().width(CURIO_GAP + CURIO_FADE)
                .background(Brush.horizontalGradient(0f to menu, 0.45f to menu, 1f to Color.Transparent))
        )
    }
}

private val CURIO_GAP = 20.dp
private val CURIO_FADE = 24.dp

/**
 * Music is playing or loading. Only this answer, not the player's whole state: that changes several times a second
 * with the play position, and read where the screensaver is wired it redrew the app's frame each time.
 */
@Composable
fun rememberMusicActive(): Boolean {
    val active = remember {
        MusicPlayer.state.map { it.isPlaying || it.isBuffering }.distinctUntilChanged()
    }
    return active.collectAsState(initial = MusicPlayer.state.value.let { it.isPlaying || it.isBuffering }).value
}

private val HEX = "0123456789abcdef".toCharArray()

/** Lower-case hex of [bytes], the same text as `"%02x".format` per byte at a fraction of the cost (bad-link keys). */
fun lowerHex(bytes: ByteArray): String {
    val out = CharArray(bytes.size * 2)
    bytes.forEachIndexed { i, b ->
        val v = b.toInt() and 0xff
        out[i * 2] = HEX[v ushr 4]
        out[i * 2 + 1] = HEX[v and 0x0f]
    }
    return String(out)
}

/** The playlist link kinds LiveTvRepository counts for its report, built once instead of for every line of the playlist. */
object LinkShapes {
    val LIVE = Regex("""/live/""", RegexOption.IGNORE_CASE)
    val MOVIE = Regex("""/(movie|movies)/""", RegexOption.IGNORE_CASE)
    val SERIES = Regex("""/series/""", RegexOption.IGNORE_CASE)
    val VIDEO_FILE = Regex("""\.(mp4|mkv|avi|mov|wmv|m4v|webm|flv)(\?|$)""", RegexOption.IGNORE_CASE)
}

/**
 * The tucked-away Live TV row sits above the top Home row (Modern layout). It goes where `ModernHomeRowsList` draws it:
 * with Continue watching (above it, or above the first row when there's no Continue watching), else with the On Demand
 * row, else above the first row. Nuvio's check only knew "above", so with the row set below Continue watching and no
 * Continue watching showing, Up from the top row skipped it and went to the top-right buttons.
 */
fun liveTvOnTopRow(position: Boolean?, rowKeys: List<String>): Boolean {
    if (position == null) return false
    val first = rowKeys.firstOrNull() ?: return false
    val cw = com.nuvio.tv.ui.screens.home.MODERN_CONTINUE_WATCHING_ROW_KEY
    val od = com.nuvio.tv.ui.screens.home.MODERN_ON_DEMAND_ROW_KEY
    val hasCw = cw in rowKeys
    if (!position && hasCw) return false
    return when {
        hasCw -> first == cw
        rowKeys.any { it == od || it == com.nuvio.tv.ui.screens.home.MODERN_YOUTUBE_ROW_KEY } -> first == od
        else -> true
    }
}

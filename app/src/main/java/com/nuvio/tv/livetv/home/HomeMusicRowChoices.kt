package com.nuvio.tv.livetv.home

import android.util.Log
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.music.InAppMusic
import com.nuvio.tv.music.MusicAccountPlaylist
import com.nuvio.tv.radio.RadioCollections
import com.nuvio.tv.ui.screens.settings.SettingsToggleRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull

/** Which list a [MusicRowChoice] is under. */
internal enum class MusicRowSection(val title: Int) {
    OWN(R.string.music_section_playlists), RADIO(R.string.radio_collections), ACCOUNT(R.string.music_home_from_account)
}

/** A playlist or radio collection a Home row can show. */
internal data class MusicRowChoice(val source: String, val name: String, val count: Int?, val section: MusicRowSection)

/** What Add a Row can offer so far. [loading]: the account's playlists are still coming; [failed]: they couldn't be read. */
internal data class MusicRowChoices(val list: List<MusicRowChoice>, val loading: Boolean = false, val failed: Boolean = false)

/** What this TV has: [own] playlists, and the account's as last [saved] here (null when not signed in). */
internal class MusicRowsHere(val own: List<MusicRowChoice>, val saved: List<MusicRowChoice>?)

/** How long a read may take before the list says it failed. */
private const val READ_WAIT_MS = 30_000L

/**
 * What this TV has comes first, the account's playlists follow at the end, so nothing moves under the highlight. A read
 * that hangs is left behind after [waitMs]: YouTube's own calls can't be stopped.
 */
internal fun readMusicRowChoices(
    radio: List<MusicRowChoice>,
    here: suspend () -> MusicRowsHere,
    account: suspend () -> List<MusicRowChoice>,
    waitMs: Long = READ_WAIT_MS
): Flow<MusicRowChoices> = flow {
    val reading = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    suspend fun <T> read(what: suspend () -> T): T? {
        val task = reading.async { runCatching { what() }.onFailure { Log.w("HomeMusicRows", "couldn't list playlists", it) }.getOrNull() }
        return withTimeoutOrNull(waitMs) { task.await() }
    }
    try {
        val onTv = read(here)
        val first = onTv?.own.orEmpty() + radio
        val saved = onTv?.saved
        if (onTv == null || saved == null) {
            emit(MusicRowChoices(first, failed = onTv == null))
            return@flow
        }
        emit(MusicRowChoices(first + saved, loading = saved.isEmpty()))
        val now = read(account)
        emit(MusicRowChoices(first + (now ?: saved), failed = now == null && saved.isEmpty()))
    } finally {
        reading.cancel()
    }
}

/** Your playlists, your radio collections and the YouTube Music account's playlists, read once [wanted]. */
@Composable
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun rememberMusicRowChoices(wanted: Boolean): MusicRowChoices {
    val context = LocalContext.current.applicationContext
    val choices by produceState(MusicRowChoices(emptyList(), loading = true), wanted) {
        if (!wanted) return@produceState
        RadioCollections.init(context)
        val radio = RadioCollections.all.value.map {
            MusicRowChoice(MusicHomeFeed.RADIO_COLLECTION + it.id, it.name, it.stations.size, MusicRowSection.RADIO)
        }
        fun List<MusicAccountPlaylist>.choices() =
            map { MusicRowChoice(MusicHomeFeed.ACCOUNT_PLAYLIST + it.id, it.title, it.count, MusicRowSection.ACCOUNT) }
        readMusicRowChoices(
            radio = radio,
            here = {
                val music = InAppMusic.open(context)
                music.musicLibrary.init(context)
                music.musicAccountRepository.init(context)
                MusicRowsHere(
                    own = music.musicLibrary.playlists.value.map {
                        MusicRowChoice(MusicHomeFeed.PLAYLIST + it.id, it.name, it.songs.size, MusicRowSection.OWN)
                    },
                    saved = music.musicAccountRepository.takeIf { it.isSignedIn() }?.let { it.savedLibrary()?.playlists.orEmpty().choices() }
                )
            },
            account = { InAppMusic.open(context).musicAccountRepository.playlists().getOrThrow().choices() }
        ).collect { value = it }
    }
    return choices
}

/** Add a Row's list of playlists and radio collections. */
internal fun LazyListScope.musicRowChoices(
    choices: MusicRowChoices,
    first: FocusRequester,
    onFocused: (Int, Int) -> Unit,
    onPick: (MusicRowChoice) -> Unit
) {
    val list = choices.list
    list.forEachIndexed { i, choice ->
        if (i == 0 || list[i - 1].section != choice.section) item(key = "h_${choice.section}") { Heading(stringResource(choice.section.title)) }
        item(key = choice.source) {
            // The list opens before it's filled: the first choice takes the highlight when it arrives.
            if (i == 0) LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
            Choice(
                icon = null,
                title = choice.name,
                subtitle = null,
                value = choice.count?.let {
                    pluralStringResource(if (choice.section == MusicRowSection.RADIO) R.plurals.radio_collection_station_count else R.plurals.home_rows_music_songs_count, it, it)
                },
                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                onFocused = { onFocused(i + 1, list.size) },
                onClick = { onPick(choice) }
            )
        }
    }
    val note = when {
        choices.loading -> R.string.home_rows_pick_music_loading
        choices.failed -> R.string.nutube_playlists_failed
        list.isEmpty() -> R.string.home_rows_pick_music_none
        else -> return
    }
    emptyNote { stringResource(note) }
}

/** Whether a Music row can be shuffled: rows of songs and pins; not lists of playlists or mixes, nor stations. */
private fun canShuffle(source: String): Boolean =
    !MusicHomeFeed.isRadio(source) && source != MusicHomeFeed.PLAYLISTS && source != MusicHomeFeed.DAILY_MIXES && source != MusicHomeFeed.YT_MIXES

/** A Music row's own option: a random order each time Home opens. */
internal fun LazyListScope.musicRowOptions(row: HomeLiveRow, save: (HomeLiveRow) -> Unit) {
    if (row.kind != HomeLiveRow.KIND_MUSIC || !canShuffle(row.source)) return
    val shuffled = row.sort == MusicHomeFeed.SHUFFLED
    item(key = "music_order") {
        SettingsToggleRow(
            title = stringResource(R.string.home_rows_music_shuffle),
            subtitle = stringResource(R.string.home_rows_music_shuffle_hint),
            checked = shuffled,
            onToggle = { save(row.copy(sort = if (shuffled) "yours" else MusicHomeFeed.SHUFFLED)) }
        )
    }
}

package com.nuvio.tv.livetv.ondemand

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import coil3.compose.AsyncImage
import com.nuvio.tv.R
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.ui.LiveDialog
import com.nuvio.tv.livetv.ui.LiveFocusRow
import com.nuvio.tv.livetv.ui.LiveText
import com.nuvio.tv.livetv.ui.LiveTextField
import com.nuvio.tv.livetv.ui.LiveType
import com.nuvio.tv.livetv.ui.focusedTextColor
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The title whose source list is open. */
internal data class FindCopyTitle(val videoId: String, val type: String, val name: String, val season: Int?, val episode: Int?) {
    val kind: VodKind? get() = VodKind.entries.firstOrNull { it.key.equals(type, ignoreCase = true) }
}

/**
 * "Find in On Demand", on the source list: you pick your provider's copy of the title yourself, for one whose name
 * is too different to be found. The copy is remembered, as when a title is opened from On Demand.
 */
@HiltViewModel
internal class VodFindCopyViewModel @Inject constructor(
    private val repository: OnDemandRepository,
    private val prefs: LiveTvPreferences,
    private val tmdb: TmdbService
) : ViewModel() {
    /** The open window and what is typed in it: kept here, so turning a phone (another layout) doesn't close it. */
    var open by mutableStateOf(false)
    var typed by mutableStateOf<String?>(null)

    /** True when your playlists have movies or series and they're offered in the source list. */
    suspend fun offered(title: FindCopyTitle): Boolean {
        if (title.kind == null || title.videoId.isBlank() || VodHomeIds.uidOf(title.videoId) != null) return false
        val settings = prefs.settings.first()
        return settings.onDemandEnabled && settings.onDemandInStreams && repository.contentReady()
    }

    private suspend fun ids(title: FindCopyTitle) = VodTitleIds.of(title.videoId, tmdb.tmdbIdFor(title.videoId, title.type))

    /** Every copy with [text] in its name; blank: with the title's own name, or one it has in another language. */
    suspend fun search(title: FindCopyTitle, text: String): List<VodItem> = withContext(Dispatchers.IO) {
        val kind = title.kind ?: return@withContext emptyList()
        val typed = text.trim()
        val names = if (typed.isNotEmpty() && !typed.equals(title.name, ignoreCase = true)) listOf(typed)
        else listOf(title.name) + tmdb.tmdbIdFor(title.videoId, title.type)?.toIntOrNull()
            ?.let { repository.languages.names(kind, it)?.names }.orEmpty()
        val user = prefs.userState.first()
        val settings = prefs.settings.first()
        val found = names.distinct().take(MAX_NAMES).flatMap { repository.search(kind, it, user.vodHiddenCategories, merge = false).take(MAX_SHOWN) }
            .distinctBy { it.uid }
        OnDemandVisibility.allowed(found, null, user.vodHiddenCategories, user.hiddenPlaylists) {
            repository.isCategoryLocked(it, settings, user.lockedGroups)
        }.take(MAX_SHOWN).filterNot { repository.isAdult(it) }
    }

    /** The copies remembered for the title now. */
    suspend fun current(title: FindCopyTitle): Set<String> =
        title.kind?.let { repository.copiesOf(it, ids(title)) }.orEmpty().mapTo(HashSet()) { it.uid }

    suspend fun pick(title: FindCopyTitle, item: VodItem) = repository.rememberCopy(item, ids(title))

    /** Back to finding the copies by name. */
    suspend fun reset(title: FindCopyTitle) {
        title.kind?.let { repository.copiesOf(it, ids(title)) }.orEmpty().forEach { repository.forgetCopy(it) }
    }

    private companion object {
        const val MAX_NAMES = 12
        const val MAX_SHOWN = 60
    }
}

/**
 * The button that opens the search. Shown when none of the sources is your provider's ([hasCopy] false), and beside
 * your provider's own sources ([onDemandShown]), to change a wrong one.
 */
@Composable
internal fun FindInOnDemandButton(title: FindCopyTitle, hasCopy: Boolean, onDemandShown: Boolean, onChanged: () -> Unit) {
    val viewModel: VodFindCopyViewModel = hiltViewModel()
    val offered by produceState(false, title) { value = runCatching { viewModel.offered(title) }.getOrDefault(false) }
    // The look-up in your catalog takes a moment: the button doesn't flash up before it has answered.
    var waited by remember(title) { mutableStateOf(false) }
    LaunchedEffect(title) { delay(LOOKUP_MS); waited = true }
    if (offered && (onDemandShown || (waited && !hasCopy))) {
        var focused by remember { mutableStateOf(false) }
        // The same shape as "Resume from" beside it.
        val pill = RoundedCornerShape(20.dp)
        Box(
            Modifier.height(36.dp).clip(pill).background(NuvioTheme.colors.BackgroundCard)
                .border(
                    if (focused) NuvioTheme.spacing.xxs else NuvioTheme.spacing.hairline,
                    if (focused) NuvioTheme.colors.FocusRing else NuvioTheme.colors.Border, pill
                )
                .onFocusChanged { focused = it.isFocused }
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Button) { viewModel.open = true }
                .padding(horizontal = NuvioTheme.spacing.lg),
            contentAlignment = Alignment.Center
        ) { LiveText(stringResource(R.string.iptv_od_find_in), size = LiveType.Body, weight = FontWeight.SemiBold) }
    }
    val close = { viewModel.open = false; viewModel.typed = null }
    if (viewModel.open) FindCopyDialog(title, viewModel, onDismiss = close) { close(); onChanged() }
}

@Composable
private fun FindCopyDialog(title: FindCopyTitle, viewModel: VodFindCopyViewModel, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val query = viewModel.typed ?: title.name
    var searchTick by remember { mutableIntStateOf(0) }
    var results by remember { mutableStateOf<List<VodItem>?>(null) }
    val scope = rememberCoroutineScope()
    val current by produceState(emptySet<String>()) { value = runCatching { viewModel.current(title) }.getOrDefault(emptySet()) }
    val searchFocus = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }
    LaunchedEffect(searchTick) {
        results = null
        // Not on the text box: that opens the TV's keyboard over the results.
        withFrameNanos { }
        runCatching { searchFocus.requestFocus() }
        val found = runCatching { viewModel.search(title, query) }.rethrowCancel().getOrDefault(emptyList())
        results = found
        if (found.isNotEmpty()) { delay(60); runCatching { firstResult.requestFocus() } }
    }
    LiveDialog(onDismiss = onDismiss, width = 720.dp) {
        val focusManager = LocalFocusManager.current // This window's own, not the page's behind it
        LiveText(stringResource(R.string.iptv_od_find_in), size = LiveType.Large, weight = FontWeight.Bold, modifier = Modifier.spokenHeading())
        LiveText(
            title.name + if (title.season != null && title.episode != null) "  ·  S${title.season} E${title.episode}" else "",
            color = NuvioTheme.colors.TextSecondary, size = LiveType.Body, maxLines = 2
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).onPreviewKeyEvent { e ->
                // Down leaves the text box for the results, whatever the remote reports itself as.
                e.type == KeyEventType.KeyDown && e.key == Key.DirectionDown && focusManager.moveFocus(FocusDirection.Down)
            }) {
                LiveTextField(value = query, onValueChange = { viewModel.typed = it }, hint = stringResource(R.string.iptv_guide_search), onDone = { searchTick++ })
            }
            LiveFocusRow(Modifier.focusRequester(searchFocus), onClick = { searchTick++ }, verticalPadding = 8.dp) { f ->
                LiveText(stringResource(R.string.iptv_guide_search), color = focusedTextColor(f), size = LiveType.Title, weight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(12.dp))
        val found = results
        Box(Modifier.fillMaxWidth().height(260.dp)) {
            when {
                found == null -> LiveText(stringResource(R.string.iptv_fix_match_searching), color = NuvioTheme.colors.TextSecondary)
                found.isEmpty() -> LiveText(stringResource(R.string.iptv_od_find_none), color = NuvioTheme.colors.TextSecondary, maxLines = 4)
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(found, key = { _, item -> item.uid }) { i, item ->
                        CopyRow(item, item.uid in current, if (i == 0) Modifier.focusRequester(firstResult) else Modifier) { scope.launch { viewModel.pick(title, item); onChanged() } }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (current.isNotEmpty()) LiveFocusRow(onClick = { scope.launch { viewModel.reset(title); onChanged() } }) { f ->
                LiveText(stringResource(R.string.iptv_fix_match_back_to_automatic), color = focusedTextColor(f))
            }
            LiveFocusRow(onClick = onDismiss) { f -> LiveText(stringResource(R.string.action_cancel), color = focusedTextColor(f)) }
        }
    }
}

/** One of your provider's titles: its picture, its name as the provider writes it, and the year. */
@Composable
private fun CopyRow(item: VodItem, current: Boolean, modifier: Modifier, onClick: () -> Unit) {
    LiveFocusRow(modifier = modifier.fillMaxWidth(), onClick = onClick, verticalPadding = 6.dp) { f ->
        AsyncImage(
            model = item.icon, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.size(width = 34.dp, height = 50.dp).clip(RoundedCornerShape(4.dp)).background(NuvioTheme.colors.BackgroundCard)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            LiveText(item.name, color = focusedTextColor(f), size = LiveType.Title, maxLines = 2)
            val year = item.year?.toString()
            val note = listOfNotNull(year, if (current) stringResource(R.string.iptv_fix_match_current) else null).joinToString(" · ")
            if (note.isNotEmpty()) LiveText(note, color = focusedTextColor(f), size = LiveType.Small)
        }
    }
}

/** How long the source list's own look-up in your catalog usually needs. */
private const val LOOKUP_MS = 3_000L

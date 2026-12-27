@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import com.nuvio.tv.domain.model.DiscoverProfile
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.layout.size
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ExperimentalTvMaterial3Api
import com.nuvio.tv.R
import com.nuvio.tv.core.discover.ask.AskSpend
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.domain.model.DiscoverRating
import com.nuvio.tv.domain.model.DiscoverRatingEntry
import com.nuvio.tv.ui.components.NuvioDialog
import com.nuvio.tv.ui.discover.DiscoverRateRow
import com.nuvio.tv.ui.discover.DiscoverRatingViewModel
import com.nuvio.tv.ui.discover.labelRes

private const val DISCOVER_ENTRY_FOCUS_FRAMES = 10

@Composable
internal fun DiscoverSettingsContent(
    initialFocusRequester: FocusRequester?,
    onOpenTaste: () -> Unit = {},
    onOpenRoute: (String) -> Unit = {},
    viewModel: DiscoverRatingViewModel = hiltViewModel(),
    askAccess: com.nuvio.tv.ui.screens.discover.ask.AskAccessViewModel = hiltViewModel()
) {
    val askKeyKnown by askAccess.hasKeyKnown.collectAsStateWithLifecycle()
    val loadedProfile by viewModel.loadedProfile.collectAsStateWithLifecycle()
    val askHasKey = askKeyKnown == true
    val profile = loadedProfile ?: DiscoverProfile()
    // The rows depend on the stored profile and on whether a key is saved, so they wait for both and focus
    // lands on the first row instead of moving while rows are added and toggles flip.
    val ready = loadedProfile != null && askKeyKnown != null
    val trackerSignedIn by viewModel.trackerSignedIn.collectAsStateWithLifecycle()
    val settings = profile.settings
    var showThumbs by rememberSaveable { mutableStateOf(false) }
    var showLeaveOut by remember { mutableStateOf(false) }
    var showLeaveOutLanguages by remember { mutableStateOf(false) }
    var genres by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    LaunchedEffect(Unit) { genres = viewModel.genres() }

    BackHandler(enabled = showThumbs) { showThumbs = false }

    if (showLeaveOut) {
        DiscoverLeaveOutDialog(
            title = stringResource(R.string.discover_leave_out),
            choices = genres.entries.sortedBy { it.value }.map { it.key.toString() to it.value },
            selected = settings.leaveOutGenres.map(Int::toString).toSet(),
            onToggle = { key ->
                val id = key.toInt()
                viewModel.updateSettings {
                    it.copy(leaveOutGenres = if (id in it.leaveOutGenres) it.leaveOutGenres - id else it.leaveOutGenres + id)
                }
            },
            onDismiss = { showLeaveOut = false }
        )
    }
    val languageNames = discoverLeaveOutLanguageNames()
    if (showLeaveOutLanguages) {
        DiscoverLeaveOutDialog(
            title = stringResource(R.string.discover_leave_out_languages),
            choices = languageNames,
            selected = settings.leaveOutLanguages,
            onToggle = { id ->
                viewModel.updateSettings {
                    it.copy(leaveOutLanguages = if (id in it.leaveOutLanguages) it.leaveOutLanguages - id else it.leaveOutLanguages + id)
                }
            },
            onDismiss = { showLeaveOutLanguages = false }
        )
    }

    // Kept above the Thumbs page so Back returns to the same place with focus on the row it came from.
    val listState = rememberSettingsSearchListState()
    val thumbsRow = remember { FocusRequester() }
    var thumbsShown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(showThumbs) {
        if (showThumbs) thumbsShown = true
        else if (thumbsShown) {
            thumbsShown = false
            // With every thumb cleared the row comes back disabled; the page's first row takes focus instead.
            if (!thumbsRow.requestFocusAfterFrames()) initialFocusRequester?.requestFocusAfterFrames()
        }
    }
    if (showThumbs) {
        DiscoverThumbsPage(
            entries = profile.ratings.values.sortedByDescending { it.ratedAt },
            onRate = { entry, rating -> viewModel.setRating(entry.title, rating) }
        )
        return
    }

    var entryPending by remember { mutableStateOf(false) }
    LaunchedEffect(ready) {
        if (!ready || !entryPending) return@LaunchedEffect
        entryPending = false
        repeat(DISCOVER_ENTRY_FOCUS_FRAMES) {
            withFrameNanos { }
            if (runCatching { initialFocusRequester?.requestFocus() == true }.getOrDefault(false)) return@LaunchedEffect
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "header") {
            SettingsDetailHeader(
                title = stringResource(R.string.nav_discover),
                subtitle = stringResource(R.string.discover_settings_subtitle)
            )
        }
        if (!ready) {
            if (initialFocusRequester != null) item(key = "loading") {
                SettingsEntryHolder(initialFocusRequester) { entryPending = it }
            }
            return@LazyColumn
        }
        item(key = "start") {
            SettingsGroupCard(modifier = Modifier.fillMaxWidth()) {
                SettingsActionRow(
                    title = stringResource(R.string.discover_your_taste),
                    subtitle = stringResource(R.string.discover_your_taste_sub),
                    onClick = onOpenTaste,
                    modifier = if (initialFocusRequester != null) Modifier.focusRequester(initialFocusRequester) else Modifier
                )
                SettingsActionRow(
                    title = stringResource(R.string.discover_picks_quick_title),
                    subtitle = stringResource(R.string.discover_picks_quick_row_sub),
                    onClick = { onOpenRoute(com.nuvio.tv.ui.navigation.Screen.DiscoverQuickStart.route) }
                )
                if (askHasKey) {
                    SettingsActionRow(
                        title = stringResource(R.string.discover_picks_words_title),
                        subtitle = stringResource(R.string.discover_picks_words_row_sub),
                        onClick = { onOpenRoute(com.nuvio.tv.ui.navigation.Screen.DiscoverWords.route) }
                    )
                }
                SettingsToggleRow(
                    title = stringResource(R.string.discover_country_setting),
                    subtitle = stringResource(R.string.discover_country_setting_sub),
                    checked = settings.countryShelf,
                    onToggle = { viewModel.updateSettings { it.copy(countryShelf = !it.countryShelf) } }
                )
            }
        }
        item(key = "home") {
            SettingsGroupCard(title = stringResource(R.string.discover_settings_on_home)) {
                SettingsToggleRow(
                    title = stringResource(R.string.discover_row_picked),
                    subtitle = stringResource(R.string.discover_row_picked_sub),
                    checked = settings.pickedRow,
                    onToggle = { viewModel.updateSettings { it.copy(pickedRow = !it.pickedRow) } }
                )
                SettingsToggleRow(
                    title = stringResource(R.string.discover_row_genre),
                    subtitle = stringResource(R.string.discover_row_genre_sub),
                    checked = settings.genreRows,
                    onToggle = { viewModel.updateSettings { it.copy(genreRows = !it.genreRows) } }
                )
                SettingsToggleRow(
                    title = stringResource(R.string.discover_row_because),
                    subtitle = stringResource(R.string.discover_row_because_sub),
                    checked = settings.becauseRow,
                    onToggle = { viewModel.updateSettings { it.copy(becauseRow = !it.becauseRow) } }
                )
                SettingsToggleRow(
                    title = stringResource(R.string.discover_row_gems),
                    subtitle = stringResource(R.string.discover_row_gems_sub),
                    checked = settings.gemsRow,
                    onToggle = { viewModel.updateSettings { it.copy(gemsRow = !it.gemsRow) } }
                )
                SettingsToggleRow(
                    title = stringResource(R.string.discover_row_tiles),
                    subtitle = stringResource(R.string.discover_row_tiles_sub),
                    checked = settings.tilesRow,
                    onToggle = { viewModel.updateSettings { it.copy(tilesRow = !it.tilesRow) } }
                )
                SettingsToggleRow(
                    title = stringResource(R.string.discover_row_mixes),
                    subtitle = stringResource(R.string.discover_row_mixes_sub),
                    checked = settings.mixesRow,
                    onToggle = { viewModel.updateSettings { it.copy(mixesRow = !it.mixesRow) } }
                )
            }
        }
        item(key = "tune") {
            SettingsGroupCard(title = stringResource(R.string.discover_settings_tune)) {
                SettingsActionRow(
                    title = stringResource(R.string.discover_leave_out),
                    subtitle = stringResource(R.string.discover_leave_out_sub),
                    value = settings.leaveOutGenres.mapNotNull(genres::get).sorted().joinToString(", ")
                        .ifBlank { stringResource(R.string.discover_leave_out_none) },
                    onClick = { showLeaveOut = true },
                    enabled = genres.isNotEmpty()
                )
                SettingsActionRow(
                    title = stringResource(R.string.discover_leave_out_languages),
                    subtitle = stringResource(R.string.discover_leave_out_languages_sub),
                    value = languageNames.filter { it.first in settings.leaveOutLanguages }.joinToString(", ") { it.second }
                        .ifBlank { stringResource(R.string.discover_leave_out_none) },
                    onClick = { showLeaveOutLanguages = true }
                )
            }
        }
        item(key = "question") {
            SettingsGroupCard(title = stringResource(R.string.discover_question_title)) {
                SettingsActionRow(
                    title = stringResource(if (askHasKey) R.string.discover_question_settings_change else R.string.discover_question_settings_add),
                    subtitle = stringResource(R.string.discover_question_settings_sub),
                    value = stringResource(if (askHasKey) R.string.discover_question_settings_on else R.string.discover_question_settings_none),
                    onClick = { onOpenRoute(com.nuvio.tv.ui.navigation.Screen.DiscoverAsk.route) }
                )
                if (askHasKey) DiscoverAiLimitRow(askAccess.spend)
            }
        }
        item(key = "ratings") {
            SettingsGroupCard(title = stringResource(R.string.discover_settings_ratings)) {
                SettingsToggleRow(
                    title = stringResource(R.string.discover_ratings_enabled),
                    subtitle = stringResource(R.string.discover_ratings_enabled_sub),
                    checked = settings.ratingsEnabled,
                    onToggle = { viewModel.updateSettings { it.copy(ratingsEnabled = !it.ratingsEnabled) } }
                )
                if (settings.ratingsEnabled) {
                    SettingsToggleRow(
                        title = stringResource(R.string.discover_ask_enabled),
                        subtitle = stringResource(R.string.discover_ask_enabled_sub),
                        checked = settings.askAfterFilm,
                        onToggle = { viewModel.updateSettings { it.copy(askAfterFilm = !it.askAfterFilm) } }
                    )
                    SettingsToggleRow(
                        title = stringResource(R.string.discover_send_ratings),
                        subtitle = stringResource(R.string.discover_send_ratings_sub),
                        checked = settings.sendToTrackers,
                        onToggle = { viewModel.updateSettings { it.copy(sendToTrackers = !it.sendToTrackers) } }
                    )
                    if (settings.sendToTrackers && !trackerSignedIn) {
                        SettingsNote(text = stringResource(R.string.discover_send_ratings_none))
                    }
                    SettingsToggleRow(
                        title = stringResource(R.string.discover_use_ratings),
                        subtitle = stringResource(R.string.discover_use_ratings_sub),
                        checked = settings.useTrackerRatings,
                        onToggle = { viewModel.updateSettings { it.copy(useTrackerRatings = !it.useTrackerRatings) } }
                    )
                    SettingsActionRow(
                        title = stringResource(R.string.discover_your_thumbs),
                        subtitle = pluralStringResource(R.plurals.discover_your_thumbs_sub, profile.ratings.size, profile.ratings.size),
                        onClick = { showThumbs = true },
                        enabled = profile.ratings.isNotEmpty(),
                        modifier = Modifier.focusRequester(thumbsRow)
                    )
                } else {
                    SettingsNote(text = stringResource(R.string.discover_ratings_off_note))
                }
            }
        }
    }
}

/** Indian languages first, then the others by their name in the app's language. */
@Composable
private fun discoverLeaveOutLanguageNames(): List<Pair<String, String>> {
    val indian = stringResource(R.string.discover_language_indian)
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    return remember(indian, locale) {
        val others = com.nuvio.tv.core.discover.DISCOVER_LEAVE_OUT_LANGUAGES
            .filter { it.id != com.nuvio.tv.core.discover.DISCOVER_LANGUAGE_INDIAN }
            .map { choice ->
                choice.id to java.util.Locale(choice.id).getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
            }
            .sortedBy { it.second }
        listOf(com.nuvio.tv.core.discover.DISCOVER_LANGUAGE_INDIAN to indian) + others
    }
}

@Composable
private fun DiscoverLeaveOutDialog(
    title: String,
    choices: List<Pair<String, String>>,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val first = remember { FocusRequester() }
    NuvioDialog(onDismiss = onDismiss, title = title) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            choices.forEachIndexed { index, (id, name) ->
                SettingsToggleRow(
                    title = name,
                    subtitle = null,
                    checked = id in selected,
                    onToggle = { onToggle(id) },
                    modifier = if (index == 0) Modifier.focusRequester(first) else Modifier
                )
            }
        }
    }
    LaunchedEffect(Unit) { first.requestFocusAfterFrames() }
}

@Composable
internal fun DiscoverThumbsPage(
    entries: List<DiscoverRatingEntry>,
    onRate: (DiscoverRatingEntry, DiscoverRating?) -> Unit,
    titleModifier: Modifier = Modifier
) {
    var editing by remember { mutableStateOf<DiscoverRatingEntry?>(null) }
    val first = remember { FocusRequester() }
    val rows = remember { HashMap<String, FocusRequester>() }
    var focusAfterClear by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(entries.size) {
        val target = focusAfterClear ?: return@LaunchedEffect
        focusAfterClear = null
        rows[target]?.requestFocusAfterFrames()
    }
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SettingsDetailHeader(
            title = stringResource(R.string.discover_your_thumbs),
            subtitle = stringResource(com.nuvio.tv.mobile.touchHint(R.string.discover_your_thumbs_page_sub, R.string.touch_thumbs_sub)),
            modifier = titleModifier
        )
        SettingsGroupCard(modifier = Modifier.fillMaxWidth().weight(1f)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(entries, key = { _, entry -> entry.title.id }) { index, entry ->
                    SettingsActionRow(
                        title = entry.title.name,
                        subtitle = entry.source?.let { stringResource(R.string.discover_thumb_from, trackerName(it)) },
                        value = stringResource(entry.rating.labelRes()),
                        onClick = { editing = entry },
                        modifier = Modifier
                            .focusRequester(rows.getOrPut(entry.title.id) { FocusRequester() })
                            .then(if (index == 0) Modifier.focusRequester(first) else Modifier)
                    )
                }
            }
        }
    }
    LaunchedEffect(Unit) { first.requestFocusAfterFrames() }
    editing?.let { entry ->
        val focus = remember(entry) { FocusRequester() }
        NuvioDialog(onDismiss = { editing = null }, title = entry.title.name) {
            DiscoverRateRow(
                current = entry.rating,
                onRate = {
                    if (it == null) {
                        val at = entries.indexOf(entry)
                        focusAfterClear = (entries.getOrNull(at + 1) ?: entries.getOrNull(at - 1))?.title?.id
                    }
                    onRate(entry, it)
                    editing = null
                },
                firstFocus = focus
            )
        }
        LaunchedEffect(entry) { focus.requestFocusAfterFrames() }
    }
}

private fun trackerName(source: String): String =
    when (com.nuvio.tv.core.tracking.TrackingProviderId.fromStorage(source)) {
        com.nuvio.tv.core.tracking.TrackingProviderId.TRAKT -> "Trakt"
        com.nuvio.tv.core.tracking.TrackingProviderId.SIMKL -> "Simkl"
        com.nuvio.tv.core.tracking.TrackingProviderId.MDBLIST -> "MDBList"
        null -> source
    }

/** The most AI may cost this profile in a day; OK steps through the amounts. */
@Composable
private fun DiscoverAiLimitRow(spend: AskSpend) {
    var limitCents by remember { mutableStateOf(spend.dailyLimitCents) }
    val spent = remember { spend.spentTodayMicroUsd() }
    SettingsActionRow(
        title = stringResource(R.string.discover_ai_limit_title),
        subtitle = stringResource(R.string.discover_ai_limit_sub, formatUsd(spent)),
        value = limitCents?.let { stringResource(R.string.discover_ai_limit_value, formatUsd(it * 10_000L)) }
            ?: stringResource(R.string.discover_ai_limit_none),
        onClick = {
            val choices = AskSpend.LIMIT_CHOICES_CENTS
            val next = choices[(choices.indexOf(limitCents) + 1).mod(choices.size)]
            limitCents = next
            spend.dailyLimitCents = next
        }
    )
}

private fun formatUsd(microUsd: Long): String = String.format(java.util.Locale.US, "$%.2f", microUsd / 1_000_000.0)

/**
 * Keeps the page's entry focus while its values are read, so focus can be handed on to the first row once they are.
 * A key pressed on it (Left to the menu, Back) means the viewer has moved on, and the hand-on is dropped.
 */
@Composable
private fun SettingsEntryHolder(focusRequester: FocusRequester, onWanted: (Boolean) -> Unit) {
    Box(
        Modifier
            .size(1.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { if (it.isFocused) onWanted(true) }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) onWanted(false)
                false
            }
            .focusable()
    )
}

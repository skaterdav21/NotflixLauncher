package com.notflix.mobile.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.shell.NotflixChoiceScreen
import com.notflix.mobile.streams.NotflixProfileContext
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.ui.LocalScreenActive
import com.nuvio.app.core.ui.NuvioScreenHeader
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.features.p2p.P2pSettingsRepository
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.*
import com.nuvio.app.isIos
import com.nuvio.app.features.player.PlayerSettingsRepository
import com.nuvio.app.features.player.AndroidPlaybackEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.FocusRequester
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal class NotflixSettingsFrame(titleState: MutableState<String> = mutableStateOf(""),
    val focus: NotflixSettingsFocusMemory = NotflixSettingsFocusMemory(),
    private val scope: CoroutineScope? = null) {
    var choiceTitle by titleState
    var route = "root"
    var active by mutableStateOf(true)
    var openLayers = 0
    val modalFocus = mutableListOf<FocusRequester>()
    var helpSheet by mutableStateOf<NotflixSettingsHelpEntry?>(null)
    fun restoreAfterOverlay(origin: String) {
        val ownerScope = scope ?: return focus.restore(origin)
        ownerScope.launch {
            // The outgoing focus nodes must be detached before requesting focus below them.
            withFrameNanos { }; withFrameNanos { }
            if (!active || route != origin) return@launch
            if (openLayers == 0) focus.restore(origin)
            else modalFocus.lastOrNull()?.let { runCatching { it.requestFocus() } }
        }
    }
}
internal val LocalNotflixSettingsFrame = staticCompositionLocalOf<NotflixSettingsFrame?> { null }
internal val LocalNotflixSettingsRows = staticCompositionLocalOf<NotflixSettingsPart?> { null }

@Composable
internal fun rememberNotflixSettingsFrame(): NotflixSettingsFrame {
    val title = rememberSaveable { mutableStateOf("") }
    val focus = rememberSaveable(saver = NotflixSettingsFocusMemory.Saver) { NotflixSettingsFocusMemory() }
    val scope = rememberCoroutineScope()
    val frame = remember { NotflixSettingsFrame(title, focus, scope) }
    val active = LocalScreenActive.current
    SideEffect { frame.active = active }
    return frame
}

@Composable
internal fun notflixSettingVisible(id: String?): Boolean =
    LocalNotflixSettingsFrame.current == null || LocalNotflixSettingsRows.current?.includes(id) != false

/** Binds a presentation filter to existing lazy content, preserving each source's keys. */
private class NotflixSettingsScope(
    private val scope: LazyListScope,
    private val part: NotflixSettingsPart,
) : LazyListScope by scope {
    private var index = 0
    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        scope.item("${part.page}:${key ?: index++}", contentType) {
            CompositionLocalProvider(LocalNotflixSettingsRows provides this@NotflixSettingsScope.part) { content() }
        }
    }
    override fun items(count: Int, key: ((Int) -> Any)?, contentType: (Int) -> Any?, itemContent: @Composable LazyItemScope.(Int) -> Unit) {
        val group = index++
        scope.items(count, { "${part.page}:$group:${key?.invoke(it) ?: it}" }, contentType) { i ->
            CompositionLocalProvider(LocalNotflixSettingsRows provides this@NotflixSettingsScope.part) { itemContent(i) }
        }
    }
}

@Composable
internal fun NotflixSettingsWorkspace(
    initialPage: SettingsPage,
    rootActionRequests: Flow<Unit>,
    onExit: (() -> Unit)?,
    onSwitchProfile: (() -> Unit)?,
    onCollections: () -> Unit,
    onWatchParty: (() -> Unit)?,
    onCheckForUpdates: (() -> Unit)?,
    onDownloads: () -> Unit,
    liquidGlassNativeTabBarSupported: Boolean,
    isSelectedTab: Boolean = true,
    content: LazyListScope.(SettingsPage, (SettingsPage) -> Unit) -> Unit,
) {
    val profile by ProfileRepository.state.collectAsStateWithLifecycle()
    val account by AuthRepository.state.collectAsStateWithLifecycle()
    // A different owner must never inherit an open editor, confirmation or navigation draft.
    key(profile.activeProfile?.profileIndex ?: ProfileRepository.activeProfileId, account) {
        NotflixSettingsBody(initialPage, rootActionRequests, onExit, onSwitchProfile, onCollections,
            onWatchParty, onCheckForUpdates, onDownloads, liquidGlassNativeTabBarSupported, isSelectedTab, content)
    }
}

@Composable
private fun NotflixSettingsBody(
    initialPage: SettingsPage,
    rootActionRequests: Flow<Unit>,
    onExit: (() -> Unit)?,
    onSwitchProfile: (() -> Unit)?,
    onCollections: () -> Unit,
    onWatchParty: (() -> Unit)?,
    onCheckForUpdates: (() -> Unit)?,
    onDownloads: () -> Unit,
    liquidGlassNativeTabBarSupported: Boolean,
    isSelectedTab: Boolean,
    content: LazyListScope.(SettingsPage, (SettingsPage) -> Unit) -> Unit,
) {
    var path by rememberSaveable(initialPage.name) {
        mutableStateOf(NotflixSettingsCatalog.pathTo(NotflixSettingsCatalog.destination(initialPage)))
    }
    var query by rememberSaveable { mutableStateOf("") }
    var resetting by rememberSaveable { mutableStateOf<String?>(null) }
    val current = path.lastOrNull()?.let(NotflixSettingsCatalog.byId::get)
    val frame = rememberNotflixSettingsFrame()
    frame.route = current?.id ?: "root"
    val holder = rememberSaveableStateHolder()
    val active = LocalScreenActive.current
    val playerSettings by remember { PlayerSettingsRepository.ensureLoaded(); PlayerSettingsRepository.uiState }.collectAsStateWithLifecycle()
    fun back() {
        if (path.isNotEmpty()) path = path.dropLast(1) else onExit?.invoke()
    }
    fun open(id: String) { path = NotflixSettingsCatalog.open(path, id) }
    fun navigate(page: SettingsPage) {
        path = NotflixSettingsCatalog.pathTo(NotflixSettingsCatalog.destination(page))
    }
    PlatformBackHandler(enabled = active && (path.isNotEmpty() || onExit != null), onBack = ::back)
    LaunchedEffect(isSelectedTab) {
        if (!isSelectedTab) {
            path = emptyList()
            query = ""
            resetting = null
        }
    }
    LaunchedEffect(rootActionRequests, active) {
        if (active) rootActionRequests.collect { if (path.isNotEmpty()) back() }
    }
    CompositionLocalProvider(LocalNotflixSettingsFrame provides frame,
        com.nuvio.app.navigation.LocalUseNativeNavigation provides false) {
        BoxWithConstraints(Modifier.fillMaxSize().testTag("notflix-settings")) {
            val twoPanels = maxWidth >= 768.dp && maxHeight >= 480.dp
            Row(Modifier.fillMaxSize()) {
                if (twoPanels) {
                    LazyColumn(Modifier.width(250.dp).fillMaxHeight().testTag("settings-sidebar"), contentPadding = PaddingValues(12.dp)) {
                        item { NuvioScreenHeader(title = stringResource(Res.string.compose_settings_page_root)) }
                        items(NotflixSettingsSection.entries, key = { it.name }) { section ->
                            NotflixSettingsRow(title = stringResource(section.title), value = null, enabled = true,
                                id = "sidebar.${section.name}", trailing = null, selected = current?.section == section,
                                onClick = { open(section.name) })
                        }
                    }
                }
                holder.SaveableStateProvider(current?.id ?: "root") {
                    val listState = rememberLazyListState()
                    LazyColumn(
                        Modifier.weight(1f).fillMaxHeight().testTag("settings-content"),
                        state = listState,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 100.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        stickyHeader("header") {
                            Surface(color = MaterialTheme.colorScheme.background) { NuvioScreenHeader(
                                title = stringResource(current?.title ?: Res.string.compose_settings_page_root),
                                onBack = if (path.isNotEmpty() || onExit != null) ::back else null,
                            ) }
                        }
                        if (current == null) {
                            settingsSearchRootContent(query, {
                                settingsSearchEntries(false, AppFeaturePolicy.pluginsEnabled,
                                    AppFeaturePolicy.supportersContributorsPageEnabled, AppFeaturePolicy.accountDeletionEnabled,
                                    AppFeaturePolicy.personalMediaAddonCopyEnabled, liquidGlassNativeTabBarSupported,
                                    onSwitchProfile != null, onCheckForUpdates != null)
                                    .mapNotNull { entry ->
                                        val target = entry.target as? SettingsSearchTarget.Page
                                        val destination = target?.let { NotflixSettingsCatalog.searchDestination(entry.key, it.page) }
                                        val node = destination?.let(NotflixSettingsCatalog.byId::get)
                                        if (target != null && (node == null ||
                                            (node.id == "HOME" && entry.key != "appearance"))) null
                                        else if (node == null || target == null) entry else entry.copy(
                                            target = target.copy(notflixDestination = node.id),
                                            page = stringResource(node.title), section = stringResource(node.section.title),
                                            category = stringResource(node.section.title))
                                    }
                                    .plus(SettingsSearchEntry(
                                        key = "notflix-downloads", title = stringResource(Res.string.notflix_settings_downloads),
                                        description = "", page = stringResource(NotflixSettingsSection.SYSTEM.title), section = "", category = "",
                                        icon = SettingsPage.Advanced.icon,
                                        target = SettingsSearchTarget.Page(SettingsPage.Root, "DOWNLOADS_ACTION")))
                            }, false, true, false, { query = it }) { target ->
                                when (target) {
                                    is SettingsSearchTarget.Page -> if (target.notflixDestination == "DOWNLOADS_ACTION") onDownloads()
                                        else target.notflixDestination?.let(::open) ?: navigate(target.page)
                                    SettingsSearchTarget.Collections -> onCollections()
                                    SettingsSearchTarget.SwitchProfile -> onSwitchProfile?.invoke()
                                    SettingsSearchTarget.CheckForUpdates -> onCheckForUpdates?.invoke()
                                }
                            }
                            if (query.isBlank()) items(NotflixSettingsSection.entries, key = { it.name }) { section ->
                                SettingsNavigationRow(title = stringResource(section.title), description = null, isTablet = false, settingId = "section.${section.name}",
                                    onClick = { open(section.name) })
                            }
                            if (query.isBlank()) settingsFooterContent(isTablet = false)
                        } else {
                            fun render(part: NotflixSettingsPart) = content(NotflixSettingsScope(this, part), part.page, ::navigate)
                            fun allowed(id: String): Boolean = when (id) {
                                SettingsPage.PlaybackBuffer.name -> !isIos && playerSettings.androidPlaybackEngine != AndroidPlaybackEngine.Libmpv
                                SettingsPage.PlaybackP2p.name -> P2pSettingsRepository.isVisible
                                SettingsPage.Plugins.name -> AppFeaturePolicy.pluginsEnabled
                                SettingsPage.SupportersContributors.name -> AppFeaturePolicy.supportersContributorsPageEnabled
                                "INTRO_DB_KEY" -> playerSettings.introSubmitEnabled
                                "UPDATES" -> onCheckForUpdates != null
                                else -> true
                            }
                            fun link(id: String) {
                                val node = NotflixSettingsCatalog.byId[id] ?: return
                                if (allowed(id)) item("navigate.$id") {
                                    SettingsNavigationRow(title = stringResource(node.title), description = null, isTablet = false,
                                        settingId = "navigate.$id", onClick = { open(id) })
                                }
                            }
                            when (current.id) {
                                "PROFILE" -> {
                                    link(SettingsPage.Account.name)
                                    item { onSwitchProfile?.let { SettingsNavigationRow(title = stringResource(Res.string.compose_settings_root_switch_profile_title), description = null, isTablet = false, onClick = it) } }
                                    item { com.notflix.mobile.age.NotflixAgeLimitRow(false) { com.notflix.mobile.shell.NotflixOpenScreens.age = true } }
                                    item { com.notflix.mobile.hidden.NotflixHiddenTitlesRow(false) { com.notflix.mobile.shell.NotflixOpenScreens.hidden = true } }
                                    if (onWatchParty != null) item { SettingsNavigationRow(title = stringResource(Res.string.party_title), description = null, isTablet = false, onClick = onWatchParty) }
                                }
                                "PLAYBACK" -> {
                                    current.parts.filter { it.page == SettingsPage.PlaybackAudio || it.page == SettingsPage.PlaybackStreamSelection }.forEach(::render)
                                    item { NotflixPriorityRow(false) { com.notflix.mobile.shell.NotflixOpenScreens.priority = true } }
                                    current.parts.filter { it.page == SettingsPage.PlaybackUpNext }.forEach(::render)
                                    link(SettingsPage.PlaybackSkipSegments.name)
                                    current.parts.filter { it.page == SettingsPage.PlaybackPlayer }.forEach(::render)
                                    item { com.notflix.mobile.player.NotflixPlayerButtonsRow(false) { com.notflix.mobile.shell.NotflixOpenScreens.buttons = true } }
                                    link("PLAYBACK_ADVANCED")
                                }
                                "SUBTITLES" -> { current.parts.forEach(::render); link("SUBTITLES_ADVANCED") }
                                "HOME" -> {
                                    // 1. Visual look
                                    item("notflix_accent") { NotflixAccentSettings() }
                                    item { NotflixPosterSettings() }
                                    item("notflix_custom_poster") {
                                        // Inside Notflix settings Nuvio's section labels are hidden, so the block gets its own title.
                                        androidx.compose.foundation.layout.Column {
                                            androidx.compose.material3.Text(
                                                text = stringResource(Res.string.notflix_custom_poster_title),
                                                style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                                                modifier = androidx.compose.ui.Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                            )
                                            com.nuvio.app.features.settings.CustomPosterSourceSection(isTablet = false)
                                        }
                                    }
                                    // 2. Home rows, catalogs & collections
                                    link("CATALOGS")
                                    item { SettingsNavigationRow(title = stringResource(Res.string.collections_header), description = null, isTablet = false, onClick = onCollections) }
                                    item { com.notflix.mobile.home.NotflixHomeCollectionRow(false) }
                                    item("notflix_home_rows") { NotflixHomeRowsSettings() }
                                    item("notflix_country") { NotflixCountrySettingRow() }
                                    link(SettingsPage.ContinueWatching.name)
                                    // 3. Extras
                                    link("TRAILERS")
                                }
                                "DOWNLOADS" -> {
                                    item("notflix_downloads_settings") { NotflixDownloadsSettings() }
                                    item("notflix_downloads_open") {
                                        SettingsNavigationRow(
                                            title = stringResource(Res.string.compose_settings_root_downloads_title),
                                            description = null,
                                            isTablet = false,
                                            onClick = onDownloads,
                                        )
                                    }
                                }
                                "ACCOUNTS" -> {
                                    listOf(SettingsPage.Debrid.name, "TRAKT", "SIMKL", "MDBLIST",
                                        SettingsPage.TmdbEnrichment.name, "ANIME_SKIP", "ACCOUNTS_ADVANCED").forEach(::link)
                                }
                                "ADDONS" -> {
                                    link(SettingsPage.Addons.name)
                                    link(SettingsPage.MediaServers.name)
                                    link(SettingsPage.Plugins.name)
                                }
                                "SYSTEM" -> {
                                    current.parts.forEach(::render)
                                    link("UPDATES")
                                    item { NotflixSettingsNewsRow() }
                                    link(SettingsPage.Notifications.name)
                                    item { SettingsNavigationRow(title = stringResource(Res.string.notflix_settings_downloads), description = null, isTablet = false, onClick = onDownloads) }
                                    link(SettingsPage.About.name); link("SYSTEM_ADVANCED")
                                }
                                else -> {
                                    current.parts.forEach(::render)
                                    if (current.id == SettingsPage.PlaybackUpNext.name) item {
                                        com.notflix.mobile.personal.NotflixPersonalSettingsRows(false) { com.notflix.mobile.shell.NotflixOpenScreens.threshold = true }
                                    }
                                    NotflixSettingsCatalog.children(current.id).forEach { link(it.id) }
                                }
                            }
                            if (current.parent == null) item("reset") {
                                SettingsNavigationRow(title = stringResource(Res.string.notflix_settings_reset), description = null, isTablet = false,
                                    onClick = { resetting = current.section.name })
                            }
                        }
                    }
                }
            }
        }
        NotflixSettingsOpenEditors()
        resetting?.let { name ->
            NotflixSettingsResetConfirmation(NotflixSettingsSection.valueOf(name), onDismiss = { resetting = null })
        }
    }
}

@Composable
private fun NotflixSettingsOpenEditors() {
    val frame = LocalNotflixSettingsFrame.current
    frame?.helpSheet?.let { entry ->
        NotflixSettingsHelpSheet(entry = entry, onDismiss = { frame.helpSheet = null })
    }
    val open = com.notflix.mobile.shell.NotflixOpenScreens
    if (open.age) com.notflix.mobile.age.NotflixAgeLimitDialog { open.age = false }
    if (open.hidden) com.notflix.mobile.hidden.NotflixHiddenTitlesDialog { open.hidden = false }
    if (open.buttons) com.notflix.mobile.player.NotflixPlayerButtonsDialog { open.buttons = false }
    if (open.threshold) com.notflix.mobile.personal.NotflixStillWatchingThresholdDialog { open.threshold = false }
    if (open.priority) {
        val addons by com.nuvio.app.features.addons.AddonRepository.uiState.collectAsStateWithLifecycle()
        NotflixPriorityDialog(addons.addons.filter { it.enabled }.mapNotNull { it.manifest }
            .filter { it.resources.any { resource -> resource.name == "stream" } }.map { it.name }.distinct()) {
            open.priority = false
        }
    }
}

@Composable
internal fun rememberNotflixSettingFlag(): MutableState<Boolean> =
    if (LocalNotflixSettingsFrame.current != null) rememberSaveable { mutableStateOf(false) }
    else remember { mutableStateOf(false) }

@Composable
internal fun <T> NotflixSettingsChoiceSetting(title: String, value: T, options: List<T>,
    label: @Composable (T) -> String, onSelect: (T) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val owner = remember { NotflixProfileContext() }
    SettingsNavigationRow(title = title, description = label(value), isTablet = false, onClick = { open = true })
    if (open) NotflixChoiceScreen(title, (options + value).distinct(), value, label,
        { if (owner.isCurrent()) onSelect(it) }, { open = false })
}

internal fun notflixNumberOptions(range: IntRange, step: Int, current: Int): List<Int> {
    require(step > 0)
    var interval = step.toLong()
    while ((range.last.toLong() - range.first) / interval > 100) interval *= 10
    return (generateSequence(range.first.toLong()) { it + interval }.takeWhile { it <= range.last }
        .map { it.toInt() }.toList() + range.last + current.coerceIn(range)).distinct().sorted()
}

@Composable
internal fun NotflixNumberSetting(title: String, value: Int, valueText: @Composable (Int) -> String,
    range: IntRange, step: Int, enabled: Boolean, onValueChange: (Int) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val owner = remember { NotflixProfileContext() }
    SettingsNavigationRow(title = title, description = valueText(value), isTablet = false, enabled = enabled, onClick = { open = true })
    if (open) NotflixChoiceScreen(title, notflixNumberOptions(range, step, value), value, valueText,
        onSelect = { if (enabled && owner.isCurrent()) onValueChange(it) }, onBack = { open = false })
}

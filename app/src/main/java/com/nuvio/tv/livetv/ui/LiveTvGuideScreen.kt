package com.nuvio.tv.livetv.ui


import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.tv.ui.components.skinPanel
import com.nuvio.tv.ui.util.tryRequestFocus
import com.nuvio.tv.R
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.LocalContentFocusRequester
import com.nuvio.tv.livetv.data.CatchupUrlBuilder
import com.nuvio.tv.livetv.model.ChannelGroup
import com.nuvio.tv.livetv.guide.GuideEventTitles
import com.nuvio.tv.livetv.model.EpgProgram
import com.nuvio.tv.livetv.model.guideTitleWithSub
import com.nuvio.tv.livetv.model.subTitle
import com.nuvio.tv.livetv.model.LiveChannel
import com.nuvio.tv.livetv.model.OpenGroup
import com.nuvio.tv.ui.theme.NuvioTheme
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.collectAsState
import com.nuvio.tv.livetv.model.ChannelPlacement

private const val SLOT_MS = 30L * 60L * 1000L
internal const val WINDOW_MS = 2L * 60L * 60L * 1000L

internal enum class GuideColumn { CHANNEL, PROGRAM }

/** What the cursor currently sits on in a channel row. */
internal data class GuideBlock(val startMs: Long, val stopMs: Long, val program: EpgProgram?)

internal data class MenuTarget(val channel: LiveChannel, val block: GuideBlock?)

internal fun EpgProgram.titleForGuide(englishEvent: Boolean): String =
    if (englishEvent) preferredEnglishEventTitle() ?: title else title

internal fun EpgProgram.infoTitleForGuide(englishEvent: Boolean, noInfoText: String? = null): String {
    val displayTitle = titleForGuide(englishEvent)
    val text = titleMarks(displayTitle).title
    // A listing with no real show shows the translated placeholder; the stored title
    // stays English so the placeholder checks keep matching it.
    val shown = if (noInfoText != null && LiveTvRepository.isPlaceholderTitle(text)) noInfoText else text
    val subtitle = subTitle?.takeUnless {
        englishEvent && (displayTitle != title || GuideEventTitles.isClearlyNonEnglish(it))
    }
    return guideTitleWithSub(shown, subtitle)
}

private fun floorSlot(ms: Long) = ms - Math.floorMod(ms, SLOT_MS)

private const val HOUR_BLOCK_MS = 60L * 60L * 1000L

/** Reuse prepared listings while the channel's guide inputs stay unchanged. */
@Composable
private fun rememberGuidePrograms(ch: LiveChannel?, list: List<EpgProgram>, nowMs: Long, pastHours: Int): List<EpgProgram> {
    val noGuideTitle = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_no_program_guide)
    return remember(ch?.key, ch?.catchup?.days, list, Math.floorDiv(nowMs, HOUR_BLOCK_MS), pastHours, noGuideTitle) {
        if (ch == null) emptyList() else prepareGuidePrograms(ch, list, nowMs, pastHours, noGuideTitle)
    }
    }

/** The first midnight (device time) after [ms]. */
private fun nextMidnight(ms: Long): Long = java.util.Calendar.getInstance().apply {
    timeInMillis = ms
    set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
    set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    add(java.util.Calendar.DAY_OF_MONTH, 1)
}.timeInMillis

@Composable
fun LiveTvGuideScreen(
    onOpenFullscreen: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenRecordings: () -> Unit = {},
    onFindInNuvio: () -> Unit = {},
    onOpenNuvioSearch: () -> Unit = onFindInNuvio,
    /** Find & stream: the show's movie or series page in Nuvio (one clear match). */
    onOpenNuvioTitle: (NuvioTitle) -> Unit = { onFindInNuvio() },
    onReturnToSports: () -> Unit = {},
    /** A recording played here from Recordings or the Calendar: Back goes back to that screen (its route). */
    onReturnTo: (String) -> Unit = {},
    viewModel: LiveTvViewModel = hiltViewModel(),
    onOpenMultiview: () -> Unit = {},
    onOpenSportsMultiview: (Int, String?) -> Unit = { _, _ -> onOpenMultiview() },
    /** Full screen, the Channel Row's Games list: the game you're watching, on the Sports page. */
    onOpenSportsGame: (String) -> Unit = {},
    /** Asked when this screen goes away: false when it's only a Live TV screen on top (full screen, settings…) that Back returns from. */
    leftLiveTv: () -> Boolean = { true },
    isCurrentDestination: Boolean = true,
) {
    // Left Live TV for somewhere else: Recently Watched shows its real order when you come back.
    val leftCheck = androidx.compose.runtime.rememberUpdatedState(leftLiveTv)
    androidx.compose.runtime.DisposableEffect(viewModel) {
        val profile = viewModel.activeProfileId.value
        onDispose { if (leftCheck.value()) viewModel.leaveLiveTv(profile) }
    }
    // Hold the first draw until the saved settings and menu look are read. Before that the guide
    // only has the built-in defaults, and it drew one frame of the old look, then redrew.
    val settingsLoaded by viewModel.settingsLoaded.collectAsStateWithLifecycle()
    val menuLoaded by viewModel.menuStyleLoaded.collectAsStateWithLifecycle()
    var startupChecked by remember(viewModel) { mutableStateOf(false) }
    var startFullscreen by remember(viewModel) { mutableStateOf(false) }
    DisposableEffect(viewModel) {
        onDispose { if (startFullscreen) LiveTvFullscreen.active.value = false }
    }
    LaunchedEffect(settingsLoaded, viewModel) {
        if (!settingsLoaded || startupChecked) return@LaunchedEffect
        fun mayStartLastChannel() = !LiveTvFullscreen.pending &&
            com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.value == null &&
            viewModel.playbackState.value.channelKey == null

        if (mayStartLastChannel()) {
            // The guide's normal path still handles a missing cache or a first import. Give
            // an existing channel list a short head start while reading the menu preferences.
            viewModel.autoPlayCandidate(waitForChannelsMs = 550, consumeOnMiss = false)?.let { channel ->
                if (mayStartLastChannel()) {
                    startFullscreen = true
                    LiveTvFullscreen.active.value = true
                    viewModel.preview(channel)
                }
            }
        }
        startupChecked = true
    }
    if (!settingsLoaded || !startupChecked || (!menuLoaded && !startFullscreen)) {
        Box(Modifier.fillMaxSize().background(NuvioTheme.colors.Background))
        return
    }
    LiveTvGuideScreenBody(
        onOpenFullscreen = onOpenFullscreen,
        onOpenSettings = onOpenSettings,
        onOpenRecordings = onOpenRecordings,
        onOpenMultiview = onOpenMultiview,
        onOpenSportsMultiview = onOpenSportsMultiview,
        onFindInNuvio = onFindInNuvio,
        onOpenNuvioSearch = onOpenNuvioSearch,
        onOpenNuvioTitle = onOpenNuvioTitle,
        onReturnToSports = onReturnToSports,
        onReturnTo = onReturnTo,
        onOpenSportsGame = onOpenSportsGame,
            isCurrentDestination = isCurrentDestination,
            viewModel = viewModel,
            initialFullscreen = startFullscreen,
    )

}

@Composable
private fun LiveTvGuideScreenBody(
    onOpenFullscreen: () -> Unit,
    onOpenSettings: () -> Unit,
    /** Opens Recordings (the ● button beside the ⚙). */
    onOpenRecordings: () -> Unit = {},
    onOpenMultiview: () -> Unit = {},
    onOpenSportsMultiview: (Int, String?) -> Unit = { _, _ -> onOpenMultiview() },
    onFindInNuvio: () -> Unit = {},
    onOpenNuvioSearch: () -> Unit = onFindInNuvio,
    onOpenNuvioTitle: (NuvioTitle) -> Unit = { onFindInNuvio() },
    /** Full screen was opened from the Sports page: Back goes back there. */
    onReturnToSports: () -> Unit = {},
    onReturnTo: (String) -> Unit = {},
    onOpenSportsGame: (String) -> Unit = {},
    isCurrentDestination: Boolean = true,
    viewModel: LiveTvViewModel = hiltViewModel(),
    initialFullscreen: Boolean = false,
) {
    // Notices are shown from click handlers, where stringResource can't be read.
    val noticeContext = androidx.compose.ui.platform.LocalContext.current
    // Full screen happens right here, TiviMate style: the same video view grows from the
    // preview window to the whole screen and back. The picture never moves to a different
    // view, which is what froze it (or left it loading) on some TVs.
    // Decide before drawing, including when an existing guide receives another request.
    // Multiview handoffs still wait for their profile/channel checks below.
    // Android 8.0 boxes (older Sony and similar) have little CPU and graphics to spare: the
    // guide does less work in the background there (see legacyGuide below).
    val legacyGuide = android.os.Build.VERSION.SDK_INT == android.os.Build.VERSION_CODES.O
    val queuedSportsHandoff by com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.collectAsStateWithLifecycle()
    var fullscreenShown by remember { mutableStateOf(initialFullscreen) }
    val fullscreen by remember {
        derivedStateOf {
            fullscreenShown || (LiveTvFullscreen.pending && queuedSportsHandoff == null &&
                com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.value == null)
        }
    }
    val sportsHandoffOnOpen = remember {
        com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.value != null
    }
    // For the smoothness line in the start-up report: guide and full screen counted apart.
    val perfView = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(fullscreen) {
        runCatching {
            androidx.metrics.performance.PerformanceMetricsState.getHolderForHierarchy(perfView).state
                ?.putState("LiveTv", if (fullscreen) "Live TV full screen" else "Live TV guide")
        }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            runCatching {
                androidx.metrics.performance.PerformanceMetricsState.getHolderForHierarchy(perfView).state?.removeState("LiveTv")
            }
        }
    }
    // Where you were browsing when you held Back / pressed Play to go full screen; restored
    // when you come back, so you return to the channel you had selected.
    var savedSpot by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var exitFullscreenTick by remember { mutableIntStateOf(0) }
    // Back to the guide with the preview window off: the channel stopped, still highlighted.
    var stoppedKey by remember { mutableStateOf<String?>(null) }
    // Full screen asked for from elsewhere and about to open: the guide mustn't take the
    // highlight meanwhile (it used to land on the hidden group list behind the video, so OK and
    // Back did nothing until pressed several times).
    var fullscreenComing by remember { mutableStateOf(false) }
    fun goFullscreen() {
        fullscreenShown = true
    }
    fun openMultiview(channelKey: String?) {
        com.nuvio.tv.livetv.multiview.MultiviewQueue.preparePrimary(
            viewModel.activeProfileId.value, channelKey?.let(ChannelPlacement::baseKeyOf)
        )
        onOpenMultiview()
    }
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val channelFilters by viewModel.guideFilters.collectAsStateWithLifecycle()
    val filterCoverage by viewModel.guideFilterCoverage.collectAsStateWithLifecycle()
    val rawSettings by viewModel.settings.collectAsStateWithLifecycle()
    // On a phone the guide shows logos only and a small header, so the shows get the width. What plays is over the list.
    val settings = if (com.nuvio.tv.mobile.MobileMode.scaffoldShown)
        rawSettings.copy(showChannelNumbers = false, showChannelNames = false, showChannelLogos = true, smallHeader = true)
    else if (com.nuvio.tv.mobile.MobileMode.phoneDevice) rawSettings.copy(smallHeader = true) else rawSettings
    val user by viewModel.userState.collectAsStateWithLifecycle()
    // Channels being recorded, and the show being recorded (for the REC dot). Uses the show's own
    // times when known, so extra time after it doesn't also put a dot on the next show.
    val recordingsList by viewModel.recordings.collectAsStateWithLifecycle()
    // Recording progress changes frequently. Only invalidate the guide when a REC span changes.
    val recordingUntil by remember(viewModel) {
        derivedStateOf {
            recordingsList.asSequence().filter { it.isRecording }.associate {
            it.channelKey to if (it.programStopMs > it.programStartMs && it.programStartMs > 0L) {
                it.programStartMs to it.programStopMs
            } else {
                it.startedAtMs to it.stopAtMs
                }
            }
        }
    }
    val schedulesList by viewModel.schedules.collectAsStateWithLifecycle()
    val seriesList by viewModel.seriesRules.collectAsStateWithLifecycle()
    // Shows set to record, by channel (for the red dot in the guide).
    val scheduledStarts = remember(schedulesList) { schedulesList.groupBy({ it.channel.key }, { it.startMs }).mapValues { it.value.toSet() } }
    // Reminders by channel, worked out once (each row used to filter the whole list itself, and
    // got a new set every redraw, so no row could ever skip redrawing).
    val reminderStartsByChannel = remember(user.reminders) {
        user.reminders.groupBy({ it.channelKey }, { it.startMs }).mapValues { it.value.toSet() }
    }
    // The guide's width, measured once for every row (see ProgramArea).
    var gridWidthPx by remember { mutableIntStateOf(0) }
    var gridHeightPx by remember { mutableIntStateOf(0) }

    /** The Record item for a show, or null when it can't be recorded (already over, no catch-up). */
    @androidx.annotation.StringRes
    fun recordLabel(ch: LiveChannel, p: EpgProgram?): Int? {
        p ?: return null
        if (p.channelNameSchedule != null) return null
        val nowMs = System.currentTimeMillis()
        val onNow = nowMs >= p.startMs && nowMs < p.stopMs
        return when {
            onNow && (recordingUntil.containsKey(ch.key) ||
                recordingUntil.containsKey(com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key))) -> com.nuvio.tv.R.string.livetv_backups_stop_recording
            p.startMs in (scheduledStarts[ch.key] ?: scheduledStarts[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)]).orEmpty() -> com.nuvio.tv.R.string.livetv_backups_cancel_recording
            p.stopMs <= nowMs -> if (CatchupUrlBuilder.isAvailable(ch, p, nowMs)) com.nuvio.tv.R.string.iptv_guide_save_to_recordings else null
            else -> com.nuvio.tv.R.string.livetv_backups_record
        }
    }
    @androidx.annotation.StringRes
    fun seriesLabel(ch: LiveChannel, p: EpgProgram?): Int? {
        p ?: return null
        if (p.channelNameSchedule != null) return null
        if (p.stopMs <= System.currentTimeMillis()) return null
        val n = com.nuvio.tv.livetv.data.LiveTvRepository.normalize(titleMarks(p.title).title)
        return if (seriesList.any { !it.matchKeyword && it.channel.key == com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key) && it.norm == n }) com.nuvio.tv.R.string.livetv_backups_stop_recording_series else com.nuvio.tv.R.string.livetv_backups_record_series
    }
    fun doRecord(ch: LiveChannel, p: EpgProgram) {
        val nowMs = System.currentTimeMillis()
        if (nowMs >= p.startMs && nowMs < p.stopMs && (recordingUntil.containsKey(ch.key) ||
                recordingUntil.containsKey(com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)))) viewModel.toggleRecording(ch)
        else viewModel.toggleScheduled(ch, p)
    }
    fun doSeries(ch: LiveChannel, p: EpgProgram, newOnly: Boolean = false) {
        com.nuvio.tv.livetv.record.LiveTvNotice.show(viewModel.toggleSeries(ch, p, newOnly))
    }
    val programs by viewModel.programs.collectAsStateWithLifecycle()
    val presentation by viewModel.guidePresentation.collectAsStateWithLifecycle()
    val displayPrograms = presentation.programOverrides
    val liveEventName = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_guide_dedicated_event)
    fun guideChannelName(ch: LiveChannel): String {
        val label = presentation.eventLabels[ch.key]
        return if (label?.replaceName == true && ch.key !in user.channelNames) label.englishName ?: liveEventName
        else ch.name
    }
    val status by viewModel.status.collectAsStateWithLifecycle()
    val playback by viewModel.playbackState.collectAsStateWithLifecycle()
    // A channel playing in the preview window: keep the TV awake (no screen saver), like full
    // screen does (full screen keeps it awake too; see KeepScreenAwake).
    val previewPlaying = playback.channelKey != null && (playback.isPlaying || playback.isBuffering) && !playback.userPaused
    KeepScreenAwake(previewPlaying)
    val now by viewModel.now.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    PauseLiveTvInBackground(viewModel.playback)

    // Keep the shared player alive while the guide is on screen.
    DisposableEffect(Unit) {
        viewModel.playback.attach()
        onDispose { viewModel.playback.detach() }
    }
    // Multiview releases the panes before sending this key. The current guide can receive
    // it as soon as it starts, even if the navigation transition delays RESUMED.
    val sportsHandoff = queuedSportsHandoff
    if (sportsHandoff != null && isCurrentDestination) {
        val source = if (sportsHandoff.sportsSource) {
            hiltViewModel<com.nuvio.tv.livetv.sports.SportsWatchViewModel>()
        } else null
        val owner = LocalLifecycleOwner.current
        DisposableEffect(source, sportsHandoff) {
            val lease = source?.acquireViewing()
            onDispose {
                lease?.close()
                // Leaving before resolution abandons this request, without clearing a newer one.
                com.nuvio.tv.livetv.sports.SportsWatchLaunch.cancelSingleHandoff(sportsHandoff)
            }
        }
        LaunchedEffect(sportsHandoff, owner) {
            val handoff = sportsHandoff
            fullscreenComing = true
            owner.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
            val channel = withTimeoutOrNull(15_000L) {
                if (source == null) viewModel.awaitMultiviewPlaylistChannel(handoff.profileId, handoff.channelKey)
                else combine(source.currentProfile, source.allowedChannels) { profile, allowed ->
                    profile to allowed.firstOrNull { it.key == handoff.channelKey && source.mayPlay(it) }
                }.first { (profile, channel) -> profile != handoff.profileId || channel != null }.second
            }
            owner.lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.STARTED) }
            if (com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.value != handoff) return@LaunchedEffect
            LiveTvFullscreen.pending = false
            val profile = viewModel.activeProfileId.value
            if (channel == null || profile != handoff.profileId ||
                !(source?.mayPlay(channel) ?: viewModel.mayResumeMultiviewPlaylistChannel(profile, channel))) {
                viewModel.playback.stop()
                fullscreenShown = false
                fullscreenComing = false
                com.nuvio.tv.livetv.sports.SportsWatchLaunch.cancelSingleHandoff(handoff)
                com.nuvio.tv.livetv.record.LiveTvNotice.show(noticeContext.getString(R.string.iptv_guide_notice_stream_gone))
                return@LaunchedEffect
            }
            viewModel.preview(channel)
            fullscreenShown = true
            fullscreenComing = false
            com.nuvio.tv.livetv.sports.SportsWatchLaunch.finishSingleHandoff(handoff, profile)
        }
    }
    // Preview window off: nothing plays behind the guide. Not when the guide is only on its way
    // to full screen (a game opened from Sports, the home screen row, a reminder, search…):
    // stopping then left full screen on "Nothing playing".
    LaunchedEffect(settings.showPreview) {
        if (!settings.showPreview && !LiveTvFullscreen.pending && !fullscreenComing && !fullscreen &&
            com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.value == null) viewModel.playback.stop()
    }

    val gridFocus = remember { FocusRequester() }
    val groupsFocus = remember { FocusRequester() }
    val contentFocus = LocalContentFocusRequester.current

    var column by remember { mutableStateOf(GuideColumn.CHANNEL) }
    var row by remember { mutableIntStateOf(0) }
    var cursorMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var windowStart by remember { mutableLongStateOf(floorSlot(System.currentTimeMillis())) }
    // Going back in time on catch-up channels: fetch their full catch-up archive (many guide
    // files only reach about a day back; the provider keeps up to a week or more).
    var pendingGroupId by remember { mutableStateOf<String?>(null) }
    // The group list slides in from the left when you press Left, and slides away again when
    // you pick a group or go back to the channels, giving the guide the full width.
    var groupsOpen by remember { mutableStateOf(false) }
    var leftTapPending by remember { mutableStateOf(false) }
    // Up on the first channel: a tap wraps to the last, holding it goes to the ⚙ in the top bar.
    var upTopPending by remember { mutableStateOf(false) }
    var upTopFired by remember { mutableStateOf(false) }
    var upTopJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // Holding Up down the list: when it gets to the top it stops there; held on a moment, it goes to the ⚙.
    var heldTopSince by remember { mutableStateOf(0L) }
    var lastVerticalAt by remember { mutableStateOf(0L) }
    var okHoldJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var okDuringScroll by remember { mutableStateOf(false) }
    var lastHeldLeftAt by remember { mutableStateOf(0L) }
    // "Browse by channel name": the highlight is on the channel name itself (OK plays it,
    // Right steps into its shows, Left opens the groups).
    var nameFocus by remember { mutableStateOf(false) }
    var focusGroupsOnOpen by remember { mutableStateOf(false) }
    /** Hold Left for Groups: the held Left that opened the groups is ignored until it's let go. */
    var swallowHeldLeft by remember { mutableStateOf(false) }
    // Manage visibility (TiviMate style): every channel in the group, hidden ones included.
    var visibilityMode by remember { mutableStateOf(false) }
    // Reorder channels: on while reordering (several channels can be moved one after another);
    // the channel picked up (null between moves), and the group's list while you move them.
    var reorderActive by remember { mutableStateOf(false) }
    var reorderKey by remember { mutableStateOf<String?>(null) }
    var reorderList by remember { mutableStateOf<List<LiveChannel>>(emptyList()) }
    var reorderGroupId by remember { mutableStateOf("") }
    var copyPickerFor by remember { mutableStateOf<LiveChannel?>(null) }
    // After saving a new order, keep showing it until the group reloads in that order
    // (otherwise the cursor lands on the channel's old spot for a moment).
    var savedOrder by remember { mutableStateOf<List<LiveChannel>?>(null) }
    // Reorder groups: the group being moved, and the group order while you move it.
    var groupReorderId by remember { mutableStateOf<String?>(null) }
    // Reorder groups is open (a group in hand or not), the groups ticked to move together
    // (hold OK), and where the highlight goes after a move.
    var groupReorderMode by remember { mutableStateOf(false) }
    var groupTicked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var groupReorderFocus by remember { mutableStateOf<String?>(null) }
    var groupWorking by remember { mutableStateOf<List<ChannelGroup>>(emptyList()) }
    // Manage visibility for groups: every group (hidden ones too) and which ones are hidden.
    var groupVisibilityList by remember { mutableStateOf<List<ChannelGroup>?>(null) }
    var groupHiddenPending by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Manage group visibility: the group highlighted in it, and a group to put the highlight on
    // (scrolled to first; the number makes each ask new). Opening, saving and the hide/show all
    // question keep you where you were instead of going back to the top of the list.
    var groupVisibilityFocus by remember { mutableStateOf<String?>(null) }
    var savingGroupVisibility by remember { mutableStateOf(false) }
    var groupJump by remember { mutableStateOf<Pair<String, Int>?>(null) }
    fun jumpToGroup(id: String?) { if (id != null) groupJump = id to ((groupJump?.second ?: 0) + 1) }
    // Hide all / show all (Left / Right while managing visibility) ask first: one stray Left
    // used to hide everything.
    var bulkVisibility by remember { mutableStateOf<BulkVisibility?>(null) }
    // Parental controls: the group waiting for its PIN (and whether that removes the lock).
    var pinGroup by remember { mutableStateOf<ChannelGroup?>(null) }
    var pinWrong by remember { mutableStateOf(false) }
    var pinRemovesLock by remember { mutableStateOf(false) }
    val playlistNames by viewModel.playlistNames.collectAsStateWithLifecycle()
    val addonPlaylists by viewModel.addonPlaylists.collectAsStateWithLifecycle()
    val collapsedPlaylists by viewModel.collapsedPlaylists.collectAsStateWithLifecycle()
    var savedMovedKey by remember { mutableStateOf<String?>(null) }
    var visibilityChannels by remember { mutableStateOf<List<LiveChannel>>(emptyList()) }
    var pendingHidden by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Pick favorites (several at once, TiviMate style): a group's channels, ★ on the ones picked.
    var favoritesMode by remember { mutableStateOf(false) }
    var favoritesChannels by remember { mutableStateOf<List<LiveChannel>>(emptyList()) }
    var pendingFavorites by remember { mutableStateOf<Set<String>>(emptySet()) }
    // Copy channels to a group (several at once): a group's channels, ✓ on the ones picked.
    var copyPickMode by remember { mutableStateOf(false) }
    var copyPickChannels by remember { mutableStateOf<List<LiveChannel>>(emptyList()) }
    var copyPicked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var copyTargetPicker by remember { mutableStateOf(false) }
    // A channel to move the cursor to once it's in the list (after a group switch, etc).
    var highlightKey by remember { mutableStateOf<String?>(null) }
    val groupsListState = rememberLazyListState()
    var menuTarget by remember { mutableStateOf<MenuTarget?>(null) }
    /** Fix match open for this show (hold OK on it → Fix match). */
    var fixMatchFor by remember { mutableStateOf<Pair<EpgProgram, LiveChannel>?>(null) }
    var guideGearOpen by remember { mutableStateOf(false) }
    var guideFiltersOpen by remember { mutableStateOf(false) }
    val guideGearFocus = remember { FocusRequester() }
    val groupSearchFocus = remember { FocusRequester() }
    /** Schedule a Recording (long-press menu): the channel it's for. */
    var manualRecordingFor by remember { mutableStateOf<LiveChannel?>(null) }
    var infoTarget by remember { mutableStateOf<MenuTarget?>(null) }
    var stationPicker by remember { mutableStateOf<LiveChannel?>(null) }
    // Program info opened from the hold-OK menu: Back goes back to that menu (on Program info).
    var infoFromMenu by remember { mutableStateOf(false) }
    var menuOnInfo by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    // Shows search: the words searched for while its results are open, and kept while one of
    // them is open in Information (Back there goes back to the results).
    var showsQuery by remember { mutableStateOf<String?>(null) }
    var showsReopen by remember { mutableStateOf<String?>(null) }
    var textPrompt by remember { mutableStateOf<TextPrompt?>(null) }
    var groupMenu by remember { mutableStateOf<ChannelGroup?>(null) }
    // A playlist's heading held: its menu (rename; add-on lists also guide matching, update now).
    var playlistMenu by remember { mutableStateOf<String?>(null) }
    var epgPickerFor by remember { mutableStateOf<LiveChannel?>(null) }
    var logoPickerFor by remember { mutableStateOf<LiveChannel?>(null) }
    var logoPanelFocusTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(epgPickerFor) { if (epgPickerFor != null) viewModel.ensureEpgDetails() }
    // The guides' channel lists are only kept while Assign EPG or the logo picker is open.
    val epgListsOpen = epgPickerFor != null || logoPickerFor != null
    DisposableEffect(epgListsOpen) { onDispose { if (epgListsOpen) viewModel.releaseEpgLists() } }
    var epgPanelFocusTick by remember { mutableIntStateOf(0) }
    val epgSources by viewModel.epgSources.collectAsStateWithLifecycle()
    val epgListsLoading by viewModel.epgListsLoading.collectAsStateWithLifecycle()
    val epgAutoMatches by viewModel.epgAutoMatches.collectAsStateWithLifecycle()
    val menuStyle by viewModel.menuStyle.collectAsStateWithLifecycle()
    val panelHaze = remember { dev.chrisbanes.haze.HazeState() }
    var gridFocused by remember { mutableStateOf(false) }
    var longPressFired by remember { mutableStateOf(false) }
    var numberBuffer by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    // "Unassigned channels" (from the Assign EPG panel): only channels with no guide data.
    var epgUnassignedOnly by remember { mutableStateOf(false) }
    val phoneView = rememberGuidePhoneView()
    // An upright phone's plain list; managing channels keeps the TV rows, which have the marks for it.
    val phoneList = com.nuvio.tv.mobile.MobileMode.scaffoldShown && !phoneView.timeline && !visibilityMode && !reorderActive && !copyPickMode && !epgUnassignedOnly
    val partialGuide by viewModel.guideIsPartial.collectAsStateWithLifecycle()
    val guideGeneration by viewModel.guideGeneration.collectAsStateWithLifecycle()
    if (playback.channelKey != null && com.nuvio.tv.ui.screens.settings.MemoryBudget.isLowRamTier) {
        LaunchedEffect(playback.channelKey, guideGeneration, now, settings.epgOffsetMinutes) {
            viewModel.loadChannelWindow(listOfNotNull(playback.channelKey))
        }
    }
    val unassigned = if (epgUnassignedOnly && partialGuide) {
        val profile by viewModel.activeProfileId.collectAsStateWithLifecycle()
        var found by remember(ui.channels, profile, guideGeneration, settings.epgOffsetMinutes) {
            mutableStateOf<List<LiveChannel>?>(null)
        }
        LaunchedEffect(ui.channels, profile, guideGeneration, settings.epgOffsetMinutes, now / 60_000L) {
            viewModel.unassignedChannels(ui.channels)?.let { found = it }
        }
        found
    } else null
    val channels = when {
        visibilityMode -> visibilityChannels
        favoritesMode -> favoritesChannels
        copyPickMode -> copyPickChannels
        reorderActive -> reorderList
        savedOrder != null -> savedOrder!!
        // Keep the original list stable while checking the selected group in SQLite.
        unassigned != null -> unassigned
        epgUnassignedOnly && !partialGuide -> remember(ui.channels, programs) {
            ui.channels.filter { programs[it.key].isNullOrEmpty() }
        }
        else -> ui.channels
    }
    fun finishChannelVisibility() {
        val all = visibilityChannels
        val shown = all.filter { it.key !in pendingHidden }
        val keep = all.getOrNull(row)?.takeIf { it.key !in pendingHidden }
            ?: all.drop(row + 1).firstOrNull { it.key !in pendingHidden }
            ?: all.take(row).lastOrNull { it.key !in pendingHidden }
        val slot = (row - listState.firstVisibleItemIndex).coerceAtLeast(0)
        val slotOffset = listState.firstVisibleItemScrollOffset
        viewModel.saveVisibility(all, pendingHidden)
        val rows = ui.stations?.rows(shown)
        savedOrder = rows?.channels ?: shown
        savedMovedKey = keep?.key
        visibilityMode = false
        row = savedOrder.orEmpty().indexOfFirst { it.key == ui.rowKey(keep?.key, rows) }.coerceAtLeast(0)
        scope.launch {
            delay(40)
            listState.scrollToItem((row - slot).coerceAtLeast(0), if (row - slot >= 0) slotOffset else 0)
            runCatching { gridFocus.requestFocus() }
        }
    }
    fun finishGroupVisibility() {
        if (savingGroupVisibility) return
        val all = groupVisibilityList ?: return
        val hidden = groupHiddenPending
        val previouslyHidden = viewModel.userState.value.hiddenGroups
        val changed = all.map { it.id }.filter { (it in previouslyHidden) != (it in hidden) }
        val selected = viewModel.uiState.value.selectedGroupId
        val at = all.indexOfFirst { it.id == groupVisibilityFocus }
        // Keep the working list on screen until the guide has published the saved groups.
        savingGroupVisibility = true
        scope.launch {
            try {
                val savedGroups = if (changed.isEmpty()) viewModel.uiState.value else {
                    viewModel.saveGroupVisibility(all, hidden)
                    withTimeoutOrNull(1_000L) {
                        viewModel.uiState.first { state ->
                            val visible = state.groups.mapTo(HashSet()) { it.id }
                            changed.all { id -> (id !in visible) == (id in hidden) }
                        }
                    } ?: viewModel.uiState.value
                }
                val visible = savedGroups.groups.mapTo(HashSet()) { it.id }
                val keep = all.getOrNull(at)?.takeIf { it.id !in hidden && it.id in visible }
                    ?: all.drop(at + 1).firstOrNull { it.id !in hidden && it.id in visible }
                    ?: all.take(at.coerceAtLeast(0)).lastOrNull { it.id !in hidden && it.id in visible }
                if (selected in hidden) {
                    viewModel.selectGroup(keep?.id ?: savedGroups.defaultGroupId)
                }
                groupVisibilityList = null
                groupVisibilityFocus = null
                jumpToGroup(keep?.id ?: savedGroups.defaultGroupId)
            } catch (_: java.io.IOException) {
                com.nuvio.tv.livetv.record.LiveTvNotice.show(noticeContext.getString(R.string.iptv_guide_notice_visibility_not_saved))
            } finally {
                savingGroupVisibility = false
            }
        }
    }
    val selectedGroupTitle = ui.groups.firstOrNull { it.id == ui.selectedGroupId }?.title ?: noticeContext.getString(R.string.iptv_guide_assign_all_channels)
    // The group on screen gets its listings for every day ahead (Guide Days Ahead), in the
    // background, so scrolling ahead in it doesn't run out after half a day.
    // Also after a guide update, which keeps only the hours around now in memory.
    // A new block starts every eight rows, so moving one row rarely schedules more I/O.
    val rangeStep = row / 8
    val rangeKeys = remember(channels, rangeStep) {
        val from = (rangeStep * 8 - 8).coerceIn(0, channels.size)
        channels.subList(from, minOf(from + 40, channels.size)).map { it.key }
    }
    val windowDuration = guideWindowMs(settings)
    if (!fullscreen) StalkerGuideRows(viewModel, listState, channels,
        if (now in windowStart until windowStart + windowDuration) floorSlot(now) else windowStart)
    LaunchedEffect(windowStart, windowDuration, rangeKeys, guideGeneration, settings.epgOffsetMinutes) {
        viewModel.ensureGuideRange(windowStart - 2 * 3_600_000L,
            windowStart + windowDuration + 6 * 3_600_000L, rangeKeys)
    }
    if (!legacyGuide && !fullscreen && rangeKeys.isNotEmpty()) {
        LaunchedEffect(rangeKeys, guideGeneration, settings.epgOffsetMinutes, settings.epgFutureDays) {
            delay(400)
            viewModel.ensureGroupFullRange(rangeKeys)
        }
    }

    // A different group opens at its top. (It used to jump to the playing channel when that
    // channel was in the group too, e.g. after playing it from Favorites.) Opening Live TV and
    // coming back from full screen still land on the playing channel: that goes through
    // highlightKey below. The list just changing size keeps the cursor where it is.
    var cursorGroupId by remember { mutableStateOf<String?>(null) }
    var previousRows by remember { mutableStateOf(emptyList<LiveChannel>()) }
    var previouslyGrouped by remember { mutableStateOf(false) }
    LaunchedEffect(ui.selectedGroupId, channels.size, ui.stations) {
        val keep = if (previouslyGrouped || ui.stations != null) previousRows.getOrNull(row)?.key else null
        previousRows = channels
        previouslyGrouped = ui.stations != null
        if (highlightKey != null) return@LaunchedEffect
        val groupChanged = cursorGroupId != null && cursorGroupId != ui.selectedGroupId
        val first = cursorGroupId == null
        cursorGroupId = ui.selectedGroupId
        if (groupChanged) {
            row = 0
            listState.scrollToItem(0)
        } else if (first) {
            val playingKey = ui.rowKey(playback.channelKey)
            val playingIdx = if (playingKey == null) -1 else channels.indexOfFirst { it.key == playingKey }
            row = if (playingIdx >= 0) playingIdx else row.coerceIn(0, (channels.size - 1).coerceAtLeast(0))
            listState.scrollToItem((row - 2).coerceAtLeast(0))
        } else {
            val at = ui.rowKey(keep)?.let { key -> channels.indexOfFirst { it.key == key } } ?: -1
            row = if (at >= 0) at else row.coerceIn(0, (channels.size - 1).coerceAtLeast(0))
        }
    }
    // Keep the window anchored on "now" while the user is not browsing ahead.
    LaunchedEffect(now) {
        if (column == GuideColumn.CHANNEL) {
            windowStart = floorSlot(now)
            cursorMs = now
        }
    }
    val headerMultiviewFocus = remember { FocusRequester() }
    val headerRecordingsFocus = remember { FocusRequester() }
    // Opening Live TV from the menu: show the group list on the group you last watched in.
    // Coming back from full screen: stay on the channel.
    LaunchedEffect(Unit) {
        delay(150)
        if (fullscreenComing || fullscreen) return@LaunchedEffect
        // Back from Multiview or Recordings: the header button that opened it.
        when (GuideHeaderReturn.take()) {
            GuideHeaderReturn.MULTIVIEW -> if (headerMultiviewFocus.tryRequestFocus()) return@LaunchedEffect
            GuideHeaderReturn.RECORDINGS -> if (headerRecordingsFocus.tryRequestFocus()) return@LaunchedEffect
        }
        val returning = viewModel.consumeReturningFromFullscreen()
        val toGroups = returning && viewModel.consumeGroupsOnReturn()
        if (returning && !toGroups) {
            nameFocus = viewModel.settings.value.browseByChannelName
            runCatching { gridFocus.requestFocus() }
        } else {
            val loaded = viewModel.awaitGroups()
            // "Open on" Favorites or Default group: opening Live TV starts there every time
            // (not the group from earlier in this session, or the last channel's group).
            if (!returning && viewModel.settings.value.openGroup != OpenGroup.LAST && loaded != null) {
                viewModel.selectGroup(viewModel.openingGroupId(loaded))
            }
            delay(100)
            focusGroupsOnOpen = true
        }
    }
    LaunchedEffect(numberBuffer) {
        if (numberBuffer.isEmpty()) return@LaunchedEffect
        delay(1_200)
        val n = numberBuffer.toIntOrNull()
        numberBuffer = ""
        if (n != null) {
            val idx = channels.indexOfFirst { it.number == n }
            if (idx >= 0) {
                row = idx
            } else {
                viewModel.channelByNumber(n)?.let { target ->
                    viewModel.selectGroup(ui.groupFor(target))
                    highlightKey = target.key
                }
            }
        }
    }

    /** Leaving full screen for the guide with the preview window off: playing stops (nothing to see it in). */
    fun stopIfNoPreview() {
        if (settings.showPreview) return
        stoppedKey = playback.channelKey
        viewModel.playback.stop()
    }
    /** Stop playback (the remote's Stop button or a button given that action), preview or not. */
    fun stopPlaying() {
        if (playback.channelKey == null) return
        stoppedKey = playback.channelKey
        viewModel.playback.stop()
    }
    fun focusGroups() {
        groupsOpen = true
        // If the group on screen sits in a folded playlist, unfold it so it can take focus.
        ui.groups.firstOrNull { it.id == ui.selectedGroupId }?.sourceId?.let { src ->
            if (src in viewModel.collapsedPlaylists.value) viewModel.togglePlaylistCollapsed(src)
        }
        scope.launch {
            // Let an unfolded playlist's groups appear first.
            repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            // Where the group really is in the list. With playlist headings, the headings are
            // rows too and folded playlists' groups aren't, so counting groups alone pointed
            // somewhere else: on a second playlist the group was never scrolled into view, and
            // Left from the channels (or from full screen) couldn't reach the groups at all.
            val idx = groupListIndex(
                ui.groups, ui.selectedGroupId, settings.groupPlaylistHeadings, viewModel.collapsedPlaylists.value
            ).coerceAtLeast(0)
            // Only a tile that is wholly on screen is left where it is: one that is partly cut off
            // would be scrolled into view by a fraction of a row, out of line with the channels.
            val gInfo = groupsListState.layoutInfo
            val visible = gInfo.visibleItemsInfo
                .filter { it.offset >= gInfo.viewportStartOffset && it.offset + it.size <= gInfo.viewportEndOffset }
                .map { it.index }
            if (idx !in visible) runCatching { groupsListState.scrollToItem((idx - 3).coerceAtLeast(0)) }
            // Try a few times: the group's tile has to be on screen before it can take focus.
            for (attempt in 0 until 4) {
                repeat(3) { androidx.compose.runtime.withFrameNanos { } }
                if (fullscreenComing || fullscreen) break
                if (groupsFocus.tryRequestFocus()) break
                runCatching { groupsListState.scrollToItem((idx - 3).coerceAtLeast(0)) }
            }
        }
    }
    /**
     * Where Live TV lands when it opens, and when you come back to it: the group list, or with
     * Hold Left for Groups on, the guide itself (the group list then opens only on a held Left).
     */
    fun focusGuideOrGroups() {
        // A phone opens on the channels: the group list beside them left the shows too little room.
        if (!settings.groupsOnHoldLeft && !com.nuvio.tv.mobile.MobileMode.scaffoldShown) { focusGroups(); return }
        groupsOpen = false
        nameFocus = settings.browseByChannelName
        scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
    }

    // The group tiles line up with the channel rows because both lists only ever move a whole
    // row at a time (the group list does it in `stepGroup`, like the channel list's `moveRow`).
    // Nothing slides the group list into line afterwards any more: that slide was the jump.

    LaunchedEffect(windowStart < System.currentTimeMillis() - 6 * 3_600_000L, row / 6, channels.size) {
        if (windowStart >= System.currentTimeMillis() - 6 * 3_600_000L || channels.isEmpty()) return@LaunchedEffect
        delay(300)
        val from = (row - 6).coerceAtLeast(0)
        val to = (row + 14).coerceAtMost(channels.size)
        viewModel.loadCatchupArchive(channels.subList(from, to))
    }
    // Channels on screen with nothing from the guide file: ask the provider's API for them.
    LaunchedEffect(row / 6, channels, guideGeneration, status.loadedOnce) {
        if (channels.isEmpty() || (!status.loadedOnce && guideGeneration == 0)) return@LaunchedEffect
        delay(600)
        val from = (row - 6).coerceAtLeast(0)
        val to = (row + 14).coerceAtMost(channels.size)
        viewModel.loadMissingListings(channels.subList(from, to))
    }
    // Leaving full screen: the guide lands on the channel you were watching (in its group,
    // at the current time), not where you'd been browsing before going full screen.
    LaunchedEffect(exitFullscreenTick) {
        if (exitFullscreenTick == 0) return@LaunchedEffect
        val spot = savedSpot
        savedSpot = null
        val playing = playback.channelKey ?: stoppedKey
        stoppedKey = null
        if (playing != null) {
            // The group you watched it in (a Quick Channels list: Favorites, your own group…) if it
            // was another one; else stay in the group you were in if the channel's there;
            // otherwise its own group.
            val u = viewModel.userState.value
            val watchedIn = u.lastGroupId
            val playingCh = viewModel.channelByKey(playing)
            val origin = viewModel.backupReturn(playing, ui)
            if (origin != null) {
                if (origin.group != ui.selectedGroupId) viewModel.selectGroup(origin.group)
            } else if (watchedIn != null && watchedIn != ui.selectedGroupId && playingCh != null &&
                ui.groups.any { it.id == watchedIn } && channelInGroup(playingCh, watchedIn, u)
            ) {
                viewModel.selectGroup(watchedIn)
            } else if (channels.none { it.key == ui.rowKey(playing) }) {
                viewModel.displayChannels.value.firstOrNull { it.key == playing }?.groupId?.let { viewModel.selectGroup(it) }
            }
            highlightKey = origin?.row ?: playing
            windowStart = floorSlot(System.currentTimeMillis())
        } else if (spot != null) {
            viewModel.selectGroup(spot.first)
            spot.second?.let { highlightKey = it }
        }
        groupsOpen = false
        delay(80)
        runCatching { gridFocus.requestFocus() }
    }
    // Phone: a channel turns with it, full screen sideways and over the list upright (PhoneTurn.kt, GuidePhonePreview.kt)
    val phonePreview = com.nuvio.tv.mobile.MobileMode.scaffoldShown && settings.showPreview && playback.channelKey != null && !fullscreen
    val phoneTurn = com.nuvio.tv.mobile.rememberPhoneLiveTurn(
        settings.showPreview && playback.channelKey != null && viewModel.catchup.collectAsStateWithLifecycle().value?.recordingId == null &&
            !com.nuvio.tv.livetv.sports.SportsLaunch.isWatchingFromSports, fullscreen
    ) { full -> fullscreenComing = false; fullscreenShown = full; if (!full) exitFullscreenTick++ }
    LaunchedEffect(fullscreen) { LiveTvFullscreen.active.value = fullscreen }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            LiveTvFullscreen.active.value = false
            com.nuvio.tv.livetv.sports.SportsLaunch.dropReturn()
        }
    }
    // Full screen asked for from elsewhere (home screen row, reminders, search…).
    val fullscreenRequests by LiveTvFullscreen.requests.collectAsStateWithLifecycle()
    LaunchedEffect(fullscreenRequests) {
        if (com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.value != null) return@LaunchedEffect
        if (!LiveTvFullscreen.pending) return@LaunchedEffect
        fullscreenComing = true
        fullscreenShown = true
        LiveTvFullscreen.pending = false
        // A recording picked in Recordings or the Calendar.
        com.nuvio.tv.livetv.record.RecordingLaunch.take()?.let { r ->
            if (!viewModel.playRecording(r.recordingId, r.fromStart, r.poster)) {
                com.nuvio.tv.livetv.record.LiveTvNotice.show(
                    noticeContext.getString(
                        if (viewModel.recordingStillStarting(r.recordingId)) com.nuvio.tv.R.string.iptv_guide_recording_still_starting
                        else com.nuvio.tv.R.string.iptv_guide_recording_cant_play
                    )
                )
                fullscreenShown = false
                com.nuvio.tv.livetv.record.RecordingLaunch.takeReturn()?.let { onReturnTo(it) }
                fullscreenComing = false
                return@LaunchedEffect
            }
        }
        // Sports: a replay asked for while the guide was already open.
        com.nuvio.tv.livetv.sports.SportsLaunch.takeCatchup()?.let { c ->
            viewModel.sportsChannelByKey(c.channelKey)?.let { ch -> viewModel.playCatchup(ch, c.program) }
        }
    }
    LaunchedEffect(focusGroupsOnOpen) {
        if (focusGroupsOnOpen) {
            focusGroupsOnOpen = false
            focusGuideOrGroups()
        }
    }

    // Moving through the group column shows that group straight away (Search opens on OK).
    LaunchedEffect(pendingGroupId) {
        val id = pendingGroupId ?: return@LaunchedEffect
        delay(350)
        if (id != ChannelGroup.SEARCH && id != ui.selectedGroupId) {
            viewModel.selectGroup(id)
            row = 0
            column = GuideColumn.CHANNEL
            windowStart = floorSlot(now)
            cursorMs = now
        }
    }

    // Opening Live TV (or coming back from full screen):
    //  1. "Auto-play last channel" (once per app launch) goes straight to full screen.
    //  2. Otherwise, if something is already playing, highlight it.
    //  3. Otherwise "Resume last channel in preview" starts the last channel in the preview.
    LaunchedEffect(Unit) {
        if (sportsHandoffOnOpen || com.nuvio.tv.livetv.sports.SportsWatchLaunch.singleHandoff.value != null) return@LaunchedEffect
        // Sports: "Watch from the start" on a game (a replay through the channel's catch-up).
        com.nuvio.tv.livetv.sports.SportsLaunch.takeCatchup()?.let { c ->
            val ch = viewModel.sportsChannelByKey(c.channelKey)
            if (ch != null && viewModel.playCatchup(ch, c.program)) {
                goFullscreen()
                return@LaunchedEffect
            }
        }
        if (viewModel.playbackState.value.channelKey == null) viewModel.autoPlayCandidate()?.let { ch ->
            viewModel.preview(ch, startFullscreen = true)
            goFullscreen()
            return@LaunchedEffect
        }
        val target = viewModel.channelByKey(viewModel.playbackState.value.channelKey)
            ?: viewModel.resumeCandidate()?.also { viewModel.preview(it) }
            ?: return@LaunchedEffect
        // Only change group when coming back from full screen, or when "Open on" is Last group.
        // Then it's the group you watched in (a custom group stays a custom group), not the
        // channel's original playlist group. With Favorites / Default group the channel is only
        // highlighted when it's in the group Live TV opened on.
        val fromFullscreen = viewModel.isReturningFromFullscreen()
        val mayChangeGroup = fromFullscreen || viewModel.settings.value.openGroup == OpenGroup.LAST
        val group = viewModel.groupToShow(target, fromMenu = !fromFullscreen)
        if (group != null) {
            if (!mayChangeGroup) return@LaunchedEffect
            viewModel.selectGroup(group)
        }
        highlightKey = viewModel.backupReturn(target.key)?.row ?: target.key
    }
    LaunchedEffect(highlightKey, channels) {
        val key = highlightKey ?: return@LaunchedEffect
        val targetKey = ui.rowKey(key)
        val idx = channels.indexOfFirst { it.key == targetKey }
        if (idx < 0) return@LaunchedEffect
        row = idx
        column = GuideColumn.CHANNEL
        cursorGroupId = ui.selectedGroupId
        listState.scrollToItem((idx - 2).coerceAtLeast(0))
        highlightKey = null
    }

    // Back: leave program browsing, then leave a group for All channels, then open Nuvio's menu.
    val sidebarExpanded = com.nuvio.tv.LocalSidebarExpanded.current
    val openSidebar = com.nuvio.tv.LocalOpenSidebar.current
    // Right from Nuvio's menu back into Live TV: back to the group you left from. Left to
    // itself, the highlight went to whatever tile sat level with the menu item (often several
    // groups up, or the search button at the top of the list).
    var sidebarWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(sidebarExpanded) {
        if (sidebarExpanded) sidebarWasOpen = true
        else if (sidebarWasOpen) {
            sidebarWasOpen = false
            if (!fullscreen) focusGuideOrGroups()
        }
    }
    val backHeld = (androidx.compose.ui.platform.LocalContext.current as? com.nuvio.tv.MainActivity)?.longPressBackHeld
    BackHandler(enabled = !sidebarExpanded && !(com.nuvio.tv.mobile.MobileMode.scaffoldShown && !groupsOpen && ui.selectedGroupId != ChannelGroup.SEARCH && (phoneList || column == GuideColumn.CHANNEL))) {
        // Fork: a Back the full-screen player already acted on reaches here again as a back
        // callback once the player is gone (it skips the key swallow); it must not open the menu.
        if (backHeld?.value == true) return@BackHandler
        when {
            column == GuideColumn.PROGRAM -> {
                column = GuideColumn.CHANNEL
                windowStart = floorSlot(now)
                cursorMs = now
            }
            // Browse by channel name: from the shows, Back goes to the channel name first.
            settings.browseByChannelName && !nameFocus && !groupsOpen -> nameFocus = true
            // Back from search results: the group you were in before searching.
            ui.selectedGroupId == ChannelGroup.SEARCH && !groupsOpen -> {
                viewModel.leaveSearch()
                row = 0
                column = GuideColumn.CHANNEL
                windowStart = floorSlot(now)
                cursorMs = now
                scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
            }
            // Back from the channels: the group list, with the group you're in highlighted.
            !groupsOpen && !settings.groupsOnHoldLeft -> focusGroups()
            else -> openSidebar()
        }
    }

    fun findInNuvio(program: EpgProgram, channel: LiveChannel?) {
        // One clear match: its page in Nuvio. Otherwise search (for a series with a
        // "Show - Episode" title, the show's name).
        viewModel.findInNuvio(program, channel, onTitle = onOpenNuvioTitle) { title ->
            LiveTvSearchBridge.request(title)
            onFindInNuvio()
        }
    }

    val focusedChannel = channels.getOrNull(row)
    val focusedPrograms = rememberGuidePrograms(
        focusedChannel, (displayPrograms[focusedChannel?.key] ?: programs[focusedChannel?.key]).orEmpty(),
        now, settings.epgPastHours,
    )

    fun blockAt(list: List<EpgProgram>, at: Long): GuideBlock {
        list.firstOrNull { at >= it.startMs && at < it.stopMs }?.let { return GuideBlock(it.startMs, it.stopMs, it) }
        // A gap between two listed shows: the whole gap is one block (one highlight, one press
        // of Right to get past it), like a show with no information.
        val before = list.lastOrNull { it.stopMs <= at }
        val after = list.firstOrNull { it.startMs > at }
        // Already aired on a catch-up channel: an hour at a time, so each part can be replayed.
        if (at < now && focusedChannel?.catchup != null) {
            val hourStart = at - Math.floorMod(at, 3_600_000L)
            val s = maxOf(hourStart, before?.stopMs ?: Long.MIN_VALUE)
            val e = minOf(hourStart + 3_600_000L, after?.startMs ?: Long.MAX_VALUE, now)
            if (e > s) return GuideBlock(s, e, null)
        }
        if (before != null && after != null) return GuideBlock(before.stopMs, after.startMs, null)
        // Before the first or after the last listing (or no listings at all): 30 minute slots,
        // trimmed against the neighbouring show.
        var s = floorSlot(at)
        var e = s + SLOT_MS
        before?.let { if (it.stopMs > s) s = it.stopMs }
        after?.let { if (it.startMs < e) e = it.startMs }
        return GuideBlock(s, e, null)
    }

    val focusTime = if (column == GuideColumn.PROGRAM) cursorMs else now
    val focusedBlock = remember(focusedChannel, focusedPrograms, focusTime, now) {
        focusedChannel?.let { blockAt(focusedPrograms, focusTime) }
    }
    val focusedBlockState = androidx.compose.runtime.rememberUpdatedState(focusedBlock) // Read by the focused guide row only
    // A future portal listing may gain its archive id only after it airs. Refresh the
    // selected past schedule when browsing it; opening the guide does not fan out requests.
    LaunchedEffect(focusedChannel?.key, focusedBlock?.program?.startMs, focusedBlock?.program?.channelNameSchedule,
        focusedBlock?.program?.providerSourceIdentity, focusedBlock?.program?.providerProgramId, column) {
        val channel = focusedChannel ?: return@LaunchedEffect
        val program = focusedBlock?.program ?: return@LaunchedEffect
        if (program.channelNameSchedule != null || column != GuideColumn.PROGRAM || channel.stalkerRef == null ||
            program.stopMs > System.currentTimeMillis() || (!program.providerProgramId.isNullOrBlank() &&
                program.providerSourceIdentity == channel.stalkerRef.sourceIdentity)
        ) return@LaunchedEffect
        delay(300)
        viewModel.ensureChannelSchedule(channel.key)
    }

    // Poster for the highlighted show in the info panel (what Nuvio's catalogs would show).
    // While browsing the group list, the info panel stays on what's playing in the preview;
    // it only follows the highlight when you're moving through the channels themselves.
    val browsingGroups = groupsOpen && !gridFocused
    val playingChannel = if (browsingGroups) viewModel.shownChannel(playback.channelKey) else null
    val playingRowKey = remember(playback.channelKey, ui, viewModel.activeProfileId.value) {
        viewModel.backupReturn(playback.channelKey, ui)?.takeIf { it.group == ui.selectedGroupId }?.row
    }
        ?: ui.rowKey(playback.channelKey ?: if (!settings.showPreview) user.lastChannelKey else null)
    val headerChannel = if (browsingGroups && playingChannel != null) playingChannel else focusedChannel
    val headerBlock = if (browsingGroups && playingChannel != null) {
        val headerPrograms = if (playingChannel.key == focusedChannel?.key) focusedPrograms
        else rememberGuidePrograms(playingChannel, (displayPrograms[playingChannel.key] ?: programs[playingChannel.key]).orEmpty(), now, settings.epgPastHours)
        blockAt(headerPrograms, now)
    } else focusedBlock
    val rowFocusedBlock by androidx.compose.runtime.rememberUpdatedState(focusedBlock)
    val headerProgramKey = headerChannel?.key to headerBlock?.program?.startMs
    val headerPoster by androidx.compose.runtime.produceState<String?>(initialValue = null, headerProgramKey, headerBlock?.program?.channelNameSchedule, viewModel.matchFixes.collectAsState().value) {
        value = null
        if (!settings.showProgramDetails || headerBlock?.program?.channelNameSchedule != null) return@produceState
        // 24/7 channels with no real listings (no guide, or one long block named after the
        // channel): the show's poster, by the channel's name.
        val ch = headerChannel
        if (ch != null && com.nuvio.tv.livetv.data.LiveTvPosterResolver.isChannelFiller(ch, headerBlock?.program)) {
            delay(if (legacyGuide) 800L else 250L)
            value = viewModel.channelPoster(ch, headerBlock?.program)
            return@produceState
        }
        val p = headerBlock?.program ?: return@produceState
        // Your poster service's poster; the guide's own image for the show only if it has none.
        // (The channel logo shows meanwhile, so one picture doesn't flash into another.)
        if (LiveTvRepository.isPlaceholderTitle(p.title)) return@produceState // channel logo
        delay(if (legacyGuide) 800L else 250L) // don't look up every show while scrolling quickly (slower on Android 8.0)
        value = viewModel.posterFor(p.title, p, headerChannel) ?: p.icon?.takeIf { it.isNotBlank() }
    }

    fun ensureRowVisible(target: Int) {
        scope.launch {
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            if (visible.isEmpty()) return@launch
            // The first row wholly on screen: at the bottom of a list that's a little taller than
            // the screen, the top row is partly hidden behind the timeline. Going back up to it
            // (or wrapping round from the bottom) used to leave it there, cut off.
            val first = visible.firstOrNull { it.offset >= info.viewportStartOffset }?.index ?: visible.first().index
            val fullyVisible = visible.count { it.offset >= info.viewportStartOffset && it.offset + it.size <= info.viewportEndOffset }
            val last = first + (fullyVisible - 1).coerceAtLeast(0)
            when {
                target < first -> listState.scrollToItem(target)
                target > last -> listState.scrollToItem((target - fullyVisible + 1).coerceAtLeast(0))
            }
        }
    }
    LaunchedEffect(savedOrder, ui.channels) {
        val order = savedOrder ?: return@LaunchedEffect
        if (ui.channels.map { it.key } != order.map { it.key }) {
            delay(3_000) // the reload normally arrives well before this
        }
        val moved = savedMovedKey
        savedOrder = null
        savedMovedKey = null
        val movedKey = ui.rowKey(moved)
        val idx = ui.channels.indexOfFirst { it.key == movedKey }
        if (idx >= 0) {
            row = idx
            ensureRowVisible(idx)
        }
    }

    fun playChannel(ch: LiveChannel, station: LiveChannel? = null) {
        val selectedRow = station?.key ?: ch.key
        val alreadyPreviewing = playback.channelKey != null && playingRowKey == selectedRow && playback.catchupTitle == null
        val startFullscreen = !settings.showPreview || settings.openFullscreenOnSelect || alreadyPreviewing
        if (station != null) {
            if (playback.channelKey != ch.key || playback.catchupTitle != null) viewModel.previewBackup(ch, station, startFullscreen)
        } else if (!alreadyPreviewing || playback.channelKey == ch.key) {
            viewModel.previewGuideChannel(ch, startFullscreen = startFullscreen)
        }
        if (startFullscreen) goFullscreen()
    }

    var tapNonce by remember { mutableIntStateOf(0) } // A touch on the guide
    fun activate() {
        if (!ui.hasSources) { onOpenSettings(); return }
        val ch = focusedChannel ?: return
        if (column == GuideColumn.CHANNEL) { playChannel(ch); return }
        val block = focusedBlock ?: return
        when {
            now >= block.startMs && now < block.stopMs -> playChannel(ch)
            block.stopMs <= now && block.program != null &&
                CatchupUrlBuilder.isAvailable(ch, block.program, now) -> {
                if (viewModel.playCatchup(ch, block.program)) goFullscreen()
            }
            // A time with nothing listed (or only "No information"): replayed by the clock,
            // named after the channel. Portals replay listed shows only.
            block.stopMs <= now && block.program == null && ch.stalkerRef == null &&
                CatchupUrlBuilder.isAvailable(ch.catchup, block.startMs, now) -> {
                if (viewModel.playCatchup(ch, EpgProgram(startMs = block.startMs, stopMs = block.stopMs, title = ch.name))) goFullscreen()
            }
            else -> { infoFromMenu = false; infoTarget = MenuTarget(ch, block) }
        }
    }

    LaunchedEffect(tapNonce) { if (tapNonce > 0) activate() } // Fork; a hold opens the menu Hold OK does on a TV
    var holdNonce by remember { mutableIntStateOf(0) }
    LaunchedEffect(holdNonce) {
        if (holdNonce > 0) focusedChannel?.let { menuOnInfo = false; menuTarget = MenuTarget(it, focusedBlock) }
    }

    fun moveRow(delta: Int) {
        if (channels.isEmpty()) return
        row = when {
            // One step past the end wraps around; paging stops at the ends.
            delta == 1 && row == channels.lastIndex -> 0
            delta == -1 && row == 0 -> channels.lastIndex
            else -> (row + delta).coerceIn(0, channels.lastIndex)
        }
        ensureRowVisible(row)
    }

    // The cursor is always on a program. "CHANNEL" now just means "resting on what's on now"
    // (the guide keeps following the clock); "PROGRAM" means browsing ahead or back in time.
    fun moveRight() {
        if (focusedChannel == null) return
        if (column == GuideColumn.CHANNEL) {
            column = GuideColumn.PROGRAM
            cursorMs = now
        }
        val block = blockAt(focusedPrograms, cursorMs)
        val limit = now + settings.epgFutureDays * 24L * 60 * 60 * 1000
        if (block.stopMs >= limit) return
        cursorMs = block.stopMs
        while (cursorMs >= windowStart + guideWindowMs(settings) - SLOT_MS / 2) windowStart += SLOT_MS
    }

    fun resetToNow() {
        column = GuideColumn.CHANNEL
        windowStart = floorSlot(now)
        cursorMs = now
    }

    /** Phone: puts the cursor where the finger is ([across] the shows, null on the channel). */
    fun phonePoint(at: Int, across: Float?) {
        row = at
        column = if (across == null) GuideColumn.CHANNEL else GuideColumn.PROGRAM
        if (across != null) cursorMs = if (phoneList) now else windowStart + (across * guideWindowMs(settings)).toLong()
    }
    val pickGroup: (ChannelGroup) -> Unit = { g ->
        if (g.locked) {
            // Parental controls: ask for the PIN first.
            pinGroup = g
            pinWrong = false
        } else if (g.id == ChannelGroup.SEARCH) {
            LiveTvSearchBridge.origin.value = LiveTvSearchBridge.GUIDE
            onOpenNuvioSearch()
        } else {
            viewModel.selectGroup(g.id) // Also the group on the screen: another may be on its way
            if (g.id != ui.selectedGroupId) row = 0
            resetToNow()
            groupsOpen = false
            nameFocus = settings.browseByChannelName
            scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
        }
    }

    /** True when the cursor is on what's on now. */
    fun isAtNow(): Boolean {
        if (focusedChannel == null) return true
        if (column == GuideColumn.CHANNEL) return true
        val b = blockAt(focusedPrograms, cursorMs)
        return now >= b.startMs && now < b.stopMs
    }

    /**
     * Left. A tap on what's on now opens the groups (catch-up or not). Holding Left on a
     * catch-up channel goes back into earlier shows; once you're there, each Left steps back.
     */
    fun moveLeft(held: Boolean = false) {
        // Hold Left for Groups: a tap leaves for the menu, a hold opens the groups (once).
        fun leaveLeft() {
            when {
                !settings.groupsOnHoldLeft -> if (settings.browseByChannelName) nameFocus = true else focusGroups()
                held -> if (!groupsOpen) { swallowHeldLeft = true; focusGroups() }
                settings.browseByChannelName && !nameFocus -> nameFocus = true
                else -> openSidebar()
            }
        }
        val ch = focusedChannel ?: run {
            // An empty group (Favorites with nothing in it, a search with no results): the
            // screen says "Press left to pick another group", so Left has to open the groups.
            if (!held || settings.groupsOnHoldLeft) leaveLeft()
            return
        }
        val from = if (column == GuideColumn.CHANNEL) now else cursorMs
        val block = blockAt(focusedPrograms, from)
        val atNow = now >= block.startMs && now < block.stopMs
        val earliest = if (ch.catchup != null) {
            floorSlot(now - (ch.catchup.days.coerceAtMost(14) * 24L * 60 * 60 * 1000).coerceAtMost(settings.epgPastHours * 60L * 60 * 1000))
        } else floorSlot(now)
        if (atNow && (!held || settings.groupsOnHoldLeft)) {
            resetToNow()
            leaveLeft()
            return
        }
        // At the oldest show (or no catch-up on this channel): a tap opens the groups; holding
        // just stays put.
        if (block.startMs <= earliest || (ch.catchup == null && block.startMs <= now)) {
            if (!held || settings.groupsOnHoldLeft) {
                resetToNow()
                leaveLeft()
            }
            return
        }
        column = GuideColumn.PROGRAM
        cursorMs = block.startMs - 1
        while (cursorMs < windowStart) windowStart -= SLOT_MS
        // Stepping back onto what's on now: rest there, so the next Left opens the groups.
        val landed = blockAt(focusedPrograms, cursorMs)
        if (now >= landed.startMs && now < landed.stopMs && ch.catchup == null) resetToNow()
    }

    CompositionLocalProvider(LocalGuideDarkness provides settings.guideInfoBackground) {
    val remoteContext = androidx.compose.ui.platform.LocalContext.current
    val hostActivity = remoteContext as? com.nuvio.tv.MainActivity
    // Where the preview window is (the video view sits there when not full screen).
    var rootBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var previewBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var headerGlassBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    // Only a Back press that *started* in the guide counts as "hold Back" here.
    var backPressStartedHere by remember { mutableStateOf(false) }
    // Guide left alone for 2 minutes while a channel plays in the preview, with the guide itself
    // on screen (not a menu, a dialog or the side menu): back to full screen.
    var lastKeyAt by remember { mutableStateOf(System.currentTimeMillis()) }
    var guideHasFocus by remember { mutableStateOf(false) }
    val windowFocused = androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val idleMinutes = GUIDE_IDLE_FULL_SCREEN_MINUTES
    // Coming back from full screen or closing a dialog starts the wait again.
    if (windowFocused && guideHasFocus && gridFocused && !fullscreen && !groupsOpen && !guideGearOpen &&
        !visibilityMode && !favoritesMode && !copyPickMode && !reorderActive && !epgUnassignedOnly) {
        focusedChannel?.let { stationChecks(viewModel, it.key, ui.alternatives(it.key)) }
    }
    LaunchedEffect(windowFocused, fullscreen) { lastKeyAt = System.currentTimeMillis() }
    // The ⚙ panel open counts as in use, and never stays up over full screen.
    LaunchedEffect(fullscreen) {
        if (fullscreen) {
            guideGearOpen = false
            guideFiltersOpen = false
        }
    }
    LaunchedEffect(idleMinutes, lastKeyAt, fullscreen, guideHasFocus, windowFocused, playback.channelKey, guideGearOpen, stationPicker) {
        if (idleMinutes <= 0 || fullscreen || guideGearOpen || stationPicker != null || !guideHasFocus || !windowFocused || playback.channelKey == null) return@LaunchedEffect
        val wait = idleMinutes * 60_000L - (System.currentTimeMillis() - lastKeyAt)
        delay(wait.coerceAtLeast(5_000L))
        if (viewModel.playbackState.value.channelKey == null || viewModel.playbackState.value.error != null) return@LaunchedEffect
        com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Guide left alone for $idleMinutes min: full screen")
        // Same as going full screen yourself: remember where you were, and use the playing
        // channel's group so Up / Down work from it.
        savedSpot = ui.selectedGroupId to focusedChannel?.key
        viewModel.channelByKey(viewModel.playbackState.value.channelKey)?.let { playing ->
            viewModel.groupToShow(playing)?.let { viewModel.selectGroup(it) }
        }
        goFullscreen()
    }
    fun returnToPlaying() {
        savedSpot = ui.selectedGroupId to focusedChannel?.key
        scope.launch {
            viewModel.channelByKey(playback.channelKey)?.let { playing ->
                viewModel.groupToShow(playing)?.let { viewModel.selectGroup(it) }
            }
            goFullscreen()
        }
    }
    FrameMeter("Guide")
    androidx.compose.runtime.CompositionLocalProvider(
        LocalShowDetails provides { key, p -> viewModel.details(key, p) },
        LocalGuideDetailsVersion provides GuideDetailsVersion(guideGeneration, settings.epgOffsetMinutes),
        LocalChannelAbout provides { ch, title -> viewModel.channelAbout(ch, title) },
        LocalRepeatLiveTextMarquee provides false
    ) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .guideBackdrop(settings.guideBackdrop)
            .onGloballyPositioned { rootBounds = it.boundsInRoot() }
            .onFocusChanged {
                if (it.hasFocus && !guideHasFocus) lastKeyAt = System.currentTimeMillis()
                guideHasFocus = it.hasFocus
            }
            .onPreviewKeyEvent { e ->
                lastKeyAt = System.currentTimeMillis()
                // Full screen handles its own keys.
                if (fullscreen) return@onPreviewKeyEvent false
                // The rest of a held Left that opened the groups: let go first, or it would carry on into the menu.
                if (swallowHeldLeft && e.key == Key.DirectionLeft) {
                    if (e.type == KeyEventType.KeyUp) swallowHeldLeft = false
                    return@onPreviewKeyEvent true
                }
                val playingNow = playback.channelKey != null
                // Play/Pause on the remote: straight to full screen on what's playing. Works on
                // every remote, including ones that can't report a held Back button.
                if (e.type == KeyEventType.KeyDown && playingNow && e.nativeKeyEvent.repeatCount == 0 &&
                    (e.key == Key.MediaPlayPause || e.key == Key.MediaPlay)
                ) {
                    returnToPlaying()
                    return@onPreviewKeyEvent true
                }
                // Stop on the remote: stops the preview.
                if (e.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_MEDIA_STOP) {
                    if (e.type == KeyEventType.KeyDown && playingNow && e.nativeKeyEvent.repeatCount == 0) stopPlaying()
                    return@onPreviewKeyEvent playingNow
                }
                // Hold Back: straight back to full screen on what's playing.
                if (e.key != Key.Back) return@onPreviewKeyEvent false
                val native = e.nativeKeyEvent
                when {
                    e.type == KeyEventType.KeyDown && native.repeatCount == 0 && !native.isLongPress -> {
                        backPressStartedHere = true
                        false
                    }
                    // Remotes that repeat a held button: act while it's still held.
                    e.type == KeyEventType.KeyDown -> {
                        if (!backPressStartedHere || !playingNow) return@onPreviewKeyEvent false
                        backPressStartedHere = false
                        // Nuvio then swallows the rest of this Back press (so letting go doesn't
                        // also count as a normal Back and leave full screen again).
                        hostActivity?.longPressBackHeld?.value = true
                        returnToPlaying()
                        true
                    }
                    // Remotes that don't repeat (many Fire TV and Google TV remotes): a press
                    // held for half a second or more counts as "hold", judged on release.
                    e.type == KeyEventType.KeyUp -> {
                        val started = backPressStartedHere
                        backPressStartedHere = false
                        if (started && playingNow && native.eventTime - native.downTime >= 500) {
                            returnToPlaying()
                            true
                        } else false
                    }
                    else -> false
                }
            }
    ) {
        BoxPart { // Its own part of the guide screen (see [BoxPart]).
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (menuStyle == LiveMenuStyle.MODERN_BLUR) Modifier.hazeSource(state = panelHaze)
                    else Modifier
                )
        ) {
            // ---------------------------------------------------------------- header
            if (phonePreview) GuidePhonePreviewRoom { previewBounds = it }
            if (com.nuvio.tv.mobile.MobileMode.scaffoldShown) GuidePhoneTop(phoneView, ui.groups, ui.selectedGroupId, onNow = ::resetToNow, onGroup = pickGroup,
                onGroupMenu = { g -> if (!g.special || g.id == ChannelGroup.RECENT) groupMenu = g }, onRecordings = onOpenRecordings, onGear = { guideGearOpen = true })
            if (!com.nuvio.tv.mobile.MobileMode.scaffoldShown) GuideHeader(
                channel = headerChannel,
                channelName = headerChannel?.let(::guideChannelName).orEmpty(),
                englishEvent = headerChannel?.key in presentation.eventLabels ||
                    headerChannel?.key?.let { com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(it) } in presentation.eventLabels,
                block = headerBlock,
                poster = headerPoster,
                onSurfaceAttached = { viewModel.playback.onSurfaceAttached() },
                onPreviewBounds = { previewBounds = it },
                onGlassBounds = { headerGlassBounds = it },
                gearFocus = guideGearFocus,
                multiviewFocus = headerMultiviewFocus,
                recordingsFocus = headerRecordingsFocus,
                onGear = { guideGearOpen = true },
                // Down from the ● / ⚙ in the info bar: to Search when the group list is showing,
                // otherwise to the top channel.
                onGearDown = {
                    val toSearch = groupsOpen && ui.groups.any { it.id == ChannelGroup.SEARCH } &&
                        groupSearchFocus.tryRequestFocus()
                    if (!toSearch) runCatching { gridFocus.requestFocus() }
                },
                onRecordings = onOpenRecordings,
                onMultiview = {
                    val playback = viewModel.playback.state.value
                    openMultiview(playback.channelKey.takeIf {
                        playback.catchupTitle == null && viewModel.playback.recordingPlayback.value == null
                    })
                },
                playlistName = if (settings.showPlaylistInInfo) headerChannel?.sourceId?.let { playlistNames[it] } else null,
                settings = settings,
                now = now,
                showPreview = settings.showPreview,
                player = viewModel.playback.player,
                playingKey = playback.channelKey,
                playbackBuffering = playback.isBuffering,
                playbackError = playback.error,
                catchupTitle = playback.catchupTitle,
                status = status.message.takeIf { settings.showImportProgress && status.loading && !status.silent }
            )

            // ---------------------------------------------------------------- groups + guide
            ColumnPart { // Its own part of the guide screen (see [BoxPart]).
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(start = com.nuvio.tv.mobile.mobileDp(56.dp, 12.dp))
            ) {
                // As wide as the longest group name needs, up to the full width (190dp) and never
                // below a small minimum. Based on every group, so it doesn't move while browsing.
                val groupsFullWidth = 190.dp * guideScale(settings).coerceAtLeast(1f)
                val groupsTextMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
                val groupsDensity = androidx.compose.ui.platform.LocalDensity.current
                val groupsFontSize = (14f * guideScale(settings)).sp
                val searchLabel = stringResource(R.string.iptv_gx_search)
                val groupsFitWidth = remember(ui.groups, groupsFullWidth, groupsFontSize, groupsTextMeasurer, groupsDensity, searchLabel) {
                    // Left gap 12 + right gap 10 + the list's own right gap 8, room for a count or
                    // icon (about 40), and a little slack.
                    val extra = 12.dp + 10.dp + 8.dp + 40.dp + 8.dp
                    val maxTextWidth = with(groupsDensity) { (groupsFullWidth - extra).toPx() }
                    val style = androidx.compose.ui.text.TextStyle(
                        fontSize = groupsFontSize,
                        fontWeight = FontWeight.SemiBold
                    )
                    fun widthOf(title: String) =
                        groupsTextMeasurer.measure(title, style, maxLines = 1).size.width

                    var longest = widthOf(searchLabel)
                    for (group in ui.groups) {
                        if (longest >= maxTextWidth) break
                        longest = maxOf(longest, widthOf(group.title))
                    }
                    with(groupsDensity) { longest.toDp() } + extra
                }.coerceIn(minOf(130.dp, groupsFullWidth), groupsFullWidth)
                val groupsWidth by androidx.compose.animation.core.animateDpAsState(
                    targetValue = if (groupsOpen) groupsFitWidth else 0.dp,
                    animationSpec = if (legacyGuide) androidx.compose.animation.core.tween(0) else com.nuvio.tv.livetv.modern.modernMove(220),
                    label = "groupsWidth"
                )
                if (groupsWidth > 1.dp) androidx.compose.runtime.CompositionLocalProvider(LocalGuideScale provides guideScale(settings)) { GroupColumn(
                    width = groupsWidth,
                    // A channel row's height minus its 2dp above and below.
                    tileHeight = guideRowHeight(settings) - 4.dp,
                    groups = when {
                        groupVisibilityList != null -> groupVisibilityList!!
                        groupReorderMode -> ui.groups.filter { it.special } + groupWorking.map { g ->
                            if (g.id in groupTicked) g.copy(title = "✓  " + g.title) else g
                        }
                        else -> ui.groups
                    },
                    hiddenPending = if (groupVisibilityList != null) groupHiddenPending else null,
                    onToggleGroupVisible = { id ->
                        groupHiddenPending = if (id in groupHiddenPending) groupHiddenPending - id else groupHiddenPending + id
                    },
                    onHideAllGroups = { bulkVisibility = BulkVisibility.HIDE_GROUPS },
                    onShowAllGroups = { bulkVisibility = BulkVisibility.SHOW_GROUPS },
                    onVisibilityFocus = { groupVisibilityFocus = it },
                    jumpTo = groupJump,
                    onJumped = { groupJump = null },
                    onVisibilityDone = ::finishGroupVisibility,
                    savingVisibility = savingGroupVisibility,
                    playlistNames = playlistNames,
                    showPlaylistHeadings = settings.groupPlaylistHeadings,
                    collapsed = collapsedPlaylists,
                    onToggleCollapse = { viewModel.togglePlaylistCollapsed(it) },
                    menuPlaylists = playlistNames.keys,
                    onPlaylistMenu = { playlistMenu = it },
                    reorderingId = groupReorderId,
                    reorderMode = groupReorderMode,
                    reorderFocusId = groupReorderFocus,
                    onReorderOk = { id ->
                        // OK: pick the group up to move it, or put it down.
                        if (groupReorderId != null) { groupReorderFocus = groupReorderId; groupReorderId = null }
                        else { groupTicked = emptySet(); groupReorderId = id }
                    },
                    onReorderTick = { id ->
                        // Hold OK: tick it (or untick), to move several at once.
                        groupReorderId?.let { groupReorderFocus = it }
                        groupReorderId = null
                        groupTicked = if (id in groupTicked) groupTicked - id else groupTicked + id
                        groupReorderFocus = id
                    },
                    onReorderEnds = { toTop, focusedId ->
                        // Left: straight to the top. Right: straight to the bottom. The ticked
                        // groups (in their order), else the one in hand, else the highlighted one.
                        val ids = groupTicked.ifEmpty { setOfNotNull(groupReorderId ?: focusedId) }
                        val moving = groupWorking.filter { it.id in ids }
                        if (moving.isNotEmpty()) {
                            val rest = groupWorking.filter { it.id !in ids }
                            groupWorking = if (toTop) moving + rest else rest + moving
                            val lead = moving.first().id
                            if (groupReorderId == null) groupReorderFocus = lead
                            groupTicked = emptySet()
                            scope.launch {
                                val index = ui.groups.count { it.special && it.id != ChannelGroup.SEARCH } + groupWorking.indexOfFirst { it.id == lead }
                                runCatching { groupsListState.scrollToItem((index - 3).coerceAtLeast(0)) }
                                androidx.compose.runtime.withFrameNanos { }
                                runCatching { groupsFocus.requestFocus() }
                            }
                        }
                    },
                    onReorderMove = { delta ->
                        val from = groupWorking.indexOfFirst { it.id == groupReorderId }
                        val to = from + delta
                        if (from >= 0 && to in groupWorking.indices) {
                            groupWorking = groupWorking.toMutableList().apply { add(to, removeAt(from)) }
                            scope.launch {
                                val index = ui.groups.count { it.special && it.id != ChannelGroup.SEARCH } + to
                                runCatching { groupsListState.scrollToItem((index - 3).coerceAtLeast(0)) }
                            }
                        }
                    },
                    onReorderDone = {
                        viewModel.saveGroupOrder(groupWorking.map { it.id })
                        groupReorderId = null
                        groupReorderMode = false
                        groupTicked = emptySet()
                        groupReorderFocus = null
                    },
                    selectedId = ui.selectedGroupId,
                    showCounts = settings.showGroupCounts,
                    listState = groupsListState,
                    focusRequester = groupsFocus,
                    onFocusGroup = { g -> pendingGroupId = g.id },
                    onSelect = pickGroup,
                    onGroupMenu = { g -> if (!g.special || g.id == ChannelGroup.RECENT) groupMenu = g },
                    searchFocusRequester = groupSearchFocus,
                    onRight = {
                        column = GuideColumn.CHANNEL
                        groupsOpen = false
                        nameFocus = settings.browseByChannelName
                        runCatching { gridFocus.requestFocus() }
                    }
                ) }
                RowPart { // Its own part of the guide screen (see [BoxPart]).
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    // ---------------------------------------------------------------- time ruler
                    val dayLabels = rememberGuideDayLabels()
                    val gridWidth = with(androidx.compose.ui.platform.LocalDensity.current) { gridWidthPx.toDp() }
                    val channelColWidth = channelColumnWidth(settings, gridWidth)
                    val programAreaWidth: Dp? = if (gridWidthPx <= 0) null else gridWidth - channelColWidth
                    // Tight rows so at least 8 channels fit even with the info panel and preview on.
                    val rowHeight = if (phoneList) GUIDE_PHONE_ROW else guideRowHeight(settings)
                    if (!phoneList) Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp * guideScale(settings).coerceAtLeast(1f))
                            .padding(end = 24.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Date and time above the channels (like TiviMate), or the Unassigned filter.
                        Row(Modifier.width(channelColWidth).padding(start = 8.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (com.nuvio.tv.mobile.MobileMode.phoneDevice && !com.nuvio.tv.mobile.MobileMode.scaffoldShown && !groupsOpen && !epgUnassignedOnly) // Sideways phone: the way back to the groups
                                GuidePhoneGroupsButton(dayLabels.label(windowStart, now), guideScale(settings), onClick = { focusGroups() })
                            else LiveText(
                                if (epgUnassignedOnly) stringResource(R.string.iptv_guide_unassigned_channels) else dayLabels.label(windowStart, now),
                                color = NuvioTheme.colors.TextPrimary,
                                size = (13f * guideScale(settings)).sp,
                                weight = FontWeight.Bold,
                                maxLines = 1
                            )
                            // Channel filters on: a small reminder, so filtered-out channels don't look missing.
                            if (!epgUnassignedOnly && channelFilters.active) {
                                Spacer(Modifier.width(6.dp))
                                GuideFilteredTag(channelFilters, filterCoverage, guideScale(settings), Modifier.weight(1f, fill = false))
                            }
                        }
                        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            val w = maxWidth
                            // The next day starts in view: a tag at midnight ("Tomorrow · Fri").
                            val midnight = nextMidnight(windowStart)
                            val showMidnight = midnight < windowStart + guideWindowMs(settings)
                            // The clock chip at the right end covers whatever is under it: leave out a time label
                            // that would run under the chip ("2:00" read "2:0012:37 PM", Dec 13). On a narrow
                            // guide (a large display size), a label that would run into the one before it or
                            // into the Tomorrow tag is left out too, and the tag gives way to the clock.
                            var clockChipWidth by remember { mutableStateOf(0.dp) }
                            var midnightTagWidth by remember { mutableStateOf(0.dp) }
                            val labelMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
                            val labelDensity = androidx.compose.ui.platform.LocalDensity.current
                            val labelStyle = TextStyle(fontSize = (13f * guideScale(settings)).sp)
                            val midnightX = w * ((midnight - windowStart) / guideWindowMs(settings).toFloat()) + 4.dp
                            val clockStart = if (clockChipWidth > 0.dp) w - clockChipWidth - 6.dp else w
                            val midnightShown = showMidnight && (midnightTagWidth == 0.dp || midnightX + midnightTagWidth <= clockStart)
                            var lastLabelEnd = (-1000).dp
                            for (i in 0 until (guideWindowMs(settings) / SLOT_MS).toInt()) {
                                val t = windowStart + i * SLOT_MS
                                if (showMidnight && t == midnight) continue
                                val label = dayLabels.dayClock(t, now, settings.use24HourClock)
                                val labelStart = w * (i * SLOT_MS / guideWindowMs(settings).toFloat()) + 6.dp
                                val labelEnd = labelStart +
                                    with(labelDensity) { labelMeasurer.measure(label, labelStyle).size.width.toDp() }
                                if (labelEnd > clockStart) continue
                                if (labelStart < lastLabelEnd + 8.dp) continue
                                if (midnightShown && midnightTagWidth > 0.dp &&
                                    labelEnd > midnightX - 4.dp && labelStart < midnightX + midnightTagWidth + 4.dp) continue
                                lastLabelEnd = labelEnd
                                LiveText(
                                    text = label,
                                    modifier = Modifier
                                        .offset(x = w * (i * SLOT_MS / guideWindowMs(settings).toFloat()))
                                        .align(Alignment.CenterStart)
                                        .padding(start = 6.dp),
                                    color = NuvioTheme.colors.TextSecondary,
                                    size = (13f * guideScale(settings)).sp
                                )
                            }
                            // The current time at the right end (past the last time label).
                            if (!com.nuvio.tv.mobile.MobileMode.scaffoldShown) LiveText( // No chip over the labels on a phone
                                formatClock(now, settings.use24HourClock),
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .onSizeChanged { clockChipWidth = with(labelDensity) { it.width.toDp() } }
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(guideSurface())
                                    .padding(horizontal = 10.dp, vertical = 3.dp),
                                color = NuvioTheme.colors.TextPrimary,
                                size = (14f * guideScale(settings)).sp,
                                weight = FontWeight.Bold
                            )
                            if (midnightShown) {
                                LiveTag(
                                    dayLabels.midnightBadge(midnight, now),
                                    NuvioTheme.colors.FocusBackground,
                                    NuvioTheme.colors.FocusRing,
                                    Modifier
                                        .offset(x = midnightX)
                                        .align(Alignment.CenterStart)
                                        .onSizeChanged { midnightTagWidth = with(labelDensity) { it.width.toDp() } }
                                )
                            }
                        }
                    }

                    // ---------------------------------------------------------------- grid
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(end = com.nuvio.tv.mobile.mobileDp(24.dp, 12.dp), bottom = com.nuvio.tv.mobile.mobileDp(12.dp, 0.dp))
                            .focusRequester(gridFocus)
                            .focusRequester(contentFocus)
                            .onFocusChanged {
                                gridFocused = it.hasFocus || it.isFocused
                                // Back on the channels: the group list slides away.
                                if (gridFocused) groupsOpen = false
                            }
                            .onPreviewKeyEvent { event ->
                                val isOk = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                                if (reorderActive) {
                                    // A channel picked up: Up/Down moves it, OK puts it down (still
                                    // reordering, so another can be picked). Nothing picked: Up/Down
                                    // moves the highlight, OK picks that channel up. Back saves it all.
                                    fun scrollTo(target: Int) {
                                        // After the list has been redrawn in its new order: the list
                                        // keeps its place by channel, so scrolling straight away was
                                        // undone and a channel moved past the top went off screen.
                                        scope.launch {
                                            androidx.compose.runtime.withFrameNanos { }
                                            androidx.compose.runtime.withFrameNanos { }
                                            ensureRowVisible(target)
                                        }
                                    }
                                    if (event.type == KeyEventType.KeyDown) {
                                        val picked = reorderKey
                                        val from = if (picked != null) reorderList.indexOfFirst { it.key == picked } else row
                                        fun moveTo(to: Int) {
                                            if (from < 0 || to !in reorderList.indices || to == from) return
                                            if (picked != null) reorderList = reorderList.toMutableList().apply { add(to, removeAt(from)) }
                                            row = to
                                            if (picked != null) scrollTo(to) else ensureRowVisible(to)
                                        }
                                        when {
                                            event.key == Key.DirectionUp -> moveTo(from - 1)
                                            event.key == Key.DirectionDown -> moveTo(from + 1)
                                            event.key == Key.PageUp || event.key == Key.ChannelUp -> moveTo((from - 8).coerceAtLeast(0))
                                            event.key == Key.PageDown || event.key == Key.ChannelDown -> moveTo((from + 8).coerceAtMost(reorderList.lastIndex))
                                            event.key == Key.Back && event.nativeKeyEvent.repeatCount == 0 -> {
                                                viewModel.saveOrder(reorderGroupId, reorderList.map { it.key })
                                                savedOrder = ui.stations?.rows(reorderList)?.channels ?: reorderList
                                                savedMovedKey = reorderKey ?: reorderList.getOrNull(row)?.key
                                                reorderKey = null
                                                reorderActive = false
                                            }
                                        }
                                    } else if (isOk && event.type == KeyEventType.KeyUp) {
                                        reorderKey = if (reorderKey != null) null else reorderList.getOrNull(row)?.key
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                if (visibilityMode) {
                                    // OK: show/hide · Left: hide all · Right: show all · Back: save and return
                                    val down = event.type == KeyEventType.KeyDown
                                    when {
                                        isOk && event.type == KeyEventType.KeyUp -> {
                                            channels.getOrNull(row)?.let { ch ->
                                                pendingHidden = if (ch.key in pendingHidden) pendingHidden - ch.key else pendingHidden + ch.key
                                            }
                                        }
                                        !down -> Unit
                                        event.key == Key.DirectionUp -> moveRow(-1)
                                        event.key == Key.DirectionDown -> moveRow(1)
                                        event.key == Key.PageUp || event.key == Key.ChannelUp -> moveRow(-8)
                                        event.key == Key.PageDown || event.key == Key.ChannelDown -> moveRow(8)
                                        event.key == Key.DirectionLeft -> bulkVisibility = BulkVisibility.HIDE_CHANNELS
                                        event.key == Key.DirectionRight -> bulkVisibility = BulkVisibility.SHOW_CHANNELS
                                        event.key == Key.Back -> finishChannelVisibility()
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                if (copyPickMode) {
                                    // OK: pick or unpick · Left: none · Right: all · Back: choose the group
                                    val down = event.type == KeyEventType.KeyDown
                                    when {
                                        isOk && event.type == KeyEventType.KeyUp -> {
                                            channels.getOrNull(row)?.let { ch ->
                                                copyPicked = if (ch.key in copyPicked) copyPicked - ch.key else copyPicked + ch.key
                                            }
                                        }
                                        !down -> Unit
                                        event.key == Key.DirectionUp -> moveRow(-1)
                                        event.key == Key.DirectionDown -> moveRow(1)
                                        event.key == Key.PageUp || event.key == Key.ChannelUp -> moveRow(-8)
                                        event.key == Key.PageDown || event.key == Key.ChannelDown -> moveRow(8)
                                        event.key == Key.DirectionLeft -> copyPicked = emptySet()
                                        event.key == Key.DirectionRight -> copyPicked = channels.map { it.key }.toSet()
                                        event.key == Key.Back -> {
                                            if (copyPicked.isEmpty()) copyPickMode = false else copyTargetPicker = true
                                        }
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                if (favoritesMode) {
                                    // OK: add or remove · Left: none · Right: all · Back: save and return
                                    val down = event.type == KeyEventType.KeyDown
                                    when {
                                        isOk && event.type == KeyEventType.KeyUp -> {
                                            channels.getOrNull(row)?.let { ch ->
                                                pendingFavorites = if (ch.key in pendingFavorites) pendingFavorites - ch.key else pendingFavorites + ch.key
                                            }
                                        }
                                        !down -> Unit
                                        event.key == Key.DirectionUp -> moveRow(-1)
                                        event.key == Key.DirectionDown -> moveRow(1)
                                        event.key == Key.PageUp || event.key == Key.ChannelUp -> moveRow(-8)
                                        event.key == Key.PageDown || event.key == Key.ChannelDown -> moveRow(8)
                                        event.key == Key.DirectionLeft -> pendingFavorites = pendingFavorites - channels.map { it.key }.toSet()
                                        event.key == Key.DirectionRight -> pendingFavorites = pendingFavorites + channels.map { it.key }
                                        event.key == Key.Back -> {
                                            val all = favoritesChannels
                                            val before = all.count { it.key in user.favorites }
                                            val after = all.count { it.key in pendingFavorites }
                                            viewModel.saveFavorites(all, pendingFavorites)
                                            favoritesMode = false
                                            com.nuvio.tv.livetv.record.LiveTvNotice.show(
                                                when {
                                                    after == before -> noticeContext.resources.getQuantityString(R.plurals.iptv_gx_favorites_in_group, after, after)
                                                    after > before -> noticeContext.getString(R.string.iptv_gx_fav_added, after - before)
                                                    else -> noticeContext.getString(R.string.iptv_gx_fav_removed, before - after)
                                                }
                                            )
                                        }
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                // Change Logo open: Right goes into the panel for the highlighted channel.
                                if (logoPickerFor != null && event.key == Key.DirectionRight) {
                                    if (event.type == KeyEventType.KeyDown) {
                                        focusedChannel?.let { logoPickerFor = it }
                                        logoPanelFocusTick++
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                // Assign EPG open: Right goes into the panel for the highlighted channel.
                                if (epgPickerFor != null && event.key == Key.DirectionRight) {
                                    if (event.type == KeyEventType.KeyDown) {
                                        focusedChannel?.let { epgPickerFor = it }
                                        epgPanelFocusTick++
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                // Remember Up/Down presses: some remotes (clickable rings, e.g. on some
                                // JVC Google TVs) also send OK with them, which would play the
                                // highlighted channel while just scrolling.
                                if (event.type == KeyEventType.KeyDown &&
                                    (event.key == Key.DirectionUp || event.key == Key.DirectionDown)
                                ) lastVerticalAt = event.nativeKeyEvent.eventTime
                                if (isOk && event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                                    okDuringScroll = event.nativeKeyEvent.eventTime - lastVerticalAt < OK_WITH_ARROW_MS
                                }
                                if (isOk && okDuringScroll) {
                                    // Part of an Up/Down press: ignore this OK entirely.
                                    if (event.type == KeyEventType.KeyUp) okDuringScroll = false
                                    return@onPreviewKeyEvent true
                                }
                                if (isOk) {
                                    fun openMenu() {
                                        longPressFired = true
                                        focusedChannel?.let { menuOnInfo = false; menuTarget = MenuTarget(it, focusedBlock) }
                                    }
                                    if (event.type == KeyEventType.KeyDown) {
                                        if (event.nativeKeyEvent.repeatCount == 0) {
                                            // A new press: forget a long press whose release went to a dialog.
                                            longPressFired = false
                                            // Long press by time held, not only by repeats: some remotes
                                            // (HDMI-CEC TV remotes, e.g. Samsung on a Shield) never repeat.
                                            okHoldJob?.cancel()
                                            okHoldJob = scope.launch {
                                                delay(LONG_PRESS_MS)
                                                if (!longPressFired) openMenu()
                                            }
                                        } else if (!longPressFired) {
                                            okHoldJob?.cancel()
                                            openMenu()
                                        }
                                        return@onPreviewKeyEvent true
                                    }
                                    if (event.type == KeyEventType.KeyUp) {
                                        okHoldJob?.cancel()
                                        val heldMs = event.nativeKeyEvent.eventTime - event.nativeKeyEvent.downTime
                                        when {
                                            longPressFired -> longPressFired = false
                                            heldMs >= LONG_PRESS_MS -> { openMenu(); longPressFired = false }
                                            else -> activate()
                                        }
                                        return@onPreviewKeyEvent true
                                    }
                                }
                                // Left, TiviMate style: a tap on what's on now opens the groups; holding
                                // Left goes back into earlier shows (catch-up). The tap is acted on
                                // when the button is let go, so a hold never opens the groups first.
                                // Hold Left for Groups: from the channel name too, a tap is the menu (on letting go) and a hold the groups.
                                if (nameFocus && event.key == Key.DirectionLeft && settings.groupsOnHoldLeft) {
                                    val heldName = event.nativeKeyEvent.repeatCount >= 1 || event.nativeKeyEvent.isLongPress
                                    when {
                                        event.type == KeyEventType.KeyDown && !heldName -> leftTapPending = true
                                        event.type == KeyEventType.KeyDown -> {
                                            leftTapPending = false
                                            if (!groupsOpen) { swallowHeldLeft = true; focusGroups() }
                                        }
                                        event.type == KeyEventType.KeyUp && leftTapPending -> { leftTapPending = false; openSidebar() }
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                if (nameFocus && (event.key == Key.DirectionLeft || event.key == Key.DirectionRight)) {
                                    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                                        if (event.key == Key.DirectionLeft) focusGroups()
                                        else { nameFocus = false; resetToNow() }
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                if (event.key == Key.DirectionLeft) {
                                    val held = event.nativeKeyEvent.repeatCount >= 1 || event.nativeKeyEvent.isLongPress
                                    if (event.type == KeyEventType.KeyDown) {
                                        if (!held && isAtNow()) {
                                            leftTapPending = true
                                        } else if (held && event.nativeKeyEvent.eventTime - lastHeldLeftAt < HELD_STEP_MS) {
                                            // Holding Left: step back at a readable pace (about 6
                                            // shows a second), not every repeat the remote sends.
                                        } else {
                                            if (held) lastHeldLeftAt = event.nativeKeyEvent.eventTime
                                            leftTapPending = false
                                            moveLeft(held)
                                        }
                                    } else if (event.type == KeyEventType.KeyUp && leftTapPending) {
                                        leftTapPending = false
                                        moveLeft(held = false)
                                    }
                                    return@onPreviewKeyEvent true
                                }
                                if (event.key == Key.DirectionUp && event.type == KeyEventType.KeyUp) heldTopSince = 0L
                                if (event.key == Key.DirectionUp && event.type == KeyEventType.KeyUp && upTopPending) {
                                    upTopPending = false
                                    upTopJob?.cancel()
                                    if (!upTopFired) moveRow(-1)
                                    return@onPreviewKeyEvent true
                                }
                                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                val code = event.nativeKeyEvent.keyCode
                                when {
                                    event.key == Key.DirectionUp -> {
                                        // Up from the first channel reaches the ⚙ in the top bar.
                                        if (upTopPending) {
                                            // Held at the top: wait for the long press (or the release).
                                        } else if (row == 0 && channels.size == 1 && !visibilityMode) {
                                            // Only one channel (a short Favorites or Recent list): there is
                                            // nowhere to wrap to, so Up goes straight to the ⚙.
                                            runCatching { guideGearFocus.requestFocus() }
                                        } else if (row == 0 && event.nativeKeyEvent.repeatCount == 0 && !visibilityMode && channels.size > 1) {
                                            upTopPending = true
                                            upTopFired = false
                                            upTopJob?.cancel()
                                            upTopJob = scope.launch {
                                                delay(LONG_PRESS_MS)
                                                upTopFired = true
                                                runCatching { guideGearFocus.requestFocus() }
                                            }
                                        } else if (row == 0 && event.nativeKeyEvent.repeatCount > 0 && !visibilityMode && channels.size > 1) {
                                            // Scrolled up to the top while holding: stay there (no wrap-around);
                                            // held on for another moment, on to the ⚙.
                                            val nowMs = android.os.SystemClock.uptimeMillis()
                                            if (heldTopSince == 0L) heldTopSince = nowMs
                                            else if (heldTopSince > 0L && nowMs - heldTopSince >= 600L) {
                                                heldTopSince = -1L
                                                runCatching { guideGearFocus.requestFocus() }
                                            }
                                        } else moveRow(-1)
                                        true
                                    }
                                    event.key == Key.DirectionDown -> { moveRow(1); true }
                                    event.key == Key.PageUp || event.key == Key.ChannelUp -> { moveRow(-8); true }
                                    event.key == Key.PageDown || event.key == Key.ChannelDown -> { moveRow(8); true }
                                    event.key == Key.DirectionRight -> { moveRight(); true }
                                    event.key == Key.MediaFastForward -> { repeat(4) { moveRight() }; true }
                                    event.key == Key.MediaRewind -> { repeat(4) { moveLeft(held = true) }; true }
                                    event.key == Key.Menu || event.key == Key.Info -> {
                                        focusedChannel?.let { menuOnInfo = false; menuTarget = MenuTarget(it, focusedBlock) }
                                        true
                                    }
                                            event.key == Key.Search -> { LiveTvSearchBridge.origin.value = LiveTvSearchBridge.GUIDE; onOpenNuvioSearch(); true }
                                    code in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 -> {
                                        if (numberBuffer.length < 5) numberBuffer += (code - android.view.KeyEvent.KEYCODE_0).toString()
                                        true
                                    }
                                    code == android.view.KeyEvent.KEYCODE_LAST_CHANNEL -> {
                                        viewModel.previousChannel().let { if (it != null) playChannel(it) else com.nuvio.tv.livetv.record.LiveTvNotice.show(viewModel.repository.text(R.string.iptv_pl_no_previous)) }
                                        true
                                    }
                                    else -> false
                                }
                            }
                            .spokenGuideCursor(focusedChannel?.takeIf { gridFocused }?.let(::guideChannelName), focusedBlock, settings.use24HourClock, hidden = if (visibilityMode) focusedChannel?.key in pendingHidden else null, picked = copyPickMode && focusedChannel?.key in copyPicked, moving = reorderKey != null && reorderKey == focusedChannel?.key).focusable().then(if (phoneList) Modifier.guidePhoneGroupSwipe(ui.groups, ui.selectedGroupId, pickGroup) else Modifier)
                    ) {
                        when {
                            !ui.hasSources -> EmptyGuideMessage(
                                title = stringResource(R.string.iptv_guide_no_playlists_yet),
                                body = noticeContext.getString(R.string.iptv_gx_empty_no_sources),
                                action = noticeContext.getString(R.string.iptv_gx_empty_open_settings)
                            )
                            channels.isEmpty() && status.loading -> EmptyGuideMessage(
                                title = status.message ?: noticeContext.getString(R.string.iptv_gx_loading),
                                body = noticeContext.getString(R.string.iptv_gx_empty_loading),
                                action = null
                            )
                            channels.isEmpty() && channelFilters.active -> EmptyGuideMessage(
                                title = guideFilterMessage(channelFilters, filterCoverage),
                                body = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_guide_filter_empty_help),
                                action = null
                            )
                            // Still looking for matching shows: no "no matches" message yet.
                            channels.isEmpty() && ui.selectedGroupId == ChannelGroup.SEARCH && ui.searchingShows -> {}
                            channels.isEmpty() && ui.selectedGroupId == ChannelGroup.SEARCH -> EmptyGuideMessage(
                                title = if (ui.searchQuery.isBlank()) noticeContext.getString(R.string.iptv_gx_search_channels) else noticeContext.getString(R.string.iptv_gx_no_channels_match, ui.searchQuery),
                                body = noticeContext.getString(com.nuvio.tv.mobile.touchHint(R.string.iptv_gx_empty_search, R.string.iptv_gx_empty_search_touch)),
                                action = null
                            )
                            channels.isEmpty() -> EmptyGuideMessage(
                                title = stringResource(R.string.iptv_guide_no_channels_in_this_group),
                                body = noticeContext.getString(R.string.iptv_gx_empty_group),
                                action = null
                            )
                            else -> {
                                val numberDigits = remember(channels) { channels.maxOfOrNull { it.number.toString().length }?.coerceAtLeast(1) ?: 1 }
                                val programTextMeasurer = androidx.compose.ui.text.rememberTextMeasurer(cacheSize = 128)
                                // The channel list can only ever rest on a whole row, like the group list:
                                // the part of the screen that is left over after the last whole row
                                // is added as empty space at the end, so at the bottom of a group the
                                // list no longer stops part-way between rows (which put the channel
                                // rows out of line with the group tiles).
                                val gridDensity = androidx.compose.ui.platform.LocalDensity.current
                                val endPadding = with(gridDensity) {
                                    val pitch = rowHeight.toPx()
                                    val left = if (pitch > 0f && gridHeightPx > 0) gridHeightPx % pitch else 0f
                                    if (left < 1f || pitch - left < 1f) 0.dp else left.toDp()
                                }
                                LazyColumn(
                                    state = listState,
                                    modifier = Modifier.fillMaxSize()
                                    .guidePhoneTouch(listState, if (phoneList) GUIDE_PHONE_LOGO else channelColWidth,
                                        onTap = { at, across -> phonePoint(at, across.takeIf { !phoneList }); tapNonce++ },
                                        onHold = { at, across -> phonePoint(at, across); holdNonce++ })
                                    .then(if (phoneList) Modifier else Modifier.guidePhoneSwipe(windowStart, now, settings) { at -> windowStart = at; cursorMs = if (now in at until at + guideWindowMs(settings)) now else at; column = if (at == floorSlot(now)) GuideColumn.CHANNEL else GuideColumn.PROGRAM }).onSizeChanged {
                                        if (it.width != gridWidthPx) gridWidthPx = it.width
                                        if (it.height != gridHeightPx) gridHeightPx = it.height
                                    },
                                    contentPadding = PaddingValues(bottom = endPadding),
                                    userScrollEnabled = com.nuvio.tv.mobile.MobileMode.phoneDevice // Swipe the list on a phone
                                ) {
                                    itemsIndexed(channels, key = { _, c -> c.key }) { index, ch ->
                                        val rowFocus by rememberGuideRowFocus(index, { row }) { guideRowFocus(column, focusedBlockState.value, gridFocused, epgPickerFor != null || logoPickerFor != null, nameFocus, reorderActive, reorderActive && reorderKey == null) }
                                        androidx.compose.runtime.CompositionLocalProvider(LocalGuideScale provides guideScale(settings)) { if (phoneList) GuidePhoneRow(
                                            ch, guideChannelName(ch), rememberGuidePrograms(ch, (displayPrograms[ch.key] ?: programs[ch.key]).orEmpty(), now, settings.epgPastHours), now, settings.use24HourClock,
                                            playing = ch.key == ui.rowKey(playback.channelKey ?: user.lastChannelKey), favorite = ch.key in user.favorites,
                                            recording = (recordingUntil[ch.key] ?: recordingUntil[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)]) != null
                                        ) else GuideRow(
                                            channel = ch,
                                            channelName = guideChannelName(ch),
                                            englishEvent = ch.key in presentation.eventLabels ||
                                                com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key) in presentation.eventLabels,
                                            programs = rememberGuidePrograms(ch, (displayPrograms[ch.key] ?: programs[ch.key]).orEmpty(), now, settings.epgPastHours),
                                            programTextMeasurer = programTextMeasurer,
                                            settings = settings,
                                            rowHeight = rowHeight,
                                            channelColWidth = channelColWidth,
                                            numberDigits = numberDigits,
                                            windowStart = windowStart,
                                            now = now,
                                            isFavorite = if (favoritesMode) ch.key in pendingFavorites else ch.key in user.favorites,
                                            // Preview window off: nothing plays behind the guide, so mark the channel last watched.
                                            isPlaying = ch.key == playingRowKey,
                                            focusColumn = rowFocus?.column,
                                            focusedBlock = rowFocus?.block,
                                            visible = if (visibilityMode) ch.key !in pendingHidden else null,
                                            picked = if (copyPickMode) ch.key in copyPicked else null,
                                            onToggleVisibility = if (visibilityMode) ({
                                                row = index
                                                pendingHidden = if (ch.key in pendingHidden) pendingHidden - ch.key else pendingHidden + ch.key
                                                runCatching { gridFocus.requestFocus() }
                                            }) else null,
                                            moving = reorderKey == ch.key,
                                            reorderMode = reorderActive,
                                            nameFocused = rowFocus?.nameFocused == true,
                                            quality = if (settings.showQualityBadges) user.channelQuality[ch.key]
                                                ?: user.channelQuality[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)] else null,
                                            reminderStarts = (reminderStartsByChannel[ch.key]
                                                ?: reminderStartsByChannel[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)]).orEmpty(),
                                            recordingSpan = recordingUntil[ch.key]
                                                ?: recordingUntil[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)],
                                            scheduledStarts = (scheduledStarts[ch.key]
                                                ?: scheduledStarts[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)]).orEmpty(),
                                            programAreaWidth = programAreaWidth
                                        ) }
                                    }
                                }
                                // "Now" line across the program area (can be hidden in settings).
                                if (settings.showNowLine && !phoneList && now in windowStart until windowStart + guideWindowMs(settings)) {
                                    BoxWithConstraints(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(start = channelColWidth)
                                    ) {
                                        val x = maxWidth * ((now - windowStart) / guideWindowMs(settings).toFloat())
                                        Box(
                                            modifier = Modifier
                                                .offset(x = x)
                                                .width(2.dp)
                                                .fillMaxHeight()
                                                .clip(RoundedCornerShape(1.dp))
                                                .background(NuvioTheme.colors.Secondary.copy(alpha = 0.9f))
                                        )
                                        Box(
                                            modifier = Modifier
                                                .offset(x = x - 4.dp)
                                                .size(10.dp)
                                                .clip(RoundedCornerShape(50))
                                                .background(NuvioTheme.colors.Secondary)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                }
            }
            }
        }
        }

        // Loading status in the top corner (the clock now sits above the channel list).
        BoxPart { // Its own part of the guide screen (see [BoxPart]).
        // ---------------------------------------------------------------- the video
        // One video view for the preview window and full screen: it just changes size. Drawn
        // right after the guide itself, so menus and panels (Assign EPG, channel menu…) cover
        // it instead of the video showing through them.
        val density = androidx.compose.ui.platform.LocalDensity.current
        val phoneDrag = rememberGuidePhoneDrag() // Upright phone: pulled up for full screen, down for the small window
        val still = previewBounds
        val pb = phoneDrag.place(still)
        val rb = rootBounds
        val videoModifier = when {
            fullscreen -> Modifier.fillMaxSize()
            pb != null && rb != null && pb.width > 1f -> with(density) {
                Modifier
                    .offset { androidx.compose.ui.unit.IntOffset((pb.left - rb.left).toInt(), (pb.top - rb.top).toInt()) }
                    .size(pb.width.toDp(), pb.height.toDp())
            }
            // Preview hidden: keep the view (so nothing has to be rebuilt), out of sight.
            else -> Modifier.size(1.dp)
        }
        // Full screen: black behind the picture, so channels that don't fill the screen (other
        // shapes, 4:3) show black bars instead of the guide underneath.
        if (fullscreen) Box(Modifier.fillMaxSize().background(LiveLook.Shade))
        val pictureShapeNow = viewModel.pictureShapeOf(playback.channelKey)
        // Manual zoom for this channel (the player screen's own copy shares it when the guide embeds the player).
        val zoomVm: com.nuvio.tv.livetv.player.LiveVideoZoomViewModel = androidx.hilt.navigation.compose.hiltViewModel()
        val videoZoomNow by zoomVm.zoom.collectAsStateWithLifecycle()
        androidx.compose.runtime.LaunchedEffect(playback.channelKey) { zoomVm.open(playback.channelKey) }
        LivePlayerSurface(
            player = viewModel.playback.player,
            subtitleAppearance = settings.subtitleAppearance,
            useSurfaceView = true,
            modifier = videoModifier,
            onAttached = { viewModel.playback.onSurfaceAttached() },
            aspectMode = if (fullscreen) aspectModeOf(settings.aspectMode) else null,
            pictureShape = pictureShapeNow,
            videoZoom = videoZoomNow
        )
        // Rounded corners for the preview. The video surface can't be clipped to a rounded
        // shape on most TVs, so its four corners are painted over in exactly what's behind
        // them (the background), which looks the same.
        if (!fullscreen && pb != null && rb != null && pb.width > 1f && !phoneDrag.moving) {
            val backdropResolved = resolveBackdrop(settings.guideBackdrop)
            val above = com.nuvio.tv.mobile.LocalStatusBarRoom.current().toFloat()
            val gc = guideInfoGlass(settings.guideInfoBackground)
            val corner = with(density) { liveCorner().toPx() }
            val left = pb.left - rb.left
            val top = pb.top - rb.top
            val rootW = rb.width
            with(density) {
                androidx.compose.foundation.Canvas(
                    Modifier
                        .offset { androidx.compose.ui.unit.IntOffset(left.toInt(), top.toInt()) }
                        .size(pb.width.toDp(), pb.height.toDp())
                        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                ) {
                    // Exactly what's behind the window: the guide's freeform backdrop.
                    translate(-left, -top) {
                        translate(0f, -above) { // It starts up behind a phone's status bar (pageBackground).
                            drawGuideBackdrop(backdropResolved, rootW, rb.height + above)
                        }
                        // The preview sits on the header's glass panel; paint that too.
                        val gb = headerGlassBounds
                        if (gb != null) {
                            val gl = gb.left - rb.left
                            val gt = gb.top - rb.top
                            val gr = (if (settings.smallHeader) 16.dp else 20.dp).toPx()
                            drawRoundRect(
                                brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                                    listOf(gc.copy(alpha = (gc.alpha - 0.06f).coerceAtLeast(0f)), gc),
                                    startY = gt, endY = gt + gb.height
                                ),
                                topLeft = androidx.compose.ui.geometry.Offset(gl, gt),
                                size = androidx.compose.ui.geometry.Size(gb.width, gb.height),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(gr, gr)
                            )
                        }
                    }
                    // Cut the rounded window back out, leaving only the corners.
                    drawRoundRect(
                        color = LiveLook.Shade,
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner, corner),
                        blendMode = androidx.compose.ui.graphics.BlendMode.Clear
                    )
                }
            }
        }
        // The preview's own messages, drawn over the video.
        if (!fullscreen && still != null && rb != null && still.width > 1f) {
            val showLoading = rememberDelayedTrue(playback.isBuffering && playback.error == null, 1_200)
            val recStarting by viewModel.playback.recordingStarting.collectAsStateWithLifecycle()
            val text = when {
                playback.channelKey == null -> noticeContext.getString(R.string.iptv_gx_press_ok_preview)
                playback.error != null -> null // shown with its reason below
                recStarting -> noticeContext.getString(R.string.iptv_gx_rec_starting)
                showLoading -> noticeContext.getString(R.string.iptv_gx_loading)
                else -> null
            }
            with(density) {
                Box(
                    modifier = Modifier
                        .offset { androidx.compose.ui.unit.IntOffset((still.left - rb.left).toInt(), (still.top - rb.top).toInt()) }
                        .size(still.width.toDp(), still.height.toDp()),
                    contentAlignment = Alignment.Center
                ) {
                    if (phonePreview) GuidePhonePreviewButtons(playback, viewModel.playback, phoneDrag, onFull = ::goFullscreen, onStop = ::stopPlaying)
                    text?.takeIf { !phoneDrag.moving }?.let { PreviewHint(it) }
                    playback.error?.let { PlayerStatusMessage(noticeContext.getString(R.string.iptv_gx_reconnecting), it, compact = true) }
                    playback.catchupTitle?.let {
                        LiveText(
                            noticeContext.getString(R.string.iptv_gx_archive, it),
                            modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                                .background(LiveLook.Shade.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                            color = LiveLook.OnImage, size = LiveType.Small
                        )
                    }
                }
            }
        }
        }
        BoxPart { // Its own part of the guide screen (see [BoxPart]).
        if (settings.showImportProgress && !fullscreen && (settings.showProgramDetails || settings.showPreview) && status.loading && !status.silent) {
            status.message?.let {
                LiveText(
                    it,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 2.dp, end = com.nuvio.tv.mobile.mobileDp(32.dp, 12.dp)),
                    color = NuvioTheme.colors.TextSecondary,
                    size = LiveType.Small
                )
            }
        }

        if (groupVisibilityList != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = com.nuvio.tv.mobile.mobileDp(36.dp, 12.dp), bottom = 24.dp)
                    .glass(guideInfoGlass(settings.guideInfoBackground), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                LiveText(stringResource(R.string.iptv_guide_manage_group_visibility), size = LiveType.Title, weight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                LiveText(stringResource(R.string.iptv_guide_ok_show_or_hide_group), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                LiveText(stringResource(R.string.iptv_guide_left_hide_all), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                LiveText(stringResource(R.string.iptv_guide_right_show_all), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                LiveText(stringResource(R.string.iptv_guide_back_save_and_return), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
            }
        }
        if (groupReorderMode) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = com.nuvio.tv.mobile.mobileDp(36.dp, 12.dp), bottom = 24.dp)
                    .glass(guideInfoGlass(settings.guideInfoBackground), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                LiveText(stringResource(R.string.iptv_guide_reorder_groups), size = LiveType.Title, weight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                val hint: @Composable (String) -> Unit = { LiveText(it, color = NuvioTheme.colors.TextSecondary, size = LiveType.Body) }
                when {
                    groupTicked.isNotEmpty() -> {
                        hint(noticeContext.getString(R.string.iptv_gx_selected_count, groupTicked.size))
                        hint(noticeContext.getString(R.string.iptv_gx_hint_lr_move_them))
                        hint(noticeContext.getString(R.string.iptv_gx_hint_hold_select))
                    }
                    groupReorderId != null -> {
                        hint(noticeContext.getString(R.string.iptv_gx_hint_ud_move))
                        hint(noticeContext.getString(R.string.iptv_gx_hint_lr_straight))
                        hint(noticeContext.getString(R.string.iptv_gx_hint_ok_put_down))
                    }
                    else -> {
                        hint(noticeContext.getString(R.string.iptv_gx_hint_ud_choose))
                        hint(noticeContext.getString(R.string.iptv_gx_hint_ok_pick_up))
                        hint(noticeContext.getString(R.string.iptv_gx_hint_lr_send))
                        hint(noticeContext.getString(R.string.iptv_gx_hint_hold_several))
                    }
                }
                hint(noticeContext.getString(R.string.iptv_gx_hint_back_save))
            }
        }
        if (reorderActive) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = com.nuvio.tv.mobile.mobileDp(36.dp, 12.dp), bottom = 24.dp)
                    .glass(guideInfoGlass(settings.guideInfoBackground), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                LiveText(stringResource(R.string.iptv_guide_reorder_channels), size = LiveType.Title, weight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                if (reorderKey != null) {
                    LiveText(stringResource(R.string.iptv_guide_up_down_move_the_channel), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                    LiveText(stringResource(R.string.iptv_guide_ch_ch_move_8_places), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                    LiveText(stringResource(R.string.iptv_guide_ok_place_it_here), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                } else {
                    LiveText(stringResource(R.string.iptv_guide_up_down_choose_a_channel), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                    LiveText(stringResource(R.string.iptv_guide_ok_select_it_to_move), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                }
                LiveText(stringResource(R.string.iptv_guide_back_save_and_finish), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
            }
        }
        if (copyPickMode) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 36.dp, bottom = 24.dp)
                    .glass(guideInfoGlass(settings.guideInfoBackground), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                LiveText(stringResource(R.string.iptv_guide_copy_channels_to_a_group), size = LiveType.Title, weight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                LiveText(stringResource(R.string.iptv_gt_picked_of, copyPicked.size, copyPickChannels.size), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                LiveText(stringResource(R.string.iptv_guide_ok_pick_or_unpick), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                LiveText(stringResource(R.string.iptv_guide_left_pick_none), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                LiveText(stringResource(R.string.iptv_guide_right_pick_all), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                LiveText(if (copyPicked.isEmpty()) noticeContext.getString(R.string.iptv_gx_hint_back_cancel) else noticeContext.getString(R.string.iptv_gx_hint_back_choose), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
            }
        }
        if (favoritesMode) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = com.nuvio.tv.mobile.mobileDp(36.dp, 12.dp), bottom = 24.dp)
                    .glass(guideInfoGlass(settings.guideInfoBackground), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                LiveText(stringResource(R.string.iptv_guide_pick_favorites), size = LiveType.Title, weight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                LiveText(stringResource(R.string.iptv_gt_picked_of, favoritesChannels.count { it.key in pendingFavorites }, favoritesChannels.size), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                LiveText(stringResource(R.string.iptv_guide_ok_add_or_remove), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                LiveText(stringResource(R.string.iptv_guide_left_remove_all), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                LiveText(stringResource(R.string.iptv_guide_right_add_all), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                LiveText(stringResource(R.string.iptv_guide_back_save_and_return), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
            }
        }
        if (visibilityMode) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = com.nuvio.tv.mobile.mobileDp(36.dp, 12.dp), bottom = 24.dp)
                    .glass(guideInfoGlass(settings.guideInfoBackground), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                LiveText(stringResource(R.string.iptv_guide_manage_visibility), size = LiveType.Title, weight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                LiveText(stringResource(R.string.iptv_guide_ok_show_or_hide_channel), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                LiveText(stringResource(R.string.iptv_guide_left_hide_all), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                LiveText(stringResource(R.string.iptv_guide_right_show_all), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
                LiveText(stringResource(R.string.iptv_guide_back_save_and_return), color = NuvioTheme.colors.TextSecondary, size = LiveType.Body)
            }
        }

        // ---------------------------------------------------------------- Change EPG panel
        epgPickerFor?.let { ch ->
            val closePanel = {
                epgPickerFor = null
                viewModel.commitEpgChanges() // the guide updates once, with all your changes
                scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                Unit
            }
            BackHandler { closePanel() }
            // The guides' channel lists, if they weren't saved from last time.
            LaunchedEffect(Unit) { viewModel.ensureEpgLists() }
            // Moving through the channels with the panel open: the panel follows.
            val fc = focusedChannel
            LaunchedEffect(fc?.key, gridFocused) {
                if (gridFocused && fc != null && fc.key != ch.key) epgPickerFor = fc
            }
            // Only the guides switched on for this channel's playlist (its Guides settings).
            val chSources = remember(epgSources, ch.sourceId) {
                epgSources.filter { it.playlistIds == null || ch.sourceId in it.playlistIds }
            }
            EpgSidePanel(
                channel = ch,
                sources = chSources,
                // This spot's own guide when it has one, otherwise the original's.
                current = user.epgOverrides[ch.key]
                    ?: user.epgOverrides[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)],
                automatic = epgAutoMatches[ch.key]
                    ?: epgAutoMatches[com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(ch.key)],
                loading = status.loading || epgListsLoading,
                statusMessage = status.message.takeIf { status.loading && !status.silent }
                    ?: noticeContext.getString(R.string.iptv_gx_reading_epg_lists).takeIf { epgListsLoading },
                unassignedOnly = epgUnassignedOnly,
                onToggleUnassigned = { epgUnassignedOnly = !epgUnassignedOnly },
                onFullScan = { viewModel.fullEpgScan() },
                style = menuStyle,
                hazeState = panelHaze,
                modifier = Modifier.align(Alignment.CenterEnd),
                // Assign, then back to the channel list with the panel still open: move to the
                // next channel and press Right to assign it too. Back closes the panel.
                onPick = { src, entry ->
                    viewModel.setChannelEpg(ch, src.sourceId, entry.id)
                    scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                },
                onUnassign = {
                    viewModel.unassignChannelEpg(ch)
                    scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                },
                onLeft = { runCatching { gridFocus.requestFocus() } },
                focusTick = epgPanelFocusTick
            )
        }

        // ---------------------------------------------------------------- Change Logo panel
        logoPickerFor?.let { picked ->
            val closeLogoPanel = {
                logoPickerFor = null
                scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                Unit
            }
            BackHandler { closeLogoPanel() }
            // Moving through the channels with the panel open: the panel follows.
            val fcLogo = focusedChannel
            LaunchedEffect(fcLogo?.key, gridFocused) {
                if (gridFocused && fcLogo != null && fcLogo.key != picked.key) logoPickerFor = fcLogo
            }
            // The channel as shown now (so a new pick shows straight away in the panel).
            val shown by viewModel.displayChannels.collectAsStateWithLifecycle()
            val ch = ui.channels.firstOrNull { it.key == picked.key }
                ?: shown.firstOrNull { it.key == picked.key } ?: picked
            LogoSidePanel(
                channel = ch,
                viewModel = viewModel,
                style = menuStyle,
                hazeState = panelHaze,
                modifier = Modifier.align(Alignment.CenterEnd),
                onDone = closeLogoPanel,
                onLeft = { runCatching { gridFocus.requestFocus() } },
                focusTick = logoPanelFocusTick
            )
        }
        }

        BoxPart { // Its own part of the guide screen (see [BoxPart]).
        // ---------------------------------------------------------------- dialogs
        manualRecordingFor?.let { ch ->
            com.nuvio.tv.livetv.record.ManualRecordingDialog(
                channel = ch,
                use24h = settings.use24HourClock,
                onSchedule = { title, start, stop, days ->
                    manualRecordingFor = null
                    com.nuvio.tv.livetv.record.LiveTvNotice.show(viewModel.scheduler.addManual(ch, title, start, stop, days))
                    scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                },
                onKeyword = { keyword -> viewModel.scheduler.addKeyword(ch, keyword) },
                onDismiss = {
                    manualRecordingFor = null
                    scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                }
            )
        }
        stationPicker?.let { station ->
            GroupedGuideChannelPicker(
                viewModel, station, ui.alternatives(station.key), programs, playback.channelKey, now,
                use24h = settings.use24HourClock,
                onDismiss = { stationPicker = null; lastKeyAt = System.currentTimeMillis() },
                onPick = { stationPicker = null; playChannel(it, station) },
            )
        }
        menuTarget?.let { target ->
            // Resolved here for the click handlers below (stringResource can't run inside them).
            val removedRecentText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_removed_recent)
            val renameChannelText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_rename_channel)
            val renameHintText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_rename_hint)
            val channelNumberText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_channel_number)
            val numberHintText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_number_hint)
            ChannelContextMenu(
                target = target,
                streamCount = ui.alternatives(target.channel.key).size,
                onChooseStream = { menuTarget = null; stationPicker = target.channel },
                channelName = guideChannelName(target.channel),
                englishEvent = target.channel.key in presentation.eventLabels ||
                    com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(target.channel.key) in presentation.eventLabels,
                reminderSet = target.block?.program?.let { p -> user.reminders.any { it.channelKey == com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(target.channel.key) && it.startMs == p.startMs } } == true,
                onRemind = { p -> viewModel.toggleReminder(target.channel, p); menuTarget = null },
                recordLabel = recordLabel(target.channel, target.block?.program),
                onRecord = { p -> menuTarget = null; doRecord(target.channel, p) },
                seriesLabel = seriesLabel(target.channel, target.block?.program),
                onSeries = { p -> menuTarget = null; doSeries(target.channel, p) },
                onSeriesNew = { p -> menuTarget = null; doSeries(target.channel, p, newOnly = true) },
                onScheduleRecording = { menuTarget = null; manualRecordingFor = target.channel },
                canRestart = viewModel.canWatchFromStart(target.channel),
                restartLabel = androidx.compose.ui.res.stringResource(viewModel.restartLabel(target.channel)),
                onRestart = {
                    menuTarget = null
                    if (viewModel.watchFromStart(target.channel)) goFullscreen()
                },
                isFavorite = target.channel.key in user.favorites,
                inFavoritesGroup = ui.selectedGroupId == ChannelGroup.FAVORITES,
                inRecentGroup = ui.selectedGroupId == ChannelGroup.RECENT,
                onRemoveRecent = {
                    viewModel.removeFromRecent(target.channel.key)
                    menuTarget = null
                    com.nuvio.tv.livetv.record.LiveTvNotice.show(removedRecentText)
                },
                now = now,
                onDismiss = { menuTarget = null },
                onWatch = { menuTarget = null; viewModel.preview(target.channel, startFullscreen = true); goFullscreen() },
                onCatchup = { program ->
                    menuTarget = null
                    if (viewModel.playCatchup(target.channel, program)) goFullscreen()
                },
                onToggleFavorite = { viewModel.toggleFavorite(target.channel); menuTarget = null },
                onMoveFavorite = { d ->
                    viewModel.moveFavorite(target.channel, d)
                    row = (row + d).coerceIn(0, (channels.size - 1).coerceAtLeast(0))
                },
                customGroupId = ui.selectedGroupId.takeIf { it.startsWith(ChannelGroup.CUSTOM_PREFIX) },
                onMoveInGroup = { gid, d ->
                    viewModel.moveInGroup(gid, target.channel, d)
                    row = (row + d).coerceIn(0, (channels.size - 1).coerceAtLeast(0))
                },
                onRemoveFromGroup = { gid -> viewModel.removeFromGroup(gid, target.channel); menuTarget = null },
                onRename = {
                    menuTarget = null
                    textPrompt = TextPrompt(
                        title = renameChannelText,
                        initial = target.channel.name,
                        hint = renameHintText,
                        onConfirm = { viewModel.renameChannel(target.channel, it) }
                    )
                },
                onChangeEpg = { menuTarget = null; epgPickerFor = target.channel },
                onChangeLogo = { menuTarget = null; logoPickerFor = target.channel },
                onRenumber = {
                    menuTarget = null
                    textPrompt = TextPrompt(
                        title = channelNumberText,
                        initial = target.channel.number.toString(),
                        hint = numberHintText,
                        numeric = true,
                        onConfirm = { viewModel.setChannelNumber(target.channel, it.trim().toIntOrNull()) }
                    )
                },
                onHide = {
                    viewModel.hideChannel(target.channel)
                    menuTarget = null
                },
                canReorder = viewModel.canReorder(ui.selectedGroupId),
                onReorder = {
                    menuTarget = null
                    reorderGroupId = ui.selectedGroupId
                    reorderList = if (ui.stations == null) channels else ui.ungroupedChannels
                    reorderActive = true
                    reorderKey = target.channel.key
                    row = reorderList.indexOfFirst { it.key == target.channel.key }.coerceAtLeast(0)
                    scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                },
                onCopy = { menuTarget = null; copyPickerFor = target.channel },
                onCopyMany = {
                    menuTarget = null
                    copyPickChannels = if (ui.stations == null) channels else ui.ungroupedChannels
                    copyPicked = setOf(target.channel.key)
                    copyPickMode = true
                    row = copyPickChannels.indexOfFirst { it.key == target.channel.key }.coerceAtLeast(0)
                    scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                },
                isCopyHere = viewModel.isCopyIn(ui.selectedGroupId, target.channel),
                onRemoveCopy = { viewModel.removeCopy(ui.selectedGroupId, target.channel); menuTarget = null },
                onPickFavorites = {
                    menuTarget = null
                    favoritesChannels = if (ui.stations == null) channels else ui.ungroupedChannels
                    pendingFavorites = user.favorites.toSet() intersect channels.map { it.key }.toSet()
                    favoritesMode = true
                    row = favoritesChannels.indexOfFirst { it.key == target.channel.key }.coerceAtLeast(0)
                    scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
                },
                onManageVisibility = {
                    menuTarget = null
                    val list = viewModel.channelsWithHidden()
                    // Where the channel sits on screen now, so it stays right there once the
                    // hidden channels are back in the list. (The list used to jump: hidden
                    // channels above it pushed everything down, off what you'd picked.)
                    val oldIdx = channels.indexOfFirst { it.key == target.channel.key }.takeIf { it >= 0 } ?: row
                    val slot = (oldIdx - listState.firstVisibleItemIndex).coerceAtLeast(0)
                    val slotOffset = listState.firstVisibleItemScrollOffset
                    visibilityChannels = list
                    pendingHidden = user.hiddenChannels intersect list.map { it.key }.toSet()
                    visibilityMode = true
                    row = list.indexOfFirst { it.key == target.channel.key }.coerceAtLeast(0)
                    scope.launch {
                        delay(40) // once the longer list is in place
                        listState.scrollToItem((row - slot).coerceAtLeast(0), if (row - slot >= 0) slotOffset else 0)
                        delay(20)
                        runCatching { gridFocus.requestFocus() }
                    }
                },
                onHideGroup = {
                    viewModel.hideGroup(target.channel.groupId)
                    menuTarget = null
                },
                onProgramInfo = { menuTarget = null; infoFromMenu = true; infoTarget = target },
                focusProgramInfo = menuOnInfo,
                streamProgram = if (target.block?.program?.channelNameSchedule != null) null
                    else target.block?.program ?: viewModel.currentProgram(target.channel.key),
                onFindInNuvio = { p -> menuTarget = null; findInNuvio(p, target.channel) },
                onFixMatch = if (viewModel.canFixMatch(target.block?.program ?: viewModel.currentProgram(target.channel.key), target.channel))
                    { p -> menuTarget = null; fixMatchFor = p to target.channel } else null,
                onSearch = { menuTarget = null; LiveTvSearchBridge.origin.value = LiveTvSearchBridge.GUIDE; onOpenNuvioSearch() },
                onRefresh = { menuTarget = null; viewModel.refresh() },
                onGuideDisplay = { menuTarget = null; guideGearOpen = true },
                onSettings = { menuTarget = null; onOpenSettings() }
            )
        }
        fixMatchFor?.let { (p, ch) ->
            GuideFixMatch(viewModel, p, ch, onDone = {
                fixMatchFor = null
                scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
            })
        }
        if (guideGearOpen && guideFiltersOpen) {
            GuideFiltersPanel(
                state = viewModel.guideFilterSession,
                onDismiss = { guideFiltersOpen = false }
            )
        } else if (guideGearOpen) {
            GuideGearPanel(
                settings = settings,
                onChange = { f -> viewModel.updateSettings(f) },
                filtersActive = channelFilters.active,
                onFilters = { guideFiltersOpen = true },
                onSettings = { guideGearOpen = false; onOpenSettings() },
                onDismiss = { guideGearOpen = false; scope.launch { delay(60); runCatching { gridFocus.requestFocus() } } }
            )
        }
        infoTarget?.let { target ->
            ProgramInfoDialog(
                target = target,
                channelName = guideChannelName(target.channel),
                englishEvent = target.channel.key in presentation.eventLabels ||
                    com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(target.channel.key) in presentation.eventLabels,
                now = now,
                use24h = settings.use24HourClock,
                showEpisode = settings.showEpisodeNumbers,
                onDismiss = {
                    infoTarget = null
                    if (infoFromMenu) { menuOnInfo = true; menuTarget = target }
                    showsReopen?.let { showsQuery = it }
                    showsReopen = null
                },
                onFind = { p -> infoTarget = null; findInNuvio(p, target.channel) },
                onWatch = { infoTarget = null; playChannel(target.channel) },
                onCatchup = { p ->
                    infoTarget = null
                    if (viewModel.playCatchup(target.channel, p)) goFullscreen()
                },
                reminderSet = target.block?.program?.let { p -> user.reminders.any { it.channelKey == com.nuvio.tv.livetv.model.ChannelPlacement.baseKeyOf(target.channel.key) && it.startMs == p.startMs } } == true,
                onRemind = { p -> viewModel.toggleReminder(target.channel, p); infoTarget = null },
                recordLabel = recordLabel(target.channel, target.block?.program),
                onRecord = { p -> infoTarget = null; doRecord(target.channel, p) },
                canRestart = viewModel.canWatchFromStart(target.channel),
                onRestart = {
                    infoTarget = null
                    if (viewModel.watchFromStart(target.channel)) goFullscreen()
                }
            )
        }
        }
        BoxPart { // Its own part of the guide screen (see [BoxPart]).
        textPrompt?.let { prompt ->
            TextInputDialog(
                title = prompt.title,
                initial = prompt.initial,
                hint = prompt.hint,
                confirmLabel = noticeContext.getString(R.string.iptv_gx_save),
                numeric = prompt.numeric,
                onDismiss = { textPrompt = null },
                onConfirm = { value -> prompt.onConfirm(value); textPrompt = null }
            )
        }
        pinGroup?.let { g ->
            TextInputDialog(
                title = when {
                    pinWrong -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_wrong_pin_try_again)
                    pinRemovesLock -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_pin_enter_remove_lock)
                    else -> androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_pin_locked_title, g.title)
                },
                initial = "",
                hint = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_od_pin),
                confirmLabel = androidx.compose.ui.res.stringResource(if (pinRemovesLock) com.nuvio.tv.R.string.iptv_guide_remove_lock else com.nuvio.tv.R.string.iptv_od_unlock),
                numeric = true,
                onDismiss = { pinGroup = null; pinRemovesLock = false },
                onConfirm = { pin ->
                    if (pinRemovesLock) {
                        if (viewModel.checkPin(pin)) { viewModel.setGroupLocked(g.id, false); pinGroup = null; pinRemovesLock = false } else pinWrong = true
                    } else if (viewModel.unlockGroup(g, pin)) {
                        pinGroup = null
                        viewModel.selectGroup(g.id)
                        groupsOpen = false
                        scope.launch { delay(80); runCatching { gridFocus.requestFocus() } }
                    } else pinWrong = true
                }
            )
        }
        copyPickerFor?.let { ch ->
            val newGroupTitleText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_new_group)
            val groupNameHintText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_group_name_hint)
            GroupPickerDialog(
                channel = ch,
                groups = viewModel.copyTargets(ch),
                title = noticeContext.getString(R.string.iptv_gx_copy_to, ch.name),
                onDismiss = { copyPickerFor = null },
                onPick = { g -> viewModel.copyToGroup(g.id, ch); copyPickerFor = null },
                onNewGroup = {
                    copyPickerFor = null
                    textPrompt = TextPrompt(
                        title = newGroupTitleText,
                        initial = "",
                        hint = groupNameHintText,
                        onConfirm = { name -> viewModel.createGroupWith(name, ch) }
                    )
                }
            )
        }
        if (copyTargetPicker) {
            val picks = copyPickChannels.filter { it.key in copyPicked }
            val newGroupTitleText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_new_group)
            val groupNameHintText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_group_name_hint)
            GroupPickerDialog(
                channel = null,
                groups = viewModel.bulkCopyTargets(),
                title = noticeContext.resources.getQuantityString(R.plurals.iptv_gx_copy_n_to, picks.size, picks.size),
                onDismiss = { copyTargetPicker = false },
                onPick = { g ->
                    val added = viewModel.copyChannelsToGroup(g.id, picks)
                    copyTargetPicker = false
                    copyPickMode = false
                    com.nuvio.tv.livetv.record.LiveTvNotice.show(
                        if (added == 0) noticeContext.getString(R.string.iptv_gx_already_in, g.title) else noticeContext.resources.getQuantityString(R.plurals.iptv_gx_copied_n_to, added, added, g.title)
                    )
                },
                onNewGroup = {
                    copyTargetPicker = false
                    textPrompt = TextPrompt(
                        title = newGroupTitleText,
                        initial = "",
                        hint = groupNameHintText,
                        onConfirm = { name ->
                            viewModel.createGroupWithChannels(name, picks)
                            copyPickMode = false
                            com.nuvio.tv.livetv.record.LiveTvNotice.show(
                                noticeContext.resources.getQuantityString(R.plurals.iptv_gx_copied_n_to, picks.size, picks.size, name.trim().ifBlank { noticeContext.getString(R.string.iptv_gx_my_group) })
                            )
                        }
                    )
                }
            )
        }
        playlistMenu?.let { id ->
            val name = playlistNames[id]
            if (name == null) {
                playlistMenu = null
            } else {
                // Add-on lists also get their guide matching switch and Update now.
                val matching = addonPlaylists[id]
                val onText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_addon_guide_matching_on)
                val offText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_addon_guide_matching_off)
                val updateText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_update_now)
                val renameText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_rename_playlist)
                val renameTitle = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_rename_playlist_title)
                val renameHint = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_playlist_name_hint)
                ActionMenuDialog(
                    title = name,
                    actions = buildList {
                        add(renameText to {
                            playlistMenu = null
                            textPrompt = TextPrompt(
                                title = renameTitle,
                                initial = name,
                                hint = renameHint,
                                onConfirm = { viewModel.renamePlaylist(id, it) }
                            )
                        })
                        if (matching != null) {
                            // Listings by channel name: off when they're wrong for this list.
                            add((if (matching) onText else offText) to {
                                viewModel.setGuideNameMatch(id, !matching); playlistMenu = null
                            })
                            add(updateText to { viewModel.updatePlaylistNow(id); playlistMenu = null })
                        }
                    },
                    onDismiss = { playlistMenu = null }
                )
            }
        }
        bulkVisibility?.let { bulk ->
            val forGroups = bulk == BulkVisibility.HIDE_GROUPS || bulk == BulkVisibility.SHOW_GROUPS
            val hide = bulk == BulkVisibility.HIDE_GROUPS || bulk == BulkVisibility.HIDE_CHANNELS
            fun close() {
                bulkVisibility = null
                // Back where you were in the list.
                if (forGroups) jumpToGroup(groupVisibilityFocus)
                else scope.launch { delay(60); runCatching { gridFocus.requestFocus() } }
            }
            ActionMenuDialog(
                title = androidx.compose.ui.res.stringResource(when (bulk) {
                    BulkVisibility.HIDE_GROUPS -> com.nuvio.tv.R.string.iptv_guide_hide_all_groups
                    BulkVisibility.SHOW_GROUPS -> com.nuvio.tv.R.string.iptv_guide_show_all_groups
                    BulkVisibility.HIDE_CHANNELS -> com.nuvio.tv.R.string.iptv_guide_hide_all_channels
                    BulkVisibility.SHOW_CHANNELS -> com.nuvio.tv.R.string.iptv_guide_show_all_channels
                }),
                // Cancel first, so a stray OK changes nothing.
                actions = listOf(
                    androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.action_cancel) to { close() },
                    androidx.compose.ui.res.stringResource(if (hide) com.nuvio.tv.R.string.iptv_guide_hide_all else com.nuvio.tv.R.string.iptv_settings_show_all) to {
                        when (bulk) {
                            BulkVisibility.HIDE_GROUPS -> groupHiddenPending = groupVisibilityList.orEmpty().map { it.id }.toSet()
                            BulkVisibility.SHOW_GROUPS -> groupHiddenPending = emptySet()
                            BulkVisibility.HIDE_CHANNELS -> pendingHidden = visibilityChannels.map { it.key }.toSet()
                            BulkVisibility.SHOW_CHANNELS -> pendingHidden = emptySet()
                        }
                        close()
                    }
                ),
                onDismiss = { close() }
            )
        }
        groupMenu?.let { g ->
            val isCustom = g.id.startsWith(ChannelGroup.CUSTOM_PREFIX)
            val favAddText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_add_favorite_group)
            val favRemoveText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_remove_favorite_group)
            // Resolved here: buildList below isn't a composable scope.
            val clearRecentText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_clear_recent)
            val recentClearedText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_recent_cleared)
            val renameGroupMenuText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_rename_group_menu)
            val renameGroupText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_od_rename_group)
            val groupNameHintText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_group_name_hint)
            val renameHintText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_rename_hint)
            val removeLockMenuText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_remove_parental_lock)
            val lockWithPinText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_lock_with_pin)
            val pickFavoritesMenuText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_pick_favorites_menu)
            val copyChannelsMenuText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_copy_channels_menu)
            val manageVisibilityMenuText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_manage_visibility_menu)
            val reorderGroupsMenuText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_reorder_groups_menu)
            val moveUpText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_move_up)
            val moveDownText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_settings_move_down)
            val newGroupMenuText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_new_group_menu)
            val newGroupText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.livetv_backups_new_group)
            val hideGroupText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_hide_group)
            val deleteGroupText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_delete_group)
            val sortAzText = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_sort_a_z)
            ActionMenuDialog(
                title = g.title,
                actions = buildList {
                    if (g.id == ChannelGroup.RECENT) {
                        add(clearRecentText to {
                            groupMenu = null
                            viewModel.clearRecent()
                            com.nuvio.tv.livetv.record.LiveTvNotice.show(recentClearedText)
                        })
                        return@buildList
                    }
                    add(renameGroupMenuText to {
                        groupMenu = null
                        textPrompt = TextPrompt(
                            title = renameGroupText,
                            initial = g.title,
                            hint = if (isCustom) groupNameHintText else renameHintText,
                            onConfirm = { viewModel.renameGroup(g.id, it) }
                        )
                    })
                    if (viewModel.isGroupFavorite(g.id)) add(favRemoveText to {
                        viewModel.setGroupFavorite(g.id, false); groupMenu = null
                    }) else add(favAddText to {
                        viewModel.setGroupFavorite(g.id, true); groupMenu = null
                    })
                    // Favorites / your own groups: put them in A–Z order once (you can still move channels after).
                    if ((g.id == ChannelGroup.FAVORITES || isCustom) && g.count > 1) add(sortAzText to {
                        groupMenu = null
                        viewModel.sortListByName(g.id)
                    })
                    if (viewModel.parentalEnabled()) {
                        if (viewModel.isGroupLockSet(g.id)) add(removeLockMenuText to {
                            groupMenu = null
                            pinRemovesLock = true
                            pinWrong = false
                            pinGroup = g
                        }) else add(lockWithPinText to {
                            groupMenu = null
                            viewModel.setGroupLocked(g.id, true)
                            if (ui.selectedGroupId == g.id) viewModel.selectGroup(ui.defaultGroupId)
                        })
                    }
                    if (g.id != ChannelGroup.FAVORITES && g.id != ChannelGroup.RECENT && g.id != ChannelGroup.SEARCH) add(pickFavoritesMenuText to {
                        groupMenu = null
                        val list = viewModel.channelsInGroup(g.id)
                        if (list.isEmpty()) {
                            com.nuvio.tv.livetv.record.LiveTvNotice.show(noticeContext.getString(R.string.iptv_guide_notice_no_channels_in, g.title))
                        } else {
                            if (ui.selectedGroupId != g.id) viewModel.selectGroup(g.id)
                            favoritesChannels = list
                            pendingFavorites = user.favorites.toSet() intersect list.map { it.key }.toSet()
                            favoritesMode = true
                            row = 0
                            groupsOpen = false
                            nameFocus = settings.browseByChannelName
                            scope.launch { delay(80); listState.scrollToItem(0); runCatching { gridFocus.requestFocus() } }
                        }
                    })
                    if (g.id != ChannelGroup.RECENT && g.id != ChannelGroup.SEARCH) add(copyChannelsMenuText to {
                        groupMenu = null
                        val list = viewModel.channelsInGroup(g.id)
                        if (list.isEmpty()) {
                            com.nuvio.tv.livetv.record.LiveTvNotice.show(noticeContext.getString(R.string.iptv_guide_notice_no_channels_in, g.title))
                        } else {
                            if (ui.selectedGroupId != g.id) viewModel.selectGroup(g.id)
                            copyPickChannels = list
                            copyPicked = emptySet()
                            copyPickMode = true
                            row = 0
                            groupsOpen = false
                            nameFocus = settings.browseByChannelName
                            scope.launch { delay(80); listState.scrollToItem(0); runCatching { gridFocus.requestFocus() } }
                        }
                    })
                    add(manageVisibilityMenuText to {
                        groupMenu = null
                        val all = viewModel.groupsWithHidden()
                        groupVisibilityList = all
                        groupHiddenPending = user.hiddenGroups intersect all.map { it.id }.toSet()
                        // Starts on the group you opened it from, not back at the top.
                        if (all.any { it.id == g.id }) { groupVisibilityFocus = g.id; jumpToGroup(g.id) }
                        else scope.launch { delay(80); runCatching { groupsFocus.requestFocus() } }
                    })
                    add(reorderGroupsMenuText to {
                        groupMenu = null
                        groupWorking = ui.groups.filter { !it.special }
                        groupReorderId = g.id
                        groupReorderMode = true
                        groupTicked = emptySet()
                        groupReorderFocus = g.id
                        scope.launch { delay(80); runCatching { groupsFocus.requestFocus() } }
                    })
                    add(moveUpText to { viewModel.moveGroup(g.id, -1) })
                    add(moveDownText to { viewModel.moveGroup(g.id, 1) })
                    add(newGroupMenuText to {
                        groupMenu = null
                        textPrompt = TextPrompt(
                            title = newGroupText, initial = "", hint = groupNameHintText,
                            onConfirm = { name -> viewModel.createGroupWith(name, null) }
                        )
                    })
                    add(hideGroupText to { viewModel.hideGroup(g.id); groupMenu = null })
                    if (isCustom) add(deleteGroupText to { viewModel.deleteGroup(g.id); groupMenu = null })
                },
                onDismiss = { groupMenu = null }
            )
        }
        // Left Information some other way (watching, a reminder…): the results aren't reopened later.
        LaunchedEffect(infoTarget) { if (infoTarget == null) showsReopen = null }
        showsQuery?.let { q ->
            GuideShowResults(
                query = q,
                viewModel = viewModel,
                channels = ui.allVisibleChannels,
                now = now,
                use24h = settings.use24HourClock,
                onPick = { ch, p ->
                    showsReopen = q
                    showsQuery = null
                    infoFromMenu = false
                    infoTarget = MenuTarget(ch, GuideBlock(p.startMs, p.stopMs, p))
                },
                onDismiss = { showsQuery = null }
            )
        }
        if (searchOpen) {
            SearchDialog(
                initial = ui.searchQuery,
                onShows = { q -> searchOpen = false; showsQuery = q },
                onDismiss = { searchOpen = false },
                onSearch = { q ->
                    searchOpen = false
                    viewModel.setSearchQuery(q)
                    groupsOpen = false
                    column = GuideColumn.CHANNEL
                    row = 0
                    resetToNow()
                    scope.launch { delay(80); runCatching { gridFocus.requestFocus() } }
                }
            )
        }

        if (numberBuffer.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 24.dp, end = com.nuvio.tv.mobile.mobileDp(32.dp, 12.dp))
                    .skinPanel(RoundedCornerShape(10.dp), border = null, kind = com.nuvio.tv.ui.components.SkinPanelKind.OVER_VIDEO)
                    .padding(horizontal = 22.dp, vertical = 10.dp)
            ) {
                LiveText(numberBuffer, size = LiveType.Display, weight = FontWeight.Bold)
            }
        }
        }
    
        BoxPart { // Its own part of the guide screen (see [BoxPart]).
        // ---------------------------------------------------------------- full screen
        if (fullscreen) {
            // Back, or Stop (a remote button): Stop leaves the same way but nothing keeps playing.
            fun leaveFullscreen(stop: Boolean) {
                fullscreenComing = false
                val recordingReturn = com.nuvio.tv.livetv.record.RecordingLaunch.takeReturn()
                if (recordingReturn != null || viewModel.catchup.value?.recordingId != null) {
                    // A recording from Recordings / the Calendar: its spot is kept, and Back goes back there.
                    viewModel.stopRecordingPlayback()
                    fullscreenShown = false
                    if (recordingReturn != null) onReturnTo(recordingReturn) else exitFullscreenTick++
                } else if (com.nuvio.tv.livetv.sports.SportsLaunch.takeReturnToSports()) {
                    if (stop) stopPlaying()
                    // Keep the picture full screen throughout the transition back to Sports.
                    onReturnToSports()
                } else {
                    if (stop) stopPlaying() else stopIfNoPreview()
                    fullscreenShown = false; exitFullscreenTick++
                }
            }
            LiveTvPlayerScreen(
                onBack = { if (!phoneTurn.waitsToLeave()) leaveFullscreen(stop = false) },
                onStop = { leaveFullscreen(stop = true) },
                onFindInNuvio = { com.nuvio.tv.livetv.record.RecordingLaunch.clearReturn(); com.nuvio.tv.livetv.sports.SportsLaunch.clearReturn(); fullscreenComing = false; fullscreenShown = false; exitFullscreenTick++; onFindInNuvio() },
                onOpenNuvioTitle = { t -> com.nuvio.tv.livetv.record.RecordingLaunch.clearReturn(); com.nuvio.tv.livetv.sports.SportsLaunch.clearReturn(); fullscreenComing = false; fullscreenShown = false; exitFullscreenTick++; onOpenNuvioTitle(t) },
                onOpenGuide = {
                    // The TV Guide tile: the guide itself, never back to Sports or Recordings.
                    com.nuvio.tv.livetv.record.RecordingLaunch.clearReturn()
                    com.nuvio.tv.livetv.sports.SportsLaunch.clearReturn()
                    fullscreenComing = false
                    if (viewModel.catchup.value?.recordingId != null) viewModel.stopRecordingPlayback()
                    else stopIfNoPreview()
                    fullscreenShown = false; exitFullscreenTick++
                },
                onBackToGroups = { com.nuvio.tv.livetv.record.RecordingLaunch.clearReturn(); com.nuvio.tv.livetv.sports.SportsLaunch.clearReturn(); fullscreenComing = false; stopIfNoPreview(); fullscreenShown = false; savedSpot = null; exitFullscreenTick++; focusGuideOrGroups() },
                embedded = true,
                onOpenSettings = onOpenSettings,
                onOpenSportsMultiview = { panes -> onOpenSportsMultiview(panes, playback.channelKey) },
                onOpenMultiview = ::openMultiview,
                onOpenSportsGame = { id ->
                    // Leaving full screen for the Sports page: Back there comes back to full screen.
                    com.nuvio.tv.livetv.record.RecordingLaunch.clearReturn()
                    com.nuvio.tv.livetv.sports.SportsLaunch.clearReturn()
                    fullscreenComing = false
                    onOpenSportsGame(id)
                },
                viewModel = viewModel
            )
        } else com.nuvio.tv.mobile.MobileLeavingCover() // Phone: the guide isn't seen sideways as full screen closes
        }
    }
    }
    }
}

/** While Left is held in the guide, one step back through earlier shows per this many ms. */
private const val HELD_STEP_MS = 160L

/** Asks the Live TV guide to go full screen (from the home row, reminders, search…). */
object LiveTvFullscreen {
    /** True while Live TV is full screen (the loading bubble stays out of the way). */
    val active = kotlinx.coroutines.flow.MutableStateFlow(false)
    val requests = kotlinx.coroutines.flow.MutableStateFlow(0)
    var pending by mutableStateOf(false)
    fun request() {
        pending = true
        requests.value++
    }
}

/** An OK arriving this soon after Up/Down is treated as part of that press and ignored. */
private const val OK_WITH_ARROW_MS = 250L

/** OK held this long counts as a long press (also without key repeats, e.g. HDMI-CEC remotes). */
internal const val LONG_PRESS_MS = 550L

/** Minutes the guide can be left alone with a channel playing before it goes full screen. */
private const val GUIDE_IDLE_FULL_SCREEN_MINUTES = 2

// ==================================================================== Change Logo

/** Hide all / show all while managing visibility: asked first. */
private enum class BulkVisibility { HIDE_GROUPS, SHOW_GROUPS, HIDE_CHANNELS, SHOW_CHANNELS }

/**
 * Fix match for a guide listing: pick the right show or movie when the poster (or what Find &
 * stream opens) is a different title with the same name. The pick is kept per name, so every
 * airing of it on any channel, and its recordings, use it.
 */
@Composable
internal fun GuideFixMatch(viewModel: LiveTvViewModel, program: EpgProgram, channel: LiveChannel, onDone: () -> Unit) {
    val fix = viewModel.fixFor(program.title)
    val hint = com.nuvio.tv.livetv.data.LiveTvPosterResolver.typeHint(program, channel)
    val series = hint?.takeIf { it.strong }?.let { it.kind == com.nuvio.tv.livetv.data.LiveTvPosterResolver.Kind.SERIES }
    val query = if (series == true) com.nuvio.tv.livetv.data.LiveTvPosterResolver.searchTitleFor(program, channel) else program.title
    FixMatchDialog(
        title = program.title,
        initialQuery = fix?.meta?.name ?: LiveTvSearchBridge.cleanTitle(query).ifBlank { query },
        initialSeries = series,
        initialYear = if (series == true) null else program.year,
        scopeNote = androidx.compose.ui.res.stringResource(com.nuvio.tv.R.string.iptv_guide_fix_match_scope),
        hasFix = fix != null,
        current = com.nuvio.tv.livetv.data.TitleMatchFixes.currentOf(fix),
        search = { q, kind, year -> viewModel.searchMatches(q, kind, year) },
        onPick = { c -> viewModel.setMatch(program.title, c); onDone() },
        onReset = { viewModel.setMatch(program.title, null); onDone() },
        onDismiss = onDone
    )
}

@file:OptIn(ExperimentalTvMaterial3Api::class)

package com.nuvio.tv.ui.screens.setup

import android.content.ComponentName
import android.content.Context
import com.nuvio.tv.ui.util.tryRequestFocus
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import com.nuvio.tv.MainActivity
import com.nuvio.tv.R
import com.nuvio.tv.core.launcher.AccessibilityWatchdog
import com.nuvio.tv.core.launcher.DeviceCommands
import com.nuvio.tv.core.launcher.HomeKeeper
import com.nuvio.tv.core.launcher.LauncherAccessibilityService
import com.nuvio.tv.core.launcher.LauncherSetup
import com.nuvio.tv.core.launcher.LauncherSelfSetup
import com.nuvio.tv.core.launcher.LauncherSetupCommands
import com.nuvio.tv.core.launcher.PhoneAccount
import com.nuvio.tv.core.notification.LauncherNotificationListenerService
import com.nuvio.tv.core.server.DeviceIpAddress
import com.nuvio.tv.ui.components.LauncherLogo
import com.nuvio.tv.ui.components.brandGradientBackground
import com.nuvio.tv.ui.components.rememberLauncherSetupState
import com.nuvio.tv.livetv.sync.rememberCloudSync
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.spokenHeading
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/** Whether the first-run launcher setup has been finished or skipped. Kept simple on purpose. */
object LauncherSetupWizardPrefs {
    private const val FILE = "launcher_setup"
    private const val KEY_DONE = "wizard_done"

    fun isDone(context: Context): Boolean =
        runCatching { context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_DONE, false) }.getOrDefault(false)

    private const val KEY_STARTED = "wizard_started"

    /** The first screen was passed once. Progress itself is read from the real system state, never saved. */
    fun isStarted(context: Context): Boolean =
        runCatching { context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_STARTED, false) }.getOrDefault(false)

    fun markStarted(context: Context) {
        runCatching { context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_STARTED, true).apply() }
    }

    fun markDone(context: Context) {
        runCatching { context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_DONE, true).apply() }
    }

    private const val KEY_SUGGESTIONS = "suggestions_offered"

    /** The end-of-setup playback suggestions were shown once (they stay in Settings → Playback after that). */
    fun suggestionsOffered(context: Context): Boolean =
        runCatching { context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean(KEY_SUGGESTIONS, false) }.getOrDefault(false)

    fun markSuggestionsOffered(context: Context) {
        runCatching { context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_SUGGESTIONS, true).apply() }
    }

    /** Bumped by [openFromStart]: LauncherSetupGate shows the setup again. */
    val openRequests = MutableStateFlow(0)
    @Volatile private var startAtWelcome = false

    /** Settings → Launcher → Home Button: the whole setup again, from its first screen. */
    fun openFromStart(context: Context) {
        runCatching {
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(KEY_DONE, false).apply()
        }
        startAtWelcome = true
        openRequests.value++
    }

    /** True once after [openFromStart]: the setup opens at its first screen even when it is under way. */
    fun takeStartAtWelcome(): Boolean = startAtWelcome.also { startAtWelcome = false }

    /** Shows the setup again at the checklist (not the welcome screen), e.g. after an update turned the override off. */
    fun reopen(context: Context) {
        runCatching {
            context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_DONE, false).putBoolean(KEY_STARTED, true).apply()
        }
        openRequests.value++
    }
}

private enum class SetupStepId { HOME, OVERRIDE, NOTIFICATIONS }

/** Where first run is: the first screen, Nuvio sign-in (TV route), Setup Sync, the TV's steps, then the playback suggestions. */
private enum class Stage { WELCOME, SIGN_IN, SYNC, STEPS, SUGGESTIONS, FINISH }

private val PaneBackground = Color.White.copy(alpha = 0.022f)
private val PaneBorder = Color.White.copy(alpha = 0.07f)

/**
 * First run: makes this app the TV's Home screen. Nuvio sign-in comes first ([needsSignIn]; [onSignInFinished] starts
 * the account sync, so it runs while the rest of the setup does): on the phone route the setup's one QR code does both
 * and offers Setup Sync, YouTube and Music ([SetupPhoneAccounts]); on the TV route Nuvio's sign-in screen shows before the steps. Progress is read from the real system state, so it is
 * always right after a restart or a trip to Settings. Everything is optional and can be done later from Settings →
 * Launcher; "Skip Launcher Setup" leaves it all for later.
 */
@Composable
fun LauncherSetupWizard(needsSignIn: Boolean, isSignedIn: () -> Boolean, onSignInFinished: () -> Unit, onFinished: () -> Unit) {
    val context = LocalContext.current
    // After a restart (or coming back from Settings) skip the first screen when setup is already under way:
    // either it was started before, or some of the system state is already in place.
    // Opened from Settings → Launcher → Home Button: from the first screen, and Back there closes it.
    val fromSettings = remember { LauncherSetupWizardPrefs.takeStartAtWelcome() }
    var stage by remember {
        val underWay = !fromSettings && (
            LauncherSetupWizardPrefs.isStarted(context) || LauncherSetup.homeAppSet(context) ||
                LauncherAccessibilityService.isServiceEnabled(context) ||
                LauncherNotificationListenerService.isAccessGranted(context)
            )
        mutableStateOf(if (underWay) Stage.STEPS else Stage.WELCOME)
    }
    // Back from the suggestions (or the finish screen) goes to the screen before them (the phone's QR code, or the TV's steps).
    var beforeSuggestions by remember { mutableStateOf(Stage.STEPS) }
    // Setup Sync starts with the setup, not with Home after it: signing in here brings the saved setup over right away.
    val sync = rememberCloudSync()
    LaunchedEffect(Unit) { runCatching { sync?.start(duringSetup = true) } }
    var syncShown by remember { mutableStateOf(fromSettings) }
    // The setup's one QR code asks for these too (not when it was opened from Settings, for the launcher's part only).
    fun phoneAccounts() = if (fromSettings) emptyList() else PhoneAccount.entries.filter {
        it != PhoneAccount.SYNC || (isSignedIn() && sync?.needsAsking() == true)
    }
    // Said yes to Setup Sync on the phone: its page only shows when there's something to ask or tell. With our own server
    // there always is, the recovery code.
    var syncOnPhone by remember { mutableStateOf(false) }
    fun syncSettled() = syncOnPhone && sync?.vault == null && sync?.state?.value?.let { it.enabled && !it.busy && it.prompt == null } == true
    var beforeSync by remember { mutableStateOf(Stage.WELCOME) }
    var afterSync by remember { mutableStateOf<() -> Unit>({}) }
    /** Shows Setup Sync's page once, then goes on. Nothing about it without a Nuvio account ([isSignedIn]). */
    fun throughSync(then: () -> Unit) {
        if (syncShown || !isSignedIn() || sync?.canSetUp() != true || syncSettled()) return then()
        syncShown = true
        beforeSync = if (stage == Stage.SIGN_IN) Stage.WELCOME else stage
        afterSync = then
        stage = Stage.SYNC
    }
    fun begin() {
        LauncherSetupWizardPrefs.markStarted(context)
        stage = if (needsSignIn) Stage.SIGN_IN else Stage.STEPS
    }
    // The last screen offers to optimize the app, where the setup gave the access it needs.
    fun goToFinish() {
        if (canOptimizeNow(context)) stage = Stage.FINISH else onFinished()
    }
    fun finishSteps() {
        beforeSuggestions = if (stage == Stage.SYNC) beforeSync else stage
        if (LauncherSetupWizardPrefs.suggestionsOffered(context)) goToFinish() else stage = Stage.SUGGESTIONS
    }
    BackHandler(enabled = fromSettings && stage == Stage.WELCOME) { onFinished() }
    // Notflix Launcher: first run already looks like Notflix (red buttons, Notflix wordmark).
    com.nuvio.tv.ui.appearance.NotflixPresentationTheme(active = true) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .brandGradientBackground()
    ) {
        when (stage) {
            Stage.WELCOME -> {
                // Where the phone setup works, the first screen is its QR code: the phone signs in and does the rest,
                // and the TV moves on by itself when it's done (PhoneSetupWelcome).
                val phone = remember { com.nuvio.tv.core.launcher.PhoneSetupHost.start(context) }
                if (phone != null) {
                    PhoneSetupWelcome(
                        session = phone,
                        needsSignIn = needsSignIn,
                        onSignInFinished = onSignInFinished,
                        accounts = ::phoneAccounts,
                        sync = sync,
                        onSync = { on -> if (on) syncOnPhone = true else { sync?.markAsked(); syncShown = true } },
                        onTvInstead = { com.nuvio.tv.core.launcher.PhoneSetupHost.stop(); begin() },
                        onSkip = { com.nuvio.tv.core.launcher.PhoneSetupHost.stop(); onFinished() },
                        onDone = { incomplete ->
                            LauncherSetupWizardPrefs.markStarted(context)
                            throughSync { if (incomplete) stage = Stage.STEPS else finishSteps() }
                        }
                    )
                } else {
                    WelcomeScreen(onStart = { begin() }, onSkip = onFinished)
                }
            }
            Stage.SIGN_IN -> com.nuvio.tv.ui.screens.account.AuthQrSignInScreen(
                onBackPress = { stage = Stage.WELCOME },
                onContinue = { onSignInFinished(); throughSync { stage = Stage.STEPS } }
            )
            Stage.SYNC -> sync?.let { SetupSyncPage(it, onBack = { stage = beforeSync }, onDone = { afterSync() }) }
            Stage.STEPS -> SetupFlowScreen(onBack = { stage = Stage.WELCOME }, onDone = { throughSync { finishSteps() } })
            Stage.SUGGESTIONS -> SetupSuggestions(
                onBack = { stage = beforeSuggestions },
                onDone = {
                    LauncherSetupWizardPrefs.markSuggestionsOffered(context)
                    goToFinish()
                }
            )
            Stage.FINISH -> SetupFinish(onBack = { stage = beforeSuggestions }, onDone = onFinished)
        }
    }
    }
}

/** Logo and headline on the left, the current screen's content in a panel on the right (like the sign-in screen). */
@Composable
internal fun TwoPaneLayout(
    left: @Composable () -> Unit,
    right: @Composable () -> Unit
) {
    Row(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(horizontal = 56.dp),
            verticalArrangement = Arrangement.Center
        ) {
            LauncherLogo(modifier = Modifier.height(72.dp))
            Spacer(Modifier.height(32.dp))
            left()
        }
        Column(
            modifier = Modifier
                .width(560.dp)
                .fillMaxHeight()
                .background(PaneBackground)
                .drawBehind {
                    drawLine(
                        color = PaneBorder,
                        start = Offset(0f, 0f),
                        end = Offset(0f, size.height),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                .padding(horizontal = 40.dp, vertical = 32.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.Center
        ) {
            right()
        }
    }
}

@Composable
private fun WelcomeScreen(onStart: () -> Unit, onSkip: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { first.requestFocus() } }
    TwoPaneLayout(
        left = {
            Text(
                stringResource(R.string.setup_flow_title),
                style = MaterialTheme.typography.displaySmall,
                color = NuvioTheme.colors.TextPrimary,
                modifier = Modifier.spokenHeading()
            )
            Spacer(Modifier.height(20.dp))
            Text(
                stringResource(R.string.wizard_welcome_points),
                style = MaterialTheme.typography.bodyLarge,
                color = NuvioTheme.colors.TextPrimary
            )
        },
        right = {
            Text(
                stringResource(R.string.setup_flow_welcome_heading),
                style = MaterialTheme.typography.headlineMedium,
                color = NuvioTheme.colors.TextPrimary,
                modifier = Modifier.spokenHeading()
            )
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.setup_flow_welcome_body),
                style = MaterialTheme.typography.bodyLarge,
                color = NuvioTheme.colors.TextSecondary
            )
            Spacer(Modifier.height(28.dp))
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth().focusRequester(first)) {
                Text(stringResource(R.string.wizard_start))
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.setup_skip_launcher))
            }
        }
    )
}

/**
 * The TV route: one button per step, done with the remote. When a step's button can't work on this TV (Android blocks
 * the override switch, or there's no notification-access page), the step says why and offers the computer command
 * ([SetupComputerStepsDialog]) or Continue. Back (on screen or the remote) goes to the step before, and from the first
 * step to the first screen ([onBack]); a step that's already done says so, with Next. Ends ([onDone]) after the last.
 */
@Composable
private fun SetupFlowScreen(onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val setup = rememberLauncherSetupState()
    var revision by remember { mutableIntStateOf(0) }
    var notificationsFailed by remember { mutableStateOf(false) }
    var notificationsOpenedAt by remember { mutableLongStateOf(0L) }

    // Android's own screens change things behind our back, so look again on return, and every second: the next step
    // appears by itself as soon as the previous one is done.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event != Lifecycle.Event.ON_RESUME) return@LifecycleEventObserver
            revision++
            // Back within a moment, still off: the TV opened nothing usable (some just close the page at once).
            if (notificationsOpenedAt != 0L && System.currentTimeMillis() - notificationsOpenedAt < QUICK_RETURN_MS &&
                !LauncherNotificationListenerService.isAccessGranted(context)
            ) notificationsFailed = true
            notificationsOpenedAt = 0L
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) { while (true) { delay(1_000); revision++ } }

    // On Shield and Google TV, asking for the Home role sent the user out to the TV's own launcher (which still gets
    // Home) and left them there: Android blocks an app in the background from coming back to the front. Skip that step.
    val roleIgnored = remember { com.nuvio.tv.core.launcher.DebuggingStatus.homeRoleIgnored(context) }
    val homeOn = setup.isDefaultHome || roleIgnored
    // Android really sends Home here (not just "holds the role"): then the override isn't needed (and costs frame time).
    val nativeHome = remember(revision) { LauncherSetup.isDefaultHome(context) }
    val overrideOn = setup.isAccessibilityActive || nativeHome
    // Once the permission is granted (phone setup, or pm grant from a computer), notification access needs no step.
    val notificationsOn = remember(revision) {
        LauncherNotificationListenerService.isAccessGranted(context) || LauncherNotificationListenerService.enableDirectly(context)
    }
    // Android blocks the override switch for apps installed outside a store, and Android TV has no menu to allow it.
    val overrideBlocked = remember(revision) {
        LauncherSetup.restrictedSettingsBlocked(context) == true || LauncherSetup.overrideAttemptFailed(context)
    }
    // An update can switch the override off without telling anyone: say so.
    val problem by HomeKeeper.problem.collectAsState()
    val overrideLost = problem == HomeKeeper.Problem.LOST_AFTER_UPDATE

    var skipped by remember { mutableStateOf(setOf<SetupStepId>()) }
    val isDone = mapOf(
        SetupStepId.HOME to homeOn,
        SetupStepId.OVERRIDE to overrideOn,
        SetupStepId.NOTIFICATIONS to notificationsOn
    )
    val steps = SetupStepId.entries
    // Opens at the first step still to do, or the first step when all are done, so they can be gone over again.
    var position by remember { mutableIntStateOf(steps.indexOfFirst { isDone[it] != true }.coerceAtLeast(0)) }
    val current = steps[position]
    val currentDone = isDone[current] == true
    fun next() {
        val later = (position + 1..steps.lastIndex).firstOrNull { isDone[steps[it]] != true }
        if (later == null) onDone() else position = later
    }
    fun back() {
        if (position > 0) position-- else onBack()
    }
    BackHandler { back() }
    // Done while it's on screen (not a step gone back to): move on by itself.
    val doneOnArrival = remember(position) { currentDone }
    LaunchedEffect(position, currentDone) { if (currentDone && !doneOnArrival) next() }
    // The computer command (pm grant) lets the app switch its own override on: do it as soon as it's granted.
    LaunchedEffect(current, revision) {
        if (current == SetupStepId.OVERRIDE && AccessibilityWatchdog.canWriteSecureSettings(context)) LauncherSelfSetup.finish(context)
    }
    val failed = when (current) {
        SetupStepId.HOME -> setup.settingsUnavailable || setup.showFallback
        SetupStepId.OVERRIDE -> overrideBlocked
        SetupStepId.NOTIFICATIONS -> notificationsFailed
    }

    val primaryFocus = remember(current, failed, currentDone) { FocusRequester() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    LaunchedEffect(current, failed, currentDone) {
        delay(150)
        // When the page's focused button goes away, Compose can hand focus to the new button in the same frame it
        // appears, before the button follows its own focus: it then has focus but draws unfocused (seen on the
        // last page, Dec 13). Dropping focus and taking it again lets it see the change.
        focusManager.clearFocus(force = true)
        repeat(12) { if (primaryFocus.tryRequestFocus()) return@LaunchedEffect; delay(150) }
    }

    val ip = remember { DeviceIpAddress.get(context) }
    val command = when (current) {
        SetupStepId.HOME -> DeviceCommands.setHome(ComponentName(context, MainActivity::class.java).flattenToString())
        SetupStepId.OVERRIDE -> "pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS"
        SetupStepId.NOTIFICATIONS -> DeviceCommands.allowNotificationListener(
            ComponentName(context, LauncherNotificationListenerService::class.java).flattenToString()
        )
    }.let { LauncherSetupCommands.adb(ip, it) }
    var showCommand by remember { mutableStateOf(false) }
    val skip: () -> Unit = { skipped = skipped + current; next() }
    fun openNotifications() {
        if (LauncherNotificationListenerService.openAccessSettings(context)) notificationsOpenedAt = System.currentTimeMillis()
        else notificationsFailed = true
    }

    TwoPaneLayout(
        left = {
            Text(
                stringResource(R.string.setup_flow_title),
                style = MaterialTheme.typography.displaySmall,
                color = NuvioTheme.colors.TextPrimary,
                modifier = Modifier.spokenHeading()
            )
            Spacer(Modifier.height(24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StepRow(stringResource(R.string.wizard_status_home), isDone[SetupStepId.HOME] == true, current == SetupStepId.HOME, SetupStepId.HOME in skipped)
                StepRow(stringResource(R.string.wizard_status_override), isDone[SetupStepId.OVERRIDE] == true, current == SetupStepId.OVERRIDE, SetupStepId.OVERRIDE in skipped)
                StepRow(stringResource(R.string.wizard_status_notifications), isDone[SetupStepId.NOTIFICATIONS] == true, current == SetupStepId.NOTIFICATIONS, SetupStepId.NOTIFICATIONS in skipped)
            }
        },
        right = {
            if (overrideLost && !overrideOn) {
                Text(stringResource(R.string.wizard_override_lost), style = MaterialTheme.typography.bodyMedium, color = NuvioTheme.colors.Warning)
                Spacer(Modifier.height(16.dp))
            }
            when (current) {
                SetupStepId.HOME -> StepHeader(1, stringResource(R.string.setup_home_title), stringResource(R.string.setup_home_body))
                SetupStepId.OVERRIDE -> StepHeader(2, stringResource(R.string.setup_override_title), stringResource(R.string.setup_override_body))
                SetupStepId.NOTIFICATIONS -> StepHeader(3, stringResource(R.string.setup_notifications_title), stringResource(R.string.setup_notifications_body))
            }
            if (currentDone) {
                Text(stringResource(R.string.setup_step_done), style = MaterialTheme.typography.bodyLarge, color = NuvioTheme.colors.TextPrimary)
                Spacer(Modifier.height(20.dp))
                Button(onClick = { next() }, modifier = Modifier.fillMaxWidth().focusRequester(primaryFocus)) {
                    Text(stringResource(R.string.setup_next))
                }
            } else if (failed) {
                Text(
                    stringResource(
                        when (current) {
                            SetupStepId.HOME -> R.string.setup_home_unavailable
                            SetupStepId.OVERRIDE -> R.string.setup_override_blocked
                            SetupStepId.NOTIFICATIONS -> R.string.setup_notifications_unavailable
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = NuvioTheme.colors.Warning
                )
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.setup_step_failed_hint), style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary)
                Spacer(Modifier.height(20.dp))
                Button(onClick = { showCommand = true }, modifier = Modifier.fillMaxWidth().focusRequester(primaryFocus)) {
                    Text(stringResource(R.string.setup_show_computer_steps))
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = skip, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.setup_continue))
                }
            } else {
                Button(
                    onClick = {
                        when (current) {
                            SetupStepId.HOME -> setup.requestDefaultHome()
                            SetupStepId.OVERRIDE -> setup.openAccessibilitySettings()
                            SetupStepId.NOTIFICATIONS -> openNotifications()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().focusRequester(primaryFocus)
                ) {
                    Text(
                        stringResource(
                            when (current) {
                                SetupStepId.HOME -> R.string.wizard_make_home
                                SetupStepId.OVERRIDE -> R.string.wizard_turn_on_override
                                SetupStepId.NOTIFICATIONS -> R.string.setup_open_notifications
                            }
                        )
                    )
                }
                when (current) {
                    SetupStepId.OVERRIDE -> {
                        Spacer(Modifier.height(10.dp))
                        Text(stringResource(R.string.setup_override_note), style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary)
                    }
                    SetupStepId.NOTIFICATIONS -> {
                        Spacer(Modifier.height(8.dp))
                        Text(stringResource(R.string.setup_notifications_hint), style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary)
                    }
                    SetupStepId.HOME -> Unit
                }
                SkipButton(skip)
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = { back() }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.setup_back))
            }
            Spacer(Modifier.height(20.dp))
            Text(stringResource(R.string.wizard_later), style = MaterialTheme.typography.bodySmall, color = NuvioTheme.colors.TextSecondary)
        }
    )

    if (showCommand) SetupComputerStepsDialog(command = command, onDismiss = { showCommand = false })
}

/** How soon after opening a Settings page a return with nothing changed counts as "the page didn't open". */
private const val QUICK_RETURN_MS = 2_000L

@Composable
private fun StepHeader(number: Int, title: String, body: String) {
    Text(
        stringResource(R.string.setup_flow_step_of, number, 3),
        style = MaterialTheme.typography.labelLarge,
        color = NuvioTheme.colors.TextSecondary
    )
    Spacer(Modifier.height(8.dp))
    Text(title, style = MaterialTheme.typography.headlineMedium, color = NuvioTheme.colors.TextPrimary, modifier = Modifier.spokenHeading())
    Spacer(Modifier.height(12.dp))
    Text(body, style = MaterialTheme.typography.bodyLarge, color = NuvioTheme.colors.TextSecondary)
    Spacer(Modifier.height(24.dp))
}

@Composable
private fun SkipButton(onClick: () -> Unit) {
    Spacer(Modifier.height(10.dp))
    OutlinedButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.setup_skip))
    }
}

@Composable
private fun StepRow(label: String, done: Boolean, current: Boolean, skipped: Boolean) {
    val marker = when {
        done -> "✓"
        skipped -> "–"
        current -> "●"
        else -> "○"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            marker,
            style = MaterialTheme.typography.titleMedium,
            color = if (done || current) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary,
            modifier = Modifier.width(32.dp)
        )
        Text(
            label,
            style = MaterialTheme.typography.titleMedium,
            color = if (done || current) NuvioTheme.colors.TextPrimary else NuvioTheme.colors.TextSecondary
        )
    }
}

package com.nuvio.tv

import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.produceState
import com.nuvio.tv.core.ui.NotflixSoundPlayer
import com.nuvio.tv.core.ui.LocalNotflixSoundPlayer
import com.nuvio.tv.ui.appearance.NotflixWhatsNewHost
import com.nuvio.tv.ui.appearance.NotflixIntroContentBoundary
import com.nuvio.tv.ui.appearance.NotflixIntroOverlay
import com.nuvio.tv.ui.appearance.NotflixIntroScene
import com.nuvio.tv.ui.appearance.NotflixIntroLifetime
import com.nuvio.tv.ui.appearance.NotflixIntroProcess
import com.nuvio.tv.ui.appearance.IntroPhase
import com.nuvio.tv.ui.appearance.IntroDecisionInput
import com.nuvio.tv.ui.appearance.IntroBinding
import androidx.compose.material.icons.filled.Favorite
import com.nuvio.tv.core.ui.NotflixUiSounds
import androidx.compose.foundation.Image
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Apps
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Search
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.mobile.hiddenWhileTurning
import com.nuvio.tv.core.performance.unlessPerformanceMode
import com.nuvio.tv.ui.screens.ambient.AmbientIdleController
import com.nuvio.tv.ui.screens.ambient.AmbientModeHost
import com.nuvio.tv.ui.screens.ambient.LocalAmbientIdleController
import com.nuvio.tv.ui.components.LaunchAnimationState
import com.nuvio.tv.ui.components.LocalStartupLoadingState
import com.nuvio.tv.ui.components.LocalStartupSplashEnabled
import com.nuvio.tv.ui.components.StartupLoadingState
import com.nuvio.tv.ui.components.StartupDestination
import com.nuvio.tv.ui.components.shouldShowStartupSplash
import com.nuvio.tv.ui.components.startupDestinationForRoute
import com.nuvio.tv.core.runtime.PluginRuntimeHooks
import com.nuvio.tv.core.util.withAppLocale
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.content.res.use
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.lifecycleScope
import androidx.metrics.performance.JankStats
import androidx.metrics.performance.PerformanceMetricsState
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.contentColorFor
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.auth.DeviceSessionRegistration
import com.nuvio.tv.core.deeplink.DeepLinkHandler
import com.nuvio.tv.core.deeplink.DeepLinkInstallResult
import com.nuvio.tv.data.repository.TrackingAddonConsentController
import com.nuvio.tv.ui.components.TrackingAddonConsentDialog
import com.nuvio.tv.core.deeplink.DeepLinkParser
import com.nuvio.tv.core.player.PlayerWindowBackdrop
import com.nuvio.tv.core.party.PartyRepository
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.sync.ProfileSyncService
import com.nuvio.tv.core.sync.StartupSyncService
import com.nuvio.tv.core.tracking.TrackingProgressRefreshCoordinator
import com.nuvio.tv.core.tracking.TrackingRefreshIntent
import com.nuvio.tv.data.local.AppOnboardingDataStore
import com.nuvio.tv.data.local.AuthSessionNoticeDataStore
import com.nuvio.tv.data.local.ExperienceModeDataStore
import com.nuvio.tv.data.local.LayoutPreferenceDataStore
import com.nuvio.tv.data.local.StartupAuthNotice
import com.nuvio.tv.data.local.ThemeDataStore
import com.nuvio.tv.data.repository.MemberAccessRepository
import com.nuvio.tv.data.remote.supabase.AvatarRepository
import com.nuvio.tv.data.simkl.SimklRewatchConsentRepository
import com.nuvio.tv.domain.model.AppFont
import com.nuvio.tv.domain.model.AppSkin
import com.nuvio.tv.domain.model.AppTheme
import com.nuvio.tv.domain.model.CustomThemeColors
import com.nuvio.tv.domain.model.AuthState
import com.nuvio.tv.domain.model.CardDepthStyle
import com.nuvio.tv.domain.model.CosmeticEntitlement
import com.nuvio.tv.domain.model.DiscoverLocation
import com.nuvio.tv.domain.model.ExperienceMode
import com.nuvio.tv.domain.model.HomeLayout
import com.nuvio.tv.domain.model.MemberAccess
import com.nuvio.tv.domain.model.NotflixCardOpening
import com.nuvio.tv.domain.model.NotflixCardSize
import com.nuvio.tv.domain.model.ProfileBackgroundSelection
import com.nuvio.tv.domain.model.resolveProfileBackgroundSelection
import com.nuvio.tv.domain.model.SettingsUiStyle
import com.nuvio.tv.domain.model.resolveAppTheme
import com.nuvio.tv.domain.model.resolveCustomThemeColors
import com.nuvio.tv.domain.deeplink.AppDeepLink
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.ui.components.NuvioScrollDefaults
import com.nuvio.tv.ui.components.LocalCardDepthStyle
import com.nuvio.tv.ui.components.LocalLandscapePosterMode
import com.nuvio.tv.ui.components.LocalAlwaysBackdropWithLogo
import com.nuvio.tv.ui.components.RewatchPromptOverlay
import com.nuvio.tv.ui.navigation.LocalNavViewModelStoreOwner
import com.nuvio.tv.ui.appearance.PresentationShell
import com.nuvio.tv.ui.appearance.PresentationShellHost
import com.nuvio.tv.ui.appearance.LocalAppearanceViewModel
import com.nuvio.tv.ui.appearance.LocalNotflixPresentation
import com.nuvio.tv.ui.appearance.NotflixPresentation
import com.nuvio.tv.ui.appearance.NotflixNavigationState
import com.nuvio.tv.ui.appearance.NotflixDestination
import com.nuvio.tv.ui.appearance.NotflixPresentationTheme
import com.nuvio.tv.ui.appearance.rememberNotflixNavigationShell
import com.nuvio.tv.ui.appearance.NotflixShellProfile
import com.nuvio.tv.domain.model.AppAppearance
import com.nuvio.tv.ui.appearance.AppearanceViewModel
import com.nuvio.tv.ui.appearance.AppearancePolicy
import com.nuvio.tv.ui.appearance.OfficialAppearanceDecision
import com.nuvio.tv.ui.appearance.OfficialAppearanceDecisionSaver
import com.nuvio.tv.ui.appearance.OfficialAppearanceSessionBinding
import com.nuvio.tv.ui.appearance.OfficialAppearanceSessionEffect
import com.nuvio.tv.data.local.NotflixAppearanceStore
import com.nuvio.tv.ui.navigation.Screen
import com.nuvio.tv.ui.navigation.rememberNavSessionViewModelStoreOwner
import com.nuvio.tv.ui.screens.party.PartyEffects
import com.nuvio.tv.ui.membership.LocalMemberAccess
import com.nuvio.tv.ui.screens.account.AuthQrSignInScreen
import com.nuvio.tv.ui.screens.addon.EssentialAddonSetupScreen
import com.nuvio.tv.ui.screens.profile.ProfileSelectionScreen
import com.nuvio.tv.core.launcher.LauncherHost
import com.nuvio.tv.livetv.lists.attachListChannelsToProfile
import com.nuvio.tv.ui.screens.setup.LauncherNavigationEffects
import com.nuvio.tv.ui.screens.setup.LauncherProfileSwitchEffect
import com.nuvio.tv.ui.screens.setup.LauncherSetupGate
import com.nuvio.tv.ui.screens.setup.LauncherSetupWizardPrefs
import com.nuvio.tv.ui.theme.NuvioTheme
import com.nuvio.tv.ui.util.LocalFastHorizontalNavigationEnabled
import com.nuvio.tv.ui.util.LocalRecompositionHighlighterEnabled
import com.nuvio.tv.updater.UpdateViewModel
import dagger.hilt.android.AndroidEntryPoint
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.nuvio.tv.core.player.dismissAutoNextOverlay
import com.nuvio.tv.core.player.onActivityResult
import com.nuvio.tv.core.player.onExternalPlayerCoveredApp
import com.nuvio.tv.core.player.raiseAutoNextOverlayOnReturn
import com.nuvio.tv.livetv.calendar.start
import android.view.ViewTreeObserver
import com.nuvio.tv.livetv.record.LiveTvRecordingService
import com.nuvio.tv.mediaextras.LocalMediaAccess
import com.nuvio.tv.mediaextras.rememberMediaAccess
import androidx.compose.ui.res.colorResource
import com.nuvio.tv.ui.components.StartupSplashScreen
import androidx.core.view.doOnAttach
import androidx.lifecycle.Lifecycle

val LocalSidebarExpanded = compositionLocalOf { false }
val LocalRootContentInset = compositionLocalOf { 0.dp }

/** Live TV fork pages' room for the older side menu (only while the menu is showing). */
val LocalForkPageInset = compositionLocalOf { 0.dp }

/** Opens Nuvio's side menu from a screen (used by Live TV's back button). */
val LocalOpenSidebar = compositionLocalOf<() -> Unit> { {} }
/** Notflix Launcher: the app-exit prompt, handed to content by the presentation shell. */
val LocalRequestAppExit = compositionLocalOf<() -> Unit> { {} }
val LocalContentFocusRequester = compositionLocalOf { FocusRequester.Default }

data class SplashBackground(
    val profileColorHex: String? = null,
    val backgroundUrl: String? = null,
    val backgroundCacheKey: String? = null,
    val skipGradient: Boolean = false
)
val LocalSplashBackground = compositionLocalOf { SplashBackground() }

internal const val SIDEBAR_AUTO_COLLAPSE_DELAY_MS = 3_000L
internal const val SIDEBAR_FOCUS_RECOVERY_ATTEMPTS = 15

internal const val MAX_SUPPORTED_FONT_SCALE = 1.15f

data class DrawerItem(
    val route: String,
    val label: String,
    val iconRes: Int? = null,
    val icon: ImageVector? = null,
    // The menu's Live TV entry (opens a list: Guide, On Demand and Recordings).
    /** Opens its own list (or, as that list's top row, goes back) instead of opening a page. */
    val isGroup: Boolean = false,
    /** The group's list is showing (this is its "‹ back" row). */
    val groupOpen: Boolean = false,
    /** A page in a group's list. */
    val isChild: Boolean = false,
    /** A small red dot (something is recording). */
    val badge: Boolean = false,
    /** The name shown in the small floating menu pill, when not [label]. */
    val pillLabel: String? = null,
    /** A thin line above this item (it starts a new part of the menu). */
    val sectionStart: Boolean = false,
    /** Kept at the bottom of the menu, below the rest (Settings). */
    val pinnedBottom: Boolean = false,
    /** An app shortcut (pinned, or playing in the background): opens this package instead of a page. */
    val appPackage: String? = null,
    /** [appPackage]'s logo (MenuIcons). */
    val appIcon: androidx.compose.ui.graphics.ImageBitmap? = null,
    /** [appIcon] is one colour, tinted like the menu's own icons. */
    val appIconGlyph: Boolean = false,
    /** Playing right now (a small dot on its icon). */
    val nowPlaying: Boolean = false,
    /** An app in the menu only because it plays: false while there (fades in), true while it fades out. */
    val appLeaving: Boolean? = null
)

/** Side-menu routes that open an app rather than a page. */
internal const val APP_SHORTCUT_ROUTE_PREFIX = "launcher_app:"

/** The menu entry that holds Guide, On Demand and Recordings. */
internal const val LIVE_TV_GROUP_ROUTE = "livetv_menu_group"

private data class MainUiPrefs(
    val theme: AppTheme = AppTheme.CRIMSON,
    val customThemeColors: CustomThemeColors = CustomThemeColors.Default,
    val memberAccess: MemberAccess = MemberAccess.None,
    val font: AppFont = AppFont.INTER,
    val amoledMode: Boolean = false,
    val amoledSurfacesMode: Boolean = false,
    val hasChosenLayout: Boolean? = null,
    val experienceMode: ExperienceMode? = null,
    val experienceModeLoaded: Boolean = false,
    val addonSetupSkipped: Boolean = false,
    val sidebarCollapsed: Boolean = false,
    val modernSidebarEnabled: Boolean = false,
    val modernSidebarBlurPref: Boolean = false,
    val discoverLocation: DiscoverLocation? = null,
    val hideCalendar: Boolean = false,
    val smoothBringIntoViewEnabled: Boolean = true,
    val fastHorizontalNavigationEnabled: Boolean = false,
    val composeHighlighterEnabled: Boolean = false,
    val settingsUiStyle: SettingsUiStyle = SettingsUiStyle.CLASSIC,
    val launcherSkin: com.nuvio.tv.domain.model.ThemeChoice = AppSkin.CLASSIC, val settingsSkin: com.nuvio.tv.domain.model.ThemeChoice = AppSkin.CLASSIC,
    val cardDepthStyle: CardDepthStyle = CardDepthStyle(),
    val landscapePosterMode: Boolean = false,
    val alwaysBackdropWithLogo: Boolean = false
)

@AndroidEntryPoint
open class MainActivity : ComponentActivity() {

    @Inject
    lateinit var themeDataStore: ThemeDataStore

    @Inject
    lateinit var liveTvPreferences: com.nuvio.tv.livetv.data.LiveTvPreferences


    @Inject
    lateinit var onDemandRepository: dagger.Lazy<com.nuvio.tv.livetv.ondemand.OnDemandRepository>

    @Inject
    lateinit var liveTvRecorder: dagger.Lazy<com.nuvio.tv.livetv.record.LiveTvRecorder>

    @Inject
    lateinit var liveTvRecordingScheduler: dagger.Lazy<com.nuvio.tv.livetv.record.LiveTvRecordingScheduler>

    @Inject
    lateinit var sportsRepository: dagger.Lazy<com.nuvio.tv.livetv.sports.SportsRepository>

    @Inject
    lateinit var calendarRepository: dagger.Lazy<com.nuvio.tv.livetv.calendar.CalendarRepository>

    // Set up with the app, so the Live TV player's settings and callbacks are in
    // place whatever screen starts a channel (Home, Sports, the Calendar…).
    @Inject
    lateinit var liveTvPlayerHooks: dagger.Lazy<com.nuvio.tv.livetv.player.LiveTvPlayerHooks>

    @Inject
    lateinit var layoutPreferenceDataStore: LayoutPreferenceDataStore

    @Inject
    lateinit var experienceModeDataStore: ExperienceModeDataStore

    @Inject
    lateinit var memberAccessRepository: MemberAccessRepository

    @Inject
    lateinit var libraryRepository: com.nuvio.tv.domain.repository.LibraryRepository

    @Inject
    lateinit var addonRepository: AddonRepository

    @Inject
    lateinit var trackingProgressRefreshCoordinator: TrackingProgressRefreshCoordinator

    @Inject
    lateinit var startupSyncService: dagger.Lazy<StartupSyncService>

    @Inject
    lateinit var profileSyncService: ProfileSyncService

    @Inject
    lateinit var profileManager: ProfileManager

    @Inject
    lateinit var notflixAppearanceStore: NotflixAppearanceStore

    @Inject
    lateinit var notflixUiSounds: NotflixUiSounds

    @Inject
    lateinit var authManager: AuthManager

    @Inject
    lateinit var deviceSessionRegistration: DeviceSessionRegistration

    @Inject
    lateinit var authSessionNoticeDataStore: AuthSessionNoticeDataStore

    @Inject
    lateinit var appOnboardingDataStore: AppOnboardingDataStore

    @Inject
    lateinit var avatarRepository: AvatarRepository

    @Inject
    lateinit var profileBackgroundRepository: com.nuvio.tv.data.remote.supabase.ProfileBackgroundRepository

    @Inject
    lateinit var trailerPlayerPool: com.nuvio.tv.core.player.TrailerPlayerPool

    @Inject
    lateinit var backgroundTrailerController: com.nuvio.tv.core.player.BackgroundTrailerController

    @Inject
    lateinit var externalPlaybackTracker: com.nuvio.tv.core.player.ExternalPlaybackTracker

    @Inject
    lateinit var companionBus: com.nuvio.tv.core.server.NotflixCompanionBus

    @Inject
    lateinit var ageGate: com.nuvio.tv.core.profile.ActiveProfileAgeGate

    @Volatile
    private var companionServer: com.nuvio.tv.core.server.NotflixCompanionServer? = null
    private var companionServerJob: kotlinx.coroutines.Job? = null
    private val companionServerLock = Any()

    @Inject
    lateinit var deepLinkHandler: DeepLinkHandler

    @Inject
    lateinit var trackingAddonConsentController: TrackingAddonConsentController

    @Inject
    lateinit var partyRepository: PartyRepository

    /*
     * Held in the activity, not in the player screen: the rewatch question has to survive navigation,
     * the way mobile holds it in `MainAppContent.kt`. `SimklRewatchConsentRepository` is a `@Singleton`
     * and not a `@HiltViewModel`, so it is injected into the activity, not taken from `hiltViewModel`.
     */
    @Inject
    lateinit var rewatchConsentRepository: SimklRewatchConsentRepository

    private val pendingDeepLinkUrl = MutableStateFlow<String?>(null)
    private val pendingLaunchIntent = MutableStateFlow<Intent?>(null)

    /** The launcher's Home/Apps keys, Button Mapper and navigation requests live in LauncherHost. */
    private val launcher = LauncherHost(this) { ambientIdleController }

    private lateinit var jankStats: JankStats
    private var appContentReady by mutableStateOf(false)

    /** Activity-level launcher for external video players. Survives all navigation changes. */
    private val externalPlayerLauncher = registerForActivityResult(
        com.nuvio.tv.core.player.ExternalPlayerResultContract()
    ) { result ->
        Log.d("MainActivity", "External player ActivityResult: $result")
        com.nuvio.tv.data.mediaserver.ServerExternalPlayback.get(this).onResult(result) // Tell the media server where the external player stopped
        externalPlaybackTracker.onActivityResult(result)
    }

    /** True until the first onResume after onCreate completes. */
    private var isFirstResumeAfterCreate = false
    private var launchAnimation: LaunchAnimationState? = null

    @OptIn(ExperimentalTvMaterial3Api::class, ExperimentalFoundationApi::class)
    override fun getResources(): android.content.res.Resources = com.nuvio.tv.core.util.LanguagePacks.attach(this, super.getResources())
    override fun attachBaseContext(newBase: Context) {
        val tag = LocaleCache.localeTag.takeIf { it != LocaleCache.UNSET }

        if (!tag.isNullOrEmpty()) {
            val locale = Locale.forLanguageTag(tag)
            Locale.setDefault(locale)
            val config = Configuration(newBase.resources.configuration)
            config.setLocale(locale)
            super.attachBaseContext(newBase.createConfigurationContext(config))
        } else {
            // "" means the user went back to the system language: undo the default set for the
            // previous app language, or formats and Accept-Language stay in it until a restart.
            if (tag == "") Locale.setDefault(android.content.res.Resources.getSystem().configuration.locales[0])
            // Cache not ready yet (very early cold start) — use system locale
            // The IO coroutine in Application.onCreate will finish before any activity
            // is usually created, but if not, we just use system locale until next launch
            super.attachBaseContext(newBase)
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        val animationRes = theme.obtainStyledAttributes(intArrayOf(R.attr.launchAnimation)).use { it.getResourceId(0, 0) }
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        if (com.nuvio.tv.core.launcher.LauncherSafeMode.redirect(this)) return // A start-up crash loop: safe mode instead
        isFirstResumeAfterCreate = true
        window?.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))

        // Wire the Activity-level launcher to the tracker
        externalPlaybackTracker.activityLauncher = externalPlayerLauncher

        PluginRuntimeHooks.onActivityCreate(this)


        // Extract extras set by the Continue Watching launcher channel preview programs.
        val isFreshLaunch = isFreshLaunchIntent(
            hasSavedInstanceState = savedInstanceState != null,
            intentFlags = intent?.flags ?: 0
        )
        val launchContentId = intent?.getStringExtra("contentId")?.takeIf { isFreshLaunch }
        if (isFreshLaunch && launchContentId == null && animationRes != 0 &&
            intent?.action != Intent.ACTION_VIEW && intent?.data == null
        ) {
            launchAnimation = com.nuvio.tv.launcher.AppIconSplash.launchAnimation(this) // The chosen icon colour's.
            splashScreen.setOnExitAnimationListener { it.remove() }
        }
        val launchContentType = intent?.getStringExtra("contentType")
        val launchMode = intent?.getStringExtra("launchMode")
        val launchVideoId = intent?.getStringExtra("videoId")
        val launchName = intent?.getStringExtra("name")
        val launchPoster = intent?.getStringExtra("poster")
        val launchBackdrop = intent?.getStringExtra("backdrop")
        val launchLogo = intent?.getStringExtra("logo")
        val launchSeason = intent?.getIntExtra("season", -1)?.takeIf { it >= 0 }
        val launchEpisode = intent?.getIntExtra("episode", -1)?.takeIf { it >= 0 }
        val launchEpisodeTitle = intent?.getStringExtra("episodeTitle")
        captureDeepLinkIntent(intent)
        if (savedInstanceState == null) com.nuvio.tv.ui.screens.search.VoiceSearchBridge.capture(intent) // Notflix Launcher: voice/remote search

        launcher.onCreate(savedInstanceState, intent)

        com.nuvio.tv.core.launcher.setLauncherContent(this) { // No accessibility tree while nothing reads it
            if (!appContentReady) {
                // This first frame uses bundled assets and does not compose the navigation tree.
                // On a cold open it matches the launch animation's first look (its icon on the
                // splash colour), so the animation then starts without a different screen between.
                val firstIntro = launchAnimation
                if (firstIntro != null) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(colorResource(R.color.splash_background)),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(firstIntro.icon),
                            contentDescription = null,
                            modifier = Modifier.size(288.dp)
                        )
                    }
                } else {
                    StartupSplashScreen(profileColorHex = null, profileBackgroundUrl = null, skipGradient = true)
                }
                return@setLauncherContent
            }
            var hasSelectedProfileThisSession by rememberSaveable { mutableStateOf(false) }
            var startupSession by remember { mutableIntStateOf(0) }
            // Triggered immediately on profile click (before system confirms selection).
            var splashTriggered by remember { mutableStateOf(false) }
            // Overrides splash background with the currently focused profile
            // so the splash matches the profile selection background.
            var splashCovering by remember { mutableStateOf(false) } // The remote's keys must not reach Home under it
            var focusedSplashColor by remember { mutableStateOf<String?>(null) }
            var focusedSplashBgUrl by remember { mutableStateOf<String?>(null) }
            var focusedSplashCacheKey by remember { mutableStateOf<String?>(null) }
            var onboardingCompletedThisSession by remember { mutableStateOf(false) }
            val hasSeenAuthQrFlow = remember(appOnboardingDataStore) {
                appOnboardingDataStore.hasSeenAuthQrOnFirstLaunch.map<Boolean, Boolean?> { it }
            }
            val hasSeenAuthQrOnFirstLaunch by hasSeenAuthQrFlow.collectAsState(initial = null)
            val authState by authManager.authState.collectAsState()
            val context = LocalContext.current
            val appearanceViewModel: AppearanceViewModel = hiltViewModel(this@MainActivity)
            val introOwner = remember { Any() }
            var introSplashReady by remember { mutableStateOf(false) }
            NotflixIntroLifetime(introOwner)
            val appearanceBinding = remember(appearanceViewModel) {
                OfficialAppearanceSessionBinding(
                    appearanceViewModel::beginSessionConfirmation,
                    appearanceViewModel::confirmSession,
                    appearanceViewModel::cancelSessionConfirmation
                )
            }
            var appearanceDecision by rememberSaveable(stateSaver = OfficialAppearanceDecisionSaver) {
                mutableStateOf<OfficialAppearanceDecision?>(null)
            }
            var appearanceDecisionConsumed by rememberSaveable { mutableStateOf(false) }
            var appearanceDecisionSerial by rememberSaveable { mutableStateOf(0L) }
            var appearanceAccountKey by rememberSaveable { mutableStateOf<String?>(null) }
            val appearanceAccount = when (val auth = authState) {
                is AuthState.FullAccount -> "account:${auth.userId}"
                is AuthState.Loading -> null
                else -> "guest"
            }
            val retireAppearanceDecision = {
                appearanceDecision = null
                appearanceDecisionConsumed = true
            }
            val selectAppearanceSession: (Int) -> Unit = { selectedId ->
                appearanceAccount?.let { account ->
                    appearanceDecisionSerial++
                    appearanceDecision = OfficialAppearanceDecision(
                        appearanceDecisionSerial, selectedId,
                        account, notflixAppearanceStore.revision.value
                    )
                    appearanceDecisionConsumed = true
                }
            }
            LaunchedEffect(appearanceAccount) {
                if (appearanceAccount != null) {
                    if (appearanceAccountKey != null && appearanceAccountKey != appearanceAccount) {
                        appearanceBinding.close()
                        retireAppearanceDecision()
                    }
                    appearanceAccountKey = appearanceAccount
                }
            }

            LaunchedEffect(authSessionNoticeDataStore, context) {
                authSessionNoticeDataStore.pendingNotice.collect { notice ->
                    if (notice == StartupAuthNotice.NUVIO) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.auth_notice_nuvio_logged_out),
                            Toast.LENGTH_LONG
                        ).show()
                        authSessionNoticeDataStore.consumeNotice(notice)
                    }
                }
            }

            val activeProfileId by profileManager.activeProfileId.collectAsState()
            val startupSplashEnabled by profileManager.startupSplashEnabled.collectAsState()
            val appearanceState by appearanceViewModel.state.collectAsState()
            val notflixActive = appearanceState.context?.profileId == activeProfileId &&
                appearanceState.effective == AppAppearance.NOTFLIX
            // M58: device-wide last seen version; null until the store answers so an update notice
            // is never mistaken for a new install.
            val whatsNewVersionFlow = remember(appOnboardingDataStore) {
                appOnboardingDataStore.notflixWhatsNewVersionCode.map<Int, Int?> { it }
            }
            val whatsNewLastSeen by whatsNewVersionFlow.collectAsState(initial = null)
            // Updates over betas that never stored a version must still show the notes once.
            val whatsNewUpdatedInstall = remember {
                runCatching {
                    val info = packageManager.getPackageInfo(packageName, 0)
                    info.lastUpdateTime > info.firstInstallTime
                }.getOrDefault(false)
            }
            val whatsNewScope = rememberCoroutineScope()
            val motionScale = rememberCoroutineScope().coroutineContext[MotionDurationScale]
            val intro = launchAnimation?.takeIf { startupSplashEnabled && motionScale?.scaleFactor != 0f }
            LaunchedEffect(intro) {
                if (intro == null) launchAnimation?.playing = false
            }
            val startupLoadingState = remember(activeProfileId, startupSession) { StartupLoadingState() }
            var postStartupReady by remember { mutableStateOf(false) }
            LaunchedEffect(startupLoadingState.complete) {
                if (startupLoadingState.complete) {
                    postStartupReady = true
                }
            }
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(3_000L)
                postStartupReady = true
            }

            if (postStartupReady) {
                PartyEffects(partyRepository)
            }

            LaunchedEffect(hasSeenAuthQrOnFirstLaunch, authState) {
                if (hasSeenAuthQrOnFirstLaunch == false && authState is AuthState.FullAccount) {
                    // Signed in during first run (the sign-in screen, or the launcher setup's phone QR code): the
                    // account's profiles and add-ons start loading now, while any setup still on screen runs.
                    startOnboardingSync()
                    appOnboardingDataStore.setHasSeenAuthQrOnFirstLaunch(true)
                    onboardingCompletedThisSession = true
                }
            }

            val profiles by profileManager.profiles.collectAsState()
            val hasEverSelectedProfile by profileManager.hasEverSelectedProfile.collectAsState()
            val rememberLastProfileEnabled by profileManager.rememberLastProfileEnabled.collectAsState()
            val persistedAppearanceProfile by profileManager.persistedAppearanceProfile.collectAsState()
            // En el primer arranque aún no hay sesión de perfil confirmada. La apariencia
            // guardada del perfil persistido decide; si no se puede leer, la app es Notflix.
            val onboardingNotflixSkin by produceState(
                initialValue = true,
                persistedAppearanceProfile,
                profiles
            ) {
                val persisted = persistedAppearanceProfile
                val context = persisted?.let { profile ->
                    notflixAppearanceStore.contextFor(
                        profileId = profile.profileId,
                        confirmed = true,
                        knownIds = profiles.map { it.id }.toSet()
                    )
                }
                value = if (context == null) {
                    true
                } else {
                    runCatching {
                        val read = notflixAppearanceStore.observe(context).first()
                        if (read.failed) true
                        else AppearancePolicy.effective(read.requested) == AppAppearance.NOTFLIX
                    }.getOrDefault(true)
                }
            }
            val activeProfile = remember(activeProfileId, profiles) {
                profiles.firstOrNull { it.id == activeProfileId }
            }
            var profilePinStates by remember { mutableStateOf<Map<Int, Boolean>>(emptyMap()) }
            var profilePinStatesResolved by remember { mutableStateOf(false) }

            LaunchedEffect(authState, profiles) {
                when (authState) {
                    is AuthState.Loading -> {
                        profilePinStatesResolved = false
                    }
                    is AuthState.FullAccount -> {
                        profilePinStatesResolved = false
                        profileSyncService.pullProfileLockStates()
                            .onSuccess { profilePinStates = it }
                            .onFailure { profilePinStates = emptyMap() }
                        profilePinStatesResolved = true
                    }
                    else -> {
                        profilePinStates = emptyMap()
                        profilePinStatesResolved = true
                    }
                }
            }

            val activeProfileHasPin = remember(activeProfileId, profilePinStates) {
                profilePinStates[activeProfileId] == true
            }

            var profileSwitchedManually by remember { mutableStateOf(false) }
            val shouldAutoSelectProfile = profilePinStatesResolved &&
                rememberLastProfileEnabled &&
                hasEverSelectedProfile && !activeProfileHasPin &&
                !hasSelectedProfileThisSession && !profileSwitchedManually
            LaunchedEffect(shouldAutoSelectProfile) {
                if (shouldAutoSelectProfile) {
                    if (!splashTriggered) {
                        splashTriggered = true
                        hasSelectedProfileThisSession = true
                    }
                    if (authManager.authState.value is AuthState.FullAccount) {
                        startupSyncService.get().requestSyncNow()
                    }
                    // Preload profile background catalog so the splash can show it
                    activeProfile?.profileBackgroundId?.let {
                        profileBackgroundRepository.loadSelectedAndPreload(it)
                    }
                }
            }

            var avatarCatalog by remember { mutableStateOf(emptyList<com.nuvio.tv.data.remote.supabase.AvatarCatalogItem>()) }
            val avatarMemberAccess by memberAccessRepository.access.collectAsState()
            val hasProfileAvatarAccess = avatarMemberAccess.entitlements
                .includes(CosmeticEntitlement.PROFILE_AVATARS)

            LaunchedEffect(postStartupReady, hasProfileAvatarAccess) {
                if (!postStartupReady) return@LaunchedEffect
                avatarCatalog = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        avatarRepository.getAvatarCatalog(hasProfileAvatarAccess)
                    }.getOrDefault(emptyList())
                }
            }

            val activeProfileAvatarImageUrl = remember(activeProfile, avatarCatalog) {
                activeProfile?.avatarUrl?.takeIf { it.isNotBlank() }
                    ?: activeProfile?.avatarId?.let { avatarRepository.getAvatarImageUrl(it, avatarCatalog) }
            }

            val mainUiPrefsFlow = remember(
                activeProfileId,
                startupSession,
                themeDataStore,
                layoutPreferenceDataStore,
                experienceModeDataStore,
                memberAccessRepository
            ) {
                val activeThemeFlow = combine(
                    themeDataStore.themeSelection,
                    memberAccessRepository.access
                ) { selection, memberAccess ->
                    selection.copy(
                        theme = resolveAppTheme(selection.theme, memberAccess.entitlements),
                        customColors = resolveCustomThemeColors(selection.customColors, memberAccess.tier)
                    ) to memberAccess
                }
                // Group flows into two batches to reduce intermediate flow allocations.
                // Each batch uses a single combine() instead of chaining .combine() calls,
                // which avoids N intermediate flow objects and redundant emissions on startup.
                val themeAndExperienceFlow = combine(
                    activeThemeFlow,
                    themeDataStore.selectedFont,
                    themeDataStore.amoledMode,
                    themeDataStore.amoledSurfacesMode,
                    experienceModeDataStore.mode,
                ) { themeAndAccess, font, amoledMode, amoledSurfacesMode, experienceMode ->
                    MainUiPrefs(
                        theme = themeAndAccess.first.theme ?: AppTheme.CRIMSON,
                        customThemeColors = themeAndAccess.first.customColors,
                        memberAccess = themeAndAccess.second,
                        font = font,
                        amoledMode = amoledMode,
                        amoledSurfacesMode = amoledSurfacesMode,
                        experienceMode = experienceMode,
                        experienceModeLoaded = true,
                    )
                }
                val layoutAndFeaturesFlow = combine(
                    layoutPreferenceDataStore.hasChosenLayout,
                    layoutPreferenceDataStore.sidebarCollapsedByDefault,
                    layoutPreferenceDataStore.modernSidebarEnabled,
                    layoutPreferenceDataStore.modernSidebarBlurEnabled.unlessPerformanceMode(),
                    combine(
                        layoutPreferenceDataStore.discoverLocation,
                        layoutPreferenceDataStore.hideCalendar,
                        ::Pair
                    ),
                ) { hasChosenLayout, sidebarCollapsed, modernSidebarEnabled, modernSidebarBlurPref, (discoverLocation, hideCalendar) ->
                    MainUiPrefs(
                        hasChosenLayout = hasChosenLayout,
                        sidebarCollapsed = sidebarCollapsed,
                        modernSidebarEnabled = modernSidebarEnabled,
                        modernSidebarBlurPref = modernSidebarBlurPref,
                        discoverLocation = discoverLocation,
                        hideCalendar = hideCalendar,
                    )
                }
                val extraFeaturesFlow = combine(
                    experienceModeDataStore.addonSetupSkipped,
                    layoutPreferenceDataStore.smoothBringIntoViewEnabled,
                    layoutPreferenceDataStore.fastHorizontalNavigationEnabled,
                    layoutPreferenceDataStore.composeHighlighterEnabled,
                    combine(themeDataStore.settingsUiStyle, themeDataStore.skins, ::Pair),
                ) { addonSetupSkipped, smoothBringIntoView, fastHorizontalNav, composeHighlighter, (settingsUiStyle, skins) ->
                    MainUiPrefs(
                        addonSetupSkipped = addonSetupSkipped,
                        smoothBringIntoViewEnabled = smoothBringIntoView,
                        fastHorizontalNavigationEnabled = fastHorizontalNav,
                        composeHighlighterEnabled = composeHighlighter,
                        settingsUiStyle = settingsUiStyle,
                        launcherSkin = skins.first, settingsSkin = skins.second,
                    )
                }
                val landscapePrefsFlow = combine(
                    layoutPreferenceDataStore.modernLandscapePostersEnabled,
                    layoutPreferenceDataStore.alwaysShowLandscapeClearlogo
                ) { landscape, backdropWithLogo -> landscape to backdropWithLogo }

                combine(
                    themeAndExperienceFlow,
                    layoutAndFeaturesFlow,
                    extraFeaturesFlow,
                    layoutPreferenceDataStore.cardDepthStyle,
                    landscapePrefsFlow
                ) { themePrefs, layoutPrefs, extraPrefs, cardDepthStyle, (landscapePosterMode, alwaysBackdropWithLogo) ->
                    themePrefs.copy(
                        hasChosenLayout = layoutPrefs.hasChosenLayout,
                        sidebarCollapsed = layoutPrefs.sidebarCollapsed,
                        modernSidebarEnabled = layoutPrefs.modernSidebarEnabled,
                        modernSidebarBlurPref = layoutPrefs.modernSidebarBlurPref,
                        discoverLocation = layoutPrefs.discoverLocation,
                        hideCalendar = layoutPrefs.hideCalendar,
                        addonSetupSkipped = extraPrefs.addonSetupSkipped,
                        smoothBringIntoViewEnabled = extraPrefs.smoothBringIntoViewEnabled,
                        fastHorizontalNavigationEnabled = extraPrefs.fastHorizontalNavigationEnabled,
                        composeHighlighterEnabled = extraPrefs.composeHighlighterEnabled,
                        settingsUiStyle = extraPrefs.settingsUiStyle,
                        launcherSkin = extraPrefs.launcherSkin, settingsSkin = extraPrefs.settingsSkin,
                        cardDepthStyle = cardDepthStyle,
                        landscapePosterMode = landscapePosterMode,
                        alwaysBackdropWithLogo = alwaysBackdropWithLogo
                    )
                }
            }
            val mainUiPrefs by key(activeProfileId, startupSession) {
                mainUiPrefsFlow.collectAsState(initial = MainUiPrefs(hasChosenLayout = null))
            }
            val installedAddons by key(activeProfileId, startupSession) {
                remember(addonRepository) {
                    addonRepository.getInstalledAddons()
                }.collectAsState(initial = null)
            }
            val discoverLocation = mainUiPrefs.discoverLocation
            val hideCalendar = mainUiPrefs.hideCalendar

            NuvioTheme(
                appTheme = mainUiPrefs.theme,
                customThemeColors = mainUiPrefs.customThemeColors,
                appFont = mainUiPrefs.font,
                amoledMode = mainUiPrefs.amoledMode,
                amoledSurfacesMode = mainUiPrefs.amoledSurfacesMode,
                settingsUiStyle = mainUiPrefs.settingsUiStyle, launcherSkin = mainUiPrefs.launcherSkin, settingsSkin = mainUiPrefs.settingsSkin
            ) {
                val defaultBringIntoViewSpec = LocalBringIntoViewSpec.current
                val bringIntoViewSpec = if (mainUiPrefs.smoothBringIntoViewEnabled) {
                    NuvioScrollDefaults.smoothScrollSpec
                } else {
                    defaultBringIntoViewSpec
                }
                val systemDensity = LocalDensity.current
                val clampedFontScaleDensity = remember(systemDensity) {
                    Density(
                        density = systemDensity.density,
                        fontScale = systemDensity.fontScale.coerceAtMost(MAX_SUPPORTED_FONT_SCALE)
                    )
                }
                val highlighterEnabled = BuildConfig.IS_DEBUG_BUILD && mainUiPrefs.composeHighlighterEnabled
                com.nuvio.tv.ui.util.RecompositionHighlighterFlag.enabled = highlighterEnabled
                val profileBgSelection = resolveProfileBackgroundSelection(
                    profile = activeProfile,
                    entitlements = mainUiPrefs.memberAccess.entitlements
                )
                val profileBgCatalog by profileBackgroundRepository.catalog.collectAsState()
                // Cache splash background in SharedPreferences so the splash
                // can show the correct background on cold start when
                // "remember last profile" skips the profile selection screen.
                val splashPrefs = remember {
                    context.getSharedPreferences("startup_splash", android.content.Context.MODE_PRIVATE)
                }
                val splashPreferencesReady = mainUiPrefs.hasChosenLayout != null && mainUiPrefs.experienceModeLoaded
                val splashBackground = remember(
                    profileBgSelection, profileBgCatalog, activeProfile, activeProfileId,
                    focusedSplashColor, focusedSplashBgUrl, focusedSplashCacheKey,
                    splashPreferencesReady
                ) {
                    val bgUrl = when (profileBgSelection) {
                        is ProfileBackgroundSelection.Custom -> profileBgSelection.url
                        is ProfileBackgroundSelection.Catalog -> {
                            profileBgCatalog.firstOrNull { it.id == profileBgSelection.id }
                                ?.imageFile?.toURI()?.toString()
                        }
                        else -> null
                    }
                    val colorHex = activeProfile?.avatarColorHex
                    // Only overwrite bg_url when we have a real value or when
                    // we know the profile has no background at all.
                    if (splashPreferencesReady && colorHex != null) {
                        splashPrefs.edit().putString("color_$activeProfileId", colorHex).apply()
                    }
                    if (splashPreferencesReady && bgUrl != null) {
                        splashPrefs.edit()
                            .putString("bg_url_$activeProfileId", bgUrl)
                            .apply()
                    } else if (splashPreferencesReady && profileBgSelection == null && activeProfile != null) {
                        splashPrefs.edit()
                            .remove("bg_url_$activeProfileId")
                            .apply()
                    }
                    // Fall back to cached values only on cold start (no focused override)
                    val hasFocusedOverride = focusedSplashColor != null
                    val fallbackColor = if (colorHex == null && !hasFocusedOverride) splashPrefs.getString("color_$activeProfileId", null) else null
                    val fallbackBg = if (
                        bgUrl == null && !hasFocusedOverride && (!splashPreferencesReady || profileBgSelection != null)
                    ) splashPrefs.getString("bg_url_$activeProfileId", null) else null
                    val resolvedBgUrl = if (hasFocusedOverride) focusedSplashBgUrl else (bgUrl ?: fallbackBg)
                    val skipGradient = !hasFocusedOverride && resolvedBgUrl == null &&
                        profileBgSelection is ProfileBackgroundSelection.Catalog
                    SplashBackground(
                        profileColorHex = if (hasFocusedOverride) focusedSplashColor else (colorHex ?: fallbackColor),
                        backgroundUrl = resolvedBgUrl,
                        backgroundCacheKey = if (hasFocusedOverride) focusedSplashCacheKey else when (profileBgSelection) {
                            is ProfileBackgroundSelection.Catalog -> profileBgCatalog
                                .firstOrNull { it.id == profileBgSelection.id }
                                ?.let { "profile-background-${it.id}-v${it.assetVersion}" }
                            is ProfileBackgroundSelection.Custom -> "custom-profile-background-${profileBgSelection.url}"
                            null -> null
                        },
                        skipGradient = skipGradient
                    )
                }
                @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
                val libraryMembershipLookup = remember {
                    val noLibraryMembership = com.nuvio.tv.core.tracking.LibraryMembershipLookup { _, _ -> false }
                    layoutPreferenceDataStore.showLibraryBadge
                        .distinctUntilChanged()
                        .flatMapLatest { showLibraryBadge ->
                            if (showLibraryBadge) libraryRepository.membershipLookup else flowOf(noLibraryMembership)
                        }
                }.collectAsState(initial = com.nuvio.tv.core.tracking.LibraryMembershipLookup { _, _ -> false })
                CompositionLocalProvider(
                    com.nuvio.tv.ui.components.LocalLibraryMembershipLookup provides libraryMembershipLookup,
                    LocalDensity provides clampedFontScaleDensity,
                    LocalBringIntoViewSpec provides bringIntoViewSpec,
                    LocalFastHorizontalNavigationEnabled provides mainUiPrefs.fastHorizontalNavigationEnabled,
                    LocalRecompositionHighlighterEnabled provides highlighterEnabled,
                    LocalCardDepthStyle provides mainUiPrefs.cardDepthStyle,
                    LocalLandscapePosterMode provides mainUiPrefs.landscapePosterMode,
                    LocalAlwaysBackdropWithLogo provides mainUiPrefs.alwaysBackdropWithLogo,
                    LocalMemberAccess provides mainUiPrefs.memberAccess,
                    LocalAmbientIdleController provides ambientIdleController,
                    com.nuvio.tv.core.player.LocalTrailerPlayerPool provides trailerPlayerPool,
                    com.nuvio.tv.core.player.LocalBackgroundTrailerController provides backgroundTrailerController,
                    LocalSplashBackground provides splashBackground,
                    LocalStartupLoadingState provides startupLoadingState,
                    LocalStartupSplashEnabled provides startupSplashEnabled
                ) {
                val transparentPlayerBackdrop = PlayerWindowBackdrop.isTransparentRequested
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = RectangleShape,
                    colors = SurfaceDefaults.colors(
                        containerColor = if (transparentPlayerBackdrop) {
                            Color.Transparent
                        } else {
                            NuvioTheme.colors.Background
                        },
                        contentColor = contentColorFor(NuvioTheme.colors.Background)
                    )
                ) {
                    // Wrap everything in a Box. This prevents any black flash between
                    // profile selection and the home content
                    Box(modifier = com.nuvio.tv.core.launcher.WakeFocusRescue.trackWakeFocus(Modifier.fillMaxSize()).onPreviewKeyEvent {
                        (splashCovering && hasSelectedProfileThisSession && !startupLoadingState.guideReady && it.key != Key.Back) || (intro?.playing == true && !startupLoadingState.guideReady && it.key != Key.Back) ||
                            com.nuvio.tv.launcher.SidebarPageMenuRequest.handleKey(it.nativeKeyEvent) // Side-menu Move
                    }) {

                    var startupDestination = StartupDestination.Loading
                    val surfaceContentReady = hasSeenAuthQrOnFirstLaunch != null &&
                        authState !is AuthState.Loading

                    val needsOnboardingSignIn = hasSeenAuthQrOnFirstLaunch == false &&
                        authState !is AuthState.FullAccount && !onboardingCompletedThisSession
                    // Sign-in done or skipped (sign-in screen, or the launcher setup's sign-in at its start).
                    val finishOnboardingSignIn: () -> Unit = {
                        if (authManager.authState.value is AuthState.FullAccount) startOnboardingSync()
                        lifecycleScope.launch {
                            appOnboardingDataStore.setHasSeenAuthQrOnFirstLaunch(true)
                            onboardingCompletedThisSession = true
                        }
                    }
                    if (!surfaceContentReady) {
                        // Still loading auth state; nothing to show yet.
                    } else if (LauncherSetupGate(this@MainActivity, needsOnboardingSignIn, { authManager.authState.value is AuthState.FullAccount }, finishOnboardingSignIn)) {
                        startupDestination = StartupDestination.Setup
                    } else if (needsOnboardingSignIn) {
                        startupDestination = StartupDestination.Setup
                        AuthQrSignInScreen(
                            onBackPress = { finish() },
                            notflixSkin = onboardingNotflixSkin,
                            onContinue = finishOnboardingSignIn
                        )
                    } else {

                    val shouldShowProfileSelection =
                        !hasSelectedProfileThisSession && (profiles.size > 1 || activeProfileHasPin)

                    if (shouldShowProfileSelection) {
                        LaunchedEffect(appearanceBinding) {
                            appearanceBinding.close()
                            appearanceDecision = null
                            appearanceDecisionConsumed = false
                        }
                        startupDestination = if (splashTriggered) StartupDestination.Loading else StartupDestination.ProfileSelection
                        ProfileSelectionScreen(
                            notflixSkin = onboardingNotflixSkin,
                            onProfileClicked = {
                                appearanceBinding.close()
                                appearanceDecision = null
                                splashTriggered = true
                            },
                            onProfileSelectionFailed = {
                                appearanceBinding.close()
                                retireAppearanceDecision()
                                splashTriggered = false
                            },
                            onProfileFocusChanged = { colorHex, bgUrl, cacheKey ->
                                if (!splashTriggered) {
                                    focusedSplashColor = colorHex
                                    focusedSplashBgUrl = bgUrl
                                    focusedSplashCacheKey = cacheKey
                                }
                            },
                            onProfileSessionSelected = selectAppearanceSession,
                            onProfileSelected = {
                                hasSelectedProfileThisSession = true
                                if (authManager.authState.value is AuthState.FullAccount) {
                                    startupSyncService.get().requestSyncNow()
                                }
                            }
                        )
                    } else {
                    // Entry to this branch is the official auto/single-profile decision.
                    // Readiness resolves its ID; it cannot create a decision on its own.
                    val appearanceProfileReady by profileManager.activeProfileReady.collectAsState()
                    val persistedAppearanceProfile by profileManager.persistedAppearanceProfile.collectAsState()
                    // First run (09-11): the store's one-time setup bumps its revision ~26 times, and a
                    // decision taken meanwhile is retired as stale, so the whole run stayed Nuvio. A
                    // decision retired without a bound context is retried when it is retired, on the next
                    // revision, or when the context clears (a retirement can land just after a bind).
                    // The cap only guards against a binding that would keep bumping the revision.
                    val appearanceStoreRevision by notflixAppearanceStore.revision.collectAsState()
                    var appearanceRetries by remember { mutableIntStateOf(0) }
                    LaunchedEffect(appearanceProfileReady, persistedAppearanceProfile, activeProfileId,
                        appearanceAccount, appearanceDecisionConsumed, appearanceStoreRevision, appearanceState.context,
                        appearanceDecision) {
                        val retry = appearanceDecisionConsumed && appearanceDecision == null &&
                            appearanceState.context == null && appearanceRetries < 50
                        if ((!appearanceDecisionConsumed || retry) && appearanceAccount != null && appearanceProfileReady &&
                            persistedAppearanceProfile?.profileId == activeProfileId &&
                            (hasSelectedProfileThisSession || (profiles.size == 1 && !activeProfileHasPin))) {
                            if (retry) appearanceRetries++
                            selectAppearanceSession(activeProfileId)
                        }
                    }
                    OfficialAppearanceSessionEffect(
                        appearanceDecision, appearanceAccount, profileManager, notflixAppearanceStore,
                        appearanceBinding, retireAppearanceDecision
                    )

                    val layoutChosen = mainUiPrefs.hasChosenLayout
                    val prefsLoading = layoutChosen == null || !mainUiPrefs.experienceModeLoaded || installedAddons == null
                    if (!prefsLoading) {
                    val effectiveExperienceMode = mainUiPrefs.experienceMode
                        ?: if (layoutChosen) ExperienceMode.ADVANCED else null
                    // Promoter (08-11): Nuvio's first-run wizard (Essential/Advanced, Home layout) can leave a
                    // new Notflix profile in a state Notflix does not use, so Notflix answers it itself.
                    if (notflixActive && effectiveExperienceMode == null) {
                        LaunchedEffect(activeProfileId) {
                            experienceModeDataStore.setMode(ExperienceMode.ADVANCED)
                            layoutPreferenceDataStore.setLayout(HomeLayout.MODERN)
                        }
                    }
                    val needsExperienceSelection = effectiveExperienceMode == null && !notflixActive
                    val needsEssentialAddonSetup =
                        effectiveExperienceMode == ExperienceMode.ESSENTIAL &&
                            installedAddons.orEmpty().isEmpty() &&
                            !mainUiPrefs.addonSetupSkipped
                    val pendingDeepLink by pendingDeepLinkUrl.collectAsState()

                    LaunchedEffect(pendingDeepLink) {
                        val url = pendingDeepLink ?: return@LaunchedEffect
                        val deepLink = DeepLinkParser.parse(url)
                        if (deepLink is AppDeepLink.AddonInstall && (needsEssentialAddonSetup || !layoutChosen)) {
                            Toast.makeText(context, context.getString(R.string.addon_installing), Toast.LENGTH_SHORT).show()
                            val installResult = deepLinkHandler.installAddon(deepLink.manifestUrl)
                            if (pendingDeepLinkUrl.value == url) {
                                pendingDeepLinkUrl.value = null
                            }
                            if (installResult !is DeepLinkInstallResult.ConsentRequired) {
                                Toast.makeText(context, installResult.message, Toast.LENGTH_LONG).show()
                            }
                        }
                    }

                    val pendingTrackingInstall by trackingAddonConsentController.pending.collectAsState()
                    pendingTrackingInstall?.let { pending ->
                        TrackingAddonConsentDialog(
                            addonName = pending.addon.displayName.ifBlank { pending.addon.baseUrl },
                            onInstall = {
                                lifecycleScope.launch {
                                    val installed = trackingAddonConsentController.install() ?: return@launch
                                    Toast.makeText(
                                        context,
                                        context.getString(
                                            R.string.addon_install_success,
                                            installed.displayName.ifBlank { installed.baseUrl }
                                        ),
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            },
                            onDismiss = trackingAddonConsentController::dismiss
                        )
                    }

                    if (needsEssentialAddonSetup) {
                        startupDestination = StartupDestination.Setup
                        EssentialAddonSetupScreen(
                            onSkip = {
                                lifecycleScope.launch {
                                    experienceModeDataStore.setAddonSetupSkipped(true)
                                }
                            }
                        )
                    } else {
                    val (modernSidebarEnabled, sidebarCollapsed) = // A phone or tablet held sideways always has the pill
                        com.nuvio.tv.mobile.menuLook(mainUiPrefs.modernSidebarEnabled, mainUiPrefs.sidebarCollapsed)
                    val modernSidebarBlurEnabled =
                        mainUiPrefs.modernSidebarBlurPref && NuvioTheme.skin.panel == null && !com.nuvio.tv.mobile.rememberIsPhoneDevice() && // Glass, phones: no live blur
                            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
                    val hideBuiltInHeadersForFloatingPill = modernSidebarEnabled && !sidebarCollapsed

                    // "Open the App On": that page is the first screen, in place of
                    // Home (read once, so the first screen never changes underneath).
                    val openOnRoute = remember {
                        com.nuvio.tv.livetv.startup.StartPage.cachedRoute(this@MainActivity, profileManager.activeProfileId.value)
                    }
                    val startDestination = when {
                        needsExperienceSelection -> Screen.ExperienceModeSelection.route
                        layoutChosen || notflixActive -> openOnRoute ?: Screen.Home.route
                        else -> Screen.LayoutSelection.route
                    }
                    val navController = rememberNavController()
                    val navViewModelStoreOwner = rememberNavSessionViewModelStoreOwner(navController)
                    var optimisticRoute by remember { mutableStateOf<String?>(null) }
                    val navBackStackEntry by navController.currentBackStackEntryAsState()
                    val actualRoute = navBackStackEntry?.destination?.route
                    val currentRoute = optimisticRoute?.let { if (it == RADIO_MENU_ROUTE) Screen.Music.route else it } ?: actualRoute // Radio is Music's Radio tab
                    startupDestination = startupDestinationForRoute(actualRoute ?: startDestination)

                    LaunchedEffect(actualRoute) {
                        optimisticRoute = null
                        ambientIdleController.onInteraction()
                    }
                    // The profile's appearance can resolve after the start screen was chosen; a Notflix
                    // profile that landed on Nuvio's first-run wizard goes straight to Home instead.
                    LaunchedEffect(notflixActive, actualRoute) {
                        if (notflixActive && (actualRoute == Screen.ExperienceModeSelection.route ||
                                actualRoute == Screen.LayoutSelection.route)) {
                            navController.navigate(Screen.Home.route) { popUpTo(navController.graph.startDestinationId) { inclusive = true } }
                        }
                    }

                    LauncherNavigationEffects(launcher, navController, layoutChosen, actualRoute) { com.nuvio.tv.core.launcher.StartPageReturn.route(this@MainActivity, profileManager.activeProfileId.value) }
                    com.nuvio.tv.launcher.LauncherSidebarAppMenu() // Hold OK on a side-menu app for its menu
                    com.nuvio.tv.launcher.SidebarPageMenu() // Hold OK on a side-menu page: move, hide

                    // The player and home are routes inside this activity, so leaving the
                    // player or returning home never reaches onResume. Ask for the same
                    // throttled watch state pull a foreground return gets.
                    LaunchedEffect(navController) {
                        var previousRoute: String? = null
                        navController.currentBackStackEntryFlow.collect { entry ->
                            val route = entry.destination.route
                            if (route == previousRoute) return@collect
                            val leftPlayer = previousRoute == Screen.Player.route
                            val returnedHome = previousRoute != null && route == Screen.Home.route
                            if (leftPlayer || returnedHome) {
                                startupSyncService.get().requestNavigationSync()
                            }
                            previousRoute = route
                        }
                    }

                    // Auto-play next episode for EXTERNAL players: the tracker resolves the
                    // next episode and we navigate into the same Screen.Stream auto-play route
                    // the internal onPlaybackEnded path uses. Collected from the root composable
                    // so it survives StreamScreen's self-pop and a process kill (metadata is
                    // recovered from disk and the event replayed).
                    LaunchedEffect(navController) {
                        externalPlaybackTracker.autoPlayNext.collect { next ->
                            if (!externalPlaybackTracker.claimAutoPlayNextNavigation(next)) {
                                return@collect
                            }
                            Log.d(
                                "MainActivity",
                                "autoPlayNext received: S${next.nextSeason}E${next.nextEpisode} " +
                                    "videoId=${next.nextVideoId}; navigating to Stream"
                            )
                            navController.navigate(
                                Screen.Stream.createRoute(
                                    videoId = next.nextVideoId,
                                    contentType = next.contentType,
                                    title = next.contentName,
                                    poster = next.poster,
                                    backdrop = next.backdrop,
                                    logo = next.logo,
                                    season = next.nextSeason,
                                    episode = next.nextEpisode,
                                    year = next.year,
                                    contentId = next.contentId,
                                    contentName = next.contentName,
                                    returnToDetailOnBack = next.contentType.equals("series", ignoreCase = true),
                                    profileId = next.profileId
                                )
                            ) {
                                // Replace any lingering Stream screen (e.g. the previous
                                // episode's, restored from the backstack after a process restart).
                                popUpTo(Screen.Stream.route) { inclusive = true }
                                launchSingleTop = true
                            }
                        }
                    }

                    // Navigate to content when launched from the Continue Watching channel row.
                    LaunchedEffect(navController) {
                        if (launchContentId != null && launchContentType != null && layoutChosen) {
                            if (launchMode == "stream" && launchVideoId != null && launchName != null) {
                                navController.navigate(
                                    Screen.Stream.createRoute(
                                        videoId = launchVideoId,
                                        contentType = launchContentType,
                                        title = launchName,
                                        poster = launchPoster,
                                        backdrop = launchBackdrop,
                                        logo = launchLogo,
                                        season = launchSeason,
                                        episode = launchEpisode,
                                        episodeName = launchEpisodeTitle,
                                        contentId = launchContentId,
                                        contentName = launchName,
                                        returnToDetailOnBack = launchContentType.equals("series", ignoreCase = true),
                                        returnToHomeOnBack = true
                                    )
                                )
                            } else {
                                navController.navigate(
                                    Screen.Detail.createRoute(
                                        itemId = launchContentId,
                                        itemType = launchContentType
                                    )
                                )
                            }
                        }
                    }

                    // Notflix Launcher: a search from Google Assistant, Nuvio Remote or the Search key.
                    val openSearchRequest by com.nuvio.tv.ui.screens.search.VoiceSearchBridge.openSearch.collectAsState()
                    LaunchedEffect(navController, layoutChosen, openSearchRequest) {
                        if (!openSearchRequest || !layoutChosen) return@LaunchedEffect
                        com.nuvio.tv.ui.screens.search.VoiceSearchBridge.openSearch.value = false
                        if (navController.currentDestination?.route != Screen.Search.route) {
                            navController.navigate(Screen.Search.route) { launchSingleTop = true }
                        }
                    }
                    val pendingLaunch by pendingLaunchIntent.collectAsState()
                    LaunchedEffect(navController, layoutChosen, pendingLaunch) {
                        val intent = pendingLaunch ?: return@LaunchedEffect
                        if (!layoutChosen) return@LaunchedEffect
                        pendingLaunchIntent.value = null
                        val contentId = intent.getStringExtra("contentId") ?: return@LaunchedEffect
                        val contentType = intent.getStringExtra("contentType") ?: return@LaunchedEffect
                        val videoId = intent.getStringExtra("videoId")
                        val name = intent.getStringExtra("name")
                        if (videoId != null && name != null) {
                            navController.navigate(
                                Screen.Stream.createRoute(
                                    videoId = videoId,
                                    contentType = contentType,
                                    title = name,
                                    poster = intent.getStringExtra("poster"),
                                    backdrop = intent.getStringExtra("backdrop"),
                                    logo = intent.getStringExtra("logo"),
                                    season = intent.getIntExtra("season", -1).takeIf { it >= 0 },
                                    episode = intent.getIntExtra("episode", -1).takeIf { it >= 0 },
                                    episodeName = intent.getStringExtra("episodeTitle"),
                                    contentId = contentId,
                                    contentName = name,
                                    returnToDetailOnBack = contentType.equals("series", ignoreCase = true),
                                    returnToHomeOnBack = true
                                )
                            )
                        } else {
                            navController.navigate(
                                Screen.Detail.createRoute(
                                    itemId = contentId,
                                    itemType = contentType
                                )
                            )
                        }
                    }

                    val openedVpnFile by com.nuvio.tv.ui.screens.settings.VpnOpenedFile.pending.collectAsState()
                    LaunchedEffect(navController, layoutChosen, openedVpnFile) {
                        if (openedVpnFile == null || !layoutChosen) return@LaunchedEffect
                        navController.navigate(Screen.Settings.route) { launchSingleTop = true }
                    }

                    LaunchedEffect(navController, layoutChosen, pendingDeepLink) {
                        val url = pendingDeepLink ?: return@LaunchedEffect
                        if (!layoutChosen) return@LaunchedEffect
                        com.nuvio.tv.core.deeplink.AreaLink.parse(url)?.let { link ->
                            pendingDeepLinkUrl.value = null // restarts this effect, so the link opens outside it
                            lifecycleScope.launch { runCatching { com.nuvio.tv.launcher.AreaLinks.open(context, navController, link) } }
                            return@LaunchedEffect
                        }
                        when (val deepLink = DeepLinkParser.parse(url)) {
                            is AppDeepLink.Meta -> {
                                pendingDeepLinkUrl.value = null
                                com.nuvio.tv.launcher.AreaLinks.closeVideo(navController)
                                navController.navigate(
                                    Screen.Detail.createRoute(
                                        itemId = deepLink.id,
                                        itemType = deepLink.type
                                    )
                                ) { launchSingleTop = true }
                            }
                            AppDeepLink.DiscoverAsk -> navController.navigate(Screen.DiscoverAsk.route) { launchSingleTop = true }.also { pendingDeepLinkUrl.value = null }
                            is AppDeepLink.Party -> {
                                pendingDeepLinkUrl.value = null
                                navController.navigate(Screen.WatchParty.createRoute(deepLink.code)) {
                                    launchSingleTop = true
                                }
                            }
                            is AppDeepLink.AddonInstall -> {
                                navController.navigate(Screen.AddonManager.route) {
                                    launchSingleTop = true
                                }
                                Toast.makeText(context, context.getString(R.string.addon_installing), Toast.LENGTH_SHORT).show()
                                val installResult = deepLinkHandler.installAddon(deepLink.manifestUrl)
                                if (pendingDeepLinkUrl.value == url) {
                                    pendingDeepLinkUrl.value = null
                                }
                                if (installResult !is DeepLinkInstallResult.ConsentRequired) {
                                    Toast.makeText(context, installResult.message, Toast.LENGTH_LONG).show()
                                }
                            }
                            null -> {
                                pendingDeepLinkUrl.value = null
                            }
                        }
                    }

                    val view = LocalView.current
                    LaunchedEffect(currentRoute) {
                        val holder = PerformanceMetricsState.getHolderForHierarchy(view)
                        if (currentRoute != null) {
                            holder.state?.putState("Screen", currentRoute)
                        }
                    }

                    val liveTvSettingsFlow = remember { liveTvPreferences.settings }
                    val liveTvSettingsNow = key(activeProfileId) { liveTvSettingsFlow
                        // The first frame already knows the Modern Interface switch (cached on the
                        // last run), so the classic layout never flashes before the redesign.
                        .collectAsState(initial = remember { com.nuvio.tv.livetv.startup.StartPage.cachedLook(this@MainActivity, com.nuvio.tv.livetv.model.LiveTvSettings()) })
                        .value }
                    // Modern Interface (Settings → Live TV → Look): read by the guide and Sports hub.
                    androidx.compose.runtime.SideEffect { com.nuvio.tv.livetv.ui.ModernLook.applySwitch(liveTvSettingsNow.modernInterface) }
                    androidx.compose.runtime.SideEffect { com.nuvio.tv.livetv.modern.ModernPrefs.apply(liveTvSettingsNow) }
                    val liveTvInSidebar = liveTvSettingsNow.showInSidebar
                    // On Demand shows in the menu only when a provider's movies or
                    // series are imported.
                    val onDemandHasContent = remember { onDemandRepository.get().also { it.start() }.hasContent }
                        .collectAsState().value
                    val onDemandInSidebar = onDemandHasContent && liveTvSettingsNow.onDemandEnabled && liveTvSettingsNow.onDemandInSidebar
                    // Recordings, in the menu once anything is recorded or set to record
                    // (switched off in Settings → Sidebar it only leaves the menu: recording
                    // still works, and it's always in Live TV by the guide's ⚙).
                    // Keep subscriptions stable. Progress, filenames and schedule edits don't
                    // change the navigation tree unless presence or the live badge changes.
                    val allRecordings by liveTvRecorder.get().recordings.collectAsState()
                    val schedules by liveTvRecordingScheduler.get().schedules.collectAsState()
                    val seriesRules by liveTvRecordingScheduler.get().series.collectAsState()
                    val recordingNow by remember {
                        derivedStateOf {
                            allRecordings.any { it.status == com.nuvio.tv.livetv.record.RecordingStatus.RECORDING }
                    }
                    }
                    val showRecordings by remember {
                        derivedStateOf { allRecordings.isNotEmpty() || schedules.isNotEmpty() || seriesRules.isNotEmpty() }
                    }
                    val recordingsInSidebar = liveTvSettingsNow.recordingsInSidebar && liveTvInSidebar && showRecordings
                    val sideMenuHidden = liveTvSettingsNow.sideMenuHidden
                    val hiddenPages = remember(sideMenuHidden) {
                        com.nuvio.tv.livetv.calendar.SideMenuPages.hidden(sideMenuHidden)
                    }
                    // Downloads, in the menu once this profile has anything downloaded
                    // (or downloading), unless taken off it in Settings → Sidebar.
                    val hasDownloads = com.nuvio.tv.livetv.ondemand.rememberHasDownloads()
                    val downloadsInSidebar = hasDownloads && com.nuvio.tv.livetv.calendar.SideMenuPages.DOWNLOADS !in
                        hiddenPages
                    // Opened from the guide's ● button, Back goes back to the guide; from the menu it's a menu page.
                    val recordingsFromGuide = currentRoute == Screen.Recordings.route &&
                        navController.previousBackStackEntry?.destination?.route == Screen.LiveTv.route
                    // The Sports page (on unless switched off in Settings → Sidebar).
                    val sportsSettings by sportsRepository.get().settings.collectAsState()
                    val sportsInSidebar by remember { derivedStateOf { sportsSettings.showInSidebar } }
                    // The Calendar shows in the menu once a show's bell is rung (or
                    // when switched on in Settings → Sidebar).
                    val calendarFollows by calendarRepository.get().follows.collectAsState()
                    val hasCalendarFollows by remember { derivedStateOf { calendarFollows.isNotEmpty() } }
                    val calendarOff = com.nuvio.tv.livetv.calendar.SideMenuPages.CALENDAR in
                        hiddenPages
                    // ...or once your shows (watch history, Library) have episodes on it.
                    val calendarHasShows = calendarRepository.get().hasShows.collectAsState().value
                    val calendarInSidebar = !calendarOff && (hasCalendarFollows || calendarHasShows || liveTvSettingsNow.calendarInMenu)
                    // Home can be taken off the menu once the app opens on another page.
                    // Anything that would go back to Home then goes to that page instead.
                    val startRouteNow = com.nuvio.tv.livetv.startup.StartPage.routeFor(liveTvSettingsNow, sportsInSidebar)
                    val homeHidden = startRouteNow != null && com.nuvio.tv.livetv.calendar.SideMenuPages.HOME in
                        hiddenPages
                    androidx.compose.runtime.DisposableEffect(navController, homeHidden, startRouteNow) {
                        val main = android.os.Handler(android.os.Looper.getMainLooper())
                        val listener = androidx.navigation.NavController.OnDestinationChangedListener { controller, destination, _ ->
                            val target = startRouteNow
                            if (homeHidden && target != null && destination.route == Screen.Home.route) {
                                main.post {
                                    runCatching {
                                        controller.navigate(target) {
                                            popUpTo(Screen.Home.route) { inclusive = true }
                                            launchSingleTop = true
                                        }
                                    }
                                }
                            }
                        }
                        navController.addOnDestinationChangedListener(listener)
                        onDispose { navController.removeOnDestinationChangedListener(listener) }
                    }
                    // The menu's order and the pages taken off it (Settings → Sidebar).
                    val sideMenuOrder = liveTvSettingsNow.sideMenuOrder
                    val sideMenuLine = liveTvSettingsNow.sideMenuLine
                    // (The Live TV sub-list is gone: every page is in the one menu again. These stay
                    // so the menus' wiring is unchanged; nothing opens a sub-list any more.)
                    var liveTvGroupOpen by remember { mutableStateOf(false) }
                    var sidebarOpenNow by remember { mutableStateOf(false) }
                    val rootRoutes = remember(notflixActive, liveTvInSidebar, onDemandInSidebar, recordingsFromGuide) {
                        buildSet {
                            add(Screen.Home.route)
                            if (!recordingsFromGuide) add(Screen.Recordings.route)
                            if (liveTvInSidebar) add(Screen.LiveTv.route)
                            // On Demand is always a menu page (Back opens the menu
                            // first, like every other page), even while its catalog is being
                            // checked or updated; only its menu entry depends on having content.
                            add(Screen.OnDemand.route)
                            add(Screen.Sports.route)
                            add(Screen.YouTube.route)
                            add(Screen.Music.route)
                            add(Screen.Calendar.route)
                            add(Screen.DownloadsPage.route)
                            add(Screen.Search.route)
                            add(Screen.Library.route)
                            add(Screen.Apps.route)
                            add(Screen.Settings.route)
                            if (notflixActive) {
                                add(Screen.Calendar.route)
                                add(Screen.DownloadsPage.route)
                            }
                            addAll(DISCOVER_PAGES) // Keeps the side menu, also when Discover is opened from Search or Home
                        }
                    }

                    // Pinned apps and the app playing in the background (launcher/LauncherMenu.kt).
                    val launcherMenu = com.nuvio.tv.launcher.rememberLauncherMenu()
                    val strNavHome = stringResource(R.string.nav_home)
                    val strNavDiscover = stringResource(R.string.nav_discover)
                    val strNavSearch = stringResource(R.string.nav_search)
                    val strNavLibrary = stringResource(R.string.nav_library)
                    val strNavMusic = stringResource(R.string.music_nav_label)
                    val strNavCalendar = stringResource(R.string.nav_calendar)
                    val strNavNotflixDownloads = stringResource(R.string.notflix_offline_title)
                    // M46: nombre de la pestaña Biblioteca en la apariencia Notflix.
                    val strNavMyList = stringResource(R.string.notflix_my_list)
                    val strNavMatch = stringResource(R.string.notflix_match_title)
                    val strNavSettings = stringResource(R.string.nav_settings)
                    val strNavDownloads = stringResource(R.string.iptv_od_downloads)
                    val strNavApps = stringResource(R.string.apps_title)
                    val strNavLive = com.nuvio.tv.launcher.liveMenuNames()
                    // Home first and Settings at the bottom; the pages between in the
                    // order set in Settings → Sidebar, with a thin line above Live TV's own pages.
                    val drawerItems = remember(
                        strNavHome, strNavDiscover,
                        strNavSearch,
                        strNavLibrary,
                        strNavMusic,
                        strNavCalendar,
                        strNavSettings,
                        strNavDownloads,
                        strNavApps, strNavLive,
                        discoverLocation,
                        liveTvInSidebar,
                        onDemandInSidebar,
                        recordingNow,
                        recordingsInSidebar,
                        downloadsInSidebar,
                        sportsInSidebar,
                        calendarInSidebar,
                        homeHidden,
                        sideMenuOrder,
                        sideMenuHidden,
                        sideMenuLine, liveTvSettingsNow.sideMenuNuTubeLine,
                        launcherMenu
                    ) {
                        val pages = com.nuvio.tv.livetv.calendar.SideMenuPages
                        fun page(id: String): DrawerItem? = when (id) {
                            pages.HOME -> if (!homeHidden) DrawerItem(route = Screen.Home.route, label = strNavHome, icon = Icons.Default.Home) else null
                            pages.DISCOVER -> if (discoverLocation == DiscoverLocation.IN_SIDEBAR) {
                                DrawerItem(route = Screen.Discover.route, label = strNavDiscover, icon = Icons.Default.Explore)
                            } else null
                            pages.SEARCH -> if (id !in hiddenPages) DrawerItem(route = Screen.Search.route, label = strNavSearch, iconRes = R.raw.sidebar_search) else null
                            pages.LIBRARY -> if (id !in hiddenPages) DrawerItem(route = Screen.Library.route, label = strNavLibrary, iconRes = R.raw.sidebar_library) else null
                            pages.APPS -> if (id !in hiddenPages) DrawerItem(route = Screen.Apps.route, label = strNavApps, icon = Icons.Default.Apps) else null
                            pages.CALENDAR -> if (calendarInSidebar && id !in hiddenPages) DrawerItem(route = Screen.Calendar.route, label = strNavCalendar, icon = Icons.Default.CalendarMonth) else null
                            // Live TV's dot: something is recording (Recordings opens from the guide).
                            pages.LIVE_TV -> if (liveTvInSidebar) DrawerItem(route = Screen.LiveTv.route, label = strNavLive.liveTv, icon = Icons.Default.LiveTv, badge = recordingNow && !recordingsInSidebar) else null
                            pages.RECORDINGS -> if (recordingsInSidebar) DrawerItem(route = Screen.Recordings.route, label = strNavLive.recordings, icon = Icons.Default.RadioButtonChecked, badge = recordingNow) else null
                            pages.SPORTS -> if (sportsInSidebar) DrawerItem(route = Screen.Sports.route, label = strNavLive.sports, icon = Icons.Default.EmojiEvents) else null
                            pages.ON_DEMAND -> if (onDemandInSidebar) DrawerItem(route = Screen.OnDemand.route, label = strNavLive.onDemand, icon = Icons.Default.VideoLibrary) else null
                            pages.DOWNLOADS -> if (downloadsInSidebar) DrawerItem(route = Screen.DownloadsPage.route, label = strNavDownloads, icon = Icons.Default.Download) else null
                            // nuTube and Music are ordinary menu pages, so Sidebar can switch them off and move them.
                            pages.YOUTUBE -> if (id !in hiddenPages) DrawerItem(route = Screen.YouTube.route, label = NUTUBE_LABEL, iconRes = R.raw.sidebar_nutube, sectionStart = liveTvSettingsNow.sideMenuNuTubeLine, nowPlaying = launcherMenu.playingPage == id) else null
                            pages.MUSIC -> if (id !in hiddenPages) DrawerItem(route = Screen.Music.route, label = strNavMusic, icon = Icons.Default.LibraryMusic, nowPlaying = launcherMenu.playingPage == id) else null
                            pages.RADIO -> if (id !in hiddenPages) DrawerItem(route = RADIO_MENU_ROUTE, label = strNavLive.radio, icon = Icons.Default.Radio, nowPlaying = launcherMenu.playingPage == id) else null
                            else -> null
                        }
                        buildList {
                            var lineDone = false
                            launcherMenu.order(sideMenuOrder).forEach { id ->
                                launcherMenu.appItem(id)?.let { add(it); return@forEach } // A pinned app
                                val item = page(id) ?: return@forEach
                                // The thin line goes above the first of Live TV's pages (not when it's first).
                                val line = sideMenuLine && !lineDone && id in pages.LIVE_FAMILY && isNotEmpty()
                                if (id in pages.LIVE_FAMILY) lineDone = true
                                add(if (line) item.copy(sectionStart = true) else item)
                            }
                            launcherMenu.unpinnedPlaying?.let { add(it) } // The app playing, if not pinned
                            // Settings can be taken off the menu (Settings → Sidebar); the gear at the top
                            // of Home still opens it.
                            if (pages.SETTINGS !in hiddenPages) add(
                                DrawerItem(
                                    route = Screen.Settings.route,
                                    label = strNavSettings,
                                    iconRes = R.raw.sidebar_settings,
                                    pinnedBottom = true
                                )
                            )
                        }
                    }
                    // Calendario solo existe en la apariencia Notflix y va entre Biblioteca y Configuración.
                    val shellDrawerItems = remember(drawerItems, strNavCalendar, strNavMyList, strNavNotflixDownloads, strNavMatch, notflixActive) {
                        if (!notflixActive) {
                            drawerItems
                        } else {
                            buildList {
                                drawerItems.forEach { item ->
                                    if (item.route == Screen.Settings.route) {
                                        if (drawerItems.none { it.route == Screen.DownloadsPage.route }) add(
                                            DrawerItem(
                                                route = Screen.DownloadsPage.route,
                                                label = strNavNotflixDownloads,
                                                iconRes = R.raw.sidebar_library
                                            )
                                        )
                                        if (drawerItems.none { it.route == Screen.Calendar.route }) add(
                                            DrawerItem(
                                                route = Screen.Calendar.route,
                                                label = strNavCalendar,
                                                icon = Icons.Default.DateRange
                                            )
                                        )
                                        add(
                                            DrawerItem(
                                                route = Screen.Match.route,
                                                label = strNavMatch,
                                                icon = Icons.Default.Favorite
                                            )
                                        )
                                    }
                                    // M46: la pestaña Biblioteca se llama «Mi lista» en Notflix.
                                    add(if (item.route == Screen.Library.route) item.copy(label = strNavMyList) else item)
                                }
                            }
                        }
                    }
                    // Recordings belongs to Live TV in the menu, and Discover to Search while it has no entry of its own.
                    val menuRoute = if (currentRoute == Screen.Recordings.route && (recordingsFromGuide || !recordingsInSidebar)) Screen.LiveTv.route
                    else if (currentRoute !in DISCOVER_PAGES) currentRoute
                    else if (discoverLocation == DiscoverLocation.IN_SIDEBAR) Screen.Discover.route else Screen.Search.route
                    val selectedDrawerRoute = shellDrawerItems.firstOrNull { item ->
                        menuRoute == item.route || menuRoute?.startsWith("${item.route}/") == true
                    }?.route
                    val selectedDrawerItem = shellDrawerItems.firstOrNull { it.route == selectedDrawerRoute } ?: shellDrawerItems.first()

                    val confirmExitEnabled by profileManager.confirmExitEnabled.collectAsState()
                    var backPressedOnce by remember { mutableStateOf(false) }
                    LaunchedEffect(backPressedOnce) {
                        if (backPressedOnce) {
                            delay(2000L)
                            backPressedOnce = false
                        }
                    }
                    val handleExitApp: () -> Unit = {
                        if (!confirmExitEnabled || backPressedOnce) {
                            finishAffinity()
                            finishAndRemoveTask()
                            // Full exit can close the UI, but the DVR shares this process.
                            if (confirmExitEnabled && LiveTvRecordingService.canTerminateOnExit()) {
                                android.os.Process.killProcess(android.os.Process.myPid())
                            }
                        } else {
                            backPressedOnce = true
                            Toast.makeText(this@MainActivity, getString(R.string.confirm_exit_toast), Toast.LENGTH_SHORT).show()
                        }
                    }

                    val updateViewModel: UpdateViewModel = hiltViewModel(this@MainActivity)
                    val updateState by updateViewModel.uiState.collectAsState()
                    val updateBannerState = updateState.copy(
                        // Not over the first-run launcher setup: the banner used to sit on top of its screens.
                        showBanner = updateState.showBanner && currentRoute?.startsWith("player/") != true &&
                            currentRoute != Screen.LiveTvMultiview.route && currentRoute != Screen.SportsMultiview.route &&
                            LauncherSetupWizardPrefs.isDone(this@MainActivity)
                    )
                    // The Live TV row on Home lets Up through to the banner while it shows.
                    LaunchedEffect(updateBannerState.showBanner, updateBannerState.update != null) {
                        com.nuvio.tv.livetv.home.LiveTvHomeDrawer.updateBannerShown =
                            updateBannerState.showBanner && updateBannerState.update != null
                    }

                    com.nuvio.tv.updater.ui.LauncherUpdateBannerHost( // Banners instead of the update card
                        state = updateBannerState,
                        onDismissBanner = updateViewModel::dismissBanner,
                        onDownload = updateViewModel::downloadUpdate,
                        onInstall = updateViewModel::installUpdateOrRequestPermission,
                        onConfirmOptimizedInstall = updateViewModel::confirmOptimizedInstall,
                        onUseSystemInstaller = updateViewModel::installWithSystemInstaller,
                        onDismissOptimizedInstallNotice = updateViewModel::dismissOptimizedInstallNotice,
                        onDismissUnknownSources = updateViewModel::dismissUnknownSourcesDialog,
                        onOpenUnknownSources = updateViewModel::openUnknownSourcesSettings,
                        onFeedbackShown = updateViewModel::consumeFeedbackMessage,
                        // No update banners over the player, Multiview or the first-run setup.
                        overlaysAllowed = currentRoute?.startsWith("player/") != true &&
                            currentRoute != Screen.LiveTvMultiview.route && currentRoute != Screen.SportsMultiview.route &&
                            LauncherSetupWizardPrefs.isDone(this@MainActivity)
                    ) {
                        val handleSwitchProfile = {
                            appearanceBinding.close()
                            appearanceDecision = null
                            appearanceDecisionConsumed = false
                            startupSession++
                            splashTriggered = false
                            profileSwitchedManually = true
                            focusedSplashColor = null
                            focusedSplashBgUrl = null
                            focusedSplashCacheKey = null
                            hasSelectedProfileThisSession = false
                        }

                        LauncherProfileSwitchEffect(launcher) {
                            if (profiles.size > 1 || activeProfileHasPin) handleSwitchProfile()
                        }
                        androidx.compose.runtime.SideEffect { com.nuvio.tv.mobile.MobileMode.switchProfile = if (profiles.size > 1 || activeProfileHasPin) handleSwitchProfile else null } // Settings "Switch profile" on a phone
                        val screensaverShowing by ambientIdleController.isShowing.collectAsState()
                        com.nuvio.tv.ui.screens.profile.ProfileIdleReturn(
                            enabled = (profiles.size > 1 || activeProfileHasPin) && !com.nuvio.tv.mobile.rememberIsMobileView(), // No idle return on a phone
                            screensaverShowing = screensaverShowing,
                            onIdle = handleSwitchProfile
                        )
                        Box(modifier = Modifier.fillMaxSize().hiddenWhileTurning().then(com.nuvio.tv.mobile.besideSystemButtons())) {
                            val notflixNavigation = remember(navController) { NotflixNavigationState() }
                            // M44: sonidos de interfaz solo con apariencia Notflix y nunca con vídeo en marcha.
                            val uiSoundsOn = notflixActive && appearanceState.uiSoundsEnabled
                            val uiSoundVideoPlaying = actualRoute?.startsWith("player/") == true ||
                                notflixNavigation.immersive
                            val latestUiSoundsOn by rememberUpdatedState(uiSoundsOn)
                            val latestUiSoundVideoPlaying by rememberUpdatedState(uiSoundVideoPlaying)
                            val notflixSoundPlayer = remember(notflixUiSounds) {
                                NotflixSoundPlayer { event ->
                                    notflixUiSounds.play(event, latestUiSoundsOn, latestUiSoundVideoPlaying)
                                }
                            }
                            LaunchedEffect(uiSoundsOn) { notflixUiSounds.setEnabled(uiSoundsOn) }
                            val lastAppearance = remember { booleanArrayOf(notflixActive) }
                            LaunchedEffect(notflixActive) {
                                if (lastAppearance[0] != notflixActive) trailerPlayerPool.stop()
                                lastAppearance[0] = notflixActive
                            }
                            CompositionLocalProvider(
                                LocalMediaAccess provides rememberMediaAccess(activeProfileId, actualRoute, navController),
                                LocalNavViewModelStoreOwner provides navViewModelStoreOwner, com.nuvio.tv.mobile.LocalPhonePages provides com.nuvio.tv.mobile.rememberPhonePages(),
                                LocalAppearanceViewModel provides appearanceViewModel,
                                LocalNotflixPresentation provides NotflixPresentation(notflixActive, notflixNavigation,
                                    reduceHomeMotion = notflixActive && appearanceState.reduceHomeMotion,
                                    cardOpening = if (notflixActive) appearanceState.cardOpening else NotflixCardOpening.DEFAULT,
                                    cardSize = if (notflixActive) appearanceState.cardSize else NotflixCardSize.DEFAULT),
                                LocalNotflixSoundPlayer provides notflixSoundPlayer,
                                com.nuvio.tv.livetv.ui.LocalSideMenuFit provides liveTvSettingsNow.sideMenuFit,
                                // Home's settings button and its panel show the profile and switch it.
                                com.nuvio.tv.ui.screens.home.LocalHomeProfile provides activeProfile?.takeIf { profiles.size > 1 && it.name.isNotEmpty() }?.let {
                                    com.nuvio.tv.ui.screens.home.HomeProfile(it.name, it.avatarColorHex, activeProfileAvatarImageUrl, handleSwitchProfile)
                                }
                            ) {
                                val contentFocusRequester = remember { FocusRequester() }
                                // Notflix Launcher: the launcher's side menu is the navigation for every look,
                                // Notflix included (Notflix's own top bar stays in the code, unused).
                                val notflixTopBar = false
                                val shell = if (notflixActive && notflixTopBar) {
                                    rememberNotflixNavigationShell(
                                        navigation = notflixNavigation,
                                        currentRoute = currentRoute,
                                        selectedRoute = selectedDrawerRoute,
                                        rootRoutes = rootRoutes,
                                        homeRoute = Screen.Home.route,
                                        destinations = shellDrawerItems.map { NotflixDestination(it.route, it.label) },
                                        contentFocusRequester = contentFocusRequester,
                                        profileName = activeProfile?.name?.takeIf { profiles.size > 1 },
                                        onSwitchProfile = handleSwitchProfile,
                                        onNavigate = { target ->
                                            optimisticRoute = target
                                            navigateToDrawerRoute(navController, currentRoute, target, resetSearch = true)
                                        },
                                        onExit = handleExitApp,
                                        longPressBackHeld = longPressBackHeld,
                                        // Notflix: Downloads, Calendar and Settings live in the profile menu so the bar fits.
                                        menuRoutes = setOf(Screen.DownloadsPage.route, Screen.Calendar.route, Screen.Settings.route),
                                        profile = activeProfile?.let {
                                            NotflixShellProfile(it.name, it.avatarColorHex, activeProfileAvatarImageUrl, profiles.size > 1)
                                        }
                                    )
                                } else if (modernSidebarEnabled) {
                                    rememberModernSidebarShell(
                                        longPressBackHeld = longPressBackHeld,
                                        navController = navController,
                                        contentFocusRequester = contentFocusRequester,
                                        currentRoute = currentRoute,
                                        rootRoutes = rootRoutes,
                                        drawerItems = drawerItems,
                                        selectedDrawerRoute = selectedDrawerRoute,
                                        selectedDrawerItem = selectedDrawerItem,
                                        sidebarCollapsed = sidebarCollapsed,
                                        modernSidebarBlurEnabled = modernSidebarBlurEnabled,
                                        activeProfileName = activeProfile?.name ?: "",
                                        activeProfileColorHex = activeProfile?.avatarColorHex ?: "#1E88E5",
                                        activeProfileAvatarImageUrl = activeProfileAvatarImageUrl,
                                        showProfileSelector = profiles.size > 1,
                                        onNavigate = { optimisticRoute = it },
                                        onExitApp = handleExitApp,
                                        launcherMode = { launcher.suppressAppExit() }, // Back never exits, so it works as the launcher even before Home is confirmed
                                        onToggleLiveTvGroup = { liveTvGroupOpen = !liveTvGroupOpen },
                                        onSidebarExpandedChange = { expanded ->
                                            sidebarOpenNow = expanded
                                            // Closed: ready for next time (unchanged when opening).
                                            if (!expanded) liveTvGroupOpen = false
                                        }
                                    )
                                } else {
                                    rememberLegacySidebarShell(
                                        longPressBackHeld = longPressBackHeld,
                                        navController = navController,
                                        contentFocusRequester = contentFocusRequester,
                                        currentRoute = currentRoute,
                                        rootRoutes = rootRoutes,
                                        drawerItems = drawerItems,
                                        selectedDrawerRoute = selectedDrawerRoute,
                                        sidebarCollapsed = sidebarCollapsed,
                                        onNavigate = { optimisticRoute = it },
                                        onExitApp = handleExitApp,
                                        launcherMode = { launcher.suppressAppExit() }, // Back never exits, so it works as the launcher even before Home is confirmed
                                        onToggleLiveTvGroup = { liveTvGroupOpen = !liveTvGroupOpen },
                                        onSidebarExpandedChange = { expanded ->
                                            sidebarOpenNow = expanded
                                            // Closed: ready for next time (unchanged when opening).
                                            if (!expanded) liveTvGroupOpen = false
                                        }
                                    )
                                }
                                SideEffect {
                                    notflixNavigation.hasTopBar = notflixActive && notflixTopBar
                                    notflixNavigation.openMenu = shell.openSidebar
                                }
                                val introAutoNext by externalPlaybackTracker.autoNextOverlay.collectAsState()
                                val introTrailer by trailerPlayerPool.isTrailerPlaying.collectAsState()
                                val introContext = appearanceState.context?.takeIf { it.profileId == activeProfileId }
                                NotflixIntroScene(introOwner, IntroDecisionInput(
                                    resolved = introContext != null && actualRoute != null,
                                    binding = introContext?.let { IntroBinding(it, appearanceState.selectionGeneration) },
                                    // The intro plays straight away, over the splash, while Home loads beneath it.
                                    surfaceReady = true,
                                    notflix = notflixActive,
                                    optionsValid = appearanceState.introOptionsValid && !appearanceState.readFailed,
                                    enabled = appearanceState.introEnabled,
                                    sound = appearanceState.introSoundEnabled,
                                    blocked = currentRoute?.startsWith("player/") == true ||
                                        currentRoute?.startsWith("stream/") == true || introAutoNext != null || introTrailer
                                ))
                                NotflixPresentationTheme(active = notflixActive) {
                                NotflixIntroContentBoundary {
                                if (com.nuvio.tv.mobile.rememberUprightLayout()) {
                                    // Fork: phone: the pages go in a bottom bar (mobile/MobileScaffold.kt).
                                    com.nuvio.tv.mobile.MobileScaffold(
                                        navController = navController,
                                        startDestination = startDestination,
                                        currentRoute = currentRoute,
                                        rootRoutes = rootRoutes,
                                        drawerItems = drawerItems,
                                        selectedDrawerRoute = selectedDrawerRoute,
                                        hideBuiltInHeaders = hideBuiltInHeadersForFloatingPill,
                                        activeProfile = profiles.firstOrNull { it.id == activeProfileId },
                                        onSelect = { optimisticRoute = it.route; navigateToDrawerRoute(navController, currentRoute, it.route) }
                                    )
                                } else PresentationShellHost(shell, contentFocusRequester) {
                                    Box(Modifier.fillMaxSize()) {
                                        com.nuvio.tv.mobile.AppPages( // NuvioNavHost, kept when a phone turns
                                            navController = navController,
                                            startDestination = startDestination,
                                            hideBuiltInHeaders = notflixActive || hideBuiltInHeadersForFloatingPill,
                                            discoverInMenu = drawerItems.any { it.route == Screen.Discover.route }
                                        )
                                    }
                                }
                                LaunchedEffect(navController) {
                                    companionBus.commands.collect { command ->
                                        when (command) {
                                            is com.nuvio.tv.core.server.CompanionCommand.Cast -> {
                                                val limit = ageGate.currentLimit()
                                                if (limit != null) {
                                                    val rating = ageGate.ratingFor(
                                                        apiType = command.itemType,
                                                        id = command.itemId,
                                                        ownRating = null
                                                    )
                                                    if (!com.nuvio.tv.core.profile.isAllowed(limit = limit, rating = rating)) {
                                                        android.widget.Toast.makeText(
                                                            this@MainActivity,
                                                            getString(R.string.companion_blocked_kids),
                                                            android.widget.Toast.LENGTH_SHORT
                                                        ).show()
                                                        return@collect
                                                    }
                                                }
                                                navController.navigate(
                                                    Screen.Detail.createRoute(
                                                        itemId = command.itemId,
                                                        itemType = command.itemType,
                                                        playOnLoad = command.autoPlay
                                                    )
                                                )
                                            }
                                            is com.nuvio.tv.core.server.CompanionCommand.Search -> {
                                                if (navController.currentDestination?.route != Screen.Search.route) {
                                                    navController.navigate(Screen.Search.route) {
                                                        launchSingleTop = true
                                                    }
                                                }
                                            }
                                            is com.nuvio.tv.core.server.CompanionCommand.RemoteKey -> {
                                                val keyCode = when (command.action.lowercase()) {
                                                    "up" -> KeyEvent.KEYCODE_DPAD_UP
                                                    "down" -> KeyEvent.KEYCODE_DPAD_DOWN
                                                    "left" -> KeyEvent.KEYCODE_DPAD_LEFT
                                                    "right" -> KeyEvent.KEYCODE_DPAD_RIGHT
                                                    "select", "enter", "ok" -> KeyEvent.KEYCODE_DPAD_CENTER
                                                    "back" -> KeyEvent.KEYCODE_BACK
                                                    "play_pause", "play", "pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                                                    "rewind", "seek_back" -> KeyEvent.KEYCODE_MEDIA_REWIND
                                                    "forward", "seek_fwd" -> KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
                                                    "home" -> {
                                                        navController.popBackStack(Screen.Home.route, inclusive = false)
                                                        null
                                                    }
                                                    else -> null
                                                }
                                                if (keyCode != null) {
                                                    dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
                                                    dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
                                                }
                                            }
                                        }
                                    }
                                }
                                }
                                }
                            }

                            com.nuvio.tv.mobile.MobileRotationCover(currentRoute) // Phone: hides the app while it turns back after a full-screen video
                            val autoNextOverlay by externalPlaybackTracker.autoNextOverlay.collectAsState()
                            autoNextOverlay?.let { ov ->
                                com.nuvio.tv.ui.screens.player.LoadingOverlay(
                                    visible = true,
                                    backdropUrl = ov.backdrop,
                                    logoUrl = ov.logo,
                                    title = ov.title,
                                    message = ov.message ?: stringResource(R.string.external_auto_next_loading),
                                    progress = ov.progress,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            // Not over a channel that's playing (the guide's preview or
                            // full screen); the idle slideshow came up in the middle of watching TV.
                            val liveTvPlaying by com.nuvio.tv.livetv.player.LiveWatching.active.collectAsState()
                            // Watching counts as activity: the idle wait starts over when it stops.
                            LaunchedEffect(liveTvPlaying) { ambientIdleController.onInteraction() }
                            // Same for NuTube videos/Shorts and Music's Now playing (they open in their own window).
                            val mediaWatching by com.nuvio.tv.ui.screens.ambient.AmbientWatching.holds.collectAsState()
                            LaunchedEffect(mediaWatching) { ambientIdleController.onInteraction() }
                            val isTrailerPlaying by trailerPlayerPool.isTrailerPlaying.collectAsState()
                            // Music playing in the background keeps the screensaver off, like a video does.
                            val musicActive = com.nuvio.tv.launcher.rememberMusicActive() // Not the whole state, which ticks with the play position
                            LaunchedEffect(isTrailerPlaying) {
                                if (!isTrailerPlaying) ambientIdleController.onInteraction()
                            }
                            /*
                             * The rewatch question belongs at the same layer as `NuvioNavHost`, above
                             * the screens and next to the other app wide overlays. Hanging it in
                             * `PlayerScreen` alone would drop it when moving to another screen, even
                             * though the answer is still being written. Mobile has it in
                             * `MainAppContent.kt` at the same level.
                             */
                            RewatchPromptOverlay(repository = rewatchConsentRepository)
                            AmbientModeHost(
                                controller = ambientIdleController,
                                allowed = currentRoute?.startsWith("player/") != true &&
                                    currentRoute != Screen.LiveTvMultiview.route &&
                                    currentRoute != Screen.SportsMultiview.route &&
                                    autoNextOverlay == null &&
                                    !isTrailerPlaying &&
                                    liveTvPlaying == null && mediaWatching == 0 && !com.nuvio.tv.launcher.PipWindow.showing && com.nuvio.tv.cameras.CameraView.camera == null,
                                musicActive = musicActive,
                                onShown = { trailerPlayerPool.stop() }
                            )
                            // M58: one-shot device notice, only on Home and after the intro has
                            // finished. A player, the card trailer or the update dialog suspend it
                            // instead of stacking another window on top.
                            val whatsNewPhase by NotflixIntroProcess.coordinator.state.collectAsState()
                            val whatsNewAutoNext by externalPlaybackTracker.autoNextOverlay.collectAsState()
                            val whatsNewTrailer by trailerPlayerPool.isTrailerPlaying.collectAsState()
                            val whatsNewAmbient by ambientIdleController.isShowing.collectAsState()
                            NotflixWhatsNewHost(
                                enabled = notflixActive &&
                                    activeProfileId != null &&
                                    appearanceState.context?.profileId == activeProfileId &&
                                    actualRoute == Screen.Home.route &&
                                    whatsNewPhase is IntroPhase.Finished &&
                                    !updateState.showUnknownSourcesDialog &&
                                    whatsNewAutoNext == null &&
                                    !whatsNewTrailer,
                                canPresent = introSplashReady && !whatsNewAmbient,
                                updatedInstall = whatsNewUpdatedInstall,
                                lastSeenVersionCode = whatsNewLastSeen,
                                currentVersionCode = BuildConfig.VERSION_CODE,
                                versionName = BuildConfig.VERSION_NAME,
                                items = stringArrayResource(R.array.notflix_whats_new_items).toList(),
                                onSeen = { code ->
                                    whatsNewScope.launch {
                                        try {
                                            appOnboardingDataStore.setNotflixWhatsNewVersionCode(code)
                                        } catch (error: java.io.IOException) {
                                            android.util.Log.w("NotflixWhatsNew", "Could not store seen version", error)
                                        }
                                    }
                                }
                            )
                        }
                    }
                } 
            } 
        } 
    }

                    LaunchedEffect(startupDestination, startupLoadingState) {
                        if (startupDestination == StartupDestination.Content) {
                            startupLoadingState.complete = true
                        }
                    }
                    val showSplash = shouldShowStartupSplash(
                        enabled = startupSplashEnabled,
                        complete = startupLoadingState.complete,
                        destination = startupDestination
                    )
                    // The Guide can accept the remote as soon as a channel has focus. Fade
                    // into that row instead of swallowing presses during the remaining intro.
                    val guideReady = startupLoadingState.guideReady
                    if (guideReady && intro?.playing == true) {
                        androidx.compose.runtime.SideEffect { intro.playing = false }
                    }
                    StartupSplashOverlay(
                        showSplash = showSplash || (!guideReady && intro?.playing == true),
                        intro = intro, onCovering = { splashCovering = it },
                        replay = { com.nuvio.tv.launcher.AppIconSplash.launchAnimation(context) }.takeIf { motionScale?.scaleFactor != 0f },
                        startupDestination = startupDestination,
                        splashBackground = splashBackground,
                        onSplashHidden = {
                            focusedSplashColor = null
                            focusedSplashBgUrl = null
                            focusedSplashCacheKey = null
                        },
                        onVisibleChange = { introSplashReady = !it }
                    )
                    NotflixIntroOverlay(introOwner)
                    }
                }
                }
            }
        }

        jankStats = JankStats.createAndTrack(window) { frameData ->
            // Counted per screen for the start-up report (Live TV says guide or full screen); only debug builds log each.
            val states = frameData.states
            val screen = states.firstOrNull { it.key == "LiveTv" }?.value
                ?: states.firstOrNull { it.key == "Screen" }?.value
            com.nuvio.tv.livetv.model.LiveSmoothness.frame(screen, frameData.isJank)
            if (screen == Screen.Home.route && com.nuvio.tv.livetv.startup.AppSettled.settledFor(30_000, 60_000)) // Not while Home is still loading
                com.nuvio.tv.core.performance.PerformanceMode.onHomeFrame(frameData.isJank)
            if (frameData.isJank && BuildConfig.IS_DEBUG_BUILD) {
                Log.w(
                    "JankStats",
                    "JANK: ${frameData.frameDurationUiNanos / 1_000_000}ms | states: ${frameData.states}"
                )
            }
        }

        val freshOpen = savedInstanceState == null
        // First-frame startup scheduling contributed by ghbarker (2026) for Nuvio + IPTV.
        // https://github.com/homelessbrian/NuvioPlusIPTV/pull/385
        window.decorView.doOnAttach { view ->
            val observer = view.viewTreeObserver
            observer.addOnDrawListener(object : ViewTreeObserver.OnDrawListener {
                private var posted = false

                override fun onDraw() {
                    if (posted) return
                    posted = true
                    // Post out of the draw traversal so startup can neither block this frame nor
                    // replace the loader before its first draw. Also works on older Android TVs.
                    view.postOnAnimation {
                        if (observer.isAlive) observer.removeOnDrawListener(this)
                        if (!isDestroyed && !isFinishing) startAppContent(freshOpen)
                    }
                }
            })
        }
    }

    private fun startAppContent(freshOpen: Boolean) {
        android.os.Trace.beginSection("Nuvio startup after loading frame")
        try {
            startActivityServices(freshOpen)
            appContentReady = true
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) startForegroundServices()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) refreshForeground()
        } finally {
            android.os.Trace.endSection()
        }
    }

    private fun startActivityServices(freshOpen: Boolean) {
        // Instantiation starts automatic account/add-on sync.
        startupSyncService.get()
        liveTvPlayerHooks.get()
        // Modern Interface: known before the first frame is composed, so nothing draws in the classic look first.
        runCatching {
            com.nuvio.tv.livetv.ui.ModernLook.detectAvailable(this)
            com.nuvio.tv.livetv.modern.ModernPrefs.detectLowMemory(this)
            val look = com.nuvio.tv.livetv.startup.StartPage.cachedLook(this, com.nuvio.tv.livetv.model.LiveTvSettings())
            com.nuvio.tv.livetv.ui.ModernLook.applySwitch(look.modernInterface)
            com.nuvio.tv.livetv.modern.ModernPrefs.apply(look)
        }
        // Live TV fork: a fresh open of the app (not a rebuild of the same screen), so "Start in
        // Full Screen" runs again even if Android kept the app running in the background.
        if (freshOpen) com.nuvio.tv.livetv.ui.LiveTvAppOpens.count++
        // Keep the existing guide preload schedule relative to Home readiness.
        lifecycleScope.launch { runCatching { com.nuvio.tv.livetv.startup.LiveTvPreload.start(this@MainActivity) } }
        // Live TV fork: Home drawn (see AppSettled): Sports' first scores round and the Calendar's
        // first look-ups wait for it, so they don't land while Home is still loading.
        runCatching { fullyDrawnReporter.addOnReportDrawnListener { com.nuvio.tv.livetv.startup.AppSettled.markDrawn() } }
        attachListChannelsToProfile(profileManager)
        // "Open the App On" kept where the first screen can read it instantly: per profile, read fresh for each one as
        // it becomes active (StartPageReturn). The look goes with it, so the first frame is drawn right.
        com.nuvio.tv.core.launcher.StartPageReturn.keepSaved(this, lifecycleScope, profileManager.activeProfileId, liveTvPreferences.settings, sportsRepository.get().settings)
        lifecycleScope.launch {
            runCatching { liveTvPreferences.settings.collect { com.nuvio.tv.livetv.startup.StartPage.saveLook(this@MainActivity, it) } }
        }
        // Live TV fork: scheduled recordings (sets their alarms; series look for new airings).
        runCatching { liveTvRecordingScheduler.get().start() }
        // Live TV fork: the Calendar (your shows' new episodes, for Home and the Calendar page).
        runCatching {
            com.nuvio.tv.livetv.calendar.CalendarHomeFeed.init(this)
            calendarRepository.get().start()
        }
        window?.decorView?.post {
            val snapshot = com.nuvio.tv.core.player.DisplayCapabilities.detect(this)
            com.nuvio.tv.core.player.DisplayCapabilities.logSummary(snapshot)
        }
    }

    override fun onEnterAnimationComplete() {
        super.onEnterAnimationComplete()
        launchAnimation?.windowEntered?.complete(Unit)
    }

    private val onboardingSyncStarted = java.util.concurrent.atomic.AtomicBoolean(false)

    /** First-run sign-in: pulls the account's profiles (3 tries) and starts the start-up sync, once per launch. */
    private fun startOnboardingSync() {
        if (!onboardingSyncStarted.compareAndSet(false, true)) return
        startupSyncService.get().requestSyncNow()
        lifecycleScope.launch {
            repeat(3) { attempt ->
                if (profileSyncService.pullFromRemote().isSuccess) return@launch
                if (attempt < 2) delay(1_000)
            }
            android.util.Log.w("MainActivity", "Onboarding profile sync failed after retries; continuing")
        }
    }

    private fun runForegroundResumeSync() {
        (application as? NuvioApplication)?.startDeferredServices()
        memberAccessRepository.refreshIfStale()
        startupSyncService.get().requestForegroundSync()
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            deviceSessionRegistration.requestForegroundRegistration()
        }
    }

    override fun onResume() {
        super.onResume()
        ambientIdleController.dismiss()
        launcher.onResume()
        if (::jankStats.isInitialized) jankStats.isTrackingEnabled = true
        if (appContentReady) refreshForeground()
    }

    private fun refreshForeground() {
        val firstResume = isFirstResumeAfterCreate
        if (firstResume) {
            isFirstResumeAfterCreate = false
            val syncDispatched = java.util.concurrent.atomic.AtomicBoolean(false)
            val dispatchOnce = {
                if (syncDispatched.compareAndSet(false, true)) {
                    runForegroundResumeSync()
                }
            }
            fullyDrawnReporter.addOnReportDrawnListener { dispatchOnce() }
            lifecycleScope.launch {
                kotlinx.coroutines.delay(3_000L)
                dispatchOnce()
            }
        } else {
            runForegroundResumeSync()
        }
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            val refreshIntent = if (firstResume) {
                TrackingRefreshIntent.INVALIDATED
            } else {
                TrackingRefreshIntent.AUTOMATIC
            }
            trackingProgressRefreshCoordinator.refreshConnected(refreshIntent)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureDeepLinkIntent(intent)
        captureLaunchIntent(intent)
        com.nuvio.tv.ui.screens.search.VoiceSearchBridge.capture(intent) // Notflix Launcher: voice/remote search
        launcher.onNewIntent(intent)
    }

    private fun captureDeepLinkIntent(intent: Intent?) {
        // A VPN profile file opened from a file manager: Settings › VPN imports it.
        if (com.nuvio.tv.ui.screens.settings.VpnOpenedFile.offer(this, intent)) return
        val url = (com.nuvio.tv.core.deeplink.AreaLink.of(intent) ?: intent?.dataString)?.trim()?.takeIf(String::isNotBlank) ?: return
        NotflixIntroProcess.coordinator.externalEntry()
        pendingDeepLinkUrl.value = url
    }

    private fun captureLaunchIntent(intent: Intent?) {
        val contentId = intent?.getStringExtra("contentId") ?: return
        val launchMode = intent.getStringExtra("launchMode") ?: return
        if (launchMode != "stream") return
        NotflixIntroProcess.coordinator.externalEntry()
        pendingLaunchIntent.value = intent
    }

    // Home button while the phone's player is playing shrinks it to a picture-in-picture window
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (com.nuvio.tv.mobile.MobileMode.pipReady && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            runCatching {
                enterPictureInPictureMode(
                    android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(16, 9)).build()
                )
            }
        }
    }

    override fun onPause() {
        launcher.onPause()
        LiveTvRecordingService.onAppLeaving(applicationContext)
        super.onPause()
        if (::jankStats.isInitialized) jankStats.isTrackingEnabled = false
    }

    // Intercept Back at the Activity level, before any Compose BackHandler, so the auto-next loader
    // can always be dismissed. Compose back-dispatch ordering kept putting the destination screen's
    // handler above the loader's, so Back never reached it.
    // Tracks whether a long-press Back sequence is in progress. When true, all Back
    // key events are consumed at the Activity level so that repeated DOWN events from a
    // held Back key don't cascade through Compose BackHandlers (e.g. opening the sidebar
    // and then immediately exiting the app).
    val longPressBackHeld = mutableStateOf(false)

    private val ambientIdleController = AmbientIdleController()

    override fun onUserInteraction() {
        super.onUserInteraction()
        ambientIdleController.onInteraction()
        com.nuvio.tv.ui.screens.profile.ProfileIdle.touch()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (NotflixIntroProcess.coordinator.key(event.action, event.keyCode, event.repeatCount)) return true
        if (launcher.onDispatchKeyEvent(event)) return true
        // Notflix Launcher: the remote's Search / voice key opens Search with the microphone on.
        if (com.nuvio.tv.ui.screens.search.VoiceSearchBridge.onKey(event)) return true
        // Remember when the remote was last used (the home screen's Live TV row
        // only claims the first highlight while nobody has pressed anything yet).
        if (event.action == KeyEvent.ACTION_DOWN) {
            val now = android.os.SystemClock.uptimeMillis()
            com.nuvio.tv.livetv.home.LiveTvHomeFocus.lastKeyAt = now
            com.nuvio.tv.livetv.data.BackgroundWork.noteRemoteInput(now)
            com.nuvio.tv.core.image.RemoteScroll.onKeyDown(event.keyCode)
        }
        if (ambientIdleController.consumeKeyEvent(event)) return true
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) longPressBackHeld.value = false // A new press: the last one's swallow is over
            if (longPressBackHeld.value) {
                if (event.action == KeyEvent.ACTION_UP) longPressBackHeld.value = false
                return true
            }
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK &&
            externalPlaybackTracker.autoNextOverlay.value != null
        ) {
            if (event.action == KeyEvent.ACTION_UP) {
                Log.d("ExtAutoNext", "dispatchKeyEvent BACK -> dismissAutoNextOverlay (loader showing)")
                externalPlaybackTracker.dismissAutoNextOverlay()
            }
            return true
        }
        if (launcher.onMappedKeyEvent(event)) return true
        return super.dispatchKeyEvent(event).also { com.nuvio.tv.core.launcher.NavigationSounds.onKeyDispatched(this, event, it) }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        launcher.onWindowFocusChanged(hasFocus)
    }

    override fun onStart() {
        // Returning from an external player: raise the auto-next loader before the player's
        // result is dispatched and before the window repaints, so the transition shows the
        // loader instantly with no episode-list flash. No-op unless a series episode is being
        // tracked; onActivityResult keeps it for a completion or dismisses it otherwise.
        externalPlaybackTracker.raiseAutoNextOverlayOnReturn()
        super.onStart()
        if (appContentReady) startForegroundServices()
    }

    private fun startForegroundServices() {
        startupSyncService.get().startPeriodicSurfacePulls()
        // Make sure the launcher rows exist once the app has loaded its channels.
        runCatching { com.nuvio.tv.livetv.home.LiveTvLauncherRows.refresh(applicationContext, afterMs = 6000) }
        startCompanionServerAsync()
    }

    override fun onStop() {
        externalPlaybackTracker.onExternalPlayerCoveredApp()
        super.onStop()
        if (appContentReady) {
            startupSyncService.get().stopPeriodicSurfacePulls()
        // Bring the launcher's Live TV rows up to date.
        runCatching { com.nuvio.tv.livetv.home.LiveTvLauncherRows.refresh(applicationContext) }
        }
        stopCompanionServer()
    }

    private fun loadOrCreateCompanionCode(): String {
        val prefs = applicationContext.getSharedPreferences("notflix_companion", MODE_PRIVATE)
        val existing = prefs.getString("pair_code", null)?.trim()
        if (!existing.isNullOrBlank() && existing.length >= 6) return existing
        val created = com.nuvio.tv.core.server.NotflixCompanionServer.generateCode()
        prefs.edit().putString("pair_code", created).apply()
        return created
    }

    private fun startCompanionServerAsync() {
        synchronized(companionServerLock) {
            if (companionServer != null || companionServerJob?.isActive == true) return
            companionServerJob = lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                runCatching {
                    val ip = com.nuvio.tv.core.server.DeviceIpAddress.get(applicationContext)
                    val stableCode = loadOrCreateCompanionCode()
                    val server = com.nuvio.tv.core.server.NotflixCompanionServer.startOnAvailablePort(
                        onCommand = { companionBus.emit(it) },
                        webStringsProvider = {
                            val localized = applicationContext.withAppLocale()
                            val tag = localized.resources.configuration.locales[0]?.toLanguageTag() ?: "en"
                            com.nuvio.tv.core.server.CompanionWebStrings(
                                langTag = tag,
                                placeholder = localized.getString(R.string.companion_web_placeholder),
                                search = localized.getString(R.string.companion_web_search),
                                back = localized.getString(R.string.companion_web_back),
                                home = localized.getString(R.string.companion_web_home),
                                sent = localized.getString(R.string.companion_web_sent),
                                error = localized.getString(R.string.companion_web_error),
                                offline = localized.getString(R.string.companion_web_offline),
                                enterCode = localized.getString(R.string.companion_web_enter_code),
                                codePlaceholder = localized.getString(R.string.companion_web_code_placeholder),
                                connect = localized.getString(R.string.companion_web_connect),
                                invalidCode = localized.getString(R.string.companion_web_invalid_code)
                            )
                        },
                        fixedCode = stableCode
                    ) ?: return@launch
                    val keep = synchronized(companionServerLock) {
                        val active = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) &&
                            companionServer == null
                        if (active) {
                            companionServer = server
                            companionBus.activePairCode = server.code
                            companionBus.activeUrl = ip?.let { "http://$it:${server.listeningPort}" }
                        }
                        active
                    }
                    if (!keep) {
                        runCatching { server.stop() }
                    }
                }
            }
        }
    }

    private fun stopCompanionServer() {
        val server = synchronized(companionServerLock) {
            companionServerJob?.cancel()
            companionServerJob = null
            val current = companionServer
            companionServer = null
            companionBus.activeUrl = null
            companionBus.activePairCode = null
            current
        } ?: return
        runCatching { server.stop() }
    }

    override fun onDestroy() {
        launcher.onDestroy()
        super.onDestroy()
        notflixUiSounds.release()
        PluginRuntimeHooks.onActivityDestroy()
    }
}

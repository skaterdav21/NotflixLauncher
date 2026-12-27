package com.nuvio.tv

import kotlinx.coroutines.launch
import android.app.Activity
import android.app.ActivityManager
import coil3.decode.BitmapFactoryDecoder
import coil3.decode.StaticImageDecoder
import com.nuvio.tv.core.image.ScrollAwareDecodeLock
import com.nuvio.tv.core.performance.PerformanceMode
import kotlinx.coroutines.flow.collect
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.network.NetworkFetcher
import coil3.network.okhttp.asNetworkClient
import com.nuvio.tv.core.image.CollectionCoverNetworkClient
import com.nuvio.tv.core.image.CustomPosterFallbackInterceptor
import com.nuvio.tv.core.image.PlaybackImageCache
import com.nuvio.tv.core.image.HardwareBitmapSettingInterceptor
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.gif.GifDecoder
import coil3.gif.AnimatedImageDecoder
import coil3.svg.SvgDecoder
import coil3.request.crossfade
import coil3.request.allowHardware
import coil3.request.allowRgb565

import okio.Path.Companion.toOkioPath
import com.nuvio.tv.core.diagnostics.SentryInitializer
import com.nuvio.tv.core.image.StaleWhileRevalidateCacheStrategy
import com.nuvio.tv.core.runtime.PluginRuntimeHooks
import com.nuvio.tv.core.sync.StartupSyncService
import com.nuvio.tv.core.sync.androidtv.AndroidTvChannelSyncService
import com.nuvio.tv.core.network.IPv4FirstDns
import com.nuvio.tv.core.network.NoDelaySocketFactory
import com.nuvio.tv.core.network.imageConnectivityChecker
import com.nuvio.tv.core.player.LibassWorkerPolicy
import com.nuvio.tv.data.local.ImagePerformancePreferences
import com.nuvio.tv.data.local.SentrySettingsDataStore
import com.nuvio.tv.data.mediaserver.ServerUserStateProjection
import com.nuvio.tv.data.mediaserver.plex.PlexArtworkInterceptor
import com.nuvio.tv.data.mediaserver.plex.PlexArtworkSigner
import com.nuvio.tv.data.mediaserver.silo.SiloArtworkInterceptor
import com.nuvio.tv.data.mediaserver.silo.SiloArtworkRefresher
import com.nuvio.tv.data.repository.LibraryStatusAutomation
import com.nuvio.tv.data.simkl.SimklAnimeIdPreferenceHolder
import com.nuvio.tv.ui.screens.home.HomeCatalogPrefetcher
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.migration.CustomInject
import dagger.hilt.android.migration.CustomInjection
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltAndroidApp
@CustomInject
class NuvioApplication : Application(), SingletonImageLoader.Factory {

    // Lazy: these are only needed by the deferred start-up below (or when the image loader is first built), so Hilt does not build them (and everything
    // they depend on) on the main thread before the launcher's accessibility service can bind.
    @Inject lateinit var androidTvChannelSyncService: dagger.Lazy<AndroidTvChannelSyncService>
    @Inject lateinit var sentrySettingsDataStore: dagger.Lazy<SentrySettingsDataStore>
    @Inject lateinit var startupSyncService: dagger.Lazy<StartupSyncService>
    @Inject lateinit var imagePerformancePreferences: dagger.Lazy<ImagePerformancePreferences>
    @Inject lateinit var simklAnimeIdPreferenceHolder: dagger.Lazy<SimklAnimeIdPreferenceHolder>
    @Inject lateinit var serverUserStateProjection: dagger.Lazy<ServerUserStateProjection>
    @Inject lateinit var onDemandAdultGuard: dagger.Lazy<com.nuvio.tv.livetv.ondemand.OnDemandAdultGuard>
    @Inject lateinit var plexArtworkSigner: dagger.Lazy<PlexArtworkSigner>
    @Inject lateinit var siloArtworkRefresher: dagger.Lazy<SiloArtworkRefresher>
    @Inject lateinit var sharingAuth: dagger.Lazy<com.nuvio.tv.core.auth.AuthManager>
    @Inject lateinit var libraryStatusAutomation: dagger.Lazy<LibraryStatusAutomation>
    @Inject lateinit var homeCatalogPrefetcher: dagger.Lazy<HomeCatalogPrefetcher>

    private val appStartupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val deferredServicesStarted = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Called by MainActivity once Home has drawn: work Home does not need waits until then. */
    fun startDeferredServices() {
        if (!deferredServicesStarted.compareAndSet(false, true)) return
        appStartupScope.launch { runCatching { androidTvChannelSyncService.get().start() } }
        appStartupScope.launch { runCatching { libraryStatusAutomation.get().start() } }
    }

    companion object {
        /**
         * Shared cookie jar for CloudStream extension HTTP requests.
         * Accessible so the player's OkHttpClient can share cookies
         * obtained during scraping (e.g., session tokens needed for playback).
         */
        val extensionCookieJar: CookieJar = object : CookieJar {
            private val store = ConcurrentHashMap<String, MutableList<Cookie>>()

            override fun loadForRequest(url: HttpUrl): List<Cookie> {
                val hostCookies = store[url.host] ?: return emptyList()
                synchronized(hostCookies) {
                    return hostCookies.filter { cookie ->
                        cookie.expiresAt > System.currentTimeMillis()
                    }
                }
            }

            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                val hostCookies = store.getOrPut(url.host) { mutableListOf() }
                synchronized(hostCookies) {
                    cookies.forEach { newCookie ->
                        hostCookies.removeAll { it.name == newCookie.name }
                        hostCookies.add(newCookie)
                    }
                }
            }
        }
    }

    /** With the TV's language added (services and receivers share these). */
    override fun getResources(): android.content.res.Resources = com.nuvio.tv.core.util.LanguagePacks.attach(this, super.getResources())

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        LibassWorkerPolicy.apply(base)
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun onCreate() {
        val process = if (Build.VERSION.SDK_INT >= 28) Application.getProcessName() else {
            val manager = getSystemService(ActivityManager::class.java)
            manager?.runningAppProcesses?.firstOrNull { it.pid == android.os.Process.myPid() }?.processName
        }
        if (process == "$packageName:wireguard_sdk") {
            // Skip app dependency injection in the WireGuard-only process.
            super.onCreate()
            return
        }
        // Before super.onCreate(): Hilt creates injected services there, and the budget is read once.
        com.nuvio.tv.core.launcher.StartupTiming.mark(this, "Application.onCreate start")
        com.nuvio.tv.core.launcher.DebugStrictMode.install()
        val sharingPrefs=getSharedPreferences("settings_sharing",MODE_PRIVATE)
        com.nuvio.tv.settings.sharing.SharingPolicy.install(sharingPrefs.getString(com.nuvio.tv.settings.sharing.SharingPolicy.KEY,null)) {
            sharingPrefs.edit().putString(com.nuvio.tv.settings.sharing.SharingPolicy.KEY,it).commit()
        }
        com.nuvio.tv.mobile.PhoneOwnMenu.init(this)
        MemoryBudget.init(this)
        PerformanceMode.init(this)
        com.nuvio.tv.livetv.sports.SportsStrings.init(this)
        com.nuvio.tv.data.local.BadStreamLinks.init(this)
        com.nuvio.tv.core.player.StreamThroughputStore.init(this)
        com.nuvio.tv.livetv.sports.SportsLeagueLogos.install(this)
        com.nuvio.tv.core.player.PlaybackDeviceSupport.init(this)
        // The decoder and screen checks query the system once; do that now, off the main thread, so the first sort isn't slow.
        Thread { com.nuvio.tv.core.player.PlaybackDeviceSupport.warm() }.start()
        super.onCreate()
        com.nuvio.tv.core.launcher.StartupTiming.mark(this, "dependency graph ready (super.onCreate)")
        com.nuvio.tv.alerts.PhoneAlerts.start(this) // Notifications, on a phone or tablet
        CustomInjection.inject(this)
        com.nuvio.tv.settings.sharing.SharingPolicy.bindAccount(
            { sharingAuth.get().currentUserId.orEmpty() },
            { account -> sharingPrefs.getString(com.nuvio.tv.settings.sharing.SharingPolicy.KEY+"_"+account,null) },
            { account,value -> sharingPrefs.edit().putString(com.nuvio.tv.settings.sharing.SharingPolicy.KEY+"_"+account,value).commit() })
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob()+kotlinx.coroutines.Dispatchers.IO).launch {
            com.nuvio.tv.core.webhook.PlaybackHooks.load(this@NuvioApplication)
            sharingAuth.get().authState.collect { com.nuvio.tv.settings.sharing.SharingPolicy.ensureAccount() }
        }
        registerActivityLifecycleCallbacks(com.nuvio.tv.core.usenet.UsenetAppLifecycle())
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (activity is MainActivity) appStartupScope.launch { homeCatalogPrefetcher.get().startIfNeeded() }
            }
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        PluginRuntimeHooks.onApplicationCreate(this)
        // VPN progress lines go into the start-up report.
        com.nuvio.vpn.android.VpnPlaybackProtection.diagnostics =
            java.util.function.Consumer { line -> com.nuvio.tv.livetv.model.LiveTvLoadReport.add(line) }
        // ...and whether it's on and which profile (at start and whenever it changes).
        com.nuvio.tv.livetv.data.VpnReportLines.start()
        // ...and whether video is playing (the VPN only checks for a stall while something plays).
        com.nuvio.tv.livetv.data.VpnPlaybackSignal.start()
        // Live TV fork: let go of guide hours and pictures not on screen when memory runs short.
        com.nuvio.tv.livetv.data.MemoryPressure.start(this)
        // The DNS setting (Live TV settings), before any Live TV or player request.
        com.nuvio.tv.livetv.data.ForkDns.init(this)
        // Adult On Demand titles never stay in Continue watching.
        onDemandAdultGuard.get().start()
        // Load locale synchronously so it's available before Activity.attachBaseContext.
        // SharedPreferences reads are fast (cached in memory after first access).
        val tag = getSharedPreferences("app_locale", Context.MODE_PRIVATE)
            .getString("locale_tag", null)
        LocaleCache.localeTag = tag ?: ""
        // Keep the chosen YouTube content region ready before the first feed request.
        com.nuvio.tv.youtube.YouTubeContentRegion.apply(this)
        com.nuvio.tv.core.launcher.StartupTiming.mark(this, "Application.onCreate done")
        // After a restart the launcher's accessibility service can only take over from the TV's own launcher
        // once this process has finished starting (about 15 s on a Chromecast with Google TV while it boots).
        // Anything the first frame and the takeover do not need runs on a background thread instead.
        kotlin.concurrent.thread(name = "app-startup", isDaemon = true) {
            runCatching { SentryInitializer.start(this, sentrySettingsDataStore.get()) }
            // Creating these starts their own work (the account sync, the Simkl id flow), as it did when they were eager.
            runCatching { startupSyncService.get() }
            runCatching { simklAnimeIdPreferenceHolder.get() }
            runCatching { serverUserStateProjection.get().start() }
            // Keeps this app's own accessibility service switched on once the phone setup has
            // granted the permission. Reads system settings, so it runs off the main thread.
            runCatching { com.nuvio.tv.core.launcher.AccessibilityWatchdog.start(this) }
            runCatching { com.nuvio.tv.core.launcher.LauncherIdleCompile.arm(this) } // Speed-up compile at standby
        }
        com.nuvio.tv.ui.screens.home.NotflixCountryPreference.initialize(this)
        com.nuvio.tv.ui.appearance.NotflixBrowseStyle.initialize(this) // Notflix Launcher: Netflix-style browsing switches
        com.nuvio.tv.ui.appearance.NotflixAccent.initialize(this)
        com.nuvio.tv.ui.screens.search.NotflixSearchModePreference.initialize(this)
        com.nuvio.tv.data.local.NotflixTitleFeedbackStore.initialize(this)
        com.nuvio.tv.data.local.NotflixWatchLog.initialize(this)
        com.nuvio.tv.data.local.NotflixDirectPlayPreference.initialize(this)
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun newImageLoader(context: android.content.Context): ImageLoader {
        val lowRam = MemoryBudget.isLowRamTier
        val imageOkHttpClient by lazy {
            val imageDispatcher = okhttp3.Dispatcher().apply {
                maxRequests = if (lowRam) 2 else 32
                maxRequestsPerHost = if (lowRam) 2 else 16
            }
            OkHttpClient.Builder()
                .dispatcher(imageDispatcher)
                .connectionPool(okhttp3.ConnectionPool(16, 2, TimeUnit.MINUTES))
                .dns(IPv4FirstDns())
                .socketFactory(NoDelaySocketFactory)
                .connectTimeout(4, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .callTimeout(8, TimeUnit.SECONDS)
                .addInterceptor(PlexArtworkInterceptor { if (::plexArtworkSigner.isInitialized) plexArtworkSigner.get() else null })
                .addNetworkInterceptor(PlexArtworkInterceptor.Token { if (::plexArtworkSigner.isInitialized) plexArtworkSigner.get() else null })
                .addInterceptor(SiloArtworkInterceptor({ if (::siloArtworkRefresher.isInitialized) siloArtworkRefresher.get() else null }))
                // Pictures asked for in the app's name. Some sites (Wikimedia, where many
                // playlists and guides take channel logos) answer 403 to OkHttp's own user agent.
                .addInterceptor { chain ->
                    val request = chain.request()
                    if (request.header("User-Agent") != null) chain.proceed(request)
                    else chain.proceed(request.newBuilder().header("User-Agent", "Nuvio/${BuildConfig.VERSION_NAME}").build())
                }
                .addInterceptor { chain ->
                    try {
                        chain.proceed(chain.request())
                    } catch (e: java.net.SocketTimeoutException) {
                        chain.withConnectTimeout(3, TimeUnit.SECONDS)
                            .withReadTimeout(4, TimeUnit.SECONDS)
                            .proceed(chain.request())
                    }
                }
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        }

        val imageLoaderRef: () -> ImageLoader = { SingletonImageLoader.get(this) }

        val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memoryInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memoryInfo)
        val totalRamMb = memoryInfo.totalMem / (1024 * 1024)

        return ImageLoader.Builder(this)
            .apply {
                // Cache hits still bypass the decoder. Keep only two decodes active on small TVs.
                if (lowRam) decoderCoroutineContext(kotlinx.coroutines.Dispatchers.Default.limitedParallelism(2))
            }
            .components {
                add(HardwareBitmapSettingInterceptor { imagePerformancePreferences.get().hardwareBitmapsEnabled })
                add(com.nuvio.tv.core.image.PlaybackDecodeGate())
                add(CustomPosterFallbackInterceptor())
                if (Build.VERSION.SDK_INT >= 28) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
                add(SvgDecoder.Factory())
                add(com.nuvio.tv.core.image.DiscoverMixArt.Factory())
                // Coil's own two decoders, sharing a lock that eases off while the page is moving. Four decodes at
                // once spike the memory of a small box.
                val decodes = ScrollAwareDecodeLock(if (PerformanceMode.smallBox || MemoryBudget.isLowRamTier) 2 else 4)
                if (Build.VERSION.SDK_INT >= 29) add(StaticImageDecoder.Factory(decodes))
                add(BitmapFactoryDecoder.Factory(decodes))
                add(
                    NetworkFetcher.Factory(
                        networkClient = { CollectionCoverNetworkClient(imageOkHttpClient.asNetworkClient()) },
                        cacheStrategy = {
                            StaleWhileRevalidateCacheStrategy(
                                revalidationClient = { imageOkHttpClient },
                                imageLoaderProvider = imageLoaderRef,
                                lowRam = lowRam,
                            )
                        },
                        connectivityChecker = ::imageConnectivityChecker,
                    )
                )
            }
            .memoryCache {
                if (lowRam) {
                    val bytes = (MemoryBudget.heapMb * 1024L * 1024L / 16).coerceAtMost(18L * 1024 * 1024)
                    return@memoryCache MemoryCache.Builder().maxSizeBytes(bytes).build().also(PlaybackImageCache::attach)
                }
                // Low-RAM devices (≤2GB): use 0.15 — larger cache reduces GC pressure
                // from rapid bitmap eviction during scrolling.
                // Mid-range devices (≤3GB): use 0.20 for decent image caching.
                // Normal devices (>3GB): use 0.25 for snappy image loading.
                val cachePercent = when {
                    totalRamMb <= 2048 -> 0.15
                    totalRamMb <= 3072 -> 0.20
                    else -> 0.25
                }
                // maxSizePercent takes the share of largeMemoryClass under largeHeap (512 MB on
                // 1 GB TVs, ~77 MB of bitmaps), so when MemoryBudget sizes from a smaller heap on
                // such a TV the cache takes its share from that heap too.
                val budgetHeapBytes = MemoryBudget.heapMb * 1024L * 1024L
                val builder = MemoryCache.Builder()
                if (budgetHeapBytes < Runtime.getRuntime().maxMemory()) {
                    builder.maxSizeBytes((budgetHeapBytes * cachePercent).toLong())
                } else {
                    builder.maxSizePercent(context, cachePercent)
                }
                builder.build().also(PlaybackImageCache::attach)
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache").toOkioPath())
                    .maxSizeBytes(200L * 1024 * 1024)
                    .build()
            }
            .let { com.nuvio.tv.core.launcher.LauncherImageLimits.capToScreen(it, this) } // No decode larger than the screen
            .crossfade(false)
            .precision(coil3.size.Precision.INEXACT)
            .allowHardware(false)
            .allowRgb565(imagePerformancePreferences.get().rgb565Enabled)
            .build()
    }
}

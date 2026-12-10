package com.nuvio.tv

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.StrictMode
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.nuvio.tv.core.image.CustomPosterFallbackInterceptor
import com.nuvio.tv.core.image.HardwareBitmapSettingInterceptor
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.gif.GifDecoder
import coil3.gif.AnimatedImageDecoder
import coil3.svg.SvgDecoder
import coil3.request.crossfade
import coil3.request.allowHardware
import coil3.request.allowRgb565
import coil3.bitmapFactoryMaxParallelism

import okio.Path.Companion.toOkioPath
import com.nuvio.tv.core.diagnostics.SentryInitializer
import com.nuvio.tv.core.image.StaleWhileRevalidateCacheStrategy
import com.nuvio.tv.core.runtime.PluginRuntimeHooks
import com.nuvio.tv.core.sync.StartupSyncService
import com.nuvio.tv.core.sync.androidtv.AndroidTvChannelSyncService
import com.nuvio.tv.core.network.IPv4FirstDns
import com.nuvio.tv.core.network.NoDelaySocketFactory
import com.nuvio.tv.core.network.imageNetworkFetcherFactory
import com.nuvio.tv.data.local.ImagePerformancePreferences
import com.nuvio.tv.data.local.SentrySettingsDataStore
import com.nuvio.tv.data.mediaserver.ServerUserStateProjection
import com.nuvio.tv.data.mediaserver.plex.PlexArtworkInterceptor
import com.nuvio.tv.data.mediaserver.plex.PlexArtworkSigner
import com.nuvio.tv.data.mediaserver.silo.SiloArtworkInterceptor
import com.nuvio.tv.data.mediaserver.silo.SiloArtworkRefresher
import com.nuvio.tv.data.simkl.SimklAnimeIdPreferenceHolder
import com.nuvio.tv.ui.screens.settings.MemoryBudget
import dagger.hilt.android.HiltAndroidApp
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject

@HiltAndroidApp
class NuvioApplication : Application(), SingletonImageLoader.Factory {

    // Lazy: these are only needed by the deferred start-up below (or when the image loader is first built), so Hilt does not build them (and everything
    // they depend on) on the main thread before the launcher's accessibility service can bind.
    @Inject lateinit var androidTvChannelSyncService: dagger.Lazy<AndroidTvChannelSyncService>
    @Inject lateinit var sentrySettingsDataStore: dagger.Lazy<SentrySettingsDataStore>
    @Inject lateinit var startupSyncService: dagger.Lazy<StartupSyncService>
    @Inject lateinit var imagePerformancePreferences: dagger.Lazy<ImagePerformancePreferences>
    @Inject lateinit var simklAnimeIdPreferenceHolder: dagger.Lazy<SimklAnimeIdPreferenceHolder>
    @Inject lateinit var serverUserStateProjection: dagger.Lazy<ServerUserStateProjection>
    @Inject lateinit var plexArtworkSigner: dagger.Lazy<PlexArtworkSigner>
    @Inject lateinit var siloArtworkRefresher: dagger.Lazy<SiloArtworkRefresher>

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

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun onCreate() {
        // Before super.onCreate(): Hilt creates injected services there, and the budget is read once.
        com.nuvio.tv.core.launcher.StartupTiming.mark(this, "Application.onCreate start")
        MemoryBudget.init(this)
        com.nuvio.tv.data.local.BadStreamLinks.init(this)
        com.nuvio.tv.core.player.StreamThroughputStore.init(this)
        com.nuvio.tv.core.player.PlaybackDeviceSupport.init(this)
        // The decoder and screen checks query the system once; do that now, off the main thread, so the first sort isn't slow.
        Thread { com.nuvio.tv.core.player.PlaybackDeviceSupport.warm() }.start()
        super.onCreate()
        com.nuvio.tv.core.launcher.StartupTiming.mark(this, "dependency graph ready (super.onCreate)")
        PluginRuntimeHooks.onApplicationCreate(this)
        // Live TV fork: VPN progress lines go into the start-up report.
        com.nuvio.vpn.android.VpnPlaybackProtection.diagnostics =
            java.util.function.Consumer { line -> com.nuvio.tv.livetv.model.LiveTvLoadReport.add(line) }
        // ...and whether it's on and which profile (at start and whenever it changes).
        com.nuvio.tv.livetv.data.VpnReportLines.start()
        // The DNS setting (Live TV settings), before any Live TV or player request.
        com.nuvio.tv.livetv.data.ForkDns.init(this)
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
            runCatching { androidTvChannelSyncService.get().start() }
            runCatching { serverUserStateProjection.get().start() }
            // Launcher: keeps this app's own accessibility service switched on once the phone setup has
            // granted the permission. Reads system settings, so it runs off the main thread.
            runCatching { com.nuvio.tv.core.launcher.AccessibilityWatchdog.start(this) }
            runCatching { com.nuvio.tv.core.launcher.LauncherIdleCompile.arm(this) } // Launcher: speed-up compile at standby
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
        val imageOkHttpClient by lazy {
            val imageDispatcher = okhttp3.Dispatcher().apply {
                maxRequests = 32
                maxRequestsPerHost = 16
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
            .components {
                add(HardwareBitmapSettingInterceptor { imagePerformancePreferences.get().hardwareBitmapsEnabled })
                add(CustomPosterFallbackInterceptor())
                // A custom WebP decoder was tried for Fire OS 9's stream-decoder crash, but it
                // intercepted every static WebP (most addon posters) and left them blank on the
                // Fire TV. Coil's normal decoder is the path that showed posters before.
                if (Build.VERSION.SDK_INT >= 28) {
                    add(AnimatedImageDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
                add(SvgDecoder.Factory())
                add(
                    imageNetworkFetcherFactory(
                        callFactory = { imageOkHttpClient },
                        cacheStrategy = {
                            StaleWhileRevalidateCacheStrategy(
                                revalidationClient = { imageOkHttpClient },
                                imageLoaderProvider = imageLoaderRef,
                            )
                        },
                    )
                )
            }
            .memoryCache {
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
                builder.build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache").toOkioPath())
                    .maxSizeBytes(200L * 1024 * 1024)
                    .build()
            }
            .let { com.nuvio.tv.core.launcher.LauncherImageLimits.capToScreen(it, this) } // Launcher: no decode larger than the screen
            .crossfade(false)
            .precision(coil3.size.Precision.INEXACT)
            .allowHardware(false)
            .allowRgb565(imagePerformancePreferences.get().rgb565Enabled)
            // Four parallel decodes spike the bitmap working set on a 1 GB TV.
            .bitmapFactoryMaxParallelism(if (MemoryBudget.isLowRamTier) 2 else 4)
            .build()
    }
}

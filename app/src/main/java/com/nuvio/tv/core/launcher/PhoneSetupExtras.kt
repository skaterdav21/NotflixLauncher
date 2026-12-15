package com.nuvio.tv.core.launcher

import android.content.Context
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * First run, set up from the phone: the TV's first screen is the phone's QR code, and the phone carries on after the
 * TV's part is done. It offers Nuvio sign-in (the link the TV's sign-in screen would show as a QR code, opened right
 * on the phone; or Skip), then "You're all set" with optional extras: speed up the app now, check what this TV can
 * play, and test the internet speed. The page and server are [PhonePairingSession] / [LauncherSetupPage].
 */
internal object PhoneSetupHost {
    private var session: PhonePairingSession? = null
    /** The phone's page is open, so the phone carries on with sign-in and the TV waits ([PhoneSignInBridge]). */
    val active = MutableStateFlow(false)
    private var watchdog: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The first-run session, started once. Null where the on-device setup isn't available. */
    fun start(context: Context): PhonePairingSession? = synchronized(this) {
        session?.let { return it }
        val setup = LocalAdbSetupFactory.create(context) ?: return null
        val s = PhonePairingSession(context, setup, firstRun = true).also { it.startPhoneServer() }
        session = s
        active.value = true
        // The page can run tools on this TV, so it doesn't stay open on the network for good: it closes once nobody
        // has used it for a while after the TV's part is done.
        watchdog = scope.launch {
            while (true) {
                delay(60_000)
                if (s.idleForMs() > IDLE_CLOSE_MS) {
                    stop()
                    break
                }
            }
        }
        s
    }

    fun stop() = synchronized(this) {
        watchdog?.cancel()
        session?.stop()
        session = null
        active.value = false
    }

    private const val IDLE_CLOSE_MS = 15 * 60_000L
}

/**
 * Nuvio sign-in, from the phone. The TV's sign-in screen publishes its sign-in link here ([Hook], one line in
 * AuthQrSignInScreen) and takes the phone's Skip back from here.
 */
internal object PhoneSignInBridge {
    /** The link the sign-in QR code holds, while the sign-in screen is up. */
    val url = MutableStateFlow<String?>(null)
    val signedIn = MutableStateFlow(false)
    /** The sign-in screen is the first-run one, where Skip carries on to Home. */
    val skippable = MutableStateFlow(false)
    private val skips = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    fun skip(): Boolean = skippable.value && skips.tryEmit(Unit)

    /** Called by the sign-in screen with its link and state; [onSkip] is the screen's own "continue without". */
    @Composable
    fun Hook(link: String?, isSignedIn: Boolean, firstRun: Boolean, onSkip: () -> Unit) {
        val skip by rememberUpdatedState(onSkip)
        url.value = link
        signedIn.value = isSignedIn
        skippable.value = firstRun
        DisposableEffect(Unit) {
            onDispose {
                url.value = null
                skippable.value = false
            }
        }
        LaunchedEffect(Unit) { skips.collect { skip() } }
        // First run set up from the phone: the phone is where the sign-in is, so the TV says so instead of showing its
        // own QR code (still there underneath, for "Sign in on this TV instead" or Back).
        val phoneActive by PhoneSetupHost.active.collectAsState()
        var onTv by rememberSaveable { mutableStateOf(false) }
        if (firstRun && phoneActive && !onTv && !isSignedIn) {
            com.nuvio.tv.ui.screens.setup.PhoneSignInWaiting(onTvInstead = { onTv = true }, onSkip = { skip() })
        }
    }
}

/** Run by the setup right after Home and notifications ([SetupStep.CHECKS]): quick, so nobody has to ask for them. */
internal object PhoneSetupChecks {

    /**
     * What this TV plays (the TV check from Settings, instant) and the internet speed (about 10 seconds, saved for
     * Best quality's line-speed check). Short lines for the phone's "You're all set"; never throws.
     */
    suspend fun afterSetup(context: Context): String {
        val plays = runCatching {
            val f = com.nuvio.tv.core.setup.TvSetup.readFacts(context)
            val formats = buildList {
                if (f.hevc) add("HEVC")
                if (f.av1) add("AV1")
                if (f.dolbyVision) add("Dolby Vision")
                if (f.hdr10) add("HDR10")
                if (f.hdr10Plus) add("HDR10+")
                if (f.hlg) add("HLG")
            }
            "This TV plays " + (if (com.nuvio.tv.core.player.PlaybackDeviceSupport.decodes4k) "up to 4K" else "up to 1080p") +
                (if (formats.isNotEmpty()) ", with " + formats.joinToString(", ") else "") +
                ". Best quality picks streams this TV can play. Settings → Playback → Set up for this TV has the full check."
        }.getOrNull()
        val speed = withTimeoutOrNull(30_000) {
            runCatching { com.nuvio.tv.core.network.LineSpeedTest.measureDownloadMbps(context) }.getOrNull()
        }?.takeIf { it > 0.0 }?.let { mbps ->
            com.nuvio.tv.core.player.StreamThroughputStore.saveBaseline(mbps)
            "Your internet runs at about ${"%.0f".format(mbps)} Mbps, so Nuvio picks streams it can play smoothly."
        }
        return listOfNotNull(plays, speed).joinToString("\n")
    }
}

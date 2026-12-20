package com.nuvio.tv.core.launcher

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * First run, set up from the phone: the TV's first screen is the phone's QR code. The phone signs in to Nuvio first
 * ([PhoneSignInBridge]), then walks through the debugging switches while the TV runs the rest. The page and server are
 * [PhonePairingSession] / [LauncherSetupPage].
 */
internal object PhoneSetupHost {
    private var session: PhonePairingSession? = null
    private var watchdog: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** The first-run session, started once. Null where the on-device setup isn't available. */
    fun start(context: Context): PhonePairingSession? = synchronized(this) {
        session?.let { return it }
        val setup = LocalAdbSetupFactory.create(context) ?: return null
        val s = PhonePairingSession(context, setup).also { it.startPhoneServer() }
        session = s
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
    }

    private const val IDLE_CLOSE_MS = 15 * 60_000L
}

/**
 * Nuvio sign-in, from the phone. On first run the setup's QR code also signs in: the wizard starts Nuvio's QR login
 * itself (SetupSignIn) and publishes its link here, and the phone page opens with it before the debugging steps, so
 * the account syncs in the background while the rest of the setup runs.
 */
internal object PhoneSignInBridge {
    /** The link Nuvio's sign-in QR code holds, while the sign-in is still to do. */
    val url = MutableStateFlow<String?>(null)
    /** Sign-in is still to do: the phone page shows it first. */
    val pending = MutableStateFlow(false)
    private val skips = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** The phone chose Skip. */
    val skipRequests: SharedFlow<Unit> = skips

    fun skip(): Boolean = pending.value && skips.tryEmit(Unit)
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
            "Your internet runs at about ${"%.0f".format(mbps)} Mbps, so Notflix picks streams it can play smoothly."
        }
        return listOfNotNull(plays, speed).joinToString("\n")
    }
}

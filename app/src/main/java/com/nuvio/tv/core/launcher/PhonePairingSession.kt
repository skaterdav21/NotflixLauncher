package com.nuvio.tv.core.launcher

import android.content.ComponentName
import android.content.Context
import com.nuvio.tv.MainActivity
import com.nuvio.tv.R
import com.google.gson.Gson
import com.nuvio.tv.core.server.DeviceIpAddress
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Runs the on-device setup and lets a phone on the same network drive it, as a wizard (see [LauncherSetupPage]).
 * The phone path exists because the TV's "Pair device with pairing code" popup (and its code) goes away when the
 * user leaves Settings, so the code can't be typed into Nuvio on the TV. The page polls [statusBody], which also
 * reports the TV's debugging switches, so each step moves on by itself as the user flips it.
 */
internal class PhonePairingSession(
    context: Context,
    private val setup: LocalAdbSetup,
    /** First run (PhoneSetupHost): after setup the phone offers Nuvio sign-in, then the extras. */
    private val firstRun: Boolean = false
) {
    sealed interface State {
        data object Idle : State
        /** [step] is running; earlier steps are done. */
        data class Working(val step: SetupStep? = null) : State
        /** Wireless debugging needs this TV paired: the phone asks for the 6-digit code. */
        data object NeedsCode : State
        /** [tool]: the result of one of the page's extra tools, not of the setup. */
        data class Done(val message: String? = null, val tool: Boolean = false) : State
        data class Failed(val message: String, val tool: Boolean = false) : State
    }

    private val appContext = context.applicationContext
    @Volatile private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @Volatile private var workingSince = 0L
    private val gson = Gson()
    private val mutableState = MutableStateFlow<State>(State.Idle)
    private var server: Server? = null
    private val watcher = AdbServiceWatcher(appContext)

    val state: StateFlow<State> = mutableState.asStateFlow()

    @Volatile private var pageHtml: String = ""

    /** Address to open on the phone, or null if no network address or port is available. */
    @Volatile var phoneUrl: String? = null
        private set

    fun startPhoneServer() {
        if (server != null) return
        // A session that was stopped has a cancelled scope; without a new one nothing would ever run
        // and the state would stay "Working" for good.
        if (!scope.isActive) scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        mutableState.value = State.Idle
        val ip = DeviceIpAddress.get(appContext) ?: return
        val component = ComponentName(appContext, MainActivity::class.java).flattenToString()
        pageHtml = LauncherSetupPage.html(
            appName = appContext.getString(R.string.app_name),
            sections = LauncherSetupCommands.sections(
                component, ip,
                ComponentName(appContext, com.nuvio.tv.core.notification.LauncherNotificationListenerService::class.java).flattenToString()
            )
        )
        if (DebuggingStatus.usesWirelessDebugging(appContext)) watcher.start()
        for (port in START_PORT until START_PORT + MAX_ATTEMPTS) {
            val candidate = Server(port)
            if (runCatching { candidate.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false) }.isSuccess) {
                server = candidate
                phoneUrl = "http://$ip:$port"
                return
            }
        }
    }

    /**
     * Connects and runs the whole setup. With no code it tries an earlier pairing (or network debugging) first,
     * and asks for the code only if the TV needs one. False when a run is already going or the code is malformed.
     */
    fun submit(pairingCode: String?): Boolean {
        if (pairingCode != null && !CODE.matches(pairingCode)) return false
        if (!begin()) return false
        scope.launch {
            val result = guarded {
                setup.setUp(watcher.pairingPort, pairingCode, null) { step -> mutableState.value = State.Working(step) }
            }
            // After Home and notifications: what the TV plays and the line speed, about 10 seconds, never failing the setup.
            val checks = if (result.isSuccess) {
                mutableState.value = State.Working(SetupStep.CHECKS)
                PhoneSetupChecks.afterSetup(appContext)
            } else ""
            mutableState.value = result.fold(
                onSuccess = { State.Done(listOf(completionMessage(), checks).filter { it.isNotEmpty() }.joinToString("\n\n")) },
                onFailure = { if (it is PairingCodeNeededException) State.NeedsCode else State.Failed(friendlyError(it)) }
            )
        }
        return true
    }

    /** Runs one of the page's extra tools on this TV. False when something is already running. */
    fun runAction(action: DeviceAction): Boolean {
        if (!begin()) return false
        scope.launch {
            val result = guarded { setup.run(action, null) }
            mutableState.value = result.fold(
                onSuccess = { State.Done(it, tool = true) },
                onFailure = { State.Failed(friendlyError(it), tool = true) }
            )
        }
        return true
    }

    /** Only what still needs the person: everything else just worked. */
    private fun completionMessage(): String {
        val works = LauncherSetup.homeWorks(appContext) ||
            (LauncherSetup.homeAppSet(appContext) && LauncherAccessibilityService.isServiceEnabled(appContext))
        val notifications = com.nuvio.tv.core.notification.LauncherNotificationListenerService.isAccessGranted(appContext)
        val left = buildList {
            if (!works) add("Home still opens the TV's own launcher. Try \"Turn on Home button override\" under More options.")
            if (!notifications) add("Notifications didn't switch on. Try again under More options.")
        }
        return if (left.isEmpty()) "Press Home on your remote to try it." else left.joinToString(" ")
    }

    @Volatile private var lastRequestMs = System.currentTimeMillis()
    /** How long since the phone last asked anything (its page asks every second while open). */
    fun idleForMs(): Long = System.currentTimeMillis() - lastRequestMs

    /** Marks the session busy. A run that has been "working" for over two minutes is treated as lost. */
    private fun begin(): Boolean = synchronized(this) {
        val now = System.currentTimeMillis()
        if (mutableState.value is State.Working && now - workingSince < STALE_MS) return false
        workingSince = now
        mutableState.value = State.Working()
        true
    }

    /** Never leaves the session stuck: a hung connection becomes a failure after a timeout. */
    private suspend fun <T> guarded(block: suspend () -> Result<T>): Result<T> =
        try {
            withTimeout(RUN_TIMEOUT_MS) { block() }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            Result.failure(IllegalStateException("The TV didn't answer in time. Check that debugging is still on, then try again.", e))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }

    /**
     * The TV's dialog went away. The phone may still be mid-setup or about to read the result, so the server keeps
     * answering until the run finishes, then a few seconds more: closing at once used to cancel the last steps and
     * leave the phone on "working" while the TV already said "You're all set".
     */
    fun stop() {
        if (stopping) return
        stopping = true
        shutdownScope.launch {
            val started = System.currentTimeMillis()
            while (mutableState.value is State.Working && System.currentTimeMillis() - started < RUN_TIMEOUT_MS) delay(250)
            delay(RESULT_GRACE_MS)
            runCatching { server?.stop() }
            server = null
            phoneUrl = null
            watcher.stop()
            scope.cancel()
        }
    }

    @Volatile private var stopping = false
    /** Outlives the dialog, for the delayed shutdown above. */
    private val shutdownScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Everything the phone wizard shows, read fresh on each poll. Network checks run on NanoHTTPD's own thread. */
    private fun statusBody(): Map<String, Any?> {
        val wireless = DebuggingStatus.usesWirelessDebugging(appContext)
        val debuggingOn = if (wireless) {
            DebuggingStatus.wirelessDebuggingOn(appContext) || watcher.wirelessDebuggingSeen || DebuggingStatus.networkDebuggingOpen()
        } else {
            DebuggingStatus.networkDebuggingOpen()
        }
        val base = mapOf(
            "devOptions" to (DebuggingStatus.developerOptionsOn(appContext) || debuggingOn),
            "debugging" to debuggingOn,
            "wireless" to wireless,
            "pairingOpen" to (watcher.pairingPort != null),
            "setUpBefore" to LauncherSelfSetup.wasSetUpFromPhone(appContext),
            "devPath" to DebuggingStatus.developerOptionsPath(appContext),
            "debugName" to DebuggingStatus.debuggingName(appContext),
            "debugPath" to DebuggingStatus.debuggingPath(appContext),
            "stockTools" to (DebuggingStatus.family(appContext).let { it == TvFamily.GOOGLE_TV || it == TvFamily.SHIELD }),
            "firstRun" to firstRun,
            "signInUrl" to PhoneSignInBridge.url.value,
            "signedIn" to PhoneSignInBridge.signedIn.value
        )
        val state = when (val s = mutableState.value) {
            State.Idle -> mapOf("state" to "idle")
            is State.Working -> mapOf("state" to "working", "step" to s.step?.id)
            State.NeedsCode -> mapOf("state" to "needs_code")
            is State.Done -> mapOf("state" to "done", "message" to (s.message ?: "Done."), "tool" to s.tool)
            is State.Failed -> mapOf("state" to "failed", "message" to s.message, "tool" to s.tool)
        }
        return base + state
    }

    private inner class Server(port: Int) : NanoHTTPD(port) {
        override fun serve(session: IHTTPSession): Response {
            lastRequestMs = System.currentTimeMillis()
            return route(session)
        }

        private fun route(session: IHTTPSession): Response = when {
            session.method == Method.GET && session.uri == "/" ->
                newFixedLengthResponse(Response.Status.OK, "text/html", pageHtml)
            session.method == Method.GET && session.uri == "/api/status" -> json(Response.Status.OK, statusBody())
            session.method == Method.POST && session.uri == "/api/setup" -> handleSetup(session)
            session.method == Method.POST && session.uri == "/api/run" -> handleRun(session)
            session.method == Method.POST && session.uri == "/api/skip-signin" ->
                json(Response.Status.OK, mapOf("ok" to PhoneSignInBridge.skip()))
            else -> newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "Not found")
        }

        private fun handleSetup(session: IHTTPSession): Response {
            runCatching { session.parseBody(HashMap()) }
            val code = session.parms["code"]?.trim()?.ifEmpty { null }
            if (code != null && !CODE.matches(code)) {
                return json(Response.Status.BAD_REQUEST, mapOf("state" to "failed", "message" to "Enter the 6-digit code."))
            }
            return if (submit(code)) json(Response.Status.OK, statusBody())
            else json(Response.Status.CONFLICT, mapOf("state" to "failed", "message" to "Setup is already running."))
        }

        private fun handleRun(session: IHTTPSession): Response {
            runCatching { session.parseBody(HashMap()) }
            val id = session.parms["action"]?.trim()
            val action = DeviceAction.fromId(id)
                ?: return json(Response.Status.BAD_REQUEST, mapOf("state" to "failed", "message" to "Unknown action."))
            return if (runAction(action)) json(Response.Status.OK, statusBody())
            else json(Response.Status.CONFLICT, mapOf("state" to "failed", "message" to "Something is already running. Wait a moment."))
        }

        private fun json(status: Response.Status, body: Map<String, Any?>): Response =
            newFixedLengthResponse(status, "application/json", gson.toJson(body))
    }

    private companion object {
        const val START_PORT = 8091
        const val MAX_ATTEMPTS = 10
        /** Long enough for network debugging's "Allow debugging?" prompt to be answered on the remote. */
        const val RUN_TIMEOUT_MS = 120_000L
        const val STALE_MS = 150_000L
        /** How long the phone can still read the result after the TV's dialog has closed. */
        const val RESULT_GRACE_MS = 8_000L
        val CODE = Regex("\\d{6}")
    }
}

/** Turns a raw network or ADB error into something a person on a phone can act on. */
private fun friendlyError(t: Throwable): String {
    val raw = t.message ?: t.javaClass.simpleName
    val low = raw.lowercase()
    return when {
        "econnrefused" in low || "connection refused" in low || "failed to connect" in low ->
            "Couldn't connect to the TV. Check that debugging is still on, then try again."
        "timeout" in low || "timed out" in low ->
            "The TV didn't answer in time. If it asked \"Allow debugging?\", choose Allow, then try again."
        "unreachable" in low || "no route" in low ->
            "The TV couldn't be reached. Check that your phone is on the same Wi-Fi."
        else -> raw
    }
}

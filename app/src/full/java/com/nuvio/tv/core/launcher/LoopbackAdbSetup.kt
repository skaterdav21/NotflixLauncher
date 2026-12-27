package com.nuvio.tv.core.launcher

import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import com.nuvio.tv.MainActivity
import com.nuvio.tv.R
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbPairingRequiredException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import org.bouncycastle.asn1.ASN1EncodableVector
import org.bouncycastle.asn1.ASN1Encoding
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DERBitString
import org.bouncycastle.asn1.DERNull
import org.bouncycastle.asn1.DERSequence
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.asn1.x509.Time
import org.bouncycastle.asn1.x509.V3TBSCertificateGenerator
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.TimeUnit

/**
 * Connects to this TV's own debugging service over 127.0.0.1 and applies the grants the README otherwise asks the
 * user to run from a computer. Two ways in: network debugging (port 5555; Shield, Fire TV, older TVs: the TV asks
 * "Allow debugging?" the first time) or Wireless debugging (Android 11+, paired once with a 6-digit code).
 */
internal class LoopbackAdbSetup(private val context: Context) : LocalAdbSetup {

    override suspend fun setUp(
        pairingPort: Int?,
        pairingCode: String?,
        connectPort: Int?,
        onStep: (SetupStep) -> Unit
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                KeyStoreAdbConnectionManager(context).use {
                    it.setApi(Build.VERSION.SDK_INT)
                    it.setTimeout(15, TimeUnit.SECONDS)
                    if (!pairingCode.isNullOrBlank()) {
                        onStep(SetupStep.CONNECT)
                        // The pairing popup announces its port on the network: no need to ask for it.
                        val port = pairingPort ?: findPairingPort()
                            ?: throw IllegalStateException("Open \"Pair device with pairing code\" on the TV, then enter the code it shows.")
                        check(it.pair(port, pairingCode.trim())) { "Pairing was rejected. Check the code and try again." }
                    }
                    try {
                        check(connect(it, connectPort, onStep)) { "Could not connect to the TV's debugging." }
                        applyGrants(it, onStep)
                    } finally {
                        releaseTunnel()
                    }
                }
                LauncherSelfSetup.markSetUpFromPhone(context)
                // The speed-up compile takes every core for a minute or so: it waits for the TV's next standby,
                // as it does after an update, instead of holding up the end of setup.
                LauncherIdleCompile.request(context)
            }.onFailure { Log.w(TAG, "Loopback ADB setup failed", it) }
        }

    override suspend fun run(action: DeviceAction, connectPort: Int?): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                KeyStoreAdbConnectionManager(context).use { manager ->
                    manager.setApi(Build.VERSION.SDK_INT)
                    manager.setTimeout(15, TimeUnit.SECONDS)
                    try {
                        val connected = try {
                            connect(manager, connectPort, onStep = {})
                        } catch (e: PairingCodeNeededException) {
                            throw IllegalStateException("This TV isn't set up yet. Run the setup first.", e)
                        }
                        check(connected) { "Could not reach the TV's debugging. Is it still switched on?" }
                        perform(manager, action)
                    } finally {
                        releaseTunnel()
                    }
                }
            }.onFailure { Log.w(TAG, "Loopback ADB action $action failed", it) }
        }

    /**
     * Network debugging first: when its port answers, that is the way in (the first time, the TV asks "Allow
     * debugging?" and the connection waits for the remote). Otherwise Wireless debugging, found on the network.
     */
    private fun connect(manager: AbsAdbConnectionManager, connectPort: Int?, onStep: (SetupStep) -> Unit): Boolean = try {
        when {
            connectPort != null -> manager.connect(connectPort)
            DebuggingStatus.networkDebuggingOpen() -> {
                onStep(SetupStep.ALLOW_ON_TV)
                manager.setTimeout(ALLOW_TIMEOUT_S, TimeUnit.SECONDS)
                val started = android.os.SystemClock.elapsedRealtime()
                val direct = runCatching { manager.connect(DebuggingStatus.NETWORK_DEBUGGING_PORT) }
                // Fire OS 7.6.6.9+ and 8.1.0.3+ drop a connection from the TV itself at once (a refused prompt or
                // no answer takes far longer): go round that through the setup tunnel.
                val refusedAtOnce = android.os.SystemClock.elapsedRealtime() - started < SELF_REFUSED_MS
                val connected = if (direct.getOrNull() != true && refusedAtOnce && DebuggingStatus.family(context) == TvFamily.FIRE_TV) {
                    runCatching { manager.disconnect() }
                    connectThroughTunnel(manager, onStep)
                } else {
                    direct.getOrThrow()
                }
                manager.setTimeout(15, TimeUnit.SECONDS)
                connected
            }
            else -> {
                onStep(SetupStep.CONNECT)
                manager.autoConnect(context, 15_000)
            }
        }
    } catch (e: AdbPairingRequiredException) {
        throw PairingCodeNeededException()
    }

    /**
     * Fire TV: asks once for Android's "Connection request" (Down, then OK on the remote), then connects through
     * [AdbTunnelVpnService]; the TV then asks "Allow debugging?" as usual. The tunnel closes when the run ends.
     */
    private fun connectThroughTunnel(manager: AbsAdbConnectionManager, onStep: (SetupStep) -> Unit): Boolean {
        if (!usingTunnel) { usingTunnel = true; AdbTunnelVpnService.acquire() }
        check(!AdbTunnelVpnService.otherVpnUp()) { "Turn off the VPN on this TV for a moment, then try again: Fire TV setup needs to open its own local connection." }
        if (!AdbTunnelVpnService.startIfAllowed(context)) {
            onStep(SetupStep.TUNNEL)
            AdbTunnelConsentActivity.declined = false
            context.startActivity(
                android.content.Intent(context, AdbTunnelConsentActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        val until = android.os.SystemClock.elapsedRealtime() + ALLOW_TIMEOUT_S * 1000
        while (!AdbTunnelVpnService.active) {
            check(!AdbTunnelConsentActivity.declined) { "The connection request on the TV was declined. Try again and choose OK." }
            check(android.os.SystemClock.elapsedRealtime() < until) { "The TV's connection request wasn't answered. Try again: press Down, then OK." }
            Thread.sleep(250)
        }
        onStep(SetupStep.ALLOW_ON_TV)
        return manager.connect(AdbTunnelVpnService.VIRT_ADBD, DebuggingStatus.NETWORK_DEBUGGING_PORT)
    }

    /** This run holds the tunnel (one run at a time per instance: PhonePairingSession.begin). */
    @Volatile private var usingTunnel = false

    private fun releaseTunnel() {
        if (usingTunnel) { usingTunnel = false; AdbTunnelVpnService.release(context) }
    }

    private fun findPairingPort(): Int? {
        val watcher = AdbServiceWatcher(context)
        watcher.start()
        return try {
            kotlinx.coroutines.runBlocking { watcher.awaitPairingPort(8_000) }
        } finally {
            watcher.stop()
        }
    }

    /**
     * Makes this the Home app first. Where Android then sends Home here by itself, the Home button override is
     * left off (it would only cost frame time, see [HomeOverridePolicy]); where the TV still opens its own
     * launcher (Google TV), the override is turned on. Either way the app gets the permission to turn the override
     * on by itself later, if it is ever needed.
     */
    private fun applyGrants(manager: AbsAdbConnectionManager, onStep: (SetupStep) -> Unit) {
        onStep(SetupStep.HOME)
        makeHome(manager)
        val nativeHome = (0 until 8).any { attempt ->
            if (attempt > 0) Thread.sleep(500)
            LauncherSetup.isDefaultHome(context)
        }
        if (nativeHome && HomeOverridePolicy.buttonsNeedService() != true) {
            grantSecureSettings(manager)
            LauncherSetup.observeNativeHome(context, true)
            disableOverride(manager)
            LauncherSelfSetup.finish(context)
        } else {
            enableOverride(manager)
        }
        if (DebuggingStatus.family(context) == TvFamily.FIRE_TV) {
            DeviceCommands.fireAlarmNow.forEach { runCatching { shell(manager, it) } }
        }
        onStep(SetupStep.NOTIFICATIONS)
        allowNotifications(manager)
        // Not a step anyone needs to watch: keeps recordings, guide updates and sync on time while the TV is idle.
        keepRunning(manager)
    }

    private fun perform(manager: AbsAdbConnectionManager, action: DeviceAction): String = when (action) {
        DeviceAction.MAKE_HOME -> {
            makeHome(manager)
            // The Home setting can take a moment to show up, so look again before saying it didn't take.
            val held = (0 until 8).any { attempt ->
                if (attempt > 0) Thread.sleep(500)
                LauncherSetup.homeAppSet(context)
            }
            when {
                !held -> "The command ran, but Android did not make this launcher the Home app. Try \"Turn on Home button override\"."
                LauncherSetup.isDefaultHome(context) -> "Done. This launcher is the Home app and the Home button opens it."
                LauncherSetup.homeWorks(context) -> "Done. This launcher holds the Home role, and the Home button override takes over from the TV's own launcher."
                else -> "This launcher now holds the Home role, but this TV still opens its own launcher first (Google TV does that). Press \"Turn on Home button override\" so the Home button opens this launcher."
            }
        }
        DeviceAction.ENABLE_NOTIFICATIONS -> {
            allowNotifications(manager)
            if (com.nuvio.tv.core.notification.LauncherNotificationListenerService.isAccessGranted(context)) "Notifications are on."
            else "The command ran, but Android didn't turn notifications on. Open Settings → Apps → Special access → Notification access and switch this launcher on."
        }
        DeviceAction.KEEP_RUNNING -> {
            keepRunning(manager)
            val exempt = runCatching { shell(manager, DeviceCommands.listDozeWhitelist) }.getOrDefault("").contains(context.packageName)
            if (exempt) "Done. Android will keep this app running in the background, so recordings, updates and sync run on time. If the TV restarts and recordings stop firing, run this again."
            else "The commands ran, but this TV didn't confirm the Doze exemption. Some TVs ignore parts of this; the rest still applies."
        }
        DeviceAction.OPTIMIZE_SPEED -> {
            // A compile takes over a minute on a slow TV (TCL G08, #111): 20 s called it failed and it ran again at every standby.
            val result = shell(manager, DeviceCommands.optimizeSpeed(context.packageName), COMPILE_TIMEOUT_S)
            if (result.contains("Success", ignoreCase = true)) "Done. The app is compiled for speed, so it should start faster. An app update undoes it; this app repeats it after an update on a TV it has been set up on."
            else "The TV did not accept the compile command (${result.trim().take(120).ifEmpty { "no answer" }}). Nothing was changed."
        }
        DeviceAction.ENABLE_OVERRIDE -> {
            enableOverride(manager)
            "Home button override is on. It stays on after a restart."
        }
        DeviceAction.CHECK_HOME -> {
            val holder = DeviceCommands.roleHolder(runCatching { shell(manager, DeviceCommands.roleHolders) }.getOrDefault(""))
            val resolved = DeviceCommands.resolvedHomePackage(shell(manager, DeviceCommands.resolveHome))
            val override = LauncherAccessibilityService.isServiceEnabled(context) && LauncherAccessibilityService.isOperational.value
            val me = context.packageName
            when {
                holder == me && resolved == me -> "This launcher is the Home app: the system opens it when you press Home."
                holder == me && override -> "This launcher holds the Home role and the Home button override is on, so Home opens this launcher (the TV starts its own launcher first, and this launcher takes over from it)."
                holder == me -> "This launcher holds the Home role, but the TV still opens ${resolved ?: "its own launcher"} first. Turn on the Home button override."
                override -> "The Home button override is on, so Home opens this launcher. The Home role belongs to ${holder ?: "another launcher"}."
                else -> "The Home button opens ${resolved ?: holder ?: "another launcher"}, not this launcher."
            }
        }
        DeviceAction.DISABLE_STOCK -> turnStockOff(manager) { it.turnOff(remove = false) }
        DeviceAction.UNINSTALL_STOCK -> turnStockOff(manager) { it.turnOff(remove = true) }
        DeviceAction.FIX_HOME -> {
            val message = turnStockOff(manager) { it.finishTurningOff() }
            // Couldn't be finished: the way out was turning the TV's launcher back on.
            if (LauncherSetup.isDefaultHome(context)) message else message + "\n\n" + context.getString(R.string.launcher_tool_stock_on)
        }
        DeviceAction.ENABLE_STOCK -> {
            turnStockOn(manager)
            // The TV's launcher outranks this app again: the override keeps Home here.
            if (AccessibilityWatchdog.isOptedIn(context)) enableOverride(manager)
            context.getString(R.string.launcher_tool_stock_on)
        }
        DeviceAction.RESTORE_ORIGINAL -> {
            // On first: a launcher that is off can't be gone back to.
            turnStockOn(manager)
            val other = DeviceCommands.otherHomeComponent(shell(manager, DeviceCommands.listHomes), context.packageName)
            if (other == null) {
                context.getString(R.string.launcher_tool_no_other_launcher)
            } else {
                // The user's own choice: stop taking Home over, now and after the next update.
                AccessibilityWatchdog.setOptIn(context, false)
                disableOverride(manager)
                HomeKeeper.forget(context)
                shell(manager, DeviceCommands.setHome(other))
                if (DebuggingStatus.family(context) == TvFamily.FIRE_TV) {
                    DeviceCommands.fireAlarmDefault.forEach { runCatching { shell(manager, it) } }
                }
                "The Home button now opens $other."
            }
        }
    }

    private fun stockSwitch(manager: AbsAdbConnectionManager) = StockLauncherSwitch(
        ownPackage = context.packageName,
        ownHome = ComponentName(context, MainActivity::class.java).flattenToShortString(),
        onWifi = {
            val network = context.getSystemService(ConnectivityManager::class.java)
            network?.getNetworkCapabilities(network.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != false
        },
        shell = { shell(manager, it) }
    )

    /** The override goes on first: some TVs turn their launcher back on at a restart, and then it takes Home over. */
    private fun turnStockOff(manager: AbsAdbConnectionManager, turnOff: (StockLauncherSwitch) -> StockLauncherSwitch.Outcome): String {
        enableOverride(manager)
        val outcome = turnOff(stockSwitch(manager))
        if (outcome == StockLauncherSwitch.Outcome.OFF) LauncherSetup.setStockTurnedOff(context, true)
        return context.getString(
            when (outcome) {
                StockLauncherSwitch.Outcome.OFF -> R.string.launcher_tool_stock_off
                StockLauncherSwitch.Outcome.WIFI_BELONGS_TO_SETUP -> R.string.launcher_tool_stock_wifi
                StockLauncherSwitch.Outcome.WIFI_UNKNOWN -> R.string.launcher_tool_stock_wifi_unknown
                StockLauncherSwitch.Outcome.HOME_NOT_OURS -> R.string.launcher_tool_stock_undone
            }
        )
    }

    private fun turnStockOn(manager: AbsAdbConnectionManager) {
        stockSwitch(manager).turnOn()
        LauncherSetup.setStockTurnedOff(context, false)
    }

    /** Lets recordings, updates and sync run on time with the TV idle: see [DeviceCommands.keepRunning]. Best effort. */
    private fun keepRunning(manager: AbsAdbConnectionManager) {
        DeviceCommands.keepRunning(context.packageName).forEach { runCatching { shell(manager, it) } }
    }

    /** Notification access normally needs a trip through Settings; the shell can grant it directly. */
    private fun allowNotifications(manager: AbsAdbConnectionManager) {
        val listener = ComponentName(context, com.nuvio.tv.core.notification.LauncherNotificationListenerService::class.java).flattenToString()
        runCatching { shell(manager, DeviceCommands.allowNotificationListener(listener)) }
    }

    private fun makeHome(manager: AbsAdbConnectionManager) {
        val home = ComponentName(context, MainActivity::class.java).flattenToShortString()
        runCatching { shell(manager, DeviceCommands.setHome(home)) }
    }

    /** Lets the app enable its own accessibility service later, and keep it enabled. */
    private fun grantSecureSettings(manager: AbsAdbConnectionManager) {
        // Judge success by the resulting permission, not by command output (this prints nothing).
        runCatching { shell(manager, "pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS") }
        check(AccessibilityWatchdog.canWriteSecureSettings(context)) {
            "Android did not grant the permission. Debugging may be restricted on this TV."
        }
    }

    /** Takes this app's accessibility service off the enabled list, other services kept. */
    private fun disableOverride(manager: AbsAdbConnectionManager) {
        val target = ComponentName(context, LauncherAccessibilityService::class.java)
        val current = runCatching { shell(manager, "settings get secure enabled_accessibility_services") }.getOrNull()
        if (!LauncherAccessibilityService.containsEnabledComponent(current?.trim(), target)) return
        val rest = DeviceCommands.withoutAccessibilityService(current, target.flattenToString(), target.flattenToShortString())
        runCatching {
            if (rest == null) shell(manager, "settings delete secure enabled_accessibility_services")
            else shell(manager, "settings put secure enabled_accessibility_services $rest")
        }
    }

    /** Lets the app enable its own accessibility service, keeps it enabled, and turns it on now. */
    private fun enableOverride(manager: AbsAdbConnectionManager) {
        val pkg = context.packageName
        grantSecureSettings(manager)
        // Best effort: unknown on older firmware, and not every TV restricts accessibility.
        runCatching { shell(manager, "appops set $pkg ACCESS_RESTRICTED_SETTINGS allow") }
        // The app holds WRITE_SECURE_SETTINGS now, so it turns its own service on directly. This used to go through
        // two more shell commands, and one that never answered (seen on a Chromecast) left the phone's setup page
        // on "Taking over the Home button" with the service already running.
        AccessibilityWatchdog.setOptIn(context, true)
        val service = ComponentName(context, LauncherAccessibilityService::class.java).flattenToString()
        if (!LauncherAccessibilityService.isServiceEnabled(context)) {
            val current = runCatching { shell(manager, "settings get secure enabled_accessibility_services") }.getOrNull()
            runCatching { shell(manager, "settings put secure enabled_accessibility_services ${DeviceCommands.withAccessibilityService(current, service)}") }
            runCatching { shell(manager, "settings put secure accessibility_enabled 1") }
        }
        LauncherSetup.allowAccessibilityFallback(context)
        LauncherSelfSetup.finish(context)
    }

    /** Runs a shell command and returns its output, which is often empty. */
    private fun shell(manager: AbsAdbConnectionManager, command: String, timeoutS: Long = SHELL_TIMEOUT_S): String {
        // A command the TV never answers must not hold setup forever: give up on it and let the next step run.
        val result = java.util.concurrent.CompletableFuture.supplyAsync({ runShell(manager, command) }, shellExecutor)
        return try {
            result.get(timeoutS, TimeUnit.SECONDS)
        } catch (e: java.util.concurrent.TimeoutException) {
            result.cancel(true)
            Log.w(TAG, "adb shell $command: no answer in ${timeoutS}s, moving on")
            throw IOException("No answer to: $command", e)
        } catch (e: java.util.concurrent.ExecutionException) {
            throw e.cause ?: e
        }
    }

    private fun runShell(manager: AbsAdbConnectionManager, command: String): String =
        manager.openStream("shell:$command").use { stream ->
            val input = stream.openInputStream()
            val output = StringBuilder()
            val buffer = ByteArray(1024)
            try {
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.append(String(buffer, 0, count))
                }
            } catch (_: IOException) {
                // libadb-android throws instead of returning -1 when the daemon closes the stream
                // once the command has finished, which is the normal end of every command.
            }
            output.toString()
        }.also { Log.d(TAG, "adb shell $command -> ${it.trim()}") }

    private companion object {
        const val TAG = "LoopbackAdbSetup"
        /** How long network debugging's "Allow debugging?" prompt is given to be answered on the remote. */
        const val ALLOW_TIMEOUT_S = 90L
        const val SHELL_TIMEOUT_S = 20L
        /** The speed-up compile: well over a minute on a slow 32-bit TV. */
        const val COMPILE_TIMEOUT_S = 5 * 60L
        /** Fire OS refuses the TV's own connection within a moment; a real "Allow?" prompt takes longer. */
        const val SELF_REFUSED_MS = 5_000L
        val shellExecutor: java.util.concurrent.Executor = java.util.concurrent.Executors.newCachedThreadPool()
        /** Outlives the setup dialog, so the compile finishes after it closes. */
        val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

/** Persists one RSA identity so the TV recognises this app on later connections. */
private class KeyStoreAdbConnectionManager(context: Context) : AbsAdbConnectionManager() {
    private val privateKey: PrivateKey
    private val certificate: Certificate

    init {
        val dir = context.noBackupFilesDir
        val keyFile = File(dir, "adb_key.pk8")
        val certFile = File(dir, "adb_cert.der")
        val loaded = runCatching {
            val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
            val cert = certFile.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
            key to cert
        }.getOrNull()
        val (key, cert) = loaded ?: generate().also { (newKey, newCert) ->
            keyFile.writeBytes(newKey.encoded)
            certFile.writeBytes(newCert.encoded)
        }
        privateKey = key
        certificate = cert
    }

    override fun getPrivateKey(): PrivateKey = privateKey
    override fun getCertificate(): Certificate = certificate
    override fun getDeviceName(): String = "Nuvio Launcher"

    private fun generate(): Pair<PrivateKey, Certificate> {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048, SecureRandom()) }.generateKeyPair()
        // Android's built-in "BC" provider has no SHA256withRSA, so build the certificate structure
        // with BouncyCastle's ASN.1 classes and sign it with the platform's default provider.
        val name = X500Name("CN=Nuvio TV")
        val now = System.currentTimeMillis()
        val signatureAlgorithm = AlgorithmIdentifier(PKCSObjectIdentifiers.sha256WithRSAEncryption, DERNull.INSTANCE)
        val tbs = V3TBSCertificateGenerator().apply {
            setSerialNumber(ASN1Integer(BigInteger.valueOf(now)))
            setIssuer(name)
            setSubject(name)
            setStartDate(Time(Date(now - TimeUnit.DAYS.toMillis(1))))
            setEndDate(Time(Date(now + TimeUnit.DAYS.toMillis(365L * 25))))
            setSubjectPublicKeyInfo(SubjectPublicKeyInfo.getInstance(pair.public.encoded))
            setSignature(signatureAlgorithm)
        }.generateTBSCertificate()
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(pair.private)
            update(tbs.getEncoded(ASN1Encoding.DER))
            sign()
        }
        val parts = ASN1EncodableVector().apply {
            add(tbs)
            add(signatureAlgorithm)
            add(DERBitString(signature))
        }
        val der = DERSequence(parts).getEncoded(ASN1Encoding.DER)
        val certificate = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der))
        return pair.private to certificate
    }
}

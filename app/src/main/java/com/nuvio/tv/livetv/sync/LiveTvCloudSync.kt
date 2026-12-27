package com.nuvio.tv.livetv.sync

import com.nuvio.tv.settings.sharing.AccountSwitches
import com.nuvio.tv.settings.sharing.SharingPolicy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import android.content.Context
import android.os.SystemClock
import androidx.annotation.StringRes
import com.nuvio.tv.R
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.livetv.data.LiveTvPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** What the settings screen and the first-time question show for Setup Sync. */
data class CloudSyncState(
    /** This build has somewhere to keep the setup. */
    val available: Boolean = false,
    /** An account is connected on this device. */
    val signedIn: Boolean = false,
    val email: String? = null,
    val enabled: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
    val lastSyncMs: Long = 0L,
    /** The account signed in here has been looked at once: synced, asked about, or couldn't be reached. */
    val checked: Boolean = false,
    /** A question waiting for the person (shown by [CloudSyncHost]). */
    val prompt: CloudPrompt? = null
)

enum class CloudPrompt {
    /** Nothing saved for this account yet, and this TV has a Live TV setup. */
    BackUp,
    /** This account already has a saved setup, and this TV has a different one. */
    Choose,
    /** Synced before our server did, and carried over by itself: says so once, and offers the recovery code. */
    Moved,
    /** Synced before our server did, but another device was first: this one has to be let in. */
    LetIn
}

enum class CloudChoice { UseSaved, Combine, Later }

/**
 * Setup Sync: keeps the Nuvio setup the same on every device connected to the same account.
 *
 * The one saved copy is on our own server, locked so that only the person's devices can open it ([SetupVault]). A
 * build without that server keeps it as a file in their own Google Drive ([LiveTvDriveSync]).
 *
 * Two copies are combined setting by setting against what both sides agreed on last time, playlists and guides
 * source by source ([LiveTvDriveSync.merge]). A TV never overwrites a copy it hasn't seen: a save made from an
 * out-of-date copy is refused, and the next round combines.
 *
 * When it asks, by situation:
 *  - connected on a TV with no setup, and a saved copy exists: restored, no question;
 *  - an account with no saved copy and a TV with a setup: asks once whether to back it up;
 *  - an account with a saved copy and a TV with a different setup: asks once what to do;
 *  - after that: syncs by itself (when Live TV settings change, every 15 minutes, and at start).
 */
@Singleton
class LiveTvCloudSync @Inject constructor(
    @ApplicationContext private val context: Context,
    private val prefs: LiveTvPreferences,
    private val drive: LiveTvDriveSync,
    vault: SetupVault? = null
) {
    /** Our own server, when this build has one; Google Drive otherwise. */
    val vault: SetupVault? = vault?.takeIf { it.state.value.available }
    private val place: SetupStore = this.vault ?: drive

    private fun text(@StringRes id: Int, vararg args: Any): String = context.withAppLocale().getString(id, *args)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = context.applicationContext.getSharedPreferences("livetv_cloud_sync", Context.MODE_PRIVATE)
    private val parts = SyncParts(store)
    private val mutex = Mutex()
    private val available: Boolean = place.state.value.available

    private val _state = MutableStateFlow(
        CloudSyncState(available = available, lastSyncMs = store.getLong(KEY_LAST_SYNC, 0L))
    )
    val state: StateFlow<CloudSyncState> = _state.asStateFlow()

    @Volatile private var started = false
    @Volatile private var userId: String? = null
    /** Signed out at some point since Nuvio started: the next sign-in is happening now, not at start-up. */
    @Volatile private var signedInSinceStart = false
    /** When this device last finished a round, on the clock that also runs in standby. */
    @Volatile private var lastCheckMs: Long? = null
    /** True while a saved setup is being written here, so it isn't saved straight back. */
    @Volatile private var applying = false

    // ------------------------------------------------------------------ start

    /**
     * Starts watching the connection. Called once when the app opens, or by the first-run setup, which can't wait
     * for Home to be drawn ([duringSetup]).
     */
    @Synchronized
    fun start(duringSetup: Boolean = false) {
        if (started || !available) return
        started = true
        if (duringSetup) signedInSinceStart = true
        scope.launch { SharingPolicy.state.collect { _enabledParts.value = parts.enabled() } }
        // Connecting is saying yes, whatever was answered on this device before.
        place.onNewSignIn = { signedInSinceStart = true; store.edit().putBoolean(KEY_DECLINED + it.id, false).apply() }
        // A connection made just now, or one from before the app opened: both arrive here.
        scope.launch { place.account.collect { onAccount(it) } }
        if (vault != null && place.account.value == null) scope.launch { carryOver(vault) }
        // Portable setup or native VPN backup changed. Per-TV history/status never gets here.
        scope.launch {
            prefs.changes.drop(1).debounce(8_000).collect {
                if (!applying && isOn()) syncIfChanged()
            }
        }
        scope.launch {
            while (isActive) {
                delay(15 * 60_000L)
                com.nuvio.tv.core.launcher.LauncherInFront.await()
                com.nuvio.tv.livetv.data.BackgroundWork.awaitLiveHold()
                if (isOn()) syncNow()
            }
        }
        // Back in the app, or the TV was woken: another device may have saved something meanwhile. The few seconds
        // let the internet connection come back first.
        scope.launch {
            com.nuvio.tv.core.launcher.LauncherInFront.onScreen.drop(1).debounce(5_000).collect { if (it) checkOnReturn() }
        }
    }

    /** One quiet check for other devices' changes, unless there was one in the last two minutes; tried once more if it fails. */
    internal suspend fun checkOnReturn(retryAfterMs: Long = 20_000) {
        com.nuvio.tv.livetv.data.BackgroundWork.awaitLiveHold()
        repeat(2) { attempt ->
            if (attempt > 0) delay(retryAfterMs)
            mutex.withLock {
                val uid = userId ?: return
                if (!isAccount(uid) || !isEnabled(uid)) return
                val last = lastCheckMs
                if (last != null && SystemClock.elapsedRealtime() - last < RETURN_CHECK_GAP_MS) return
                reconcileAndReport(uid)
            }
        }
    }

    // ------------------------------------------------------------------ people who synced before our server did

    /** The Nuvio accounts whose Setup Sync was on when it still used the server of another app. */
    private fun syncedBefore(): List<String> = store.all.filter { (key, value) -> key.startsWith(KEY_ENABLED) && value == true }
        .map { it.key.removePrefix(KEY_ENABLED) }.filterNot { it.startsWith("drive_") || it.startsWith("vault_") }

    /** Setup Sync was on here and never turned off: it goes on, without asking. Tried again at the next start if it can't now. */
    private suspend fun carryOver(vault: SetupVault) {
        val owner = syncedBefore().firstOrNull { !store.getBoolean(KEY_DECLINED + it, false) } ?: return
        com.nuvio.tv.livetv.startup.AppSettled.awaitDrawn(60_000L)
        com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
        // Before it starts, as the first round begins the moment it does.
        store.edit().putBoolean(KEY_TELL_MOVED, true).putBoolean(KEY_RETURNED, true).apply()
        runCatching {
            val first = vault.startQuietly(owner)
            if (first == true) return carriedOver()
            store.edit().remove(KEY_TELL_MOVED).apply()
            if (first == false) _state.value = _state.value.copy(prompt = CloudPrompt.LetIn)
        }.onFailure {
            store.edit().remove(KEY_TELL_MOVED).apply()
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Setup Sync: couldn't carry on from the earlier version yet")
        }
    }

    /** From now on the choices made for our server count, not the ones from before. */
    private fun carriedOver() = store.edit().apply { syncedBefore().forEach { remove(KEY_ENABLED + it) } }.apply()

    /** The answer to [CloudPrompt.LetIn]. */
    fun answerLetIn(yes: Boolean) {
        _state.value = _state.value.copy(prompt = null)
        carriedOver()
        if (yes) connect()
    }

    /** [CloudPrompt.Moved] was read. With [turnOff] the new copy is deleted again; this device keeps its setup. */
    fun answerMoved(turnOff: Boolean) {
        store.edit().remove(KEY_TELL_MOVED).apply()
        _state.value = _state.value.copy(prompt = null)
        if (turnOff) deleteCloudCopy()
    }

    /**
     * Before this device first uses our server, brings in what the earlier ways of syncing left: the copy in Google Drive
     * while that is still connected, or the last synced copy kept on this device. That one only fills an empty device, as
     * the setup here is newer. Nothing is deleted, there or here.
     */
    private suspend fun bringOlderCopy(uid: String) {
        if (vault == null || store.getBoolean(KEY_BROUGHT, false)) return
        runCatching {
            val local = localView()
            val empty = !prefs.syncHasSources(local)
            val driveId = drive.account.value?.id
            val fromDrive = if (driveId != null && (empty || isEnabled(driveId))) drive.savedCopy()?.let { CloudSpotTags.toLocal(it.data) } else null
            val older = fromDrive ?: store.getString(KEY_BASE_USER, null)?.takeIf { empty }?.let(::readBase)
            if (older != null && prefs.syncHasSources(older)) {
                val base = if (fromDrive != null && !empty) driveId?.let(::readBase) else null
                val removedHere = prefs.removedSourceIds()
                // An empty device would otherwise get back the sources removed on it as well.
                val kept = if (empty) drive.merge(null, JSONObject(), older, false, removedHere) else older
                val olderView = initialUpload(parts.strip(kept))
                val merged = withEnabledValues(mergeSetups(base, local, olderView, removedHere), local, olderView)
                if (merged.toString() != local.toString()) {
                    safetyBackup("bringing back the setup synced before")
                    applyShared(uid, merged)
                }
            }
            store.edit().putBoolean(KEY_BROUGHT, true).apply()
        }.onFailure { com.nuvio.tv.livetv.model.LiveTvLoadReport.add("Setup Sync: the copy synced before couldn't be read yet") }
    }

    private suspend fun onAccount(account: DriveAccount?) {
        if (account == null) {
            signedInSinceStart = true
            userId = null
            // This TV keeps its setup; it just stops syncing until someone connects again.
            _state.value = _state.value.copy(signedIn = false, email = null, enabled = false, prompt = null, busy = false, message = null, checked = false)
            return
        }
        val uid = account.id
        // Connected before Nuvio started: kept out of start-up's way (Home drawn and settled for 15 s, or 45 s
        // after start when it's never drawn, and nothing playing). A sign-in just now (the first-run setup, or
        // Settings) syncs straight away, in the background while the setup carries on.
        if (!signedInSinceStart) {
            com.nuvio.tv.livetv.startup.AppSettled.awaitDrawn(60_000L)
            while (!com.nuvio.tv.livetv.startup.AppSettled.settledFor(15_000L, 45_000L)) delay(1_000L)
            com.nuvio.tv.livetv.data.BackgroundWork.awaitIdle()
        }
        if (!isAccount(uid)) return
        val switched = userId != uid
        userId = uid
        val on = isEnabled(uid)
        if (switched) _state.value = _state.value.copy(busy = false, prompt = null, message = null, checked = false)
        _state.value = _state.value.copy(signedIn = true, email = account.email, enabled = on)
        mutex.withLock {
            // Connected, Setup Sync switches itself on (it asks only when this TV and the saved copy both
            // have a setup), unless that was answered with "Not Now" on this TV.
            val declined = store.getBoolean(KEY_DECLINED + uid, false)
            bringOlderCopy(uid)
            if (!on && !declined) _state.value = _state.value.copy(busy = true)
            if (on) reconcileAndReport(uid) else decideFirstTime(uid, explicit = !declined)
        }
        if (isAccount(uid) && store.getBoolean(KEY_TELL_MOVED, false) && _state.value.prompt == null) _state.value = _state.value.copy(prompt = CloudPrompt.Moved)
        if (isAccount(uid)) _state.value = _state.value.copy(busy = false, checked = true)
    }

    /** Whether the first-run setup has a Setup Sync page to show. */
    fun canSetUp(): Boolean = available && vault?.signedIn != false

    /** Not connected here, and its page not shown on this device yet. Someone who once said no to Setup Sync isn't asked again. */
    fun needsAsking(): Boolean = canSetUp() && place.account.value == null && !place.state.value.connected &&
        (vault == null || syncedBefore().isEmpty()) && !store.getBoolean(KEY_ASKED, false) &&
        store.all.none { (key, value) -> key.startsWith(KEY_DECLINED) && value == true }

    /** Setup Sync's page was shown and answered on this device. */
    fun markAsked() = store.edit().putBoolean(KEY_ASKED, true).apply()

    /** How connecting goes: turned on by [connect], which is all a "yes" to Setup Sync needs. */
    val connection: StateFlow<DriveSyncState> get() = place.state
    fun connect() = place.beginSignIn()
    fun cancelConnect() = place.cancelSignIn()

    // ------------------------------------------------------------------ what the settings screen does

    fun syncNow() {
        val uid = userId ?: return
        scope.launch {
            mutex.withLock {
                if (!isAccount(uid)) return@withLock
                if (isEnabled(uid)) reconcileAndReport(uid, doneMessage = text(R.string.iptv_status_sync_up_to_date))
            }
        }
    }

    /** "Turn On" in settings: the same as accepting the question. */
    fun turnOn() {
        val uid = userId ?: return
        scope.launch {
            mutex.withLock {
                if (!isAccount(uid)) return@withLock
                store.edit().putBoolean(KEY_DECLINED + uid, false).apply()
                _state.value = _state.value.copy(prompt = null, busy = true, message = null)
                decideFirstTime(uid, explicit = true)
                if (!isAccount(uid)) return@withLock
                _state.value = _state.value.copy(busy = false)
            }
        }
    }

    /** Deletes the saved copy and stops syncing here. This TV keeps its setup. */
    fun deleteCloudCopy() {
        val uid = userId ?: return
        scope.launch {
            mutex.withLock {
                if (!isAccount(uid)) return@withLock
                _state.value = _state.value.copy(busy = true, message = null)
                val message = runCatching {
                    requireAccount(uid)
                    place.deleteCopy()
                    setEnabled(uid, false)
                    store.edit().putBoolean(KEY_DECLINED + uid, true).apply()
                    baseFile().delete()
                    text(R.string.iptv_status_sync_deleted)
                }.getOrElse { unreachable() }
                if (!isAccount(uid)) return@withLock
                _state.value = _state.value.copy(busy = false, enabled = isEnabled(uid), message = message)
            }
        }
    }

    /** Brings back the copy from before the last save (a safety net if a sync went wrong). */
    fun restorePrevious() {
        val uid = userId ?: return
        scope.launch {
            mutex.withLock {
                if (!isAccount(uid)) return@withLock
                _state.value = _state.value.copy(busy = true, message = null)
                val message = runCatching {
                    requireAccount(uid)
                    val data = place.earlierCopy()?.let(CloudSpotTags::toLocal)
                    requireAccount(uid)
                    when {
                        data == null -> text(R.string.iptv_status_sync_no_earlier_copy)
                        else -> {
                            val latest = fetch(uid)
                            val restored = if (prefs.syncHasSources(data)) data
                            else latest?.let { CloudPreferencePatch.overlay(it.data, data) } ?: CloudPreferencePatch.onlyChoices(data)
                            when (val outcome = put(uid, latest?.version, restored)) {
                                DriveSave.SAVED -> {
                                    safetyBackup("restoring the earlier copy")
                                    applyShared(uid, data)
                                    saved(uid, restored, emptySet())
                                    text(R.string.iptv_status_sync_restored_earlier_copy)
                                }
                                else -> putText(outcome)
                            }
                        }
                    }
                }.getOrElse { unreachable() }
                if (!isAccount(uid)) return@withLock
                _state.value = _state.value.copy(busy = false, lastSyncMs = store.getLong(KEY_LAST_SYNC, 0L), message = message)
            }
        }
    }

    // ------------------------------------------------------------------ answers to the questions

    fun answerBackUp(yes: Boolean) {
        val uid = userId ?: return
        scope.launch {
            mutex.withLock {
                if (!isAccount(uid)) return@withLock
                _state.value = _state.value.copy(prompt = null)
                if (!yes) {
                    store.edit().putBoolean(KEY_DECLINED + uid, true).apply()
                    return@withLock
                }
                _state.value = _state.value.copy(busy = true, message = null)
                decideFirstTime(uid, explicit = true)
                if (!isAccount(uid)) return@withLock
                _state.value = _state.value.copy(busy = false)
            }
        }
    }

    fun answerChoose(choice: CloudChoice) {
        val uid = userId ?: return
        scope.launch {
            mutex.withLock {
                if (!isAccount(uid)) return@withLock
                _state.value = _state.value.copy(prompt = null)
                if (choice == CloudChoice.Later) {
                    store.edit().putBoolean(KEY_DECLINED + uid, true).apply()
                    return@withLock
                }
                _state.value = _state.value.copy(busy = true, message = null)
                val message = runCatching { choose(uid, choice) }.getOrElse { unreachable() }
                if (!isAccount(uid)) return@withLock
                _state.value = _state.value.copy(
                    busy = false,
                    enabled = isEnabled(uid),
                    lastSyncMs = store.getLong(KEY_LAST_SYNC, 0L),
                    message = message
                )
            }
        }
    }

    /** Uses the saved copy, or combines it with this device's setup. Returns what to tell the person. Must be called with the lock held. */
    private suspend fun choose(uid: String, choice: CloudChoice): String {
        val remote = fetch(uid) ?: return text(R.string.iptv_status_sync_saved_unreachable)
        val removedHere = prefs.removedSourceIds()
        receiveSwitches(uid, remote.data)
        return if (choice == CloudChoice.UseSaved) {
            safetyBackup("using the saved setup")
            applyShared(uid, remote.data)
            saved(uid, remote.data, emptySet())
            setEnabled(uid, true)
            text(R.string.iptv_status_sync_using_saved)
        } else {
            val local = localView()
            val remoteView = initialUpload(parts.strip(remote.data))
            val merged = withEnabledValues(mergeSetups(null, local, remoteView, removedHere), local, remoteView)
            if (merged.toString() != local.toString()) {
                safetyBackup("combining with the saved setup")
                applyShared(uid, merged)
            }
            val upload = parts.cloudUploadIfChanged(merged, remoteView, remote.data)
            if (upload == null) {
                saved(uid, remote.data, emptySet())
                setEnabled(uid, true)
                text(R.string.iptv_status_sync_combined)
            } else when (val result = put(uid, remote.version, upload)) {
                DriveSave.SAVED -> {
                    saved(uid, upload, removedHere)
                    setEnabled(uid, true)
                    text(R.string.iptv_status_sync_combined)
                }
                else -> putText(result)
            }
        }
    }

    // ------------------------------------------------------------------ deciding and syncing

    private fun isEnabled(uid: String) = store.getBoolean(KEY_ENABLED + uid, false)

    private fun isOn(): Boolean = userId?.let { isEnabled(it) } == true

    private fun setEnabled(uid: String, on: Boolean) {
        if (!isAccount(uid)) return
        store.edit().putBoolean(KEY_ENABLED + uid, on).apply()
        if (userId == uid) _state.value = _state.value.copy(enabled = on)
    }

    /**
     * An account this TV hasn't synced with yet. Looks at the saved copy and this TV's setup and
     * either does the obvious thing, or sets the question to ask. With [explicit] (the person
     * said yes, or turned it on in settings) it goes ahead instead of asking again.
     * Must be called with the lock held.
     */
    private suspend fun decideFirstTime(uid: String, explicit: Boolean) {
        if (!isAccount(uid) || (!explicit && store.getBoolean(KEY_DECLINED + uid, false))) return
        runCatching {
            val local = prefs.exportForSync()
            val hasLocal = prefs.syncHasSources(local) || CloudPreferencePatch.hasChoices(parts.strip(local), explicit)
            val remote = fetch(uid)
            when {
                remote != null && usable(remote.data) -> {
                    if (!prefs.syncHasSources(local) && !CloudPreferencePatch.hasChoices(parts.strip(local), false)) {
                        // A TV with nothing set up, signing in to an account that has a setup.
                        receiveSwitches(uid, remote.data)
                        applyShared(uid, DiscoverSync.withLocalItems(remote.data, local))
                        saved(uid, remote.data, emptySet())
                        setEnabled(uid, true)
                        _state.value = _state.value.copy(
                            lastSyncMs = store.getLong(KEY_LAST_SYNC, 0L),
                            message = text(R.string.iptv_status_sync_restored)
                        )
                    } else if (vault != null && store.getBoolean(KEY_RETURNED, false)) {
                        // Both devices had the same setup before: nothing to ask.
                        val message = choose(uid, CloudChoice.Combine)
                        _state.value = _state.value.copy(lastSyncMs = store.getLong(KEY_LAST_SYNC, 0L), message = message)
                    } else {
                        _state.value = _state.value.copy(prompt = CloudPrompt.Choose)
                    }
                }
                else -> {
                    // A source-free setup can start with just the preferences the person has chosen.
                    val savedVersion = remote?.version
                    when {
                        !hasLocal -> if (explicit) setEnabled(uid, true)
                        explicit -> backUpFirst(uid, savedVersion, withSwitches(initialUpload(parts.strip(local))))
                        else -> _state.value = _state.value.copy(prompt = CloudPrompt.BackUp)
                    }
                }
            }
            Unit
        }.onFailure {
            if (explicit && isAccount(uid)) _state.value = _state.value.copy(message = unreachable())
        }
    }

    private suspend fun backUpFirst(uid: String, from: String?, local: JSONObject) {
        val removedHere = prefs.removedSourceIds()
        when (val result = put(uid, from, local)) {
            DriveSave.SAVED -> {
                saved(uid, local, removedHere)
                setEnabled(uid, true)
                _state.value = _state.value.copy(
                    lastSyncMs = store.getLong(KEY_LAST_SYNC, 0L),
                    message = text(R.string.iptv_status_sync_saved)
                )
            }
            else -> _state.value = _state.value.copy(message = putText(result))
        }
    }

    private suspend fun syncIfChanged() {
        // Another copy or restore kept the settings busy: the next change or the regular check picks this up.
        val hash = try { sha(localView().toString()) } catch (_: com.nuvio.tv.settings.sharing.SettingsBusyException) { return }
        if (hash == store.getString(KEY_LOCAL_HASH, null) && SharingPolicy.current.switches.values.none { it.startsWith("L") }) return
        mutex.withLock {
            val uid = userId ?: return@withLock
            if (isEnabled(uid)) reconcileAndReport(uid)
        }
    }

    private suspend fun reconcileAndReport(uid: String, doneMessage: String? = null) {
        if (!isAccount(uid)) return
        _state.value = _state.value.copy(busy = true)
        val result = runCatching { reconcile(uid) }
        if (!isAccount(uid)) return
        if (result.isSuccess) lastCheckMs = SystemClock.elapsedRealtime()
        _state.value = _state.value.copy(
            busy = false,
            lastSyncMs = store.getLong(KEY_LAST_SYNC, 0L),
            message = result.fold(onSuccess = { it ?: doneMessage }, onFailure = { unreachable() })
        )
    }

    /**
     * One round: take the saved copy, combine it with this TV's changes, apply what's new here and
     * save what's new there. Tries again if another TV saved in between. Returns a message to
     * show, or null when there is nothing to say.
     */
    private suspend fun reconcile(uid: String, updatedText: String = text(R.string.iptv_status_updated_other_tv)): String? {
        repeat(3) {
            val remote = fetch(uid)
            if (remote != null) receiveSwitches(uid, remote.data)
            // A setting can change while the export or safety backup is running.
            // Never pair a new switch with the previous snapshot's values.
            val switches = SharingPolicy.current.switches
            val localFull = prefs.exportForSync()
            val local = withSwitches(initialUpload(parts.strip(localFull)))
            val removedHere = prefs.removedSourceIds()
            if (switches != SharingPolicy.current.switches) return@repeat
            when {
                remote != null && usable(remote.data) -> {
                    val remoteView = initialUpload(parts.strip(remote.data))
                    val base = readBase(uid)
                    val merged = VpnListGuard.keep(
                        withEnabledValues(mergeSetups(base, parts.freshen(local, remoteView), remoteView, removedHere), local, remoteView),
                        base, local, remoteView, AccountSwitches.turningOn(SharingPolicy.current, SyncPart.VPN.name)
                    )
                    val changedHere = merged.toString() != local.toString()
                    if (changedHere) {
                        when {
                            losesItems(local, merged) -> safetyBackup("a sync that takes out groups or favorites")
                            store.getString(KEY_BACKUP_VERSION, null) != com.nuvio.tv.BuildConfig.VERSION_NAME ->
                                safetyBackup("the first sync after an update")
                        }
                        if (switches != SharingPolicy.current.switches) return@repeat
                        applyShared(uid, merged, localFull)
                    }
                    val news = if (changedHere) updatedText else null
                    val mergedFull = parts.cloudUploadIfChanged(merged, remoteView, remote.data)
                    if (switches != SharingPolicy.current.switches) return@repeat
                    if (mergedFull == null || !usable(mergedFull)) {
                        saved(uid, remote.data, emptySet())
                        return news
                    }
                    when (val result = put(uid, remote.version, mergedFull)) {
                        DriveSave.SAVED -> { saved(uid, mergedFull, removedHere); return news }
                        DriveSave.CONFLICT -> Unit // another TV saved first: look again
                        else -> return putText(result)
                    }
                }
                else -> {
                    // Nothing usable saved: never let that empty this TV; save this TV's setup if it has one.
                    if (!prefs.syncHasSources(localFull) && !CloudPreferencePatch.hasChoices(local)) return null
                    val savedVersion = remote?.version
                    if (switches != SharingPolicy.current.switches) return@repeat
                    val upload = initialUpload(local)
                    when (val result = put(uid, savedVersion, upload)) {
                        DriveSave.SAVED -> { saved(uid, upload, removedHere); return null }
                        DriveSave.CONFLICT -> Unit
                        else -> return putText(result)
                    }
                }
            }
        }
        return text(R.string.iptv_status_sync_incomplete)
    }

    /**
     * Saves a backup file of this TV's Live TV setup before sync changes it in a way that could
     * lose something (listed under Restore with the others; only the newest few are kept).
     */
    private suspend fun safetyBackup(reason: String) {
        runCatching {
            val data = prefs.exportForBackup()
            withContext(Dispatchers.IO) { LiveTvBackupFile.saveAuto(context, data) }
        }.onSuccess { where ->
            if (where != null) store.edit().putString(KEY_BACKUP_VERSION, com.nuvio.tv.BuildConfig.VERSION_NAME).apply()
            com.nuvio.tv.livetv.model.LiveTvLoadReport.add(
                "Setup Sync: ${if (where != null) "saved a backup" else "couldn't save a backup"} before $reason"
            )
        }
    }

    /**
     * True when [after] has fewer of your own groups, channels in them or favorites than [before]
     * in any profile (a list missing counts as empty).
     */
    private fun losesItems(before: JSONObject, after: JSONObject): Boolean {
        fun count(data: JSONObject, key: String): Int = runCatching {
            val raw = data.optJSONObject(key)?.optString("v").orEmpty()
            if (raw.isBlank()) return@runCatching 0
            val arr = org.json.JSONArray(raw)
            if (key.replace(PROFILE_TAIL, "") == "favorites") arr.length()
            else (0 until arr.length()).sumOf { 1 + (arr.optJSONObject(it)?.optJSONArray("keys")?.length() ?: 0) }
        }.getOrDefault(0)
        return before.keys().asSequence()
            .filter { it.replace(PROFILE_TAIL, "") in setOf("favorites", "custom_groups") }
            .any { count(after, it) < count(before, it) }
    }

    // Process the control record before filtering either device's values. It is never a user setting.
    private fun receiveSwitches(uid: String, data: JSONObject) {
        requireAccount(uid)
        val before = SharingPolicy.current
        val next = AccountSwitches.receive(before, readSwitches(data))
        if (next !== before) SharingPolicy.saveNow(next, before.revision)
    }

    private fun withSwitches(data: JSONObject): JSONObject {
        val rules = SharingPolicy.current
        if (rules.switches.isEmpty()) return data
        val raw = AccountSwitches.encode(rules)
        return data.put(AccountSwitches.KEY, JSONObject().put("t", "str").put("v", raw))
    }

    private fun readSwitches(data: JSONObject) = AccountSwitches.read(data.optJSONObject(AccountSwitches.KEY)?.optString("v"))

    private fun withEnabledValues(merged: JSONObject, local: JSONObject, remote: JSONObject): JSONObject {
        val rules = SharingPolicy.current
        if (rules.switches.values.none { it.startsWith("L1") || it.startsWith("R1") }) return withSwitches(merged)
        fun json(data: JSONObject) = Json.parseToJsonElement(data.toString()) as JsonObject
        val result = AccountSwitches.enabledValues(rules, json(merged), json(local), json(remote)) { SyncParts.partOf(it)?.name }
        val out = JSONObject(result.toString())
        merged.keys().forEach { if (DiscoverSync.combines(it)) out.put(it, merged.get(it)) }
        return withSwitches(out)
    }

    private fun initialUpload(local: JSONObject): JSONObject =
        if (prefs.syncHasSources(local)) local else CloudPreferencePatch.onlyChoices(local)

    private fun mergeSetups(base: JSONObject?, local: JSONObject, remote: JSONObject, removed: Set<String>): JSONObject {
        val localHasSources = prefs.syncHasSources(local)
        val remoteHasSources = prefs.syncHasSources(remote)
        if (localHasSources && remoteHasSources) return drive.merge(base, local, remote, false, removed)
        // A device with no sources contributes preference edits. Empty generated login/VPN records
        // cannot replace the configured side's sources, even on the first merge without a base.
        val withSources = when {
            localHasSources -> local
            remoteHasSources -> remote
            else -> JSONObject()
        }
        val left = if (localHasSources) local else CloudPreferencePatch.overlay(withSources, local)
        val right = if (remoteHasSources) remote else CloudPreferencePatch.overlay(withSources, remote)
        return drive.merge(base, left, right, false, removed)
    }

    /** This TV's setup without the parts Setup Sync is switched off for. */
    private suspend fun localView(): JSONObject = withSwitches(initialUpload(parts.strip(prefs.exportForSync())))

    /**
     * A saved setup counts when it has a playlist or guide. When this TV leaves playlists out,
     * any saved setup counts: another device's copy may be the only one that has them.
     */
    private fun usable(data: JSONObject): Boolean =
        prefs.syncHasSources(data) || CloudPreferencePatch.hasChoices(data) ||
            (parts.isOff(SyncPart.LOGINS) && data.length() > 0)

    /** Writes a saved setup into this TV, leaving the parts switched off as they are here. */
    private suspend fun applyShared(uid: String, data: JSONObject) = applyShared(uid, data, prefs.exportForSync())

    private suspend fun applyShared(uid: String, data: JSONObject, current: JSONObject) {
        val incoming = if (prefs.syncHasSources(data)) data else CloudPreferencePatch.overlay(current, data)
        apply(uid, parts.keep(parts.strip(incoming), current))
    }

    /** Show the same effective switches as the individual settings page. */
    private val _enabledParts = MutableStateFlow(parts.enabled())
    val enabledParts: StateFlow<Set<SyncPart>> = _enabledParts.asStateFlow()

    /** Changes an account switch and syncs soon, so the saved copy catches up. */
    fun setPart(part: SyncPart, on: Boolean) {
        parts.choose(part, on)
        _enabledParts.value = parts.enabled()
        scope.launch { if (userId?.let { isEnabled(it) } == true) syncIfChanged() }
    }

    /** Writes a saved setup into this TV, without it being saved straight back. */
    private suspend fun apply(uid: String, data: JSONObject) {
        requireAccount(uid)
        applying = true
        try {
            drive.applyLocally(data.apply { remove(AccountSwitches.KEY) })
        } finally {
            applying = false
        }
    }

    /** Remembers what both sides now agree on: the starting point for the next combine. */
    private suspend fun saved(uid: String, data: JSONObject, removedHere: Set<String>) {
        requireAccount(uid)
        val before = SharingPolicy.current
        val acknowledged = AccountSwitches.acknowledge(before, readSwitches(data))
        if (acknowledged !== before) SharingPolicy.saveNow(acknowledged, before.revision)
        // Invalidate the old account/cache before writing: failed encryption can leave its
        // file untouched. Cache persistence is optional after a successful reconciliation.
        val localHash = sha(localView().toString())
        requireAccount(uid)
        store.edit().remove(KEY_BASE_USER).apply()
        val written = runCatching {
            baseFile().writeText(com.nuvio.vpn.android.VpnBackup.sealCache(parts.strip(data).toString()))
        }.isSuccess
        requireAccount(uid)
        if (!written) runCatching { baseFile().delete() }
        store.edit()
            .also { if (written) it.putString(KEY_BASE_USER, uid) }
            .putLong(KEY_LAST_SYNC, System.currentTimeMillis())
            .putString(KEY_LOCAL_HASH, localHash)
            .apply()
        parts.clearFresh()
        if (removedHere.isNotEmpty()) prefs.forgetRemovedSources(removedHere)
    }

    private fun baseFile() = File(context.filesDir, "livetv_cloud_base.json")

    /** What both sides last agreed on, but only if it was for this account. */
    private fun readBase(uid: String): JSONObject? {
        if (store.getString(KEY_BASE_USER, null) != uid) return null
        return runCatching {
            baseFile().takeIf { it.exists() }?.let {
                JSONObject(com.nuvio.vpn.android.VpnBackup.openCache(it.readText()))
            }
        }.getOrNull()
    }

    // ------------------------------------------------------------------ the saved copy

    /** The saved copy, or null when there is none. Throws when it can't be read. */
    private suspend fun fetch(uid: String): DriveCopy? {
        requireAccount(uid)
        val copy = place.savedCopy()
        requireAccount(uid)
        // Read with this device's spot tags (the saved copy keeps plain ones, see CloudSpotTags).
        return copy?.let { DriveCopy(it.version, CloudSpotTags.toLocal(it.data)) }
    }

    private suspend fun put(uid: String, from: String?, data: JSONObject): DriveSave {
        requireAccount(uid)
        // Plain channel tags in your own groups and copies, so released apps still find them.
        val result = place.saveCopy(from, CloudSpotTags.toCloud(data))
        requireAccount(uid)
        return result
    }

    // A round that started for the previous account must never read or write the next account's copy.
    private fun isAccount(uid: String): Boolean = place.account.value?.id == uid

    private fun requireAccount(uid: String) = check(isAccount(uid)) { "Account changed during setup sync" }

    /** Why the saved copy couldn't be reached, when the connection knows. */
    private fun unreachable(): String = place.state.value.message ?: text(R.string.iptv_status_sync_unreachable)

    private fun putText(result: DriveSave) = when (result) {
        DriveSave.CONFLICT -> text(R.string.iptv_status_sync_conflict)
        DriveSave.TOO_BIG -> text(R.string.iptv_status_sync_too_big)
        DriveSave.SAVED -> ""
    }

    private fun sha(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        private const val RETURN_CHECK_GAP_MS = 2 * 60_000L
        private const val KEY_ENABLED = "enabled_"
        private const val KEY_DECLINED = "declined_"
        private const val KEY_ASKED = "asked_drive"
        /** This device synced before our server did: its setup is combined with the saved one without a question. */
        private const val KEY_RETURNED = "returned"
        private const val KEY_TELL_MOVED = "tell_moved"
        /** What an earlier way of syncing left has been looked at ([bringOlderCopy]). */
        private const val KEY_BROUGHT = "brought_older"
        private const val KEY_BASE_USER = "base_user"
        private const val KEY_LAST_SYNC = "last_sync"
        private const val KEY_LOCAL_HASH = "local_hash"
        /** The app version the last automatic backup was made on (one is made after each update). */
        private const val KEY_BACKUP_VERSION = "safety_backup_version"
        private val PROFILE_TAIL = Regex("""(_p\d+|_all)$""")
    }
}

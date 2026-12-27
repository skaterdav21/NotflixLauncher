package com.nuvio.tv.livetv.sync

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.StringRes
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.R
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.core.util.withAppLocale
import com.nuvio.tv.domain.model.AuthState
import com.nuvio.tv.domain.model.ServerConfiguration
import com.nuvio.tv.livetv.data.ForkHttp
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

/** This device asking to open the saved setup. [digits] once another device answered; [confirmed] once they matched here. */
data class SetupJoin(val digits: String? = null, val confirmed: Boolean = false, val wrongCode: Boolean = false, val busy: Boolean = false)

/** This device letting another one in. [digits] once one is waiting. */
data class SetupApproval(val digits: String? = null, val done: Boolean = false, val message: String? = null)

/**
 * This device's side of our own Setup Sync server (backend/sync), where [LiveTvCloudSync] keeps the Nuvio setup.
 *
 * The setup is locked with a key the person's own devices share and the server never sees. The Nuvio login only finds
 * the account. A new device gets the key from one that has it (both show the same six digits), or with the recovery code.
 */
@Singleton
class SetupVault internal constructor(
    private val context: Context,
    private val base: HttpUrl?,
    http: OkHttpClient,
    private val login: StateFlow<AuthState>,
    /** A Nuvio login the server can check; true asks for a new one, after the last was refused. */
    private val token: suspend (Boolean) -> String?,
    private val secret: DeviceSecret,
    private val appKey: String = "",
    private val pollMs: Long = 3_000L
) : SetupStore {
    @Inject constructor(@ApplicationContext context: Context, auth: AuthManager, server: ServerConfiguration) : this(
        // Someone's own Nuvio server has accounts ours can't check: they keep Google Drive.
        context, BuildConfig.SETUP_SYNC_URL.toHttpUrlOrNull()?.takeIf { !server.isCustom },
        ForkHttp.builder()
            .dns(com.nuvio.tv.core.network.IPv4FirstDns(com.nuvio.tv.livetv.data.ForkDns.app))
            .connectTimeout(20, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build(),
        auth.authState, auth::accessToken, AndroidDeviceSecret, BuildConfig.SETUP_SYNC_APP_KEY
    )

    /** What this device holds once it is in. */
    private class Seat(
        val owner: String, val email: String?, val device: String, val signKey: ByteArray, val key: ByteArray, val epoch: Long,
        /** Opens a new key another device made when it removed one ([SetupDevices.sealKey]). */
        val box: SetupLock.Pair = SetupLock.newPair()
    ) {
        val private by lazy { SetupLock.privateKey(signKey) }
        val account get() = DriveAccount("vault_$device", email)
        fun with(key: ByteArray, epoch: Long) = Seat(owner, email, device, signKey, key, epoch, box)
    }

    private fun text(@StringRes id: Int, vararg args: Any): String = context.withAppLocale().getString(id, *args)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val store = context.applicationContext.getSharedPreferences("setup_sync_vault", Context.MODE_PRIVATE)
    private val server = base?.let { SetupServer(it, http, appKey) }
    private val _state = MutableStateFlow(DriveSyncState(available = base != null))
    override val state: StateFlow<DriveSyncState> = _state.asStateFlow()
    private val _account = MutableStateFlow<DriveAccount?>(null)
    override val account: StateFlow<DriveAccount?> = _account.asStateFlow()
    @Volatile override var onNewSignIn: ((DriveAccount) -> Unit)? = null

    /** Someone is signed in to Nuvio. Without that Setup Sync does nothing: no key, no question, no word to the server. */
    val signedIn: Boolean get() = login.value is AuthState.FullAccount

    private val _join = MutableStateFlow<SetupJoin?>(null)
    /** Set while this device waits to be let in. */
    val join: StateFlow<SetupJoin?> = _join.asStateFlow()
    private val _approval = MutableStateFlow<SetupApproval?>(null)
    /** Set while this device is letting another one in. */
    val approval: StateFlow<SetupApproval?> = _approval.asStateFlow()
    private val _erasedAt = MutableStateFlow<Long?>(null)
    /** Someone started over with this account: when the copy this device uses is deleted, unless it is kept ([keep]). */
    val erasedAt: StateFlow<Long?> = _erasedAt.asStateFlow()

    private val _hasCode = MutableStateFlow<Boolean?>(null)
    /** Whether a recovery code opens the saved setup; null while that isn't known. */
    val hasCode: StateFlow<Boolean?> = _hasCode.asStateFlow()

    @Volatile private var seat: Seat? = if (base == null) null else load()
    private var joining: Job? = null
    private var approving: Job? = null

    init {
        if (base != null) {
            // Signed out, or someone else signed in: their device, but not their setup. Signing back in carries on.
            show(seatFor(login.value))
            scope.launch { login.collect { show(seatFor(it)) } }
        }
    }

    private fun seatFor(now: AuthState): Seat? = seat?.takeIf { now is AuthState.Loading || (now as? AuthState.FullAccount)?.userId == it.owner }

    private fun show(seat: Seat?) {
        _state.update { it.copy(connected = seat != null, email = seat?.email) }
        _account.value = seat?.account
    }

    // ------------------------------------------------------------------ this device's place

    private fun load(): Seat? = runCatching {
        val o = JSONObject(secret.unlock(store.getString(KEY_SEAT, null) ?: return null))
        fun seat(box: SetupLock.Pair) = Seat(o.getString("owner"), o.optString("email").ifEmpty { null }, o.getString("device"), o.getString("sign").fromUrl64(), o.getString("key").fromUrl64(), o.getLong("epoch"), box)
        if (o.has("box")) seat(SetupLock.Pair(SetupLock.privateKey(o.getString("box").fromUrl64()), o.getString("boxPublic").fromUrl64()))
        else seat(SetupLock.newPair()).also(::write) // Got in before devices could be removed
    }.onFailure { Log.w(TAG, "This device's place in Setup Sync couldn't be read") }.getOrNull()

    private fun write(new: Seat) {
        val o = JSONObject().put("owner", new.owner).put("email", new.email.orEmpty()).put("device", new.device)
            .put("sign", new.signKey.url64()).put("key", new.key.url64()).put("epoch", new.epoch)
            .put("box", new.box.private.encoded.url64()).put("boxPublic", new.box.public.url64())
        store.edit().putString(KEY_SEAT, secret.lock(o.toString())).apply()
    }

    private fun take(new: Seat) {
        store.edit().clear().apply()
        write(new)
        seat = new
        _erasedAt.value = null
        _hasCode.value = null
        _join.value = null
        _state.update { it.copy(busy = false, message = null) }
        onNewSignIn?.invoke(new.account)
        show(new)
    }

    private fun forget(message: String?) {
        store.edit().clear().apply()
        seat = null
        stopApproving()
        _erasedAt.value = null
        _hasCode.value = null
        _state.update { it.copy(busy = false, message = message) }
        show(null)
    }

    /** Asks as this device. When the server no longer knows it, the saved setup was deleted and this place is given up. */
    private suspend fun ask(method: String, path: String, body: JSONObject? = null): JSONObject {
        val mine = checkNotNull(seat?.takeIf { _account.value == it.account }) { "Setup Sync isn't connected" }
        return try {
            checkNotNull(server).ask(method, path, mine.private, mine.device, body)
        } catch (e: SetupRefused) {
            if (e.error == "unknown-device" && seat === mine) forget(text(R.string.setup_vault_removed))
            throw e
        }
    }

    private val turning = Mutex()

    /** What the server knows now. When another device changed the key, this one takes the new key first. */
    private suspend fun refresh(): JSONObject = turning.withLock { look() }

    private suspend fun look(): JSONObject {
        val now = ask("GET", "/v1/state")
        val here = checkNotNull(seat)
        val epoch = now.getLong("epoch")
        check(epoch >= here.epoch) { "The server went back to an older key" }
        if (epoch > here.epoch) {
            val key = runCatching { SetupDevices.openKey(here.key, now.getString("key").fromUrl64(), epoch, here.device, here.box) }.getOrNull()
            if (key == null) {
                // Not on the list of devices, or away while the key changed twice.
                forget(text(R.string.setup_vault_approve_again))
                throw SetupRefused(409, "new-key")
            }
            turn(here, key, epoch)
        }
        _erasedAt.value = if (now.isNull("eraseAt")) null else now.getLong("eraseAt")
        _hasCode.value = now.optBoolean("hasCode")
        return now
    }

    private fun turn(here: Seat, key: ByteArray, epoch: Long) {
        val next = here.with(key, epoch)
        write(next)
        seat = next
    }

    // ------------------------------------------------------------------ getting in

    private class Waiting(val owner: AuthState.FullAccount) {
        val sign = SetupLock.newPair()
        val meet = SetupLock.newPair()
        val random = SetupLock.random(32)
        val lock = Mutex()
        @Volatile var device: String? = null
        @Volatile var confirmed = false
    }

    @Volatile private var waiting: Waiting? = null

    /** Turns sync on: this device becomes the first, or waits to be let in ([join]). Needs the Nuvio login. */
    override fun beginSignIn() = getIn { person ->
        var asking = true
        while (asking) asking = !letIn(Waiting(person))
    }

    /** For someone with no other device and no code: this device's setup becomes the saved one. */
    fun startOver() = getIn { create(Waiting(it), startOver = true) }

    private fun getIn(how: suspend (AuthState.FullAccount) -> Unit) {
        if (base == null) return
        joining?.cancel()
        joining = scope.launch {
            _state.update { it.copy(busy = true, message = null) }
            _join.value = null
            val person = withTimeoutOrNull(15_000) { login.first { it !is AuthState.Loading } } as? AuthState.FullAccount
            val message = if (person == null) text(R.string.setup_vault_needs_nuvio) else try {
                how(person)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't get in: ${e.message}")
                when ((e as? SetupRefused)?.error) {
                    "unknown-device" -> text(R.string.setup_vault_refused)
                    "nuvio-login" -> text(R.string.setup_vault_needs_nuvio)
                    else -> text(R.string.iptv_status_sync_unreachable)
                }
            }
            waiting = null
            _join.value = null
            _state.update { it.copy(busy = false, message = message ?: it.message) }
        }
    }

    override fun cancelSignIn() {
        joining?.cancel()
        waiting = null
        _join.value = null
        _state.update { it.copy(busy = false) }
    }

    /** The two requests that show the Nuvio login. A login that ran out is renewed once. */
    private suspend fun withLogin(path: String, me: Waiting, body: JSONObject): JSONObject {
        body.put("signKey", me.sign.public.url64())
        suspend fun send(renew: Boolean): JSONObject {
            val login = token(renew) ?: throw SetupRefused(401, "nuvio-login")
            return checkNotNull(server).ask("POST", path, me.sign.private, null, body, login)
        }
        return try {
            send(false)
        } catch (e: SetupRefused) {
            if (e.error != "nuvio-login") throw e
            send(true)
        }
    }

    private suspend fun create(me: Waiting, startOver: Boolean = false) {
        val key = SetupLock.random(32)
        val made = withLogin("/v1/vaults", me, JSONObject().put("keyProof", proof(key)).put("startOver", startOver))
        take(Seat(me.owner.userId, me.owner.email, made.getString("device"), me.sign.private.encoded, key, made.getLong("epoch")))
    }

    /**
     * For someone who synced before our server did: starts for [owner] without a question. False when another of their
     * devices was first, as this one then has to be let in; null when [owner] isn't signed in. Throws when unreachable.
     */
    suspend fun startQuietly(owner: String): Boolean? {
        val person = withTimeoutOrNull(60_000) { login.first { it !is AuthState.Loading } } as? AuthState.FullAccount
        if (base == null || seat != null || person?.userId != owner) return null
        return try {
            create(Waiting(person))
            true
        } catch (e: SetupRefused) {
            if (e.error != "already-saved") throw e
            false
        }
    }

    /** True once in. False: nobody answered in time, so it asks again. */
    private suspend fun letIn(me: Waiting): Boolean {
        val hello = SetupLock.hello(me.meet.public, me.random).url64()
        val asked = try {
            withLogin("/v1/devices", me, JSONObject().put("hello", hello))
        } catch (e: SetupRefused) {
            if (e.error != "nothing-saved") throw e
            try {
                create(me)
                return true
            } catch (first: SetupRefused) {
                if (first.error == "already-saved") return false // Another device was quicker: ask it
                throw first
            }
        }
        me.device = asked.getString("device")
        waiting = me
        _join.value = SetupJoin()
        val until = android.os.SystemClock.elapsedRealtime() + ASK_AGAIN_MS
        var meeting: ByteArray? = null
        while (true) {
            delay(pollMs)
            if (seat?.device == me.device) return true // In with the recovery code meanwhile
            if (meeting == null && android.os.SystemClock.elapsedRealtime() > until) return false
            val now = try {
                asWaiting(me, "GET", "/v1/join")
            } catch (e: SetupRefused) {
                throw e
            } catch (_: java.io.IOException) {
                continue
            }
            if (meeting == null && !now.isNull("reply")) {
                val reply = now.getString("reply").fromUrl64()
                require(reply.size == REPLY)
                asWaiting(me, "PUT", "/v1/join/reveal", JSONObject().put("reveal", (me.meet.public + me.random).url64()))
                val met = SetupLock.meeting(me.meet.public, me.random, reply.copyOf(POINT), reply.copyOfRange(POINT, REPLY))
                val shared = SetupLock.shared(me.meet.private, reply.copyOf(POINT), met)
                meeting = shared
                _join.value = SetupJoin(digits = SetupLock.digits(met))
            }
            // The key counts only once the person said the numbers match here too: the server could have sent its own.
            val shared = meeting
            if (shared != null && me.confirmed && !now.isNull("key")) {
                val key = SetupLock.open(shared, now.getString("key").fromUrl64(), "key ${me.device}")
                finish(me, key.copyOf(32), java.nio.ByteBuffer.wrap(key, 32, 8).long)
                return true
            }
        }
    }

    private suspend fun asWaiting(me: Waiting, method: String, path: String, body: JSONObject? = null) =
        checkNotNull(server).ask(method, path, me.sign.private, me.device, body)

    private suspend fun finish(me: Waiting, key: ByteArray, epoch: Long) = me.lock.withLock {
        if (seat?.device == me.device) return@withLock
        asWaiting(me, "POST", "/v1/join/finish", JSONObject().put("keyProof", proof(key)))
        take(Seat(me.owner.userId, me.owner.email, checkNotNull(me.device), me.sign.private.encoded, key, epoch))
    }

    /** The person's answer to whether both devices show the same number. */
    fun answerDigits(match: Boolean) {
        val me = waiting ?: return
        if (match) {
            me.confirmed = true
            _join.update { it?.copy(confirmed = true) }
        } else {
            cancelSignIn()
            _state.update { it.copy(message = text(R.string.setup_vault_refused)) }
        }
    }

    /** Opens the saved setup with the recovery code instead of another device. */
    fun useCode(typed: String) {
        val me = waiting ?: return
        val code = SetupLock.readCode(typed)
        if (code == null) {
            _join.update { it?.copy(wrongCode = true) }
            return
        }
        _join.update { it?.copy(busy = true, wrongCode = false) }
        scope.launch {
            try {
                val found = asWaiting(me, "POST", "/v1/join/code", JSONObject().put("codeProof", SetupLock.derive(code, "code proof").url64()))
                val epoch = found.getLong("epoch")
                finish(me, SetupLock.open(SetupLock.derive(code, "code"), found.getString("wrappedKey").fromUrl64(), "recovery $epoch"), epoch)
            } catch (e: Exception) {
                Log.w(TAG, "Recovery code: ${e.message}")
                if (waiting !== me) return@launch
                val wrong = (e as? SetupRefused)?.error == "wrong-code"
                _join.update { it?.copy(busy = false, wrongCode = wrong) }
                if (!wrong) _state.update { it.copy(message = text(R.string.iptv_status_sync_unreachable)) }
            }
        }
    }

    private fun proof(key: ByteArray) = SetupLock.derive(key, "key proof").url64()

    // ------------------------------------------------------------------ letting another device in

    @Volatile private var agree: (() -> Unit)? = null
    @Volatile private var visitor: String? = null

    /** Waits for a new device and shows the number to compare ([approval]). */
    fun startApproving() {
        approving?.cancel()
        _approval.value = SetupApproval()
        approving = scope.launch {
            val answer = kotlinx.coroutines.CompletableDeferred<Unit>()
            agree = { answer.complete(Unit) }
            try {
                approve(answer)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Approving: ${e.message}")
                _approval.value = SetupApproval(message = text(if (e is SetupRefused || e is IllegalArgumentException) R.string.setup_vault_refused else R.string.iptv_status_sync_unreachable))
            }
        }
    }

    private suspend fun approve(answer: kotlinx.coroutines.CompletableDeferred<Unit>) {
        val mine = SetupLock.newPair()
        val random = SetupLock.random(32)
        val passed = mutableSetOf<String>()
        var id: String? = null
        var hello = ""
        while (id == null) {
            val next = waitingDevices().firstOrNull { !it.isNull("hello") && it.isNull("reveal") && it.getString("id") !in passed }
            if (next == null) { delay(pollMs); continue }
            val asked = next.getString("id")
            hello = next.getString("hello")
            try {
                ask("PUT", "/v1/devices/$asked/reply", JSONObject().put("reply", (mine.public + random).url64()))
                id = asked
            } catch (e: SetupRefused) {
                if (e.error != "not-now") throw e
                passed += asked // Another device of theirs answered it
            }
        }
        visitor = id
        var shown: String? = null
        while (shown == null) {
            delay(pollMs)
            val now = waitingDevices().firstOrNull { it.getString("id") == id } ?: throw SetupRefused(409, "gone")
            shown = now.optString("reveal").takeIf { !now.isNull("reveal") }
        }
        val reveal = shown.fromUrl64()
        require(reveal.size == REPLY)
        val theirs = reveal.copyOf(POINT)
        val theirRandom = reveal.copyOfRange(POINT, REPLY)
        require(SetupLock.hello(theirs, theirRandom).url64() == hello) { "The new device changed its mind" }
        val met = SetupLock.meeting(theirs, theirRandom, mine.public, random)
        _approval.value = SetupApproval(digits = SetupLock.digits(met))
        answer.await()
        val here = checkNotNull(seat)
        val key = SetupLock.seal(SetupLock.shared(mine.private, theirs, met), here.key + java.nio.ByteBuffer.allocate(8).putLong(here.epoch).array(), "key $id")
        ask("PUT", "/v1/devices/$id/key", JSONObject().put("key", key.url64()))
        visitor = null
        _approval.value = SetupApproval(done = true)
    }

    private suspend fun waitingDevices(): List<JSONObject> =
        refresh().getJSONArray("waiting").let { list -> List(list.length()) { list.getJSONObject(it) } }

    /** The numbers match: the new device gets the key. */
    fun approveVisitor() { agree?.invoke() }

    /** Closes the page. A device that was waiting for an answer is turned away. */
    fun stopApproving() {
        approving?.cancel()
        _approval.value = null
        val turned = visitor ?: return
        visitor = null
        if (seat != null) scope.launch { runCatching { ask("DELETE", "/v1/devices/$turned") } }
    }

    // ------------------------------------------------------------------ recovery code

    /** A new recovery code, already working; the old one no longer does. Null: the server couldn't be reached. */
    suspend fun newCode(): String? = orNull("Recovery code") {
        refresh()
        val here = checkNotNull(seat)
        val typed = SetupLock.newCode()
        val code = checkNotNull(SetupLock.readCode(typed))
        val wrapped = SetupLock.seal(SetupLock.derive(code, "code"), here.key, "recovery ${here.epoch}")
        ask("PUT", "/v1/code", JSONObject().put("epoch", here.epoch).put("codeProof", SetupLock.derive(code, "code proof").url64()).put("wrappedKey", wrapped.url64()))
        _hasCode.value = true
        typed
    }

    private suspend fun <T : Any> orNull(what: String, work: suspend () -> T): T? = try {
        work()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, "$what: ${e.message}")
        null
    }

    // ------------------------------------------------------------------ the person's devices

    /** The devices that sync, this one first. Null: the server couldn't be reached. */
    suspend fun devices(): List<SetupDevice>? = orNull("Devices") {
        enlist(refresh())
        val here = checkNotNull(seat)
        entries(here)?.second.orEmpty().map { SetupDevice(it.id, it.name, it.addedMs, it.id == here.device) }.sortedByDescending { it.here }
    }

    /** The list and its version, or null when there is none yet. */
    private suspend fun entries(here: Seat): Pair<Long, List<SetupDevices.Entry>>? {
        val saved = try {
            send(here, "GET", "/v1/records/$DEVICES")
        } catch (e: SetupRefused) {
            if (e.error != "nothing-saved") throw e
            return null
        }
        val version = saved.getLong("version")
        check(seat !== here || version >= store.getLong(KEY_LISTED, 0)) { "The server gave an older list than before" }
        return version to SetupDevices.read(open(here, DEVICES, saved))
    }

    private suspend fun send(here: Seat, method: String, path: String, body: JSONObject? = null) =
        checkNotNull(server).ask(method, path, here.private, here.device, body)

    /** Puts this device on the list, unless it is there: looked at again only once the list has changed. */
    private suspend fun enlist(now: JSONObject) {
        val here = checkNotNull(seat)
        val records = now.getJSONArray("records")
        val version = (0 until records.length()).map(records::getJSONObject).firstOrNull { it.getString("name") == DEVICES }?.getLong("version")
        if (version != null && version == store.getLong(KEY_LISTED, 0)) return
        val listed = relist(here) { list ->
            if (list.any { it.id == here.device }) list else list + SetupDevices.Entry(here.device, deviceName(), System.currentTimeMillis(), here.box.public)
        }
        if (seat === here) store.edit().putLong(KEY_LISTED, listed).apply()
    }

    /** Saves the list as [change] makes it, also when another device saves it at the same moment. Returns its version. */
    private suspend fun relist(here: Seat, change: (List<SetupDevices.Entry>) -> List<SetupDevices.Entry>): Long {
        repeat(4) {
            val (version, list) = entries(here) ?: (0L to emptyList())
            val next = change(list)
            if (next.size == list.size) return version
            val body = SetupLock.sealRecord(here.key, SetupDevices.write(next), DEVICES, version + 1, here.epoch).url64()
            try {
                send(here, "PUT", "/v1/records/$DEVICES", JSONObject().put("from", version).put("version", version + 1).put("epoch", here.epoch).put("body", body))
                return version + 1
            } catch (e: SetupRefused) {
                if (e.error != "changed") throw e
            }
        }
        error("The list of devices kept changing")
    }

    private fun deviceName(): String =
        runCatching { android.provider.Settings.Global.getString(context.contentResolver, "device_name") }.getOrNull()?.trim()?.take(60)?.ifEmpty { null } ?: Build.MODEL ?: "TV"

    /**
     * Takes a lost device out: everything is locked anew with a key it never gets. The recovery code stops working, as it
     * opens the old key. False: it couldn't be done now, and nothing changed.
     */
    suspend fun remove(id: String): Boolean = orNull("Removing a device") {
        turning.withLock {
            var unanswered = false
            repeat(5) {
                try {
                    if (removeOnce(id)) return@withLock true
                } catch (e: SetupRefused) {
                    if (e.error != "changed" && e.error != "nothing-saved") throw e // Another device saved meanwhile: from the top
                } catch (e: java.io.IOException) {
                    // It may have happened all the same; the next look tells.
                    if (unanswered) throw e
                    unanswered = true
                }
            }
            false
        }
    } ?: false

    /** False when the key changed while this read what is saved. */
    private suspend fun removeOnce(id: String): Boolean {
        val now = look()
        val here = checkNotNull(seat)
        require(id != here.device)
        val (listVersion, list) = checkNotNull(entries(here))
        if (list.none { it.id == id }) return true
        val staying = list.filter { it.id != id && it.id != here.device }
        val self = list.firstOrNull { it.id == here.device } ?: SetupDevices.Entry(here.device, deviceName(), System.currentTimeMillis(), here.box.public)
        val key = SetupLock.random(32)
        val epoch = here.epoch + 1
        fun locked(name: String, version: Long, text: String) = SetupLock.sealRecord(key, text, name, version, epoch).url64()

        val records = JSONArray()
        records.put(JSONObject().put("name", DEVICES).put("version", listVersion + 1).put("body", locked(DEVICES, listVersion + 1, SetupDevices.write(listOf(self) + staying))))
        val held = now.getJSONArray("records")
        for (name in (0 until held.length()).map { held.getJSONObject(it).getString("name") }) {
            val owner = name.removePrefix("device.").takeIf { it != name }
            if (name == DEVICES || (owner != null && owner != here.device && staying.none { it.id == owner })) continue
            val saved = ask("GET", "/v1/records/$name")
            if (saved.getLong("epoch") != here.epoch) return false
            val version = saved.getLong("version")
            check(name != SHARED || version >= store.getLong(KEY_SEEN, 0)) { "The server gave an older setup than before" }
            val sealedAs = if (name == PREVIOUS) SHARED else name // The server moved it there as it was
            records.put(JSONObject().put("name", name).put("version", version).put("body", locked(sealedAs, version, open(here, sealedAs, saved))))
        }
        // For this device too: should the answer get lost, it finds the new key like the others do.
        val keys = JSONObject()
        for (one in staying) keys.put(one.id, SetupDevices.sealKey(here.key, key, epoch, one.id, one.box).url64())
        keys.put(here.device, SetupDevices.sealKey(here.key, key, epoch, here.device, here.box.public).url64())
        ask("POST", "/v1/key", JSONObject().put("epoch", here.epoch).put("change", now.getLong("change")).put("keyProof", proof(key)).put("keys", keys).put("records", records))
        turn(here, key, epoch)
        store.edit().putLong(KEY_LISTED, listVersion + 1).apply()
        _hasCode.value = false
        return true
    }

    // ------------------------------------------------------------------ the saved copy

    override suspend fun savedCopy(): DriveCopy? {
        val now = refresh()
        orNull("The list of devices") { enlist(now) } // Tried again next time: syncing doesn't wait for it
        repeat(2) {
            val last = store.getLong(KEY_SEEN, 0)
            val saved = try {
                ask("GET", "/v1/records/$SHARED")
            } catch (e: SetupRefused) {
                if (e.error != "nothing-saved") throw e
                check(last == 0L) { "The saved setup is gone" }
                return null
            }
            val here = checkNotNull(seat)
            if (saved.getLong("epoch") == here.epoch) {
                val version = saved.getLong("version")
                check(version >= last) { "The server gave an older setup than before" }
                val data = data(open(here, SHARED, saved))
                store.edit().putLong(KEY_SEEN, version).apply()
                return DriveCopy(version.toString(), data)
            }
            refresh() // Another device changed the key just now
        }
        error("The key kept changing")
    }

    private fun open(here: Seat, name: String, saved: JSONObject): String =
        SetupLock.openRecord(here.key, saved.getString("body").fromUrl64(), name, saved.getLong("version"), saved.getLong("epoch"))

    private fun data(text: String): JSONObject = JSONObject(text).getJSONObject("data")

    override suspend fun saveCopy(from: String?, data: JSONObject): DriveSave {
        val here = checkNotNull(seat)
        val before = from?.toLong() ?: 0L
        val content = JSONObject().put("format", 1).put("savedAt", System.currentTimeMillis()).put("device", Build.MODEL ?: "TV").put("data", data)
        val body = SetupLock.sealRecord(here.key, content.toString(), SHARED, before + 1, here.epoch).url64()
        if (body.length > MAX_BODY) return DriveSave.TOO_BIG
        try {
            ask("PUT", "/v1/records/$SHARED", JSONObject().put("from", before).put("version", before + 1).put("epoch", here.epoch).put("body", body))
        } catch (e: SetupRefused) {
            if (e.error == "changed") return DriveSave.CONFLICT
            throw e
        }
        store.edit().putLong(KEY_SEEN, before + 1).apply()
        return DriveSave.SAVED
    }

    override suspend fun earlierCopy(): JSONObject? = try {
        refresh()
        val saved = ask("GET", "/v1/records/$PREVIOUS")
        data(open(checkNotNull(seat), SHARED, saved))
    } catch (e: SetupRefused) {
        if (e.error != "nothing-saved") throw e
        null
    }

    /** Erases the saved setup for all of the person's devices. */
    override suspend fun deleteCopy() {
        ask("DELETE", "/v1/vault")
        forget(text(R.string.iptv_status_sync_deleted))
    }

    /** Undoes someone's Start Over. */
    fun keep() {
        scope.launch {
            runCatching { ask("POST", "/v1/keep"); _erasedAt.value = null }
                .onFailure { _state.update { it.copy(message = text(R.string.iptv_status_sync_unreachable)) } }
        }
    }

    /** Stops syncing here; the saved setup stays for the other devices. */
    override fun disconnect() {
        val here = seat ?: return
        forget(null)
        scope.launch {
            runCatching { relist(here) { list -> list.filter { it.id != here.device } } }
            runCatching { send(here, "POST", "/v1/leave") }
        }
    }

    private companion object {
        const val TAG = "SetupVault"
        const val KEY_SEAT = "seat"
        const val KEY_SEEN = "seen_version"
        /** The version of the list of devices this one last found itself on. */
        const val KEY_LISTED = "listed_version"
        const val SHARED = "shared"
        const val PREVIOUS = "shared.previous"
        const val DEVICES = "devices"
        const val POINT = 65
        const val REPLY = POINT + 32
        const val MAX_BODY = 1_900_000
        /** A little less than the server's ten minutes. */
        const val ASK_AGAIN_MS = 9 * 60_000L
    }
}

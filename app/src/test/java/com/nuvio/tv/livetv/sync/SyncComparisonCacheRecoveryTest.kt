package com.nuvio.tv.livetv.sync

import com.nuvio.tv.settings.sharing.AccountSwitches
import com.nuvio.tv.settings.sharing.SharingPolicy
import com.nuvio.tv.settings.sharing.SharingRules
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import com.nuvio.tv.livetv.data.LiveTvPreferences
import com.nuvio.tv.livetv.data.LiveTvRepository
import com.nuvio.vpn.android.VpnBackup
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.Runs
import io.mockk.spyk
import io.mockk.unmockkStatic
import java.io.File
import java.io.IOException
import java.lang.reflect.InvocationTargetException
import java.security.MessageDigest
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Local comparison files are optional; the real sync owners must survive their failure. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SyncComparisonCacheRecoveryTest {
    @get:Rule val temporary = TemporaryFolder()
    private lateinit var context: Context
    private lateinit var prefs: LiveTvPreferences
    private lateinit var local: JSONObject
    private val applied = mutableListOf<JSONObject>()
    private val owners = mutableListOf<Any>()
    private val clients = mutableListOf<OkHttpClient>()
    private var cryptoMocked = false
    private val account = MutableStateFlow<DriveAccount?>(DriveAccount("account-a", null))
    private val removed = setOf("removed", "removed-guide", "readded", "readded-guide")

    @Before fun setUp() {
        // As the app does at start: sharing choices saved in memory for the test.
        com.nuvio.tv.settings.sharing.SharingPolicy.install(null) { true }
        // Host tests do not package the app's string resources. Keep status reporting real,
        // with stable labels instead of depending on an Android resource APK.
        val application = RuntimeEnvironment.getApplication()
        val statusResources = object : Resources(application.assets, application.resources.displayMetrics, application.resources.configuration) {
            override fun getText(id: Int): CharSequence = "fixture-status-$id"
        }
        context = object : ContextWrapper(RuntimeEnvironment.getApplication()) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = temporary.root
            override fun getResources(): Resources = statusResources
            override fun createConfigurationContext(configuration: Configuration): Context = this
        }
        for (name in listOf("livetv_drive_sync", "livetv_cloud_sync")) {
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
        local = setup(listOf("local", "shared", "readded"), listOf("local-guide", "shared-guide", "readded-guide"))
        prefs = mockk()
        coEvery { prefs.exportForSync() } answers { copy(local) }
        coEvery { prefs.removedSourceIds() } returns removed
        coEvery { prefs.forgetRemovedSources(any()) } just Runs
        every { prefs.syncHasSources(any()) } answers {
            firstArg<JSONObject?>()?.let { data -> ids(data, "playlists").isNotEmpty() || ids(data, "epg_sources").isNotEmpty() } == true
        }
    }

    @After fun tearDown() {
        SharingPolicy.install(null) { true }
        owners.forEach { (field(it, "scope") as CoroutineScope).cancel() }
        clients.forEach { it.dispatcher.executorService.shutdownNow(); it.connectionPool.evictAll() }
        resetCrypto()
    }

    @Test fun `missing and valid legacy caches retain existing account boundaries`() {
        val drive = newDrive()
        val cloud = newCloud(drive)
        cloudStore().edit().putString("base_user", "account-a").commit()
        assertNull(read(cloud, "account-a"))
        val legacy = setup(listOf("saved"), listOf("saved-guide"))
            .put("usenet_sources_v1_p2", entry("legacy-synthetic-configuration"))
        cache(cloud).writeText(legacy.toString())
        assertEquals(legacy.toString(), read(cloud, "account-a").toString())
        assertNull(read(cloud, "account-b"))
    }

    @Test fun `corrupt JSON and damaged ciphertext become absent caches`() {
        val drive = newDrive()
        val cloud = newCloud(drive)
        cloudStore().edit().putString("base_user", "account-a").commit()
        for (damaged in listOf("not JSON", """{"usenet_sources_v1_p2":{"localEncrypted":"damaged","iv":"AAAA"}}""")) {
            cache(cloud).writeText(damaged)
            assertNull(read(cloud, "account-a"))
        }
    }

    @Test fun `an unavailable keystore key does not escape the cache reader`() {
        val drive = newDrive()
        val cloud = newCloud(drive)
        cloudStore().edit().putString("base_user", "account-a").commit()
        mockkStatic(VpnBackup::class)
        cryptoMocked = true
        every { VpnBackup.openCache(any<String>()) } throws IOException("Synthetic cache key unavailable")
        val sealed = """{"usenet_sources_v1_p2":{"localEncrypted":"opaque","iv":"opaque"}}"""
        cache(cloud).writeText(sealed)
        assertNull(read(cloud, "account-a"))
    }

    @Test fun `first-time recovery honors removals even when a source family is absent`() {
        val drive = newDrive()
        val remote = setup(listOf("removed", "remote"), listOf("removed-guide", "remote-guide"))
            .put("usenet_sources_v1_p2", entry("retained-configuration"))
        for (preferLocal in listOf(false, true)) {
            for (emptyLocal in listOf(JSONObject(), setup(emptyList(), emptyList()))) {
                val merged = drive.merge(null, emptyLocal, remote, preferLocal, removed)
                assertEquals(setOf("remote"), ids(merged, "playlists"))
                assertEquals(setOf("remote-guide"), ids(merged, "epg_sources"))
                assertEquals("retained-configuration", merged.getJSONObject("usenet_sources_v1_p2").getString("v"))
            }
            val readded = setup(listOf("readded"), listOf("readded-guide"))
            val merged = drive.merge(null, readded, JSONObject(), preferLocal, removed)
            assertEquals(setOf("readded"), ids(merged, "playlists"))
            assertEquals(setOf("readded-guide"), ids(merged, "epg_sources"))
        }
    }

    @Test fun `filesystem read and write failures leave sync bookkeeping usable`() {
        val drive = newDrive()
        val cloud = newCloud(drive)
        cloudStore().edit().putString("base_user", "account-a").commit()
        cache(cloud).mkdir()
        File(cache(cloud), "occupied").writeText("keep") // Also refuses best-effort deletion.
        assertNull(read(cloud, "account-a"))
        suspendInvoke<Unit>(cloud, "saved", "account-a", copy(local), removed)
        assertNull(read(cloud, "account-a"))
        assertFalse(cloudStore().contains("base_user"))
        assertSuccessfulCloudBookkeeping()
        coVerify(exactly = 1) { prefs.forgetRemovedSources(removed) }
    }

    @Test fun `failed Cloud sealing never relabels an undeletable cache from another account`() {
        account.value = DriveAccount("current-account", null)
        val drive = newDrive()
        val cloud = newCloud(drive)
        val old = setup(listOf("previous-account"), emptyList())
        cache(cloud).writeText(old.toString())
        cloudStore().edit().putString("base_user", "previous-account").commit()
        every { cloud["baseFile"]() } returns UndeletableFile(cache(cloud))
        failSealing()
        suspendInvoke<Unit>(cloud, "saved", "current-account", copy(local), removed)
        assertEquals(old.toString(), cache(cloud).readText())
        assertFalse(cloudStore().contains("base_user"))
        val reopened = newCloud(drive)
        assertNull(read(reopened, "previous-account"))
        assertNull(read(reopened, "current-account"))
        assertSuccessfulCloudBookkeeping()
        coVerify(exactly = 1) { prefs.forgetRemovedSources(removed) }
        resetCrypto()
        suspendInvoke<Unit>(reopened, "saved", "current-account", copy(local), emptySet<String>())
        assertEquals(local.toString(), read(newCloud(drive), "current-account").toString())
        assertNull(read(newCloud(drive), "previous-account"))
    }

    @Test fun `account VPN toggle pushes current selection and keeps edits private while off`() {
        val key = "vpn_profiles_v1"
        fun profile(id: String) = entry("""{"profiles":[{"protocol":"OPENVPN","id":"$id"}],"selected":"$id"}""")
        fun select(rules: SharingRules) = SharingPolicy.install(rules.encode()) { true }
        val prior = SharingPolicy.current
        val server = FakeDrive(copy(local).put(key, profile("old")))
        fun sync() {
            val cloud = newCloud(newDrive(server))
            suspendInvoke<Unit>(cloud, "reconcileAndReport", "account-a", null)
            assertFalse(local.has(AccountSwitches.KEY))
        }
        try {
            select(AccountSwitches.choosePart(SharingRules(), "VPN", true))
            local.put(key, profile("new"))
            sync()
            assertEquals(profile("new").getString("v"), server.data.getJSONObject(key).getString("v"))
            val enabled = SharingPolicy.current
            // Model a second edit after an ordinary successful sync. Seed the agreed copy
            // explicitly because this host does not have a production Android Keystore.
            cache(newCloud(newDrive())).writeText(server.data.toString())
            cloudStore().edit().putString("base_user", "account-a").commit()
            local.put(key, profile("updated"))
            sync()
            assertEquals(profile("updated").getString("v"), server.data.getJSONObject(key).getString("v"))
            select(AccountSwitches.choosePart(enabled, "VPN", false))
            local.put(key, profile("private"))
            sync()
            assertEquals(profile("updated").getString("v"), server.data.getJSONObject(key).getString("v"))
            val disabled = SharingPolicy.current
            select(enabled)
            local.put(key, profile("offline"))
            sync()
            assertEquals(false, AccountSwitches.part(SharingPolicy.current, "VPN"))
            assertEquals(profile("offline").getString("v"), local.getJSONObject(key).getString("v"))
            assertEquals(profile("updated").getString("v"), server.data.getJSONObject(key).getString("v"))
            local.put(key, profile("private"))
            select(AccountSwitches.choosePart(disabled, "VPN", true))
            sync()
            assertEquals(profile("private").getString("v"), server.data.getJSONObject(key).getString("v"))

            // A peer that was offline for the off/on cycle must take the newly shared value.
            select(enabled)
            local.put(key, profile("old"))
            cloudStore().edit().clear().commit()
            sync()
            assertEquals(profile("private").getString("v"), local.getJSONObject(key).getString("v"))
            assertEquals(profile("private").getString("v"), server.data.getJSONObject(key).getString("v"))
        } finally {
            select(prior)
        }
    }

    @Test fun `turning VPN sync on from a device with no VPNs never empties the other list, removing the last one does`() {
        val key = "vpn_profiles_v1"
        val none = entry("""{"version":1,"profiles":[]}""")
        val some = entry("""{"version":1,"profiles":[{"protocol":"WIREGUARD","id":"a"}],"selected":"a"}""")
        fun select(rules: SharingRules) = SharingPolicy.install(rules.encode()) { true }
        fun value(data: JSONObject) = data.getJSONObject(key).getString("v")
        val prior = SharingPolicy.current
        val turnedOn = AccountSwitches.choosePart(SharingRules(), "VPN", true)
        try {
            // Turned on here, where there are none: the saved list comes to this device.
            var server = FakeDrive(copy(local).put(key, copy(some)))
            select(turnedOn)
            local.put(key, copy(none))
            suspendInvoke<Unit>(newCloud(newDrive(server)), "reconcileAndReport", "account-a", null)
            assertEquals(some.getString("v"), value(server.data))
            assertEquals(some.getString("v"), value(local))

            // Turned on by another device with none, which saved its empty list: this device's list stays and is saved.
            cloudStore().edit().clear().commit()
            server = FakeDrive(copy(local).put(key, copy(none))
                .put(AccountSwitches.KEY, entry(AccountSwitches.encode(turnedOn))))
            select(SharingRules())
            local.put(key, copy(some))
            suspendInvoke<Unit>(newCloud(newDrive(server)), "reconcileAndReport", "account-a", null)
            assertEquals(some.getString("v"), value(server.data))
            assertEquals(some.getString("v"), value(local))

            // Both agreed on the list, then its last VPN was removed here: it goes on the others too.
            val cloud = newCloud(newDrive(server))
            cache(cloud).writeText(server.data.toString())
            cloudStore().edit().putString("base_user", "account-a").commit()
            local.put(key, copy(none))
            suspendInvoke<Unit>(cloud, "reconcileAndReport", "account-a", null)
            assertEquals(none.getString("v"), value(server.data))
        } finally {
            select(prior)
        }
    }

    @Test fun `automatic Cloud reconciliation completes merge and acknowledgments after cache failures`() {
        val server = FakeDrive(remote())
        val drive = newDrive(server)
        val cloud = newCloud(drive)
        cloudStore().edit().putString("base_user", "account-a").commit()
        cache(cloud).writeText("damaged comparison cache")
        failSealing()
        suspendInvoke<Unit>(cloud, "reconcileAndReport", "account-a", null)
        assertEquals(1, server.saves)
        assertSourcesMerged(server.data)
        assertSourcesMerged(applied.single())
        assertSuccessfulCloudBookkeeping()
        assertFalse(cloud.state.value.busy)
        assertEquals(cloudStore().getLong("last_sync", -1), cloud.state.value.lastSyncMs)
        assertFalse(cloudStore().contains("base_user"))
        assertNull(read(cloud, "account-a"))
        coVerify(exactly = 1) { prefs.forgetRemovedSources(removed) }
    }

    @Test fun `account sync saves seek choices without a playlist and restores a fresh installation`() {
        // This fixture models the old seek keys with sharing explicitly enabled.
        // A fresh install without an opt-in keeps performance preferences local.
        val fields = com.nuvio.tv.settings.sharing.SharingCatalog.byOwner.getValue("shared:seek_thumbnails")
        SharingPolicy.install(SharingRules(sync = fields.associate { it.id to true }).encode()) { true }
        local = JSONObject().put("seek_thumbs_enabled", JSONObject().put("t", "b").put("v", true))
            .put("seek_thumbs_include_4k", JSONObject().put("t", "b").put("v", false))
            .put("seek_thumbs_when", entry("SEEKING"))
            .put("seek_thumbs_storage_mb", JSONObject().put("t", "i").put("v", 250))
            .put("vpn_profiles_v1", entry("""{"profiles":[]}"""))
        val choices = CloudPreferencePatch.onlyChoices(local)
        val server = FakeDrive(null)
        fun cloud() = newCloud(newDrive(server))
        suspendInvoke<Unit>(cloud(), "decideFirstTime", "account-a", true)
        assertEquals(choices.toString(), server.data.toString())
        assertEquals(1, server.saves)

        cloudStore().edit().clear().commit()
        local = JSONObject().put("group_playlist_headings", JSONObject().put("t", "b").put("v", true))
        val fresh = cloud()
        suspendInvoke<Unit>(fresh, "decideFirstTime", "account-a", false)
        choices.keys().forEach { key ->
            assertEquals(choices.get(key).toString(), applied.single().get(key).toString())
        }
        assertTrue(applied.single().has("group_playlist_headings"))
        assertEquals(1, server.saves)
        assertNull(fresh.state.value.prompt)
    }

    @Test fun `a failed or damaged read never leads to a save`() {
        for (damage in listOf<(FakeDrive) -> Unit>({ it.failReads = true }, { it.damaged = true })) {
            val server = FakeDrive(remote()).also(damage)
            val cloud = newCloud(newDrive(server))
            suspendInvoke<Unit>(cloud, "reconcileAndReport", "account-a", null)
            assertEquals(0, server.saves)
            assertTrue(applied.isEmpty())
            assertFalse(cloudStore().contains("last_sync"))
            assertFalse(cloud.state.value.busy)
            assertNotNull(cloud.state.value.message)
        }
        coVerify(exactly = 0) { prefs.forgetRemovedSources(any()) }
    }

    @Test fun `a device that saved in between is combined with, not replaced`() {
        val server = FakeDrive(remote())
        server.beforeSave = { server.replace(setup(listOf("other-tv"), listOf("other-guide"))) }
        val cloud = newCloud(newDrive(server))
        suspendInvoke<Unit>(cloud, "reconcileAndReport", "account-a", null)
        assertTrue("other-tv" in ids(server.data, "playlists"))
        assertTrue("local" in ids(server.data, "playlists"))
        assertTrue("other-guide" in ids(local, "epg_sources"))
    }

    @Test fun `changing accounts while the setup request is in flight discards the response`() {
        val server = FakeDrive(remote())
        val drive = newDrive(server)
        val cloud = newCloud(drive)
        server.onRequest = { account.value = DriveAccount("account-b", null) }
        suspendInvoke<Unit>(cloud, "reconcileAndReport", "account-a", null)
        assertTrue(applied.isEmpty())
        assertEquals(0, server.saves)
        assertFalse(cloudStore().contains("base_user"))
        assertFalse(cloudStore().contains("last_sync"))
        coVerify(exactly = 0) { prefs.forgetRemovedSources(any()) }
        assertNull(read(cloud, "account-b"))
    }

    @Test fun `coming back to the app checks once, and a failed check is tried again`() {
        val server = FakeDrive(remote())
        val cloud = newCloud(newDrive(server))
        setField(cloud, "userId", "account-a")
        cloudStore().edit().putBoolean("enabled_account-a", true).commit()
        server.failReads = true
        runBlocking { cloud.checkOnReturn(retryAfterMs = 0) }
        assertTrue(applied.isEmpty())
        server.failReads = false
        runBlocking { cloud.checkOnReturn(retryAfterMs = 0) }
        assertEquals(1, applied.size)
        assertSourcesMerged(local)
        // Checked a moment ago: coming back again asks Drive nothing.
        server.onRequest = { fail("Drive was asked again") }
        val before = cloudStore().getLong("last_sync", -1)
        runBlocking { cloud.checkOnReturn(retryAfterMs = 0) }
        assertEquals(before, cloudStore().getLong("last_sync", -1))
        assertNull(cloud.state.value.message?.takeIf { it.startsWith("Couldn") })
    }

    @Test fun `coming back to the app checks nothing while syncing is off`() {
        val server = FakeDrive(remote())
        val cloud = newCloud(newDrive(server))
        setField(cloud, "userId", "account-a")
        cloudStore().edit().putBoolean("enabled_account-a", false).commit()
        runBlocking { cloud.checkOnReturn(retryAfterMs = 0) }
        assertTrue(applied.isEmpty())
        assertEquals(0, server.saves)
    }

    // ------------------------------------------------------------------ moving to our own server

    private fun newVault(signedIn: Boolean = true, id: String? = "vault_a") = mockk<SetupVault>(relaxed = true) {
        every { state } returns MutableStateFlow(DriveSyncState(available = true))
        every { this@mockk.account } returns MutableStateFlow(id?.let { DriveAccount(it, null) })
        every { this@mockk.signedIn } returns signedIn
    }

    @Test fun `an emptied device gets the last synced copy back before it saves anything new`() {
        val cloud = LiveTvCloudSync(context, prefs, newDrive().also { every { it.account } returns MutableStateFlow(null) }, newVault()).also { owners += it }
        cache(cloud).writeText(setup(listOf("mine", "removed"), listOf("my-guide")).toString())
        cloudStore().edit().putString("base_user", "nuvio-account").commit()
        local = setup(emptyList(), emptyList())
        suspendInvoke<Unit>(cloud, "bringOlderCopy", "vault_a")
        assertEquals(setOf("mine"), ids(local, "playlists"))
        assertEquals(1, applied.size)
        suspendInvoke<Unit>(cloud, "bringOlderCopy", "vault_a")
        assertEquals("only once", 1, applied.size)
    }

    @Test fun `a device with a setup keeps it, and an old copy brings nothing back`() {
        val cloud = LiveTvCloudSync(context, prefs, newDrive().also { every { it.account } returns MutableStateFlow(null) }, newVault()).also { owners += it }
        cache(cloud).writeText(setup(listOf("long-gone"), emptyList()).toString())
        cloudStore().edit().putString("base_user", "nuvio-account").commit()
        suspendInvoke<Unit>(cloud, "bringOlderCopy", "vault_a")
        assertTrue(applied.isEmpty())
    }

    @Test fun `what other devices saved in Google Drive comes along, and Drive keeps its file`() {
        val server = FakeDrive(remote())
        val cloud = LiveTvCloudSync(context, prefs, newDrive(server), newVault()).also { owners += it }
        cloudStore().edit().putBoolean("enabled_account-a", true).commit()
        suspendInvoke<Unit>(cloud, "bringOlderCopy", "vault_a")
        assertSourcesMerged(local)
        assertEquals(0, server.saves)
    }

    @Test fun `only someone signed in who never synced is asked`() {
        fun asks(signedIn: Boolean = true) = LiveTvCloudSync(context, prefs, newDrive(), newVault(signedIn, id = null)).also { owners += it }.needsAsking()
        assertTrue(asks())
        assertFalse(asks(signedIn = false))
        cloudStore().edit().putBoolean("enabled_0b5e-nuvio", true).commit()
        assertFalse(asks())
    }

    private fun newDrive(server: FakeDrive = FakeDrive(null)): LiveTvDriveSync {
        driveStore().edit().putString("refresh_token", "synthetic-refresh-token").remove("file_id").commit()
        val real = LiveTvDriveSync(context, prefs, mockk<LiveTvRepository>())
        setField(real, "accessToken", "synthetic-access-token")
        setField(real, "accessTokenExpiresAt", System.currentTimeMillis() + 3_600_000L)
        transport(real, server)
        val owner = spyk(real, recordPrivateCalls = true)
        owners += owner
        every { owner.account } returns account
        coEvery { owner.applyLocally(any(), any()) } answers {
            copy(firstArg<JSONObject>()).also { applied += it; local = it }
            Unit
        }
        return owner
    }

    private fun newCloud(drive: LiveTvDriveSync): LiveTvCloudSync =
        spyk(LiveTvCloudSync(context, prefs, drive), recordPrivateCalls = true).also { owners += it }

    /** Answers every request in memory; no socket, DNS or Google call happens. */
    private fun transport(owner: Any, server: FakeDrive) {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(server.answer(chain.request()).toResponseBody("application/json".toMediaType())).build()
        }.build()
        clients += client
        setField(owner, "http", client)
    }

    /** One file in a pretend Google Drive ([DriveSetupFileTest] covers the file's own rules). */
    private inner class FakeDrive(start: JSONObject?) {
        private var content: JSONObject? = start?.let { envelope(it) }
        private var version = 1
        val data: JSONObject get() = checkNotNull(content).getJSONObject("data")
        var saves = 0
        var failReads = false
        var damaged = false
        var beforeSave: (() -> Unit)? = null
        var onRequest: () -> Unit = {}
        private var reads = 0

        fun replace(data: JSONObject) { content = envelope(data); version++ }

        fun answer(request: Request): String {
            onRequest()
            val path = request.url.encodedPath
            if (request.method != "GET") {
                val sent = Buffer().also { request.body!!.writeTo(it) }.readUtf8()
                content = JSONObject(if (request.method == "POST") sent.substring(sent.indexOf("{\"format\"")).substringBeforeLast("}") + "}" else sent)
                version++; saves++
                return """{"id":"file"}"""
            }
            if (failReads) throw IOException("Interrupted read")
            return when {
                path.endsWith("/files") -> if (content == null) """{"files":[]}""" else """{"files":[{"id":"file"}]}"""
                request.url.queryParameter("alt") == "media" -> if (damaged) """{"data":"wrong type"}""" else content.toString()
                else -> {
                    // The second look at the version is the one just before a save.
                    if (++reads == 2) beforeSave?.invoke()
                    """{"headRevisionId":"$version"}"""
                }
            }
        }
    }

    private fun assertSuccessfulCloudBookkeeping() {
        assertTrue(cloudStore().contains("last_sync"))
        assertEquals(sha(local.toString()), cloudStore().getString("local_hash", null))
        assertFalse(cloudStore().getBoolean("sync_part_fresh_BEHAVIOR", true))
    }

    private fun assertSourcesMerged(data: JSONObject) {
        assertEquals(setOf("local", "shared", "readded", "remote"), ids(data, "playlists"))
        assertEquals(setOf("local-guide", "shared-guide", "readded-guide", "remote-guide"), ids(data, "epg_sources"))
    }

    private fun remote() = setup(listOf("remote", "shared", "removed"), listOf("remote-guide", "shared-guide", "removed-guide"))
    private fun envelope(data: JSONObject) = JSONObject().put("data", data).put("deviceId", "other-device").put("savedAt", 42)
    private fun setup(playlists: List<String>, guides: List<String>) = JSONObject()
        .put("playlists", entry(JSONArray(playlists.map { JSONObject().put("id", it) }).toString()))
        .put("epg_sources", entry(JSONArray(guides.map { JSONObject().put("id", it) }).toString()))
    private fun entry(value: String) = JSONObject().put("t", "str").put("v", value)
    private fun copy(data: JSONObject) = JSONObject(data.toString())
    private fun ids(data: JSONObject, key: String): Set<String> = data.optJSONObject(key)?.optString("v")
        ?.takeIf { it.isNotBlank() }?.let { raw -> JSONArray(raw).let { array -> (0 until array.length()).map { array.getJSONObject(it).getString("id") }.toSet() } }.orEmpty()
    private fun cache(@Suppress("UNUSED_PARAMETER") owner: LiveTvCloudSync) = File(context.filesDir, "livetv_cloud_base.json")
    private fun driveStore() = context.getSharedPreferences("livetv_drive_sync", Context.MODE_PRIVATE)
    private fun cloudStore() = context.getSharedPreferences("livetv_cloud_sync", Context.MODE_PRIVATE)
    private fun read(owner: Any, vararg arguments: Any?) = invoke(owner, "readBase", *arguments) as JSONObject?
    private fun sha(value: String) = MessageDigest.getInstance("SHA-256").digest(value.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun failSealing() {
        mockkStatic(VpnBackup::class)
        cryptoMocked = true
        every { VpnBackup.sealCache(any<String>()) } throws IOException("Synthetic cache key unavailable")
    }
    private fun resetCrypto() { if (cryptoMocked) { unmockkStatic(VpnBackup::class); cryptoMocked = false } }
    private class UndeletableFile(file: File) : File(file.path) { override fun delete() = false }

    private fun field(owner: Any, name: String): Any? = owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(owner)
    private fun setField(owner: Any, name: String, value: Any) = owner.javaClass.getDeclaredField(name).apply { isAccessible = true }.set(owner, value)
    private fun method(owner: Any, name: String, count: Int) = owner.javaClass.declaredMethods.single { it.name == name && it.parameterCount == count }.apply { isAccessible = true }
    private fun invoke(owner: Any, name: String, vararg arguments: Any?): Any? = try {
        method(owner, name, arguments.size).invoke(owner, *arguments)
    } catch (wrapped: InvocationTargetException) { throw wrapped.targetException }
    private fun <T> suspendInvoke(owner: Any, name: String, vararg arguments: Any?): T = runBlocking {
        suspendCoroutineUninterceptedOrReturn<T> { continuation ->
            try { method(owner, name, arguments.size + 1).invoke(owner, *arguments, continuation) }
            catch (wrapped: InvocationTargetException) { throw wrapped.targetException }
        }
    }
}

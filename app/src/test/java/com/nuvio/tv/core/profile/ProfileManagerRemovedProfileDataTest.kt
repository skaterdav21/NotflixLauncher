package com.nuvio.tv.core.profile

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.tv.cachedNextUp
import com.nuvio.tv.data.local.ContinueWatchingEnrichmentCache
import com.nuvio.tv.data.local.ProfileDataStore
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import com.nuvio.tv.data.watchstats.WatchStatsRepository
import com.nuvio.tv.domain.model.UserProfile
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class ProfileManagerRemovedProfileDataTest {

    private lateinit var tempDir: File
    private lateinit var context: Context
    private lateinit var profileDataStore: ProfileDataStore
    private lateinit var factory: ProfileDataStoreFactory
    private lateinit var credentialStore: ProfileScopedCredentialStore
    private lateinit var watchStats: WatchStatsRepository
    private lateinit var manager: ProfileManager
    private val storedProfiles = MutableStateFlow(listOf(profile(1), profile(2), profile(3)))
    private val pendingIds = mutableSetOf<String>()

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("profile_manager_test").toFile()
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { editor.putStringSet("ids", any()) } answers {
            pendingIds.clear(); pendingIds += secondArg<Set<String>>(); editor
        }
        val prefs = mockk<SharedPreferences>(relaxed = true) {
            every { getStringSet("ids", any()) } answers { pendingIds.toSet() }
            every { edit() } returns editor
        }
        context = mockk<Context>(relaxed = true) {
            every { filesDir } returns tempDir
            every { getExternalFilesDir(any()) } returns null
        }
        profileDataStore = mockk<ProfileDataStore>(relaxed = true) {
            every { profilesList } returns storedProfiles
            every { activeProfileId } returns flowOf(1)
            every { hasEverSelectedProfile } returns flowOf(true)
            every { rememberLastProfileEnabled } returns flowOf(false)
            every { confirmExitEnabled } returns flowOf(false)
            every { startupSplashEnabled } returns flowOf(true)
        }
        coEvery { profileDataStore.replaceAllProfiles(any()) } answers { storedProfiles.value = firstArg() }
        coEvery { profileDataStore.deleteProfile(any()) } answers {
            storedProfiles.value = storedProfiles.value.filterNot { it.id == firstArg<Int>() }
        }
        coEvery { profileDataStore.upsertProfile(any()) } answers { storedProfiles.value += firstArg<UserProfile>() }
        factory = mockk(relaxed = true)
        credentialStore = mockk(relaxed = true)
        watchStats = mockk(relaxed = true)
        manager = ProfileManager(profileDataStore, factory, setOf(credentialStore), context, watchStats)
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `profiles removed on another device lose their local data`() = runTest {
        val removed = profileFiles(2)
        val kept = profileFiles(3) + file("datastore/library_preferences.preferences_pb")

        manager.replaceAllProfiles(listOf(profile(1), profile(3)))

        removed.forEach { assertFalse("${it.path} should be deleted", it.exists()) }
        kept.forEach { assertTrue("${it.path} should be kept", it.exists()) }
        verify(exactly = 1) { credentialStore.removeProfile(2) }
        verify(exactly = 0) { credentialStore.removeProfile(3) }
        coVerify(exactly = 1) { factory.clearProfile(2) }
        coVerify(exactly = 1) { watchStats.clearProfile(2) }
    }

    @Test
    fun `a profile created here survives a server pull that does not have it yet`() = runTest {
        manager.profiles.first { it.size == 3 }
        val created = requireNotNull(manager.createProfile("Kids", "#E50914"))

        assertTrue(manager.replaceAllProfiles(listOf(profile(1), profile(2), profile(3))))
        assertTrue(storedProfiles.value.any { it.id == created.id })
        verify(exactly = 0) { credentialStore.removeProfile(created.id) }

        // Once the server lists it, it is no longer pending and nothing needs pushing.
        assertFalse(manager.replaceAllProfiles(storedProfiles.value))
        assertEquals(emptySet<Int>(), manager.pendingCreatedProfileIds())
    }

    @Test
    fun `profiles added on another device are not treated as deleted`() = runTest {
        manager.replaceAllProfiles(listOf(profile(1), profile(2), profile(3), profile(4)))

        verify(exactly = 1) { factory.markProfileCreated(4) }
        coVerify(exactly = 1) { factory.prepareAppearanceProfile(4) }
        verify(exactly = 0) { credentialStore.removeProfile(any()) }
        coVerify(exactly = 0) { factory.clearProfile(any()) }
        coVerify(exactly = 0) { watchStats.clearProfile(any()) }
    }

    @Test
    fun `deleting a profile removes its shadow copies and Continue Watching cache`() = runTest {
        manager.profiles.first { profiles -> profiles.any { it.id == 2 } }
        val removed = profileFiles(2)
        val kept = profileFiles(3)

        manager.deleteProfile(2)

        removed.forEach { assertFalse("${it.path} should be deleted", it.exists()) }
        kept.forEach { assertTrue("${it.path} should be kept", it.exists()) }
        verify(exactly = 1) { credentialStore.removeProfile(2) }
    }

    @Test
    fun `new local profile prepares only its own appearance before publication`() = runTest {
        manager.profiles.first { it.size == 3 }
        val created = manager.createProfile("New", "#1E88E5")
        assertTrue(created?.id == 4)
        coVerify(exactly = 1) { factory.prepareAppearanceProfile(4) }
        coVerify(exactly = 0) { factory.prepareAppearanceProfile(1) }
    }

    @Test
    fun `a sync listing an id whose local delete has not finished lets that profile's writes through`() = runTest {
        val realFactory = ProfileDataStoreFactory(context)
        val manager = ProfileManager(profileDataStore, realFactory, setOf(credentialStore), context, watchStats)
        realFactory.clearProfile(3)

        manager.replaceAllProfiles(listOf(profile(1), profile(2), profile(3)))

        assertFalse(realFactory.isProfileDeleted(3))
    }

    @Test
    fun `a profile reusing a deleted id has its writes stored from the moment a sync lists it`() = runTest {
        val realFactory = ProfileDataStoreFactory(context)
        val manager = ProfileManager(profileDataStore, realFactory, setOf(credentialStore), context, watchStats)
        val cache = ContinueWatchingEnrichmentCache(context, manager)
        manager.profiles.first { profiles -> profiles.any { it.id == 3 } }
        manager.deleteProfile(3)
        assertTrue(realFactory.isProfileDeleted(3))
        coEvery { profileDataStore.replaceAllProfiles(any()) } coAnswers {
            storedProfiles.value = firstArg()
            cache.saveNextUpSnapshot(listOf(cachedNextUp("tt_new_profile_3")), force = true, profileId = 3)
        }

        manager.replaceAllProfiles(listOf(profile(1), profile(2), profile(3)))

        assertEquals(listOf("tt_new_profile_3"), cache.getNextUpSnapshot(3).map { it.contentId })
    }

    @Test
    fun `a profile delete finishes when its caller is cancelled after the data started going`() = runBlocking {
        val clearing = CompletableDeferred<Unit>()
        val releaseClear = CompletableDeferred<Unit>()
        val markedDeleted = ConcurrentHashMap.newKeySet<Int>()
        val gatedFactory = mockk<ProfileDataStoreFactory>(relaxed = true) {
            coEvery { clearProfile(2) } coAnswers { markedDeleted += 2; clearing.complete(Unit); releaseClear.await() }
            every { isProfileDeleted(any()) } answers { firstArg<Int>() in markedDeleted }
        }
        val manager = ProfileManager(profileDataStore, gatedFactory, setOf(credentialStore), context, watchStats)
        manager.profiles.first { profiles -> profiles.any { it.id == 2 } }

        val deletion = launch(Dispatchers.Default) { manager.deleteProfile(2) }
        clearing.await()
        deletion.cancel()
        releaseClear.complete(Unit)
        deletion.join()

        assertTrue(manager.isProfileDeleted(2))
        assertTrue(storedProfiles.value.none { it.id == 2 })
        coVerify(exactly = 1) { profileDataStore.deleteProfile(2) }
    }

    @Test
    fun `a removed profile's credentials and files are removed on the manager's dispatcher`() = runBlocking {
        val io = Executors.newSingleThreadExecutor { Thread(it, "profile-io") }.asCoroutineDispatcher()
        try {
            val removedOn = ConcurrentHashMap<String, String>()
            fun record(step: String) { removedOn[step] = Thread.currentThread().name.substringBefore(" @coroutine") }
            every { credentialStore.removeProfile(any()) } answers { record("credentials ${firstArg<Int>()}") }
            coEvery { factory.clearProfile(any()) } coAnswers { record("files ${firstArg<Int>()}") }
            val manager = ProfileManager(profileDataStore, factory, setOf(credentialStore), context, io, watchStats)
            manager.profiles.first { profiles -> profiles.any { it.id == 2 } }

            manager.deleteProfile(2)
            manager.replaceAllProfiles(listOf(profile(1)))

            assertEquals(listOf("credentials 2", "files 2", "credentials 3", "files 3").associateWith { "profile-io" }, removedOn.toMap())
        } finally {
            io.close()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a sync that lands during a local delete never leaves the id unlisted and unmarked`() = runTest {
        val realFactory = ProfileDataStoreFactory(context)
        val manager = ProfileManager(profileDataStore, realFactory, setOf(credentialStore), context, StandardTestDispatcher(testScheduler), watchStats)
        val unlisting = CompletableDeferred<Unit>()
        val releaseUnlist = CompletableDeferred<Unit>()
        coEvery { profileDataStore.deleteProfile(2) } coAnswers {
            unlisting.complete(Unit)
            releaseUnlist.await()
            storedProfiles.value = storedProfiles.value.filterNot { it.id == 2 }
        }
        advanceUntilIdle()
        assertTrue(manager.profiles.value.any { it.id == 2 })

        val deletion = launch { manager.deleteProfile(2) }
        try {
            unlisting.await()
            assertTrue(realFactory.isProfileDeleted(2))
            val sync = launch { manager.replaceAllProfiles(listOf(profile(1), profile(2), profile(3))) }
            runCurrent()
            releaseUnlist.complete(Unit)
            advanceUntilIdle()
            assertTrue(deletion.isCompleted && sync.isCompleted)
            assertTrue(storedProfiles.value.any { it.id == 2 } != realFactory.isProfileDeleted(2))
        } finally {
            releaseUnlist.complete(Unit)
        }
    }

    private fun profileFiles(id: Int) = listOf(
        "datastore/library_preferences_p$id.preferences_pb",
        "datastore/library_preferences_p$id.preferences_pb.bak",
        "datastore/trakt_auth_store_p$id.preferences_pb.bak",
        "datastore/trakt_auth_store_p$id.preferences_pb.bak.tmp",
        "cw_enrichment/inprogress_$id.json",
        "cw_enrichment/nextup_$id.json",
        "cw_enrichment/nonextup_$id.json",
        "cw_enrichment/premieres_$id.json",
        "plugin_code_p$id/scraper.js"
    ).map(::file)

    private fun file(path: String) = File(tempDir, path).apply {
        parentFile?.mkdirs()
        writeText("x")
    }

    private fun profile(id: Int) = UserProfile(id = id, name = "Profile $id", avatarColorHex = "#1E88E5")
}

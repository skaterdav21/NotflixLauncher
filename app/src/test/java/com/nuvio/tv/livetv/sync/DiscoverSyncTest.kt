package com.nuvio.tv.livetv.sync

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.nuvio.tv.core.discover.ask.AskRowsStore
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.DiscoverMixStore
import com.nuvio.tv.data.local.DiscoverStore
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import com.nuvio.tv.domain.model.DiscoverMixShow
import com.nuvio.tv.domain.model.DiscoverRating
import com.nuvio.tv.domain.model.DiscoverTitle
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DiscoverSyncTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    private class MemoryStore : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }

    /** One TV or phone, with the app's own Discover stores on it. */
    private inner class Device(var profiles: List<Int> = listOf(1)) {
        val slots = mutableMapOf<Pair<Int, String>, MemoryStore>()
        val deleted = mutableSetOf<Int>()
        val active = MutableStateFlow(1)
        val factory = mockk<ProfileDataStoreFactory> {
            every { isProfileDeleted(any()) } answers { firstArg<Int>() in deleted }
            every { get(any(), any()) } answers { store(firstArg(), secondArg()) }
        }
        private val manager = mockk<ProfileManager> { every { activeProfileId } returns active }
        val discover = DiscoverStore(factory, manager)
        val mixes = DiscoverMixStore(factory, manager)
        val asks = AskRowsStore(factory, manager)
        val sync = DiscoverSync(factory)
        var base: JSONObject? = null

        fun store(id: Int, feature: String) = slots.getOrPut(id to feature) { MemoryStore() }
        suspend fun rate(id: String, rating: DiscoverRating?, at: Long) = discover.setRating(DiscoverTitle(id, "movie", "Title $id", null), rating, at)
        suspend fun ratings(profile: Int = 1) = discover.profileOf(profile).ratings.mapValues { it.value.rating }
        suspend fun export() = JSONObject().also { sync.exportInto(it, profiles) }
        suspend fun questions() = asks.rows.first().map { it.question }

        /** One round of Setup Sync against [cloud]; returns the new saved copy. */
        suspend fun sync(cloud: JSONObject?): JSONObject {
            val local = export()
            if (cloud == null) return local.also { base = JSONObject(it.toString()) }
            val merged = LiveTvDriveSync(context, mockk(), mockk()).merge(base, local, cloud, false, emptySet())
            sync.validate(merged)
            sync.restoreFrom(merged, profiles)
            return merged.also { base = JSONObject(it.toString()) }
        }
    }

    private val up = DiscoverRating.values().first()
    private val down = DiscoverRating.values().last()

    @Test fun theFirstSyncKeepsBothDevicesThingsAndTheNewerThumb() = runTest {
        val tv = Device(); val phone = Device()
        tv.rate("a", up, 10); tv.rate("both", up, 10); tv.asks.save("Funny films", "Funny", emptyList(), 5)
        phone.rate("b", down, 20); phone.rate("both", down, 20); phone.asks.save("funny films", "Funny too", emptyList(), 9)
        phone.asks.save("Space", "Space", emptyList(), 9)
        tv.mixes.create("Mine", DiscoverMixShow("s1", "Show"), false)
        phone.mixes.create("Theirs", DiscoverMixShow("s2", "Show 2"), false)

        var cloud = tv.sync(null)
        cloud = phone.sync(cloud)
        cloud = tv.sync(cloud)

        assertEquals(mapOf("a" to up, "b" to down, "both" to down), tv.ratings())
        assertEquals(tv.ratings(), phone.ratings())
        assertEquals(listOf("Mine", "Theirs"), tv.mixes.mixes.first().map { it.name })
        assertEquals(tv.mixes.mixes.first(), phone.mixes.mixes.first())
        assertEquals(listOf("Funny too", "Space"), tv.asks.rows.first().map { it.name })
        assertEquals("nothing left to say", cloud.toString(), phone.sync(cloud).toString())
        assertEquals("nothing left to apply", phone.export().toString(), tv.export().toString())
    }

    @Test fun whatWasTakenOffGoesAndWhatWasAddedStays() = runTest {
        val tv = Device(); val phone = Device()
        tv.rate("a", up, 10); tv.rate("b", up, 10)
        val mix = tv.mixes.create("Mine", DiscoverMixShow("s1", "Show"), false)!!
        tv.asks.save("Space", "Space", emptyList(), 5)
        var cloud = tv.sync(phone.sync(tv.sync(null)))

        tv.rate("a", null, 30); tv.mixes.delete(mix.id); tv.asks.removeRow(tv.asks.rows.first().single().id)
        phone.rate("c", down, 31)
        cloud = phone.sync(cloud); cloud = tv.sync(cloud); phone.sync(cloud)

        for (device in listOf(tv, phone)) {
            assertEquals(mapOf("b" to up, "c" to down), device.ratings())
            assertTrue(device.mixes.mixes.first().isEmpty())
            assertTrue(device.questions().isEmpty())
            assertTrue("a tracker doesn't bring it back", "a" in device.discover.profileOf(1).dismissed)
        }
    }

    @Test fun aTitleRatedAgainElsewhereStaysRated() = runTest {
        val tv = Device(); val phone = Device()
        tv.rate("a", up, 10)
        val cloud = phone.sync(tv.sync(null))
        tv.rate("a", null, 20); phone.rate("a", down, 30)
        tv.sync(phone.sync(cloud))
        assertEquals(mapOf("a" to down), tv.ratings())
    }

    @Test fun aRatingTakenOffRightAfterTheFirstUploadStaysOff() = runTest {
        val tv = Device()
        tv.rate("a", up, 10)
        val cloud = tv.sync(null)
        tv.rate("a", null, 20)
        tv.sync(cloud)
        assertTrue(tv.ratings().isEmpty())
    }

    @Test fun aProfileThatJustArrivedHereNeverEmptiesTheSavedCopy() = runTest {
        val tv = Device(listOf(1, 2)); val phone = Device(listOf(1))
        tv.active.value = 2
        tv.rate("a", up, 10); tv.rate("b", up, 10)
        var cloud = phone.sync(tv.sync(null))
        phone.profiles = listOf(1, 2); phone.active.value = 2
        phone.rate("c", down, 40)
        cloud = phone.sync(cloud)
        assertEquals(mapOf("a" to up, "b" to up, "c" to down), phone.ratings(2))
        assertTrue("the other profile has none of them", phone.ratings(1).isEmpty())
        tv.sync(cloud)
        assertEquals(phone.ratings(2), tv.ratings(2))
    }

    @Test fun aDeletedProfilesDiscoverLeavesTheSavedCopy() = runTest {
        val tv = Device(listOf(1, 2)); val phone = Device(listOf(1, 2))
        tv.active.value = 2; tv.rate("a", up, 10)
        val cloud = phone.sync(tv.sync(null))
        phone.deleted += 2
        assertFalse(phone.sync(cloud).toString().contains("Title a"))
        phone.base = null
        assertFalse(phone.sync(cloud).toString().contains("Title a"))
    }

    @Test fun settingsMergeOneByOneAndPrivateThingsStayHere() = runTest {
        val tv = Device(); val phone = Device()
        tv.discover.update { it.copy(gemsRow = false, leaveOutGenres = setOf(27)) }
        tv.store(1, "discover").edit { it[stringPreferencesKey("out:x")] = "queued"; it[stringPreferencesKey("sent:trakt:x")] = "9" }
        tv.store(1, "discover_ask_keys").edit { it[stringPreferencesKey("claude")] = "secret" }
        tv.store(1, "discover_mixes").edit { it[booleanPreferencesKey("pick_sources")] = false }
        var cloud = tv.sync(null)
        listOf("queued", "trakt", "secret").forEach { assertFalse(cloud.toString().contains(it)) }
        cloud = tv.sync(phone.sync(cloud))
        tv.discover.update { it.copy(tilesRow = true) }; phone.discover.update { it.copy(askAfterFilm = false) }
        cloud = tv.sync(phone.sync(cloud)); phone.sync(cloud)
        val expected = tv.discover.profileOf(1).settings
        assertEquals(expected, phone.discover.profileOf(1).settings)
        assertTrue(expected.tilesRow && !expected.askAfterFilm && !expected.gemsRow && expected.leaveOutGenres == setOf(27))
        assertFalse(phone.mixes.observePickSources(1).first())
    }

    @Test fun aBackupAddsToWhatIsHere() = runTest {
        val tv = Device()
        tv.rate("a", up, 10); tv.rate("b", up, 10)
        val backup = tv.export()
        tv.rate("b", down, 50); tv.rate("c", up, 50); tv.rate("a", null, 50)
        tv.sync.combineBackup(backup, tv.profiles)
        tv.sync.restoreFrom(backup, tv.profiles)
        assertEquals(mapOf("a" to up, "b" to down, "c" to up), tv.ratings())
        val fresh = Device()
        fresh.sync.restoreFrom(backup, fresh.profiles)
        assertEquals(tv.ratings(), fresh.ratings())
    }

    @Test fun recentQuestionsStayShortWithTheNewestOnTop() = runTest {
        val tv = Device(); val phone = Device()
        repeat(12) { tv.asks.remember("old $it") }
        val cloud = tv.sync(phone.sync(tv.sync(null)))
        tv.asks.remember("tv"); phone.asks.remember("phone")
        phone.sync(tv.sync(phone.sync(cloud)))
        assertEquals(12, phone.asks.recent.first().size)
        assertEquals(setOf("tv", "phone"), phone.asks.recent.first().take(2).toSet())
        assertEquals(tv.asks.recent.first(), phone.asks.recent.first())
    }

    @Test fun aNewDeviceTakesTheSavedCopyAndKeepsItsOwnThumbs() = runTest {
        val tv = Device(); val phone = Device()
        tv.rate("a", up, 10); phone.rate("b", down, 20)
        val saved = tv.sync(null)
        val local = phone.export()
        assertFalse(CloudPreferencePatch.hasChoices(local, false))
        phone.sync.restoreFrom(DiscoverSync.withLocalItems(saved, local), phone.profiles)
        phone.base = saved
        tv.sync(phone.sync(saved))
        assertEquals(mapOf("a" to up, "b" to down), tv.ratings())
    }

    @Test fun ownPartAndDamagedEntries() {
        val key = DiscoverSync.wire(3, DiscoverList.RATINGS)
        assertEquals(SyncPart.DISCOVER, SyncParts.partOf(key))
        assertNull(DiscoverSync.merge("sports", null, JSONObject(), JSONObject()))
        assertTrue(DiscoverSync.combines(key))
        assertFalse(DiscoverSync.combines(DiscoverSync.wire(3, DiscoverList.SETTINGS)))
        val sync = DiscoverSync(mockk())
        assertThrows(IllegalArgumentException::class.java) { sync.validate(JSONObject().put(key, JSONObject().put("t", "str").put("v", "nope"))) }
    }
}

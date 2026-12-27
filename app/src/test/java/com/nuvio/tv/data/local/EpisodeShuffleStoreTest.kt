package com.nuvio.tv.data.local

import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.domain.model.EpisodeShuffleSettings
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeShuffleStoreTest {
    private val activeProfile = MutableStateFlow(1)
    private val profiles = mockk<ProfileManager> { every { activeProfileId } returns this@EpisodeShuffleStoreTest.activeProfile }
    private fun store() = EpisodeShuffleStore(mockk(), profiles)

    @Test
    fun `shuffled shows are independent and never outlive the app`() = runTest {
        val store = store()
        store.set("tmdb:123", EpisodeShuffleSettings(true, true), 1)
        store.set("tt456", EpisodeShuffleSettings(true, false), 1)
        val now = store.observeProfile(1).first()
        assertEquals(EpisodeShuffleSettings(true, true), now.settings("tmdb:123", "series"))
        assertEquals(EpisodeShuffleSettings(true, false), now.settings("tt456", "tv"))
        assertFalse(now.settings("other", "series").enabled)
        assertFalse(now.settings("tt456", "movie").enabled)
        assertTrue(store().observeProfile(1).first().shows.isEmpty())
    }

    @Test
    fun `stopping a show puts only that show back in order`() = runTest {
        val store = store()
        store.set("show", EpisodeShuffleSettings(true, true), 1)
        store.set("other", EpisodeShuffleSettings(true, true), 1)
        store.set("show", EpisodeShuffleSettings(false, true), 1)
        assertEquals(setOf("other"), store.observeProfile(1).first().shows.keys)
    }

    @Test
    fun `a shuffle belongs to the profile that started it`() = runTest {
        val store = store()
        activeProfile.value = 2
        store.set("show", EpisodeShuffleSettings(true, false), 1)
        assertTrue(store.profiles.first().shows.isEmpty())
        assertTrue(store.observeProfile(1).first().settings("show", "series").enabled)
    }

    @Test
    fun `empty show ids are ignored`() = runTest {
        val store = store()
        store.set(" ", EpisodeShuffleSettings(true, true), 1)
        assertTrue(store.profiles.first().shows.isEmpty())
    }
}

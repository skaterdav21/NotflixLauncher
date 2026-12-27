package com.nuvio.tv.livetv.data

import androidx.datastore.preferences.core.mutablePreferencesOf
import com.nuvio.tv.livetv.model.PlaylistSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTvPrivatePlaylistsTest {

    @Test
    fun `a shared playlist shows on profiles that share, not on one with its own`() {
        val own = setOf(2)
        assertTrue(sourceVisibleTo(ownerProfileId = 0, profileId = 1, ownProfiles = own))
        assertFalse(sourceVisibleTo(ownerProfileId = 0, profileId = 2, ownProfiles = own))
    }

    @Test
    fun `a profile's own playlist shows only on that profile, whichever way it's set now`() {
        assertTrue(sourceVisibleTo(ownerProfileId = 2, profileId = 2, ownProfiles = setOf(2)))
        assertTrue(sourceVisibleTo(ownerProfileId = 2, profileId = 2, ownProfiles = emptySet()))
        assertFalse(sourceVisibleTo(ownerProfileId = 2, profileId = 1, ownProfiles = emptySet()))
        assertFalse(sourceVisibleTo(ownerProfileId = 2, profileId = 3, ownProfiles = setOf(2, 3)))
    }

    @Test
    fun `new playlists belong to the profile in use only while it keeps its own`() {
        val before = listOf(PlaylistSource("a", "A", "http://a"))
        val after = before + PlaylistSource("b", "B", "http://b")
        fun claim(p: androidx.datastore.preferences.core.Preferences, profile: Int) =
            claimNewSources(p, profile, before, after, { it.id }, { it.ownerProfileId }) { s, o -> s.copy(ownerProfileId = o) }

        val sharing = mutablePreferencesOf()
        assertEquals(listOf(0, 0), claim(sharing, 2).map { it.ownerProfileId })

        val keepsOwn = mutablePreferencesOf(OWN_PLAYLIST_PROFILES to setOf("2"))
        // Only the new one is claimed; the shared one already there stays shared.
        assertEquals(listOf(0, 2), claim(keepsOwn, 2).map { it.ownerProfileId })
        // Another profile that shares claims nothing.
        assertEquals(listOf(0, 0), claim(keepsOwn, 1).map { it.ownerProfileId })
    }
}

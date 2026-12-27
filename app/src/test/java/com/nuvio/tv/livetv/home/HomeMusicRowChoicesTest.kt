package com.nuvio.tv.livetv.home

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Add a Row's playlists: what the TV has shows at once, and a slow or broken account never keeps it loading. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class HomeMusicRowChoicesTest {
    private fun choice(name: String, section: MusicRowSection) = MusicRowChoice(name, name, null, section)
    private val radio = choice("radio", MusicRowSection.RADIO)
    private val own = choice("own", MusicRowSection.OWN)
    private val old = choice("old", MusicRowSection.ACCOUNT)
    private val new = choice("new", MusicRowSection.ACCOUNT)

    private fun read(saved: List<MusicRowChoice>?, account: suspend () -> List<MusicRowChoice>) = runBlocking {
        readMusicRowChoices(listOf(radio), { MusicRowsHere(listOf(own), saved) }, account, waitMs = 300).toList()
    }

    @Test
    fun `the account's playlists follow what the TV has`() = assertEquals(
        listOf(MusicRowChoices(listOf(own, radio), loading = true), MusicRowChoices(listOf(own, radio, new))),
        read(emptyList()) { listOf(new) }
    )

    @Test
    fun `without an account nothing is awaited`() =
        assertEquals(listOf(MusicRowChoices(listOf(own, radio))), read(null) { error("not signed in") })

    @Test
    fun `an account that can't be read says so`() =
        assertEquals(MusicRowChoices(listOf(own, radio), failed = true), read(emptyList()) { error("offline") }.last())

    @Test
    fun `an account that hangs is given up on`() =
        assertEquals(MusicRowChoices(listOf(own, radio), failed = true), read(emptyList()) { Thread.sleep(2_000); listOf(new) }.last())

    @Test
    fun `the saved playlists show at once and stay when the account fails`() = assertEquals(
        List(2) { MusicRowChoices(listOf(own, radio, old)) },
        read(listOf(old)) { error("offline") }
    )

    @Test
    fun `radio collections show when Music itself doesn't open`() = runBlocking {
        val all = readMusicRowChoices(listOf(radio), { awaitCancellation() }, { listOf(new) }, waitMs = 300).toList()
        assertEquals(listOf(MusicRowChoices(listOf(radio), failed = true)), all)
    }
}

package com.nuvio.tv.youtube

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NuTubeStreamRefreshTest {
    private class FakeSource(private val result: YtPlayable?) : NuTubeStreamRefresh.Source {
        val forgotten = mutableListOf<String>()
        val refreshed = mutableListOf<String>()
        override fun forget(videoId: String) { forgotten += videoId }
        override suspend fun refresh(videoId: String): YtPlayable? { refreshed += videoId; return result }
    }

    private fun playable(id: String) = YtPlayable(url = "http://127.0.0.1/yt/$id.mpd", title = "", poster = null, videoId = id, lookedUpAt = 0L)

    @Before fun reset() = NuTubeStreamRefresh.resetForTest()
    @After fun cleanUp() = NuTubeStreamRefresh.resetForTest()

    @Test fun `a video gets two refreshes within the window, then none until it passes`() {
        assertTrue(NuTubeStreamRefresh.takeAttempt("v", nowMs = 0L))
        assertTrue(NuTubeStreamRefresh.takeAttempt("v", nowMs = 1_000L))
        assertFalse(NuTubeStreamRefresh.takeAttempt("v", nowMs = 2_000L))
        assertTrue(NuTubeStreamRefresh.takeAttempt("other", nowMs = 2_000L))
        assertTrue(NuTubeStreamRefresh.takeAttempt("v", nowMs = NuTubeStreamRefresh.ATTEMPT_WINDOW_MS))
    }

    @Test fun `refresh marks the refused client and forgets the links in every view model`() = runBlocking {
        val older = FakeSource(null)
        val newer = FakeSource(playable("v"))
        NuTubeStreamRefresh.register(older)
        NuTubeStreamRefresh.register(newer)
        NuTubeStreamRefresh.noteClient("v", "VISIONOS")

        assertFalse(NuTubeStreamRefresh.isRefused("VISIONOS"))
        val fresh = NuTubeStreamRefresh.refresh("v")

        assertEquals("v", fresh?.videoId)
        assertTrue(NuTubeStreamRefresh.isRefused("VISIONOS"))
        assertFalse(NuTubeStreamRefresh.isRefused("TVHTML5"))
        assertEquals(listOf("v"), older.forgotten)
        assertEquals(listOf("v"), newer.forgotten)
        assertEquals(emptyList<String>(), older.refreshed)
        assertEquals(listOf("v"), newer.refreshed)
    }

    @Test fun `music's refused client is skipped by nuTube too`() {
        assertFalse(NuTubeStreamRefresh.isRefused("IOS_MUSIC"))
        NuTubeStreamRefresh.refuse("IOS_MUSIC")
        assertTrue(NuTubeStreamRefresh.isRefused("IOS_MUSIC"))
        NuTubeStreamRefresh.refuse(null)
        assertFalse(NuTubeStreamRefresh.isRefused(null))
    }

    @Test fun `no view model means no refresh`() = runBlocking {
        val source = FakeSource(playable("v"))
        NuTubeStreamRefresh.register(source)
        NuTubeStreamRefresh.unregister(source)
        assertNull(NuTubeStreamRefresh.refresh("v"))
    }

    @Test fun `the error line names the client the links came from`() {
        assertNull(NuTubeStreamRefresh.errorDetail("v"))
        NuTubeStreamRefresh.noteClient("v", "VISIONOS")
        assertEquals("nuTube client: VISIONOS", NuTubeStreamRefresh.errorDetail("v"))
    }
}

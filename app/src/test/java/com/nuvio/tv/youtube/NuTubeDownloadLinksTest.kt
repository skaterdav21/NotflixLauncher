package com.nuvio.tv.youtube

import com.nuvio.tv.livetv.ondemand.CatalogDownloadSource
import com.nuvio.tv.livetv.ondemand.VideoStreamPart
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NuTubeDownloadLinksTest {
    private val now = 2_000_000_000L
    private fun links(height: Int, client: String, expire: Long = now / 1_000 + 3_600) = CatalogDownloadSource.YouTube(
        "v", height, VideoStreamPart("https://a.test/videoplayback?expire=$expire&id=1", 100), VideoStreamPart("https://a.test/audio", 10), "agent", client
    )

    private class Source(private val found: List<YtDownloadChoice>) : NuTubeStreamRefresh.Source {
        val forgotten = mutableListOf<String>()
        override fun forget(videoId: String) { forgotten += videoId }
        override suspend fun refresh(videoId: String): YtPlayable? = null
        override suspend fun downloadChoices(videoId: String) = found
    }

    @Before fun reset() = NuTubeStreamRefresh.resetForTest()
    @After fun cleanUp() = NuTubeStreamRefresh.resetForTest()

    @Test fun `refused links are replaced in the same quality and their client is skipped`() = runTest {
        val source = Source(listOf(720, 360).map { YtDownloadChoice(it, 110, links(it, "TV")) })
        NuTubeStreamRefresh.register(source)
        val fresh = NuTubeDownloadLinks.renew(links(360, "VISIONOS"), now)
        assertEquals(360, fresh?.height)
        assertEquals("TV", fresh?.client)
        assertEquals(listOf("v"), source.forgotten)
        assertTrue(NuTubeStreamRefresh.isRefused("VISIONOS"))
    }

    @Test fun `links that ran out are not the client's fault`() = runTest {
        NuTubeStreamRefresh.register(Source(listOf(YtDownloadChoice(360, 110, links(360, "VISIONOS")))))
        assertEquals(360, NuTubeDownloadLinks.renew(links(360, "VISIONOS", expire = now / 1_000 - 1), now)?.height)
        assertFalse(NuTubeStreamRefresh.isRefused("VISIONOS"))
    }

    @Test fun `nothing to go on with when nuTube is closed or the quality is gone`() = runTest {
        assertNull(NuTubeDownloadLinks.renew(links(360, "TV"), now))
        NuTubeStreamRefresh.register(Source(listOf(YtDownloadChoice(720, 110, links(720, "TV")))))
        assertNull(NuTubeDownloadLinks.renew(links(360, "IOS"), now))
    }

    @Test fun `asked once more when YouTube does not answer`() = runTest {
        var asked = 0
        NuTubeStreamRefresh.register(object : NuTubeStreamRefresh.Source {
            override fun forget(videoId: String) = Unit
            override suspend fun refresh(videoId: String): YtPlayable? = null
            override suspend fun downloadChoices(videoId: String): List<YtDownloadChoice> =
                if (++asked == 1) error("timed out") else listOf(YtDownloadChoice(360, 110, links(360, "TV")))
        })
        assertEquals("TV", NuTubeDownloadLinks.renew(links(360, "VISIONOS"), now)?.client)
    }

    @Test fun `only the same file is carried on`() {
        assertTrue(NuTubeDownloadLinks.sameFile(VideoStreamPart("a", 5), VideoStreamPart("b", 5)))
        assertFalse(NuTubeDownloadLinks.sameFile(VideoStreamPart("a", 5), VideoStreamPart("b", 6)))
        assertFalse(NuTubeDownloadLinks.sameFile(VideoStreamPart("a", 0), VideoStreamPart("b", 0)))
    }
}

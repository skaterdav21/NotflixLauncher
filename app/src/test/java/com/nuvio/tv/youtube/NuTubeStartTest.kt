package com.nuvio.tv.youtube

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** The lookup a page hands to the player it opens. */
class NuTubeStartTest {
    private fun playable(url: String) = YtPlayable(url, "Title", null, "abc", emptyMap(), isLive = false)

    @After fun tearDown() = NuTubeStreamRefresh.resetForTest()

    @Test fun `the handed lookup is used`() = runTest {
        NuTubeStart.hand("abc", CompletableDeferred(Result.success(playable("handed"))))
        assertEquals("handed", NuTubeStart.await("abc")?.getOrNull()?.url)
    }

    @Test fun `a lookup that went with its closed player is asked for again`() = runTest {
        NuTubeStreamRefresh.register(object : NuTubeStreamRefresh.Source {
            override fun forget(videoId: String) = Unit
            override suspend fun refresh(videoId: String) = playable("again")
        })
        NuTubeStart.hand("abc", CompletableDeferred<Result<YtPlayable>>().apply { cancel() })
        assertEquals("again", NuTubeStart.await("abc")?.getOrNull()?.url)
    }
}

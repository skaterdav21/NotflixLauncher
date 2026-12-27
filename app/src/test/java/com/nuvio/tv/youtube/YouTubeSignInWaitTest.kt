package com.nuvio.tv.youtube

import com.liskovsoft.googlecommon.common.models.auth.AccessToken
import com.liskovsoft.youtubeapi.auth.V2.AuthService
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.function.BooleanSupplier
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Approving the code in another app: Android cuts Nuvio's internet meanwhile, which must not end the sign-in. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class YouTubeSignInWaitTest {
    @Test fun `a lost connection keeps the code, and coming back checks at once`() {
        val token = mockk<AccessToken> { every { refreshToken } returns "token" }
        val service = spyk(AuthService.instance())
        var checks = 0
        every { service.getAccessToken("code") } answers {
            checks++
            if (checks < 3) throw IllegalStateException("Unable to resolve host") else token
        }
        val waiting = CompletableFuture.supplyAsync { service.getAccessTokenWait("code", 60, BooleanSupplier { false }) }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (!waiting.isDone && System.nanoTime() < deadline) {
            service.checkNow()
            Thread.sleep(20)
        }
        assertSame(token, waiting.get(1, TimeUnit.SECONDS)) // The interval alone is a minute.
    }
}

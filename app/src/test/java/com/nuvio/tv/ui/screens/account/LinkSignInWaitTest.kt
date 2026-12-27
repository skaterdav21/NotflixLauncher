package com.nuvio.tv.ui.screens.account

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.nuvio.tv.MainDispatcherRule
import com.nuvio.tv.core.auth.AuthManager
import com.nuvio.tv.data.remote.supabase.DeviceLoginStartResult
import com.nuvio.tv.data.remote.supabase.TvLoginPollResult
import com.nuvio.tv.domain.model.AuthState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Signing in to Nuvio in the browser: Android cuts the app's connection while the browser is in front, and the sign-in still arrives. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class LinkSignInWaitTest {
    @get:Rule val main = MainDispatcherRule()

    private var answer: Result<TvLoginPollResult> = Result.success(TvLoginPollResult("pending"))
    private var polls = 0
    private val auth = mockk<AuthManager>(relaxed = true) {
        every { authState } returns MutableStateFlow<AuthState>(AuthState.SignedOut)
        coEvery { startDeviceLoginSession(any(), any(), any(), any(), any(), any()) } returns
            Result.success(DeviceLoginStartResult("device", "ABCD", "https://example.com", "https://example.com/link", "2099-01-01T00:00:00Z"))
        coEvery { pollTvLoginSession(any(), any(), any(), any()) } answers { polls++; answer }
        coEvery { exchangeTvLoginSession(any(), any(), any()) } returns Result.failure(IOException("cut off"))
    }

    private fun waiting(): AccountViewModel {
        val r = AccountViewModel(
            auth, mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true),
            mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), mockk(relaxed = true) { every { profiles } returns MutableStateFlow(emptyList()); every { activeProfileId } returns MutableStateFlow(1) },
            mockk(relaxed = true), ApplicationProvider.getApplicationContext()
        )
        r.startQrLogin()
        val until = System.currentTimeMillis() + 5_000 // The QR picture is drawn on a real thread.
        while (r.uiState.value.qrLoginCode == null && System.currentTimeMillis() < until) { main.dispatcher.scheduler.runCurrent(); Thread.sleep(10) }
        assertNotNull(r.uiState.value.qrLoginCode)
        return r
    }

    @Test fun `a lost connection keeps the same code waiting, and coming back asks at once`() = runTest(main.dispatcher) {
        val signIn = waiting()
        answer = Result.failure(IOException("no network"))
        advanceTimeBy(10_000); runCurrent()
        assertEquals(3, polls)
        assertNull(signIn.uiState.value.error)
        assertEquals("ABCD", signIn.uiState.value.qrLoginUserCode)
        signIn.resumeQrLogin(); runCurrent()
        assertEquals(4, polls)
        signIn.clearQrLoginSession()
    }

    @Test fun `approved while the connection drops, it tries again`() = runTest(main.dispatcher) {
        val signIn = waiting()
        answer = Result.success(TvLoginPollResult("approved"))
        advanceTimeBy(7_000); runCurrent()
        coVerify(exactly = 2) { auth.exchangeTvLoginSession("device", any(), any()) }
        assertNull(signIn.uiState.value.error)
        signIn.clearQrLoginSession()
    }

    @Test fun `an answer from Nuvio that refuses the code still ends it`() = runTest(main.dispatcher) {
        val signIn = waiting()
        answer = Result.failure(IllegalStateException("refused"))
        advanceTimeBy(10_000); runCurrent()
        assertEquals(1, polls)
        assertNotNull(signIn.uiState.value.error)
        signIn.clearQrLoginSession()
    }
}

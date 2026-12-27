package com.nuvio.tv.ui.screens.setup

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.nuvio.tv.core.launcher.DeviceAction
import com.nuvio.tv.core.launcher.LocalAdbSetup
import com.nuvio.tv.core.launcher.PhoneAccount
import com.nuvio.tv.core.launcher.PhoneAccountBridge
import com.nuvio.tv.core.launcher.PhoneAccountStep
import com.nuvio.tv.core.launcher.PhonePairingSession
import com.nuvio.tv.core.launcher.SetupStep
import com.nuvio.tv.livetv.sync.DriveSyncState
import com.nuvio.tv.livetv.sync.LiveTvCloudSync
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The accounts the setup's phone page offers: yes and no from the phone, the service's code back to it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class SetupPhoneAccountsTest {
    @get:Rule val compose = createComposeRule()

    private object NoSetup : LocalAdbSetup {
        override suspend fun setUp(pairingPort: Int?, pairingCode: String?, connectPort: Int?, onStep: (SetupStep) -> Unit) = Result.success(Unit)
        override suspend fun run(action: DeviceAction, connectPort: Int?) = Result.success("")
    }

    private val calls = mutableListOf<String>()
    private var connected by mutableStateOf(false)
    private var code by mutableStateOf<String?>(null)
    private var message by mutableStateOf<String?>(null)
    private var shown by mutableStateOf(true)

    private fun show(codeFirst: Boolean = true) {
        compose.setContent {
            if (shown) AccountOffer(
                PhoneAccount.YOUTUBE, connected, code?.let { "https://example.com/$it" }, code, message,
                onStart = { calls += "start" }, onCancel = { calls += "cancel" }, onNext = { calls += "next $it"; shown = false }, codeFirst = codeFirst
            )
        }
        compose.waitForIdle()
    }

    @After fun clear() { PhoneAccountBridge.step.value = null }

    @Test fun `the code is ready before the tap, and approving moves on`() {
        show()
        assertEquals(PhoneAccountStep(PhoneAccount.YOUTUBE, true), PhoneAccountBridge.step.value)
        code = "ABC"
        compose.waitForIdle()
        assertEquals(PhoneAccountStep(PhoneAccount.YOUTUBE, true, "https://example.com/ABC", "ABC"), PhoneAccountBridge.step.value)
        connected = true
        compose.waitForIdle()
        assertEquals(listOf("start", "next true"), calls)
    }

    @Test fun `without the code first, nothing starts before the phone says yes`() {
        show(codeFirst = false)
        assertEquals(PhoneAccountStep(PhoneAccount.YOUTUBE), PhoneAccountBridge.step.value)
        assertTrue(PhoneAccountBridge.answer("youtube", true))
        compose.waitForIdle()
        assertEquals(listOf("start"), calls)
    }

    @Test fun `skipping while the code waits stops the sign-in`() {
        show()
        PhoneAccountBridge.answer("youtube", false)
        compose.waitForIdle()
        assertEquals(listOf("start", "next false", "cancel"), calls)
    }

    @Test fun `a failed sign-in tells the phone why and can be tried again`() {
        show()
        message = "No internet"
        compose.waitForIdle()
        assertEquals("No internet", PhoneAccountBridge.step.value?.message)
        PhoneAccountBridge.answer("youtube", true)
        compose.waitForIdle()
        assertEquals(listOf("start", "start"), calls)
    }

    @Test fun `a late tap for another account is ignored`() {
        show()
        assertFalse(PhoneAccountBridge.answer("sync", false))
        compose.waitForIdle()
        assertEquals(listOf("start"), calls)
    }

    @Test fun `it waits for the Nuvio sign-in, and with nothing to offer it is over at once`() {
        var ready by mutableStateOf(false)
        compose.setContent { SetupPhoneAccounts(ready, { emptyList() }, null, {}, { calls += "finished" }) }
        compose.waitForIdle()
        assertTrue(PhoneAccountBridge.pending.value) // The page waits here while Nuvio's sign-in is open.
        assertTrue(calls.isEmpty())
        ready = true
        compose.waitForIdle()
        assertEquals(listOf("finished"), calls)
        assertNull(PhoneAccountBridge.status())
    }

    @Test fun `with our own server a yes turns Setup Sync on and moves on, without a code on the phone`() {
        val sync = mockk<LiveTvCloudSync>(relaxed = true) {
            every { vault } returns mockk(relaxed = true)
            every { connection } returns MutableStateFlow(DriveSyncState(available = true))
        }
        compose.setContent { SetupPhoneAccounts(true, { listOf(PhoneAccount.SYNC) }, sync, { calls += "sync $it" }, { calls += "finished" }) }
        compose.waitForIdle()
        assertEquals(PhoneAccountStep(PhoneAccount.SYNC, locked = true), PhoneAccountBridge.step.value)
        PhoneAccountBridge.answer("sync", true)
        compose.waitForIdle()
        assertEquals(listOf("sync true", "finished"), calls)
        verify(exactly = 1) { sync.connect() }
        verify(exactly = 0) { sync.cancelConnect() }
    }

    @Test fun `Setup Sync's page shows only with a Nuvio account`() {
        val sync = mockk<LiveTvCloudSync>(relaxed = true) { every { needsAsking() } returns true }
        var gate: Boolean? = null
        compose.setContent { gate = SetupSyncGate({ false }, sync) }
        compose.waitForIdle()
        assertEquals(false, gate)
        verify(exactly = 0) { sync.start(any()) }
    }

    @Test fun `the phone page's yes reaches the setup`() {
        val session = PhonePairingSession(ApplicationProvider.getApplicationContext<Context>(), NoSetup)
        session.startPhoneServer()
        try {
            val url = session.phoneUrl
            assumeNotNull(url) // A machine without a network has no page to open.
            show(codeFirst = false)
            assertEquals("youtube", JSONObject(URL("$url/api/status").readText()).getJSONObject("account").getString("id"))
            val post = URL("$url/api/account").openConnection() as HttpURLConnection
            post.requestMethod = "POST"
            post.doOutput = true
            post.outputStream.use { it.write("id=youtube&yes=1".toByteArray()) }
            assertTrue(JSONObject(post.inputStream.bufferedReader().readText()).getBoolean("ok"))
            compose.waitForIdle()
            assertEquals(listOf("start"), calls)
        } finally {
            session.stop()
        }
    }
}

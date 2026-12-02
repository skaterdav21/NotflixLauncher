package com.notflix.mobile.trakt

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.notflix.mobile.ReviewProfileFixture
import com.nuvio.app.features.addons.AddonHttpClientProvider
import com.nuvio.app.features.trakt.TraktAuthRepository
import com.nuvio.app.features.trakt.TraktAuthStorage
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotflixTraktRequestOwnershipTest {
    private lateinit var profiles: ReviewProfileFixture
    private val entered = CountDownLatch(1)
    private val release = CountDownLatch(1)
    private var holdPath = "/device/token"
    private val clientField = AddonHttpClientProvider.javaClass.getDeclaredField("client").apply { isAccessible = true }
    private val originalClient = clientField.get(AddonHttpClientProvider)

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("nuvio_trakt_auth", 0).edit().clear().commit()
        TraktAuthStorage.initialize(context)
        profiles = ReviewProfileFixture().also { it.select(1) }
        TraktAuthRepository.clearLocalState()
        TraktAuthRepository.onProfileChanged(1)
        val fake = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            if (path.endsWith(holdPath)) {
                entered.countDown()
                check(release.await(10, TimeUnit.SECONDS))
            }
            val body = when {
                path.endsWith("/device/code") -> """{"device_code":"review-device","user_code":"REVIEW","verification_url":"https://trakt.tv/activate","expires_in":60,"interval":1}"""
                path.endsWith("/device/token") -> """{"access_token":"review-access","refresh_token":"review-refresh","token_type":"bearer","created_at":${System.currentTimeMillis() / 1000},"expires_in":3600}"""
                else -> """{"user":{"username":"Review","ids":{"slug":"review"}}}"""
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        clientField.set(AddonHttpClientProvider, fake)
    }

    private fun deviceJob(): Job? = TraktAuthRepository.javaClass.getDeclaredField("notflixDeviceJob")
        .apply { isAccessible = true }.get(TraktAuthRepository) as? Job

    @After fun tearDown() = runBlocking {
        release.countDown()
        deviceJob()?.let { it.cancel(); withTimeout(10_000) { it.join() } }
        TraktAuthRepository.onCancelAuthorization(1)
        TraktAuthRepository.clearLocalState()
        profiles.close()
        clientField.set(AddonHttpClientProvider, originalClient)
    }

    @Test fun delayed_code_cannot_open_authorization_for_another_profile() = runBlocking {
        holdPath = "/device/code"
        val request = async(Dispatchers.Default) { TraktAuthRepository.onConnectRequested(1) }
        assertTrue(entered.await(10, TimeUnit.SECONDS))
        profiles.select(2)
        TraktAuthRepository.onProfileChanged(2)
        release.countDown()
        assertNull(withTimeout(10_000) { request.await() })
        assertNull(NotflixTraktDevice.code.value)
        assertFalse(TraktAuthRepository.uiState.value.isLoading)
    }

    @Test fun approval_arriving_after_profile_switch_cannot_save_the_old_token() = runBlocking {
        assertNotNull(TraktAuthRepository.onConnectRequested(1))
        val pending = assertNotNull(deviceJob())
        assertTrue(entered.await(10, TimeUnit.SECONDS))
        profiles.select(2)
        TraktAuthRepository.onProfileChanged(2)
        release.countDown()
        withTimeout(10_000) { pending.join() }
        assertFalse(TraktAuthRepository.isAuthenticated.value)
        assertFalse(TraktAuthStorage.loadPayload(1).orEmpty().contains("review-access"))
        assertNull(NotflixTraktDevice.code.value)
    }

    @Test fun clearing_local_state_retires_an_authorization_already_in_flight() = runBlocking {
        assertNotNull(TraktAuthRepository.onConnectRequested(1))
        val pending = assertNotNull(deviceJob())
        assertTrue(entered.await(10, TimeUnit.SECONDS))
        TraktAuthRepository.clearLocalState()
        release.countDown()
        withTimeout(10_000) { pending.join() }
        assertFalse(TraktAuthRepository.isAuthenticated.value)
        assertFalse(TraktAuthStorage.loadPayload(1).orEmpty().contains("review-access"))
        assertNull(NotflixTraktDevice.code.value)
    }

    @Test fun returning_to_the_same_profile_does_not_revive_its_old_code_request() = runBlocking {
        holdPath = "/device/code"
        val request = async(Dispatchers.Default) { TraktAuthRepository.onConnectRequested(1) }
        assertTrue(entered.await(10, TimeUnit.SECONDS))
        profiles.select(2)
        TraktAuthRepository.onProfileChanged(2)
        profiles.select(1)
        TraktAuthRepository.onProfileChanged(1)
        release.countDown()
        assertNull(withTimeout(10_000) { request.await() })
        assertNull(NotflixTraktDevice.code.value)
    }

    @Test fun a_late_username_response_does_not_update_the_new_profile() = runBlocking {
        holdPath = "/users/settings"
        assertNotNull(TraktAuthRepository.onConnectRequested(1))
        val pending = assertNotNull(deviceJob())
        assertTrue(entered.await(10, TimeUnit.SECONDS))
        profiles.select(2)
        TraktAuthRepository.onProfileChanged(2)
        release.countDown()
        withTimeout(10_000) { pending.join() }
        assertFalse(TraktAuthRepository.isAuthenticated.value)
        assertNull(TraktAuthRepository.uiState.value.username)
        assertFalse(TraktAuthStorage.loadPayload(2).orEmpty().contains("Review"))
    }

    @Test fun approval_for_the_current_profile_still_saves_the_token_and_username() = runBlocking {
        release.countDown()
        assertNotNull(TraktAuthRepository.onConnectRequested(1))
        withTimeout(10_000) { assertNotNull(deviceJob()).join() }
        assertTrue(TraktAuthRepository.isAuthenticated.value)
        assertTrue(TraktAuthStorage.loadPayload(1).orEmpty().contains("review-access"))
        kotlin.test.assertEquals("Review", TraktAuthRepository.uiState.value.username)
        assertFalse(TraktAuthRepository.uiState.value.isLoading)
    }
}

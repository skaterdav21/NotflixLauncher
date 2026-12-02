package com.notflix.mobile.detail

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.notflix.mobile.ReviewProfileFixture
import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.features.addons.AddonHttpClientProvider
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotflixWikipediaStorageFailureTest {
    @Test fun an_unpersisted_budget_reservation_never_sends_a_request() = checkReservation(storageFails = true)

    @Test fun a_persisted_reservation_precedes_the_request_and_a_cached_answer_spends_nothing() = checkReservation(storageFails = false)

    private fun checkReservation(storageFails: Boolean) = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("notflix_profile_0", 0).edit().clear().commit()
        context.getSharedPreferences("notflix_profile_1", 0).edit().clear().commit()
        val failing = object : ContextWrapper(context) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                val real = super.getSharedPreferences(name, mode)
                return object : SharedPreferences by real {
                    override fun edit(): SharedPreferences.Editor {
                        val editor = real.edit()
                        return object : SharedPreferences.Editor by editor {
                            override fun putString(key: String, value: String?): SharedPreferences.Editor {
                                editor.putString(key, value)
                                return this
                            }
                            override fun commit(): Boolean = false
                            override fun apply() = Unit
                        }
                    }
                }
            }
        }
        val field = AddonHttpClientProvider.javaClass.getDeclaredField("client").apply { isAccessible = true }
        val original = field.get(AddonHttpClientProvider)
        val requests = AtomicInteger()
        val profiles = ReviewProfileFixture().also { it.select(1) }
        try {
            NotflixProfileStorage.initialize(if (storageFails) failing else context)
            field.set(AddonHttpClientProvider, OkHttpClient.Builder().addInterceptor { chain ->
                assertTrue(context.getSharedPreferences("notflix_profile_0", 0)
                    .getString("wikipedia_budget", null).orEmpty().contains("\"requests\":1"))
                requests.incrementAndGet()
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("{}".toResponseBody("application/json".toMediaType())).build()
            }.build())
            NotflixWikipedia.find(WikipediaIdentity("tt0111161", "movie"), profileId = 1)
            NotflixWikipedia.find(WikipediaIdentity("tt0111161", "movie"), profileId = 1)
            assertEquals(if (storageFails) 0 else 1, requests.get())
        } finally {
            field.set(AddonHttpClientProvider, original)
            NotflixProfileStorage.initialize(context)
            profiles.close()
        }
    }
}

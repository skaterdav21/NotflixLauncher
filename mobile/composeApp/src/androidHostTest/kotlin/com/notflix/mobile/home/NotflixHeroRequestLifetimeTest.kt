package com.notflix.mobile.home

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.notflix.mobile.ReviewProfileFixture
import com.notflix.mobile.appearance.LocalNotflixAppearance
import com.notflix.mobile.calendar.NotflixCalendarState
import com.notflix.mobile.library.NotflixMyNotflixState
import com.notflix.mobile.shell.NotflixNavigationActions
import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.features.addons.AddonHttpClientProvider
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.AddonResource
import com.nuvio.app.features.addons.AddonsUiState
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.home.MetaPreview
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Real Home, profile changes and metadata loader; HTTP is intercepted before any network access. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotflixHeroRequestLifetimeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun the_new_profile_can_press_play_while_the_previous_profiles_metadata_is_still_waiting() {
        val profiles = ReviewProfileFixture().also { it.select(1) }
        NotflixProfileStorage.initialize(compose.activity)
        val stateField = AddonRepository.javaClass.getDeclaredField("_uiState").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val addons = stateField.get(AddonRepository) as MutableStateFlow<AddonsUiState>
        val initialized = AddonRepository.javaClass.getDeclaredField("initialized").apply { isAccessible = true }
        val oldAddons = addons.value
        val oldInitialized = initialized.getBoolean(AddonRepository)
        val http = AddonHttpClientProvider.javaClass.getDeclaredField("client").apply { isAccessible = true }
        val oldHttp = http.get(AddonHttpClientProvider)
        val oldPlay = NotflixNavigationActions.play
        val waiting = CountDownLatch(1)
        val release = CountDownLatch(1)
        val activeRequests = AtomicInteger()
        val opened = ConcurrentLinkedQueue<String>()
        var mounted by mutableStateOf(true)
        val poster = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAusB9Y9Z1pQAAAAASUVORK5CYII="
        var hero by mutableStateOf(MetaPreview(id = "review-a", type = "series", name = "Old profile", poster = poster))
        try {
            MetaDetailsRepository.clear()
            initialized.setBoolean(AddonRepository, true)
            val manifest = AddonManifest(
                id = "review", name = "Review", description = "", version = "1",
                resources = listOf("meta", "stream").map { AddonResource(it, listOf("series")) },
                types = listOf("series"), transportUrl = "https://review.invalid/manifest.json",
            )
            addons.value = AddonsUiState(listOf(ManagedAddon(manifest.transportUrl, manifest)))
            http.set(AddonHttpClientProvider, OkHttpClient.Builder().addInterceptor { chain ->
                activeRequests.incrementAndGet()
                try {
                    val old = chain.request().url.encodedPath.contains("review-a")
                    if (old) { waiting.countDown(); check(release.await(10, TimeUnit.SECONDS)) }
                    val id = if (old) "review-a" else "review-b"
                    Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                        .body("""{"meta":{"id":"$id","type":"series","name":"Review"}}"""
                            .toResponseBody("application/json".toMediaType())).build()
                } finally {
                    activeRequests.decrementAndGet()
                }
            }.build())
            NotflixNavigationActions.play = { _, videoId, _, _, _, _, _, _, _, _, _, _, _, _ -> opened.add(videoId); Unit }
            compose.setContent {
                if (mounted) MaterialTheme {
                    CompositionLocalProvider(LocalNotflixAppearance provides true) {
                        NotflixHomeContent(
                            heroItems = listOf(hero), sections = emptyList(), continueWatching = emptyList(),
                            isLoading = false, maxWidth = 400.dp, maxHeight = 800.dp,
                            onPosterClick = { opened.add(it.id) }, onPosterLongClick = null,
                            onCatalogClick = null, onContinueWatchingClick = null, onContinueWatchingLongPress = null,
                        )
                    }
                }
            }
            compose.onNodeWithTag("notflix-hero-play").performClick()
            assertTrue(waiting.await(5, TimeUnit.SECONDS))
            compose.runOnIdle {
                profiles.select(2)
                hero = MetaPreview(id = "review-b", type = "series", name = "New profile", poster = poster)
            }
            compose.onNodeWithTag("notflix-hero-play").performClick()
            compose.waitUntil(timeoutMillis = 3_000) { "review-b" in opened }
            assertFalse("review-a" in opened)
            assertTrue(release.count == 1L)
            release.countDown()
            compose.waitUntil(timeoutMillis = 5_000) { activeRequests.get() == 0 }
            compose.waitForIdle()
            assertFalse("review-a" in opened)
        } finally {
            compose.runOnIdle { mounted = false }
            release.countDown()
            compose.waitUntil(timeoutMillis = 5_000) { activeRequests.get() == 0 }
            compose.waitForIdle()
            http.set(AddonHttpClientProvider, oldHttp)
            initialized.setBoolean(AddonRepository, oldInitialized)
            addons.value = oldAddons
            NotflixNavigationActions.play = oldPlay
            NotflixMyNotflixState.clear()
            NotflixCalendarState.clear()
            MetaDetailsRepository.clear()
            profiles.close()
        }
    }
}

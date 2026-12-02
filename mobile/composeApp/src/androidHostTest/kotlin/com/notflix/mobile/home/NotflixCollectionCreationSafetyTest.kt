package com.notflix.mobile.home

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.notflix.mobile.ReviewProfileFixture
import com.notflix.mobile.appearance.AppAppearance
import com.notflix.mobile.appearance.NotflixAppearanceRepository
import com.nuvio.app.core.network.SupabaseProvider
import com.nuvio.app.features.collection.Collection
import com.nuvio.app.features.collection.CollectionRepository
import com.nuvio.app.features.collection.CollectionStorage
import com.sun.net.httpserver.HttpServer
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Real repository and sync; only the backend is replaced by this test's loopback server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotflixCollectionCreationSafetyTest {
    private lateinit var profiles: ReviewProfileFixture
    private lateinit var server: HttpServer
    private lateinit var client: SupabaseClient
    private val executor = Executors.newFixedThreadPool(2)
    private val requests = CopyOnWriteArrayList<Pair<String, String>>()
    private val pushEntered = CountDownLatch(1)
    private val releasePush = CountDownLatch(1)
    private var pullCode = 200
    private var pullBody = "[]"
    private var pushCode = 200
    private var holdPush = false
    private val clientField = SupabaseProvider.javaClass.getDeclaredField("cachedClient").apply { isAccessible = true }
    private val originalClient = clientField.get(SupabaseProvider)
    private val texts = NotflixHomeCollectionTexts("Review Home", "Movies", "Series", "Animation", "New movies", "New series", "Family", "Action", "Comedy", "Sci-fi", "Drama", "Featured")

    @Before fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("nuvio_collections", 0).edit().clear().commit()
        CollectionStorage.initialize(context)
        CollectionRepository.clearLocalState()
        profiles = ReviewProfileFixture().also { it.select(1) }
        NotflixAppearanceRepository.select(AppAppearance.NOTFLIX)
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            executor = this@NotflixCollectionCreationSafetyTest.executor
            createContext("/") { exchange ->
                val path = exchange.requestURI.path
                val request = exchange.requestBody.use { it.readBytes().decodeToString() }
                requests.add(path to request)
                val pull = path.endsWith("sync_pull_collections")
                if (!pull && holdPush) {
                    pushEntered.countDown()
                    check(releasePush.await(10, TimeUnit.SECONDS))
                }
                val status = if (pull) pullCode else pushCode
                val body = if (status >= 400) """{"message":"Review failure","code":"REVIEW"}""" else if (pull) pullBody else "null"
                exchange.responseHeaders.add("Content-Type", "application/json")
                val bytes = body.toByteArray()
                exchange.sendResponseHeaders(status, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
                exchange.close()
            }
            start()
        }
        client = createSupabaseClient("http://127.0.0.1:${server.address.port}", "review-only-key") { install(Postgrest) }
        clientField.set(SupabaseProvider, client)
        CollectionRepository.setCollections(listOf(Collection("local", "Local collection")))
    }

    @After fun tearDown() = runBlocking {
        releasePush.countDown()
        clientField.set(SupabaseProvider, originalClient)
        client.close()
        server.stop(0)
        executor.shutdownNow()
        CollectionRepository.clearLocalState()
        profiles.close()
    }

    @Test fun failed_pull_never_uploads_a_partial_local_list() = runBlocking {
        pullCode = 500
        assertEquals(NotflixCollectionResult.FAILED, NotflixHomeCollection.createFor(texts, 2026))
        assertEquals(listOf("local"), CollectionRepository.collections.value.map { it.id })
        assertFalse(requests.any { it.first.endsWith("sync_push_collections") })
    }

    @Test fun malformed_remote_collections_are_not_replaced_by_a_preset() = runBlocking {
        pullBody = """[{"profile_id":1,"collections_json":{"not":"a list"}}]"""
        assertEquals(NotflixCollectionResult.FAILED, NotflixHomeCollection.createFor(texts, 2026))
        assertEquals(listOf("local"), CollectionRepository.collections.value.map { it.id })
        assertFalse(requests.any { it.first.endsWith("sync_push_collections") })
    }

    @Test fun failed_upload_after_a_profile_change_never_deletes_the_other_profiles_collection() = runBlocking {
        holdPush = true
        pushCode = 500
        val create = async(Dispatchers.Default) { NotflixHomeCollection.createFor(texts, 2026) }
        assertTrue(pushEntered.await(10, TimeUnit.SECONDS))
        profiles.select(2)
        CollectionRepository.onProfileChanged()
        CollectionRepository.setCollections(listOf(NotflixHomeCollection.create(texts, 2026).copy(title = "Keep profile two")))
        releasePush.countDown()
        assertEquals(NotflixCollectionResult.CONTEXT_CHANGED, withTimeout(10_000) { create.await() })
        assertEquals("Keep profile two", CollectionRepository.getCollection(NotflixHomeCollection.ID)?.title)
    }

    @Test fun failed_upload_does_not_undo_edits_made_while_it_was_in_flight() = runBlocking {
        holdPush = true
        pushCode = 500
        val create = async(Dispatchers.Default) { NotflixHomeCollection.createFor(texts, 2026) }
        assertTrue(pushEntered.await(10, TimeUnit.SECONDS))
        val added = CollectionRepository.getCollection(NotflixHomeCollection.ID)!!
        CollectionRepository.updateCollection(added.copy(title = "Keep my edit"))
        releasePush.countDown()
        assertEquals(NotflixCollectionResult.FAILED, withTimeout(10_000) { create.await() })
        assertEquals("Keep my edit", CollectionRepository.getCollection(NotflixHomeCollection.ID)?.title)
    }

    @Test fun successful_creation_preserves_remote_collections_and_unknown_fields() = runBlocking {
        pullBody = """[{"profile_id":1,"collections_json":[{"id":"remote","title":"Keep remote","folders":[],"future":{"keep":true}}]}]"""
        assertEquals(NotflixCollectionResult.CREATED_ACCOUNT, NotflixHomeCollection.createFor(texts, 2026))
        assertEquals(listOf("remote", NotflixHomeCollection.ID), CollectionRepository.collections.value.map { it.id })
        val upload = requests.single { it.first.endsWith("sync_push_collections") }.second
        assertTrue(upload.contains("\"future\":{\"keep\":true}"))
    }
}

package com.nuvio.tv.core.cloud

import com.nuvio.tv.core.debrid.AllDebridSignIn
import com.nuvio.tv.core.debrid.DebridDeviceAuthorizationTokenResult
import com.nuvio.tv.core.debrid.DebridSignInEndedException
import com.nuvio.tv.core.debrid.RealDebridSignIn
import com.nuvio.tv.data.local.DebridSettingsDataStore
import com.nuvio.tv.data.remote.api.AllDebridApi
import com.nuvio.tv.data.remote.api.RealDebridApi
import com.nuvio.tv.data.remote.api.RealDebridClientDto
import com.nuvio.tv.data.remote.api.RealDebridSignInApi
import com.nuvio.tv.data.remote.api.RealDebridTokenDto
import com.nuvio.tv.data.remote.dto.AllDebridEnvelopeDto
import com.nuvio.tv.data.remote.dto.AllDebridLinksDto
import com.nuvio.tv.data.remote.dto.AllDebridMagnetsDto
import com.nuvio.tv.data.remote.dto.AllDebridPinCheckDto
import com.nuvio.tv.data.remote.dto.AllDebridUnlockDto
import com.nuvio.tv.data.remote.dto.RealDebridTorrentFileDto
import com.nuvio.tv.data.remote.dto.RealDebridTorrentInfoDto
import com.nuvio.tv.data.remote.dto.RealDebridUnrestrictLinkDto
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.lang.reflect.Type
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

/** Cloud files of Real-Debrid and AllDebrid. AllDebrid's answers are cut from its own demo account's. */
class CloudDebridLibraryTest {
    private val moshi = Moshi.Builder().build()

    private fun <T> allDebrid(type: Type, json: String): Response<AllDebridEnvelopeDto<T>> =
        Response.success(moshi.adapter<AllDebridEnvelopeDto<T>>(Types.newParameterizedType(AllDebridEnvelopeDto::class.java, type)).fromJson(json))

    private fun <T> refused(code: Int): Response<T> = Response.error(code, "{}".toResponseBody())

    // AllDebrid

    private val adApi = mockk<AllDebridApi>()
    private val allDebrid = AllDebridCloudLibraryProviderApi(adApi)

    @Test
    fun `AllDebrid lists ready magnets with the files in their folders, and saved links`() = runTest {
        coEvery { adApi.magnets("Bearer k", any()) } returns allDebrid(
            AllDebridMagnetsDto::class.java,
            """{"status":"success","data":{"magnets":[{"id":123456,"filename":"busy","size":5,"statusCode":1},{"id":56789,"filename":"Show S01","size":300,"statusCode":4}]}}"""
        )
        coEvery { adApi.magnetFiles("Bearer k", listOf("56789")) } returns allDebrid(
            AllDebridMagnetsDto::class.java,
            """{"status":"success","data":{"magnets":[{"id":"56789","files":[{"n":"Season 1","e":[{"n":"E01.mkv","s":100,"l":"https://alldebrid.com/f/a"},{"n":"E01.srt","s":1,"l":"https://alldebrid.com/f/b"}]},{"n":"E02.mkv","s":200,"l":"https://alldebrid.com/f/c"}]}]}}"""
        )
        coEvery { adApi.savedLinks("Bearer k") } returns allDebrid(
            AllDebridLinksDto::class.java,
            """{"status":"success","data":{"links":[{"link":"https://example.com/x","filename":"Film.mp4","size":7}]}}"""
        )
        val items = allDebrid.listItems("k").getOrThrow()
        assertEquals(listOf("Show S01", "Film.mp4"), items.map { it.name })
        assertEquals(listOf("E01.mkv", "E02.mkv"), items[0].playableFiles.map { it.name })
        assertEquals(CloudLibraryItemType.WebDownload, items[1].type)

        coEvery { adApi.unlock("Bearer k", "https://alldebrid.com/f/c") } returns allDebrid(
            AllDebridUnlockDto::class.java, """{"status":"success","data":{"link":"https://play/c","filename":"E02.mkv","filesize":200}}"""
        )
        assertEquals(CloudLibraryPlaybackResult.Success("https://play/c", "E02.mkv", 200), allDebrid.resolvePlayback("k", items[0], items[0].playableFiles[1]))
    }

    @Test
    fun `AllDebrid saying the key is no good asks to connect again`() = runTest {
        coEvery { adApi.magnets(any(), any()) } returns allDebrid(
            AllDebridMagnetsDto::class.java, """{"status":"error","error":{"code":"AUTH_BAD_APIKEY","message":"The auth apikey is invalid"}}"""
        )
        assertTrue(allDebrid.listItems("k").exceptionOrNull() is DebridSignInEndedException)
    }

    @Test
    fun `AllDebrid's PIN waits, then gives the key`() = runTest {
        val signIn = AllDebridSignIn(adApi)
        coEvery { adApi.checkPin("AB12", "chk") } returnsMany listOf(
            allDebrid(AllDebridPinCheckDto::class.java, """{"status":"success","data":{"activated":false,"expires_in":581}}"""),
            allDebrid(AllDebridPinCheckDto::class.java, """{"status":"success","data":{"apikey":"key","activated":true}}"""),
            allDebrid(AllDebridPinCheckDto::class.java, """{"status":"error","error":{"code":"PIN_EXPIRED","message":"The pin has expired"}}""")
        )
        assertEquals(DebridDeviceAuthorizationTokenResult.Pending, signIn.redeem("AB12:chk"))
        assertEquals(DebridDeviceAuthorizationTokenResult.Authorized("key"), signIn.redeem("AB12:chk"))
        assertEquals(DebridDeviceAuthorizationTokenResult.Expired, signIn.redeem("AB12:chk"))
    }

    // Real-Debrid

    private val rdApi = mockk<RealDebridApi>()
    private val oauth = mockk<RealDebridSignInApi>()
    private val store = mockk<DebridSettingsDataStore>(relaxed = true)
    private val signIn = RealDebridSignIn(oauth, store)
    private val realDebrid = RealDebridCloudLibraryProviderApi(rdApi, signIn)

    @Test
    fun `Real-Debrid lists finished torrents and reads their files when opened`() = runTest {
        coEvery { rdApi.listTorrents("Bearer k", 1, any()) } returns Response.success(
            listOf(
                RealDebridTorrentInfoDto(id = "F", filename = "Film.mkv", bytes = 9, status = "downloaded", links = listOf("https://rd/f")),
                RealDebridTorrentInfoDto(id = "S", filename = "Show", bytes = 30, status = "downloaded", links = listOf("https://rd/1", "https://rd/2")),
                RealDebridTorrentInfoDto(id = "B", filename = "Busy", status = "downloading")
            )
        )
        val (film, show) = realDebrid.listItems("k").getOrThrow().also { assertEquals(2, it.size) }
        assertFalse(film.filesPending)
        assertTrue(show.filesPending)

        coEvery { rdApi.getTorrentInfo("Bearer k", "S") } returns Response.success(
            RealDebridTorrentInfoDto(
                id = "S", links = listOf("https://rd/1", "https://rd/2"),
                files = listOf(
                    RealDebridTorrentFileDto(1, "/Show/E01.mkv", 10, 1),
                    RealDebridTorrentFileDto(2, "/Show/sample.txt", 1, 0),
                    RealDebridTorrentFileDto(3, "/Show/E02.mkv", 20, 1)
                )
            )
        )
        val opened = realDebrid.loadFiles("k", show).getOrThrow()
        assertFalse(opened.filesPending)
        assertEquals(listOf("E01.mkv" to "https://rd/1", "E02.mkv" to "https://rd/2"), opened.playableFiles.map { it.name to it.sourceLink })

        coEvery { rdApi.unrestrictLink("Bearer k", "https://rd/2") } returns
            Response.success(RealDebridUnrestrictLinkDto(filename = "E02.mkv", filesize = 20, download = "https://play/2"))
        assertEquals(CloudLibraryPlaybackResult.Success("https://play/2", "E02.mkv", 20), realDebrid.resolvePlayback("k", opened, opened.playableFiles[1]))
    }

    @Test
    fun `an archive's links are not guessed`() {
        val info = RealDebridTorrentInfoDto(links = listOf("a"), files = listOf(RealDebridTorrentFileDto(1, "/a.mkv", 1, 1), RealDebridTorrentFileDto(2, "/b.mkv", 1, 1)))
        assertEquals(emptyList<CloudLibraryFile>(), info.cloudFiles())
    }

    @Test
    fun `Real-Debrid's sign-in is saved so it can be renewed, and one key serves until it runs out`() = runTest {
        coEvery { oauth.credentials(any(), "dev") } returnsMany listOf(refused(403), Response.success(RealDebridClientDto("cid", "sec")))
        coEvery { oauth.token("cid", "sec", "dev", any()) } returns Response.success(RealDebridTokenDto("t1", 3600, "ref"))
        coEvery { oauth.token("cid", "sec", "ref", any()) } returns Response.success(RealDebridTokenDto("t2", 3600, "ref"))
        assertEquals(DebridDeviceAuthorizationTokenResult.Pending, signIn.redeem("dev"))
        assertEquals(DebridDeviceAuthorizationTokenResult.Authorized("oauth|cid|sec|ref"), signIn.redeem("dev"))
        assertEquals("t1", signIn.key("oauth|cid|sec|ref"))
        coVerify(exactly = 0) { oauth.token("cid", "sec", "ref", any()) }

        // Refused before its time: renewed once, and the request goes through.
        coEvery { rdApi.listTorrents("Bearer t1", 1, any()) } returns refused(401)
        coEvery { rdApi.listTorrents("Bearer t2", 1, any()) } returns Response.success(emptyList())
        assertTrue(realDebrid.listItems("oauth|cid|sec|ref").isSuccess)
        coVerify(exactly = 1) { oauth.token("cid", "sec", "ref", any()) }
    }

    @Test
    fun `a changed refresh token is saved, and a refused one asks to connect again`() = runTest {
        coEvery { oauth.token("cid", "sec", "old", any()) } returns Response.success(RealDebridTokenDto("t", 3600, "new"))
        assertEquals("t", signIn.key("oauth|cid|sec|old"))
        coVerify { store.setProviderApiKey("realdebrid", "oauth|cid|sec|new") }
        coEvery { oauth.token("cid", "sec", "gone", any()) } returns refused(403)
        assertTrue(runCatching { signIn.key("oauth|cid|sec|gone") }.exceptionOrNull() is DebridSignInEndedException)
        // No connection is not the same thing: the sign-in may still be good.
        coEvery { oauth.token("cid", "sec", "busy", any()) } returns refused(503)
        assertFalse(runCatching { signIn.key("oauth|cid|sec|busy") }.exceptionOrNull() is DebridSignInEndedException)
    }
}

package com.nuvio.tv.livetv.record

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A recording is joined into one file wherever it is kept.
 *
 * The join was switched on only for this device's drive (`if (!storage.isSmb)`), left over from
 * when the only join was a manual export to `Exports`. So a recording kept on the network folder
 * started no index and stayed a pile of segments — which is what a share recording looked like
 * in a file manager, with no error anywhere.
 *
 * Both storage types have to behave the same way here.
 */
class JoinEverywhereTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun rec(dir: File, smb: Boolean, episode: String? = null) = LiveTvRecording(
        id = "rec1", channelKey = "ch", channelName = "Channel", channelLogo = null,
        title = "Death in Paradise", episode = episode,
        startedAtMs = 1_796_062_800_000L, stopAtMs = 1_796_066_400_000L,
        dir = dir.absolutePath, smb = smb
    )

    /** A recording folder with six plain TS pieces, as the segmenter writes them. */
    private fun folder(name: String = "rec"): File {
        val dir = tmp.newFolder(name)
        val playlist = StringBuilder("#EXTM3U\n")
        repeat(6) { i ->
            File(dir, "seg$i.ts").writeBytes(ByteArray(188) { b -> if (b == 0) 0x47 else b.toByte() })
            playlist.append("#EXTINF:6.0,\nseg$i.ts\n")
        }
        File(dir, "index.m3u8").writeText(playlist.toString())
        return dir
    }

    /** What the recorder does for every recording, whatever it is kept on. */
    private fun startAndJoin(dir: File, smb: Boolean): JoinIndex? {
        JoinIndex.start(dir)
        val r = rec(dir, smb)
        return JoinIndex.decide(dir, r)?.let { if (it.mode == JoinIndex.Mode.JOIN) JoinIndex.join(dir, it) else it }
    }

    @Test
    fun `a recording on this device is joined`() {
        val dir = folder()

        val idx = startAndJoin(dir, smb = false)

        assertNotNull(idx)
        assertEquals(JoinIndex.Mode.JOIN, idx!!.mode)
        assertEquals(6, idx.pieces.size)
        assertTrue(File(dir, idx.files.first().path).isFile)
    }

    @Test
    fun `a recording on the network folder is joined the same way`() {
        val dir = folder()

        val idx = startAndJoin(dir, smb = true)

        assertNotNull("a share recording must start its index too", idx)
        assertEquals(JoinIndex.Mode.JOIN, idx!!.mode)
        assertEquals("all its pieces, not none", 6, idx.pieces.size)
        // The joined file sits in the recording's own folder, which is what the mirror uploads.
        assertTrue(File(dir, idx.files.first().path).isFile)
    }

    @Test
    fun `both are left with one file and no pieces`() {
        for (smb in listOf(false, true)) {
            val dir = folder(if (smb) "share-rec" else "device-rec")
            val joined = startAndJoin(dir, smb)!!
            // finish() gives the file its final name, so read the index back from it: asking the
            // one from before would still say ".part".
            val idx = JoinIndex.finish(dir, rec(dir, smb).copy(status = RecordingStatus.DONE), joined)!!

            val files = dir.listFiles()?.map { it.name }.orEmpty()
            // One .ts (renamed, with no .part), the playlist the player follows, and the index
            // that says where each piece sits inside it. No seg pieces at all.
            assertEquals(
                "a joined recording on ${if (smb) "a share" else "this device"}: $files",
                listOf(idx.files.first().path, "index.m3u8").sorted(),
                files.filter { it.endsWith(".ts") || it == "index.m3u8" }.sorted()
            )
            assertFalse("no .part left behind", idx.files.first().path.endsWith(".part"))
            assertTrue(JoinIndex.finished(dir))
        }
    }
}

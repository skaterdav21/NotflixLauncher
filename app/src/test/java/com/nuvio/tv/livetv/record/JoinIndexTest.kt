package com.nuvio.tv.livetv.record

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Joining a recording into one file while it records.
 *
 * The playlist keeps naming the pieces, so the recording server reads each piece out of the
 * joined file. That only works if the index is right, and a wrong offset is silent: the file
 * plays with the wrong bytes in it. These pin the index itself.
 */
class JoinIndexTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun rec(episode: String? = null, title: String = "Death in Paradise") = LiveTvRecording(
        id = "rec1", channelKey = "ch", channelName = "Channel", channelLogo = null,
        title = title, episode = episode, startedAtMs = 1_796_062_800_000L, stopAtMs = 1_796_066_400_000L,
        dir = tmp.root.absolutePath
    )

    /** A recording folder with [pieces] as plain TS (each starts with the sync byte). */
    private fun folder(vararg pieces: Pair<String, ByteArray>): File {
        val dir = tmp.newFolder("rec")
        val playlist = StringBuilder("#EXTM3U\n#EXT-X-TARGETDURATION:7\n")
        pieces.forEach { (name, bytes) ->
            File(dir, name).writeBytes(bytes)
            playlist.append("#EXTINF:6.0,\n").append(name).append('\n')
        }
        File(dir, "index.m3u8").writeText(playlist.toString())
        File(dir, "info.json").writeText(rec().toJson().toString())
        return dir
    }

    private fun ts(vararg bytes: Int): ByteArray = ByteArray(bytes.size) { bytes[it].toByte() }

    @Test
    fun `plain TS pieces are joined into one file`() {
        val dir = folder(
            "seg0.ts" to ts(0x47, 1, 2, 3),
            "seg1.ts" to ts(0x47, 4, 5, 6)
        )
        JoinIndex.start(dir)
        val idx = JoinIndex.decide(dir, rec())
        assertNotNull("plain TS must be joined", idx)
        assertEquals(JoinIndex.Mode.JOIN, idx!!.mode)

        val joined = JoinIndex.join(dir, idx)
        assertEquals(2, joined!!.pieces.size)

        // One file, in order, holding exactly the pieces' bytes.
        val file = File(dir, joined.files.first().path)
        assertTrue(file.isFile)
        assertEquals(8L, file.length())
        assertArrayEquals(ts(0x47, 1, 2, 3, 0x47, 4, 5, 6), file.readBytes())

        // And each piece can be found inside it where the index says.
        val first = RecordingPieces.find(dir, "seg0.ts")!!
        assertEquals(0L, first.offset)
        assertEquals(4L, first.length)
        val second = RecordingPieces.find(dir, "seg1.ts")!!
        assertEquals(4L, second.offset)
        assertEquals(4L, second.length)
    }

    @Test
    fun `the pieces are removed once they are in the joined file`() {
        val dir = folder("seg0.ts" to ts(0x47, 1), "seg1.ts" to ts(0x47, 2))
        JoinIndex.start(dir)
        val joined = JoinIndex.join(dir, JoinIndex.decide(dir, rec())!!)

        assertFalse("a piece left behind would be read twice", File(dir, "seg0.ts").exists())
        assertFalse(File(dir, "seg1.ts").exists())
        // The playlist still names them: that is the whole point of the index.
        assertTrue(File(dir, "index.m3u8").readText().contains("seg0.ts"))
        assertEquals(2, joined!!.pieces.size)
    }

    @Test
    fun `separate picture and sound is kept as pieces`() {
        val dir = folder("vseg0.ts" to ts(0x47, 1))
        // A master playlist: two streams, which can't simply be put end to end.
        File(dir, "index.m3u8").writeText(
            "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1\nvseg0.ts\n#EXT-X-MEDIA:TYPE=AUDIO,URI=\"audio.m3u8\"\n"
        )
        JoinIndex.start(dir)

        val idx = JoinIndex.decide(dir, rec())!!

        assertEquals(JoinIndex.Mode.PIECES, idx.mode)
        assertTrue(File(dir, "vseg0.ts").exists())
        assertNull(RecordingPieces.find(dir, "vseg0.ts"))
    }

    @Test
    fun `finishing names the file after the show and marks the folder done`() {
        val dir = folder("seg0.ts" to ts(0x47, 1))
        JoinIndex.start(dir)
        JoinIndex.join(dir, JoinIndex.decide(dir, rec(episode = "S01E02"))!!)

        val idx = JoinIndex.finish(dir, rec(episode = "S01E02").copy(status = RecordingStatus.DONE))!!

        val name = idx.files.first().path
        assertEquals("Death in Paradise - S01E02.ts", name)
        assertFalse("no .part once it is finished", name.endsWith(".part"))
        assertTrue(File(dir, name).isFile)
        assertTrue("a folder can be checked without reading the index", JoinIndex.finished(dir))
    }

    @Test
    fun `a show with no episode number is named by when it recorded`() {
        val dir = folder("seg0.ts" to ts(0x47, 1))
        JoinIndex.start(dir)
        JoinIndex.join(dir, JoinIndex.decide(dir, rec())!!)

        val idx = JoinIndex.finish(dir, rec().copy(status = RecordingStatus.DONE))!!
        val name = idx.files.first().path

        assertTrue(name, name.startsWith("Death in Paradise - 20"))
        assertTrue(name.endsWith(".ts"))
    }

    @Test
    fun `a recording that is still being made is not finished off`() {
        val dir = folder("seg0.ts" to ts(0x47, 1))
        JoinIndex.start(dir)
        JoinIndex.join(dir, JoinIndex.decide(dir, rec())!!)

        // Called while it still says RECORDING: the folder must be left alone.
        JoinIndex.finish(dir, rec().copy(status = RecordingStatus.RECORDING))

        assertFalse(JoinIndex.finished(dir))
    }

    @Test
    fun `a piece that has not arrived yet holds the ones after it back`() {
        val dir = tmp.newFolder("rec")
        // The playlist lists two pieces; only the first is here yet.
        File(dir, "index.m3u8").writeText("#EXTM3U\n#EXTINF:6,\nseg0.ts\n#EXTINF:6,\nseg1.ts\n")
        File(dir, "seg1.ts").writeBytes(ts(0x47, 9))
        JoinIndex.start(dir)

        val idx = JoinIndex.decide(dir, rec())!!

        // seg0.ts is missing, so nothing is taken out of order.
        assertTrue(JoinIndex.join(dir, idx).pieces.isEmpty())
        assertTrue(File(dir, "seg1.ts").exists())
    }

    private fun assertArrayEquals(expected: ByteArray, actual: ByteArray) =
        org.junit.Assert.assertArrayEquals(expected, actual)
}

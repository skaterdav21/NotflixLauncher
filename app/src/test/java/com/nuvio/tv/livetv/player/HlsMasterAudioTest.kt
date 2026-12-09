package com.nuvio.tv.livetv.player

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A channel whose picture and sound are saved separately used to write nothing at all until
 * whichever track was late had saved a piece. Watching the recording in that window found no
 * playlist and answered "That recording can't be played", while the recording kept growing
 * (one report: 16 minutes and 300 MB, and it never became playable).
 *
 * The picture is playable on its own, so the playlists now appear as soon as it does, and the
 * sound is added to the master when it turns up.
 */
class HlsMasterAudioTest {

    @get:Rule val tmp = TemporaryFolder()

    private val choice = HlsPieces.Choice(
        videoUrl = "https://example/video.m3u8",
        audioUrl = "https://example/audio.m3u8",
        audioLanguage = "en",
        streamAttrs = "BANDWIDTH=5000000"
    )

    private fun read(f: File) = f.readText()

    @Test
    fun `a picture-only master is readable and points at the picture`() {
        val master = File(tmp.root, "index.m3u8")
        HlsPieces.writeMaster(master, choice, "video.m3u8", audioName = null)
        val text = read(master)

        assertTrue("must be a master the player can follow", HlsPieces.isMaster(text))
        // The first name in it is the picture: that is what savedSec and the player follow.
        val first = text.lines().map { it.trim() }.first { it.isNotEmpty() && !it.startsWith("#") }
        assertTrue(first, first == "video.m3u8")
        // Until there is sound, nothing claims to have any: an empty audio track would leave the
        // player waiting for a stream that doesn't exist.
        assertFalse(text.contains("TYPE=AUDIO"))
    }

    @Test
    fun `the master names the sound once it has been saved`() {
        val master = File(tmp.root, "index.m3u8")
        HlsPieces.writeMaster(master, choice, "video.m3u8", audioName = "audio.m3u8")
        val text = read(master)

        assertTrue(HlsPieces.isMaster(text))
        assertTrue(text.contains("URI=\"audio.m3u8\""))
        assertTrue(text.contains("AUDIO=\"aud\""))
        // The language is kept, so a device still picks the right track.
        assertTrue(text.contains("LANGUAGE=\"en\""))
    }
}

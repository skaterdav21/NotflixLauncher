package com.nuvio.tv.livetv.record

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A joined recording has to play from its one file, not from a playlist of pieces it no longer
 * has.
 *
 * The join removes the pieces, but the recording still said nothing about the joined file, so
 * playback went through index.m3u8 and asked the server for segments that were gone. The player
 * sat on "Loading" for ever. RecordingMedia.mediaFile decides which file is used, so that choice
 * is what these pin.
 */
class JoinedPlaybackTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun rec(joined: String?, exists: Boolean = true, smb: Boolean = false): LiveTvRecording {
        val dir = tmp.newFolder("rec")
        if (joined != null) File(dir, joined).writeBytes(ByteArray(64) { 0x47 })
        File(dir, "index.m3u8").writeText("#EXTM3U\n#EXTINF:6,\nseg0.ts\n")
        if (!exists) File(dir, joined!!).delete()
        return LiveTvRecording(
            id = "rec1", channelKey = "ch", channelName = "Channel", channelLogo = null,
            title = "The King of Queens", startedAtMs = 1L, stopAtMs = 2L,
            status = RecordingStatus.DONE, dir = dir.absolutePath, smb = smb, joinedFile = joined
        )
    }

    @Test
    fun `a joined recording plays through its playlist, which carries the seek map`() {
        val r = rec("The King of Queens - 2026-11-30 21.24.ts")

        // A bare .ts has no duration, so it plays but cannot be scrubbed. JoinedPlaylistTest
        // covers the playlist the join writes; this is the choice of what to play.
        assertEquals("index.m3u8", RecordingMedia.mediaFile(r).name)
    }

    @Test
    fun `a recording that was not joined plays its playlist`() {
        val r = rec(joined = null)

        assertEquals("index.m3u8", RecordingMedia.mediaFile(r).name)
    }

    @Test
    fun `a joined recording on a share plays its playlist`() {
        val r = rec("Show.ts", exists = false, smb = true)

        assertEquals("index.m3u8", RecordingMedia.mediaFile(r).name)
    }
}

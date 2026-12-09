package com.nuvio.tv.livetv.player

import com.nuvio.tv.livetv.record.RecordingMedia
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A recording joined into one `.ts` has to be opened as MPEG-TS, not as a playlist.
 *
 * playSavedRecording went through localRecordingSource, which sets the MIME type to HLS for
 * everything, so a joined recording was handed to the HLS parser. ExoPlayer then failed with
 * "ParserException: Input does not start with the #EXTM3U header" and the screen said
 * "This recording couldn't be played" — the recording was fine, only mislabelled.
 */
class RecordingSourceMimeTest {

    private fun recordingMimeFor(url: String) = RecordingMedia.mimeFor(url)

    @Test
    fun `a joined recording is read as MPEG-TS`() {
        assertEquals("video/mp2t", recordingMimeFor("content://media/external/Death in Paradise.ts"))
        assertEquals("video/mp2t", recordingMimeFor("http://127.0.0.1:45231/abc/Death in Paradise.ts"))
    }

    @Test
    fun `a recording still being made is read as a playlist`() {
        assertEquals("application/vnd.apple.mpegurl", recordingMimeFor("http://127.0.0.1:45231/abc/index.m3u8"))
        assertEquals("application/vnd.apple.mpegurl", recordingMimeFor("content://media/external/audio.m3u8"))
    }

    @Test
    fun `an upper-case extension is still recognised`() {
        assertEquals("video/mp2t", recordingMimeFor("content://media/external/Show.TS"))
    }
}

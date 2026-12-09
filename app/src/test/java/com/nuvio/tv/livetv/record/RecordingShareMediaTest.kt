package com.nuvio.tv.livetv.record

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A recording kept on a share has to be played from the share.
 *
 * mediaFile asked the local filesystem whether the joined .ts existed. A share recording has
 * nothing where this device can see it — its media is read from the share through the
 * recording server — so that check said "not found" for every joined recording on a share and
 * the player was told it could not be played. The name is what matters for those.
 */
class RecordingShareMediaTest {

    private fun rec(smb: Boolean, joined: String?) = LiveTvRecording(
        id = "rec1",
        channelKey = "ch",
        channelName = "Channel",
        channelLogo = null,
        title = "Death in Paradise",
        startedAtMs = 0L,
        stopAtMs = 1L,
        status = RecordingStatus.DONE,
        dir = "/data/user/0/app/files/recordings_remote/Death in Paradise 2026-11-30 20-00",
        smb = smb,
        joinedFile = joined
    )

    @Test
    fun `a joined recording on a share plays through its playlist, even though none of it is here`() {
        val file = RecordingMedia.mediaFile(rec(smb = true, joined = "Death in Paradise 2026-11-30 20-00.ts"))

        assertEquals(RecordingMedia.PLAYLIST, file.name)
        // Nothing exists locally: the check must not depend on it.
        assertEquals(false, file.isFile)
    }

    @Test
    fun `a share recording that was not joined plays its playlist`() {
        val file = RecordingMedia.mediaFile(rec(smb = true, joined = null))

        assertEquals(RecordingMedia.PLAYLIST, file.name)
    }

    @Test
    fun `a local joined recording still has to exist`() {
        // A local recording whose joined file is gone falls back to its playlist, as before.
        val file = RecordingMedia.mediaFile(rec(smb = false, joined = "gone.ts"))

        assertEquals(RecordingMedia.PLAYLIST, file.name)
    }
}

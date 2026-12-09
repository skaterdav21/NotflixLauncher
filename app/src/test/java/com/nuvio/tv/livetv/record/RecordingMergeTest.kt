package com.nuvio.tv.livetv.record

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * One recording must be listed once.
 *
 * The same recording exists twice: made here (kept under `rec1796…`), and read back off the share
 * by its folder. `readRemoteRecordings` used to take the *folder name* as the id, and the folder is
 * named after the show, so the two entries never matched and Recordings showed the show twice.
 *
 * These pin how the two lists are merged.
 */
class RecordingMergeTest {

    private fun rec(id: String, smbDir: String?, smb: Boolean = false) = LiveTvRecording(
        id = id, channelKey = "ch", channelName = "Channel", channelLogo = null,
        title = "The King of Queens", startedAtMs = 1_796_094_000_000L, stopAtMs = 1_796_095_000_000L,
        status = RecordingStatus.DONE, dir = "/recordings/$id", smb = smb, smbDir = smbDir
    )

    /** The merge refreshRemote does: [local] here, [scanned] read from the share. */
    private fun merged(local: List<LiveTvRecording>, scanned: List<LiveTvRecording>, alreadyRemote: Set<String>): List<LiveTvRecording> {
        val shareDirs = scanned.mapNotNull { it.smbDir?.trim('/') }.toSet()
        val here = local.filter { it.id !in alreadyRemote && it.shareDir !in shareDirs }
        val taken = here.flatMapTo(HashSet()) { listOf(it.id, it.shareDir) }
        return (here + scanned.filter { it.id !in taken && it.shareDir !in taken })
            .sortedByDescending { it.startedAtMs }
    }

    @Test
    fun `the recording made here is not listed again from the share`() {
        val here = rec("rec1796094000000", "The King of Queens 2026-11-30 21-24")
        // Read from the share: same recording, and now carrying its own id from info.json.
        val fromShare = rec("rec1796094000000", "The King of Queens 2026-11-30 21-24", smb = true)

        assertEquals(1, merged(listOf(here), listOf(fromShare), emptySet()).size)
    }

    @Test
    fun `an older share entry stored under the folder name is still matched by folder`() {
        // info.json written before this fix kept the folder name as the id: the ids differ but
        // the folder is the same, so it is the same recording.
        val here = rec("rec1796094000000", "The King of Queens 2026-11-30 21-24")
        val oldShareEntry = rec("The King of Queens 2026-11-30 21-24", "The King of Queens 2026-11-30 21-24", smb = true)

        assertEquals(1, merged(listOf(here), listOf(oldShareEntry), emptySet()).size)
    }

    @Test
    fun `a recording only on the share is still listed`() {
        // Made on another TV: nothing here to match it against, so it must appear.
        val other = rec("rec1700000000000", "Made on the other TV", smb = true)

        assertEquals(1, merged(emptyList(), listOf(other), emptySet()).size)
    }

    @Test
    fun `two different recordings are both listed`() {
        val a = rec("rec1", "Show A", smb = true)
        val b = rec("rec2", "Show B", smb = true)

        assertEquals(2, merged(emptyList(), listOf(a, b), emptySet()).size)
    }

    @Test
    fun `a local recording already known to be from the share is not duplicated`() {
        val here = rec("rec1796094000000", null)
        val fromShare = rec("rec1796094000000", "The King of Queens", smb = true)

        // Already counted as a remote entry in a previous scan: replacing it, not adding beside.
        assertEquals(1, merged(listOf(here), listOf(fromShare), setOf("rec1796094000000")).size)
    }
}

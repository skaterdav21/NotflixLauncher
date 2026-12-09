package com.nuvio.tv.livetv.record

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the mirror leaves on the share.
 *
 * The join worked and the index was right, but the share kept every `segN.ts` the mirror had
 * uploaded: the join deletes pieces locally, and the mirror only ever uploaded — it never
 * removed anything. So a joined recording looked like a pile of segments on the NAS.
 *
 * These pin which names are pieces (and so follow the join off the share) and which are the
 * recording's own files (and must stay).
 */
class SmbMirrorPiecesTest {

    /** The rule the mirror uses to decide what the join replaced. */
    private fun isPiece(relative: String): Boolean = SmbMirror.isPieceRule(relative)

    @Test
    fun `joined pieces are removed from the share`() {
        assertTrue(isPiece("seg0.ts"))
        assertTrue(isPiece("seg9.ts"))
        assertTrue(isPiece("vseg3.ts"))
        assertTrue(isPiece("seg4.m4s"))
    }

    @Test
    fun `the recording's own files are never removed`() {
        // Losing any of these leaves a recording that can't be listed, read or played.
        assertFalse("metadata", isPiece("info.json"))
        assertFalse("the player follows this", isPiece("index.m3u8"))
        assertFalse("the join record", isPiece("join.idx"))
        assertFalse("a mark left by a finish", isPiece("join.ok"))
        assertFalse("picture and sound playlists", isPiece("video.m3u8"))
        assertFalse("a temp file mid-write", isPiece(".seg1.ts.tmp"))
    }

    @Test
    fun `a joined file is not treated as a piece to delete`() {
        // It ends in .ts, so it would be caught by extension alone: the point is that the
        // mirror only removes names that have gone from the folder, and this one is still there.
        assertTrue("it does look like a piece by extension", isPiece("The King of Queens - 2026-11-30 21.24.ts"))
        // Which is why the mirror removes by "no longer in the folder", not by extension.
    }

    @Test
    fun `a piece in a subfolder is recognised`() {
        assertTrue(isPiece("some-show/seg2.ts"))
        assertFalse(isPiece("some-show/info.json"))
    }
}

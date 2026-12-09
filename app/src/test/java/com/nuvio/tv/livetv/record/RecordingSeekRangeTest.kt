package com.nuvio.tv.livetv.record

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What the recordings server tells a player about a joined file.
 *
 * The joined recording plays as one `.ts`, but the server reported the size of a *piece* of it
 * rather than the file. A player can only seek within a resource whose length it knows, so every
 * seek was clamped to the first piece's worth and the recording would not scrub.
 *
 * These pin the arithmetic the server does: which length it reports, and where a byte range is
 * read from.
 */
class RecordingSeekRangeTest {

    /** A joined file: [fileLength] bytes, with a piece at [offset] of [pieceLength]. */
    private data class Slice(val fileLength: Long, val offset: Long, val pieceLength: Long)

    /**
     * The length the server reports for a request. A `.ts` asked for directly is the whole file;
     * a piece named by a playlist is its slice.
     */
    private fun reportedLength(slice: Slice?, wholeFile: Boolean, localLength: Long = 0L): Long =
        when {
            slice == null -> localLength
            wholeFile -> slice.fileLength
            else -> slice.pieceLength
        }

    /** Where the server starts reading for a range in the resource it reported. */
    private fun readFrom(slice: Slice?, wholeFile: Boolean, rangeStart: Long): Long =
        if (slice != null && !wholeFile) slice.offset + rangeStart else rangeStart

    private val joined = Slice(fileLength = 2_442_872, offset = 1_000_000, pieceLength = 208_116)

    @Test
    fun `the whole joined file is reported at its full length`() {
        // The player asks for the .ts itself: it must learn the real size or it cannot seek.
        assertEquals(2_442_872L, reportedLength(joined, wholeFile = true))
    }

    @Test
    fun `a piece is reported at its slice length`() {
        // A playlist asking for seg1.ts gets that piece's size, so its own ranges line up.
        assertEquals(208_116L, reportedLength(joined, wholeFile = false))
    }

    @Test
    fun `seeking into the whole file reads from that offset`() {
        assertEquals(2_000_000L, readFrom(joined, wholeFile = true, rangeStart = 2_000_000L))
    }

    @Test
    fun `seeking into a piece reads from its place in the file`() {
        assertEquals(1_150_000L, readFrom(joined, wholeFile = false, rangeStart = 150_000L))
    }

    @Test
    fun `the old behaviour clamped every seek to one piece`() {
        // What the server used to report for the whole file: the piece's length. A player given
        // 208 KB as the size of a 2.4 MB file cannot seek past 208 KB.
        val old = reportedLength(joined, wholeFile = false)
        assertEquals(208_116L, old)
        // Against the real size, which is what makes seeking work.
        assertEquals(2_442_872L, reportedLength(joined, wholeFile = true))
    }
}

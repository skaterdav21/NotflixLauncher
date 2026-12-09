package com.nuvio.tv.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer

class SubtitleFontsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    /** Builds a minimal valid SFNT TrueType header + `name` table containing [familyName]. */
    private fun minimalTtfWithFamily(familyName: String): ByteArray {
        val nameBytes = familyName.toByteArray(Charsets.UTF_16BE)
        val nameTableSize = 6 + 12 + nameBytes.size
        val tableOffset = 12 + 16
        val buf = ByteBuffer.allocate(tableOffset + nameTableSize)
        // SFNT header: 0x00010000, numTables=1
        buf.put(byteArrayOf(0, 1, 0, 0))
        buf.putShort(1)
        buf.putShort(0); buf.putShort(0); buf.putShort(0)
        // Table record: 'name'
        buf.put("name".toByteArray(Charsets.US_ASCII))
        buf.putInt(0) // checksum
        buf.putInt(tableOffset)
        buf.putInt(nameTableSize)
        // Name table: format=0, count=1, stringOffset=18
        buf.putShort(0)
        buf.putShort(1)
        buf.putShort(18)
        // Name record: platformID=3 (Windows), encodingID=1, lang=0x0409, nameID=1 (Family)
        buf.putShort(3)
        buf.putShort(1)
        buf.putShort(0x0409)
        buf.putShort(1)
        buf.putShort(nameBytes.size.toShort())
        buf.putShort(0)
        buf.put(nameBytes)
        return buf.array()
    }

    @Test
    fun validates_ttf_and_otf_headers_and_rejects_invalid_files() {
        val validTtf = minimalTtfWithFamily("Notflix Sans")
        assertTrue(isSupportedSubtitleFont("NotflixSans.ttf", validTtf))
        assertFalse(isSupportedSubtitleFont("NotflixSans.txt", validTtf))
        assertFalse(isSupportedSubtitleFont("bad.ttf", "not a font at all".toByteArray()))
        assertFalse(isSupportedSubtitleFont("tiny.otf", byteArrayOf(1, 2, 3)))
    }

    @Test
    fun extracts_font_family_name_from_sfnt_name_table() {
        val validTtf = minimalTtfWithFamily("Cinema Subtitles")
        assertEquals("Cinema Subtitles", extractFontFamilyName(validTtf))
    }

    @Test
    fun import_list_deduplicate_and_remove_persist_in_directory() {
        val dir = tempFolder.newFolder("subtitle-fonts")
        val bytes = minimalTtfWithFamily("Cinema Subtitles")

        val imported = SubtitleFonts.importIntoDir(dir, "CinemaSubtitles.ttf", bytes, validateTypeface = false)
        assertEquals("CinemaSubtitles", imported.name)
        assertEquals("Cinema Subtitles", imported.familyName)

        // Importing the exact same bytes deduplicates instead of creating a duplicate entry
        val duplicate = SubtitleFonts.importIntoDir(dir, "Copy.ttf", bytes, validateTypeface = false)
        assertEquals(imported.id, duplicate.id)
        assertEquals(1, SubtitleFonts.installedInDir(dir).size)

        // Removing clears index and deletes file
        SubtitleFonts.removeFromDir(dir, imported.id)
        assertTrue(SubtitleFonts.installedInDir(dir).isEmpty())
    }
}

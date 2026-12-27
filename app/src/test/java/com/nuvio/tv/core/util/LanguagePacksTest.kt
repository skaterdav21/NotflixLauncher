package com.nuvio.tv.core.util

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

class LanguagePacksTest {
    /** The build names packs after the values-xx folders; every one must be found from the language's own code. */
    @Test
    fun `every translated language finds its pack`() {
        val folders = File("src/main/res").list().orEmpty()
            .mapNotNull { Regex("values-(?:b\\+)?([a-z]{2,3})(?:[-+].*)?").matchEntire(it)?.groupValues?.get(1) }
            .filter { it in Locale.getISOLanguages() || it in setOf("in", "iw", "no") }.toSet()
        assertTrue("only found $folders", folders.size > 20)
        for (language in folders) {
            assertTrue(language, language in LanguagePacks.packNames(Locale.forLanguageTag(language).language))
            assertTrue(language, language in LanguagePacks.packNames(language))
        }
    }
}

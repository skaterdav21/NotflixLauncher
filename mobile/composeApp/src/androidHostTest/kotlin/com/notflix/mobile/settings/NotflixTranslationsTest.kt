package com.notflix.mobile.settings

import com.nuvio.app.features.settings.AppLanguage
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Test
import org.w3c.dom.Element
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Validate the resources shipped by Compose, rather than a second list of translated strings. */
class NotflixTranslationsTest {
    private val resources = File("src/commonMain/composeResources")
    private val ownFiles = listOf("notflix_strings.xml", "notflix_whats_new.xml", "notflix_settings_strings.xml")
    private val formats = Regex("%(?:\\d+\\$)?[-#+ 0,(<]*\\d*(?:\\.\\d+)?[tT]?[a-zA-Z%]")
    private val variants = AppLanguage.entries.filter { it != AppLanguage.DEVICE }.associate { language ->
        language.code to when (language.code) {
            "en" -> "values"
            "pt-BR" -> "values-pt-rBR"
            "zh-CN" -> "values-zh-rCN"
            "zh-TW" -> "values-zh-rTW"
            "sr-Latn" -> "values-b+sr+Latn"
            "es-419" -> "values-b+es+419"
            else -> "values-${language.code}"
        }
    }
    private val resourceVariants = variants + mapOf(
        "legacy-id" to "values-in", "zh-base" to "values-zh",
        "zh-Hans" to "values-b+zh+Hans", "zh-Hant" to "values-b+zh+Hant",
    )

    private fun elements(file: File): List<Element> = DocumentBuilderFactory.newInstance().apply {
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
    }.newDocumentBuilder().parse(file).documentElement.children()

    private fun Element.children() = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
    private fun Element.key() = tagName to getAttribute("name")
    private fun markers(text: String) = formats.findAll(text).map { it.value }.sorted().toList()

    @Test fun all_notflix_resources_have_every_key_in_english_order_and_keep_format_arguments() {
        for ((code, folder) in resourceVariants) for (name in ownFiles) {
            val source = elements(File(resources, "values/$name")).filter { it.getAttribute("translatable") != "false" }
            val translated = elements(File(resources, "$folder/$name")).filter { it.getAttribute("translatable") != "false" }
            assertEquals(source.map { it.key() }, translated.map { it.key() }, "$code/$name: keys and order")
            source.zip(translated).forEach { (english, local) ->
                val context = "$code/${english.getAttribute("name")}"
                assertTrue(local.textContent.isNotBlank(), context)
                assertFalse('\uFFFD' in local.textContent, context)
                when (english.tagName) {
                    "string" -> assertEquals(markers(english.textContent), markers(local.textContent), context)
                    "string-array" -> {
                        assertEquals(english.children().size, local.children().size, context)
                        english.children().zip(local.children()).forEach { (a, b) ->
                            assertEquals(markers(a.textContent), markers(b.textContent), context)
                        }
                    }
                    "plurals" -> {
                        val other = local.children().single { it.getAttribute("quantity") == "other" }
                        assertEquals(markers(english.children().last().textContent), markers(other.textContent), context)
                        local.children().forEach { item ->
                            // Natural zero/one/two forms may spell out the count (as in Arabic).
                            assertTrue(markers(item.textContent).all { it in markers(other.textContent) }, context)
                        }
                    }
                }
            }
        }
    }

    @Test fun locale_files_have_no_duplicate_resources_and_language_names_are_localized() {
        val languageSource = File("src/commonMain/kotlin/com/nuvio/app/features/settings/AppLanguage.kt").readText()
        val labels = Regex("Res\\.string\\.(\\w+)").findAll(languageSource).map { it.groupValues[1] }.toSet()
        for ((code, folder) in resourceVariants) {
            val entries = File(resources, folder).listFiles()!!.filter { it.extension == "xml" }.flatMap(::elements)
            assertEquals(entries.size, entries.map { it.key() }.toSet().size, "$code duplicates")
            // The picker must not fall back to English for any newly added language name.
            val names = entries.filter { it.tagName == "string" }.map { it.getAttribute("name") }.toSet()
            assertTrue(names.containsAll(labels), "$code missing labels: ${labels - names}")
        }
    }

    @Test fun complex_season_plurals_have_the_required_forms() {
        val required = mapOf(
            "ar" to setOf("zero", "one", "two", "few", "many", "other"),
            "he" to setOf("one", "two", "other"),
            "bs" to setOf("one", "few", "other"), "sr-Latn" to setOf("one", "few", "other"),
            "lt" to setOf("one", "few", "many", "other"), "sl" to setOf("one", "two", "few", "other"),
            "uk" to setOf("one", "few", "many", "other"), "ru" to setOf("one", "few", "many", "other"),
            "pl" to setOf("one", "few", "many", "other"), "ro" to setOf("one", "few", "other"),
        )
        for ((code, forms) in required) {
            val plural = elements(File(resources, "${variants.getValue(code)}/notflix_strings.xml"))
                .single { it.getAttribute("name") == "notflix_detail_seasons" }
            assertTrue(plural.children().map { it.getAttribute("quantity") }.toSet().containsAll(forms), code)
        }
    }

    @Test fun android_and_ios_declare_the_same_39_languages() {
        val expected = variants.keys
        val android = elements(File("src/androidMain/res/xml/locale_config.xml")).map { it.getAttribute("android:name") }.toSet()
        assertEquals(expected, android)
        val plist = File("../iosApp/iosApp/Info.plist").readText().substringAfter("<key>CFBundleLocalizations</key>").substringBefore("</array>")
        assertEquals(expected, Regex("<string>(.*?)</string>").findAll(plist).map { it.groupValues[1] }.toSet())
    }

    @Test fun format_validation_distinguishes_index_type_and_literal_percent() {
        assertEquals(listOf("%%", "%1\$s", "%2\$d"), markers("%1\$s / %2\$d %%"))
        assertFalse(markers("%1\$s") == markers("%1\$d"))
        assertFalse(markers("%1\$s") == markers("%2\$s"))
    }
}

package com.notflix.mobile.detail

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The TV's `WikipediaHtmlParser` (full build): offline reading of the article; third-party quotes,
 * box office and awards are left out as whole paragraphs; at most 3 paragraphs and 900 characters.
 */
internal actual object NotflixWikipediaHtml {
    actual val available: Boolean = true

    private val excludedTags = setOf("script", "style", "table", "figure", "blockquote", "q", "cite", "iframe", "svg", "math", "form", "noscript", "template", "aside")
    private val excludedClasses = setOf("reference", "mw-ref", "noprint", "hatnote", "navbox", "infobox", "metadata", "reflist", "mw-references-wrap", "quotebox", "mw-empty-elt", "error")
    private val quote = Regex("[\"“”«»„‟]")
    private val singleQuotation = Regex("[‘'][^’'\\n]{20,}[’']")
    private val thirdPartyConsensus = Regex("rotten\\s+tomatoes|metacritic|tomatometer|critics['’]?\\s+consensus|consenso\\s+(de\\s+los\\s+)?cr[ií]ticos", RegexOption.IGNORE_CASE)
    private val anaphora = Regex("^(however|nevertheless|similarly|moreover|he|she|they|it|this|that|these|those|the latter|sin embargo|no obstante|por su parte|además|asimismo|él|ella|ellos|estas?|estos?|su|sus)\\b", RegexOption.IGNORE_CASE)
    private val nonCriticalResults = Regex("taquilla|recaud|presupuesto|box[ -]office|gross(?:ed|ing)?\\b|revenue|budget|profits?\\b|millions? of dollars|millones? de d[oó]lares|premios?\\b|nominaci[oó]n|nominad[oa]|awards?\\b|nominat|[oó]scars?\\b|palma de oro|oso de oro|globos? de oro|golden globes?", RegexOption.IGNORE_CASE)
    private val criticalContext = Regex("cr[ií]tic|reseñ|elogi|aclam|opini[oó]n|reviews?\\b|acclaim|prais", RegexOption.IGNORE_CASE)
    private val hiddenStyle = Regex("display\\s*:\\s*none|visibility\\s*:\\s*hidden", RegexOption.IGNORE_CASE)
    private val heading = Regex("h[1-6]")
    private val json = Json { ignoreUnknownKeys = true }

    private data class Section(val line: String, val anchor: String, val heading: Element, val rank: Int)

    actual fun parse(
        payload: String, identity: WikipediaIdentity, entityId: String, language: String, articleUrl: String, fetchedAt: Long,
    ): WikipediaExtract? = runCatching {
        val expectedTitle = NotflixWikipediaPolicy.article(articleUrl, language)?.second ?: return null
        val response = json.parseToJsonElement(payload).jsonObject
        if ("error" in response) return null
        val parsed = response["parse"]?.jsonObject ?: return null
        val title = parsed["title"]?.jsonPrimitive?.content ?: return null
        if (title.replace('_', ' ') != expectedTitle) return null
        fun positiveNumber(key: String): Long? = parsed[key]?.jsonPrimitive?.content
            ?.takeIf { Regex("[1-9][0-9]{0,17}").matches(it) }?.toLongOrNull()
        val revision = positiveNumber("revid") ?: return null
        val pageId = positiveNumber("pageid") ?: return null
        val html = (parsed["text"] as? JsonPrimitive)?.content ?: return null
        if (html.encodeToByteArray().size > NotflixWikipediaPolicy.MAX_RESPONSE_BYTES) return null
        val sections = parsed["tocdata"]?.jsonObject?.get("sections")?.jsonArray ?: return null
        if (sections.size > 256) return null
        val document = Ksoup.parse(html)
        val choices = sections.mapNotNull { raw ->
            val s = raw.jsonObject
            val line = Ksoup.parse(s["line"]?.jsonPrimitive?.content.orEmpty()).text()
            val anchor = s["anchor"]?.jsonPrimitive?.content.orEmpty()
            val from = (s["fromTitle"] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (from != null && from.replace('_', ' ') != expectedTitle) return@mapNotNull null
            if (!NotflixWikipediaPolicy.safeLabel(line, 200) || !NotflixWikipediaPolicy.safeLabel(anchor, 300)) return@mapNotNull null
            val rank = rank(line, language) ?: return@mapNotNull null
            val target = document.getElementById(anchor) ?: return@mapNotNull null
            val head = (listOf(target) + target.parents()).firstOrNull { heading.matches(it.tagName()) } ?: return@mapNotNull null
            val headingText = head.clone().apply { select(".mw-editsection").remove() }.text()
            if (NotflixWikipediaPolicy.normalizedHeading(headingText) != NotflixWikipediaPolicy.normalizedHeading(line)) return@mapNotNull null
            Section(line, anchor, head, rank)
        }.sortedBy { it.rank }
        val all = document.getAllElements().toList()
        for (section in choices) {
            val paragraphs = extractParagraphs(all, section.heading, section.rank > 0)
            if (paragraphs.isNotEmpty()) {
                val result = WikipediaExtract(
                    identity.imdbId, identity.type, entityId, language, title, articleUrl,
                    section.line, section.anchor, pageId, revision, fetchedAt, paragraphs,
                )
                if (result.validFor(identity)) return result
            }
        }
        null
    }.getOrNull()

    private fun rank(line: String, language: String): Int? {
        val n = NotflixWikipediaPolicy.normalizedHeading(line)
        return when (language) {
            "es" -> when (n) {
                "recepcion critica", "recepcion y critica", "critica", "criticas", "acogida critica" -> 0
                "recepcion" -> 1
                else -> null
            }
            "en" -> when (n) {
                "critical response", "critical reception", "critical reaction", "critical assessment" -> 0
                "reception", "criticism" -> 1
                else -> null
            }
            else -> null
        }
    }

    private fun extractParagraphs(elements: List<Element>, heading: Element, requireCriticalContext: Boolean): List<String> {
        val result = mutableListOf<String>()
        var length = 0
        var skipped = false
        val start = elements.indexOf(heading)
        if (start < 0) return emptyList()
        for (p in elements.drop(start + 1)) {
            // Stop even at a subsection: box office and awards are not criticism.
            if (this.heading.matches(p.tagName())) break
            if (p.tagName() != "p") continue
            val ancestors = listOf(p) + p.parents()
            val unsafe = ancestors.any {
                it.tagName() in excludedTags || it.classNames().any(excludedClasses::contains) ||
                    it.hasAttr("hidden") || it.attr("aria-hidden").equals("true", true) || hiddenStyle.containsMatchIn(it.attr("style"))
            } || p.select("q,cite,blockquote,script,style,table,figure,iframe,svg,math,form").isNotEmpty()
            val text = p.clone().apply { select("sup,.reference,.mw-ref,.noprint").remove() }.text().replace(Regex("\\s+"), " ").trim()
            if (unsafe || text.length < 60 || !NotflixWikipediaPolicy.safeLabel(text, 16_384) || quote.containsMatchIn(text) ||
                singleQuotation.containsMatchIn(text) || thirdPartyConsensus.containsMatchIn(text) || nonCriticalResults.containsMatchIn(text) ||
                (requireCriticalContext && !criticalContext.containsMatchIn(text)) || (skipped && anaphora.containsMatchIn(text))
            ) { skipped = true; continue }
            val separator = if (result.isEmpty()) 0 else 2
            val available = 900 - length - separator
            val clipped = completeSentences(text, available)
            if (clipped.length < 60) { if (available < 60) break; skipped = true; continue }
            result += clipped
            length += clipped.length + separator
            skipped = false
            if (result.size == 3 || clipped.length < text.length) break
        }
        return result
    }

    /**
     * Whole sentences up to [limit]. The TV uses the platform's sentence rules (BreakIterator); here a
     * sentence ends at «.», «!», «?» or «…» followed by a space or the end.
     */
    internal fun completeSentences(text: String, limit: Int): String {
        var valid = 0
        Regex("[.!?…](?=\\s|$)").findAll(text).forEach { match ->
            val end = match.range.last + 1
            if (end <= limit) valid = end
        }
        return text.substring(0, valid).trim()
    }
}

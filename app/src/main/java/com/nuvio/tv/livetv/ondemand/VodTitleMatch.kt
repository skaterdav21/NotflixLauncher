package com.nuvio.tv.livetv.ondemand

import com.nuvio.tv.core.tmdb.TmdbMetadataService
import com.nuvio.tv.data.local.TmdbSettingsDataStore
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.livetv.data.boundedCache
import com.nuvio.tv.livetv.ui.LiveTvSearchBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.text.Normalizer

/**
 * Launcher: better title matching for On Demand (movies and series from M3U / Xtream / MAC playlists).
 * Fork file. The rest of the app calls into it from a few one-line hooks:
 *  - [fold]: how titles are compared. Accents, Arabic letter variants and digits in other scripts no longer
 *    make two spellings of one title differ ("Amélie" = "Amelie", "أحمد" = "احمد").
 *  - [query] / [withoutParens]: words in parentheses are part of the title ("Protection (très) rapproché"),
 *    so they are searched with, and also without when that finds nothing.
 *  - [VodTmdbFallback]: when none of your addons has a title, TMDB is searched directly, in your TMDB language,
 *    English and (for Arabic titles) Arabic, comparing against the localized and the original title.
 *  - [VodExtras]: the synopsis and backdrop that fallback (or the provider) found, for the On Demand hero.
 */
object VodTitleMatch {
    private val PAREN = Regex("""\(([^)]*)\)""")
    private val YEAR_ONLY = Regex("""\s*(?:19|20)\d{2}\s*""")
    private val SPACES = Regex("""\s+""")

    /** [s] reduced to what identifies a title: lower case, no accents, Arabic variants merged, letters and digits only. */
    fun fold(s: String): String {
        val d = Normalizer.normalize(s.lowercase().replace("&", "and"), Normalizer.Form.NFD)
        val out = StringBuilder(d.length)
        for (ch in d) {
            if (Character.getType(ch) == Character.NON_SPACING_MARK.toInt()) continue
            when (ch) {
                'أ', 'إ', 'آ', 'ٱ' -> out.append('ا')
                'ى', 'ئ' -> out.append('ي')
                'ة' -> out.append('ه')
                'ؤ' -> out.append('و')
                'ß' -> out.append("ss")
                'œ' -> out.append("oe")
                'æ' -> out.append("ae")
                'ø' -> out.append('o')
                'đ' -> out.append('d')
                'ł' -> out.append('l')
                else -> when {
                    Character.isDigit(ch) -> out.append(Character.forDigit(Character.digit(ch, 10), 10))
                    Character.isLetter(ch) -> out.append(ch)
                }
            }
        }
        return out.toString()
    }

    /** The search text for an On Demand title: cleaned like any title, but words in parentheses are kept. */
    fun query(title: String): String {
        val kept = title.replace(PAREN) { m -> if (YEAR_ONLY.matches(m.groupValues[1])) m.value else " ${m.groupValues[1]} " }
        return LiveTvSearchBridge.cleanTitle(kept).ifBlank { title.trim() }
    }

    /** [title] with its parenthesized words taken out, or null when it has none (or nothing is left). */
    fun withoutParens(title: String): String? {
        if (!PAREN.containsMatchIn(title)) return null
        val bare = title.replace(PAREN, " ").replace(SPACES, " ").trim().trim('-', '–', ':', ' ')
        return bare.takeIf { it.length >= 2 && it != title }
    }

    fun hasArabic(s: String): Boolean = s.any { it in '؀'..'ۿ' || it in 'ݐ'..'ݿ' }
}

/** What On Demand's hero can show for a title when the addons gave nothing: provider synopsis, TMDB synopsis and backdrop. */
object VodExtras {
    data class Extra(val description: String?, val background: String?)

    private val extras = boundedCache<String, Extra>(1_500)

    fun put(uid: String, extra: Extra) { extras[uid] = extra }
    fun has(uid: String): Boolean = extras.containsKey(uid)

    /**
     * Fills the gaps in a card: no synopsis from the addons gives the provider's own, then TMDB's;
     * no backdrop gives TMDB's. Never replaces what the addons supplied.
     */
    fun decorate(item: VodItem, meta: MetaPreview): MetaPreview {
        val extra = extras[item.uid]
        val description = meta.description?.takeIf { it.isNotBlank() }
            ?: item.providerPlot?.takeIf { it.isNotBlank() }
            ?: extra?.description?.takeIf { it.isNotBlank() }
        val background = meta.background?.takeIf { it.isNotBlank() } ?: extra?.background?.takeIf { it.isNotBlank() }
        return if (description == meta.description && background == meta.background) meta
        else meta.copy(description = description, background = background)
    }
}

/**
 * TMDB looked up by title for On Demand titles none of your addons has, with the title's own language.
 * One match per title (remembered for the session); a match must have the same title, localized or original,
 * and for films the same release year (a year off is allowed).
 */
@javax.inject.Singleton
class VodTmdbFallback @javax.inject.Inject constructor(
    private val settings: TmdbSettingsDataStore,
    private val metadata: TmdbMetadataService
) {
    data class Found(val id: Int, val poster: String?, val description: String?, val background: String?)

    private val found = boundedCache<String, Found>(1_500)
    private val missed = boundedCache<String, Boolean>(1_500)
    private val plotsTried = boundedCache<String, Boolean>(1_500)

    /** The TMDB title for [item], searching [titles] (best first). Null when there is no sure match. */
    suspend fun find(item: VodItem, titles: List<String>): Found? {
        found[item.uid]?.let { return it }
        if (missed.containsKey(item.uid)) return null
        val series = item.kind == VodKind.SERIES
        val userLang = runCatching { settings.settings.first().language }.getOrNull().orEmpty().ifBlank { "en" }
        val languages = buildList {
            add(userLang)
            if (titles.any { VodTitleMatch.hasArabic(it) } && !userLang.startsWith("ar")) add("ar")
            if (!userLang.startsWith("en")) add("en-US")
        }.distinct()
        var reached = false
        for (query in titles.filter { it.length >= 2 }.take(3)) {
            for (lang in languages) {
                val (answered, hit) = search(query, series, item.year, lang)
                if (answered) reached = true
                if (hit == null) continue
                val enrichment = runCatching {
                    metadata.fetchEnrichment(hit.toString(), if (series) ContentType.SERIES else ContentType.MOVIE, lang)
                }.onFailure { if (it is CancellationException) throw it }.getOrNull() ?: continue
                val result = Found(hit, enrichment.poster, enrichment.description?.takeIf { it.isNotBlank() }, enrichment.backdrop)
                found[item.uid] = result
                VodExtras.put(item.uid, VodExtras.Extra(result.description, result.background))
                return result
            }
        }
        if (reached) missed[item.uid] = true
        return null
    }

    /**
     * The hero's synopsis for a title that has none yet: the provider's own (fetched once, for providers whose
     * lists don't carry it), else TMDB's. True when something new was found.
     */
    suspend fun fillSynopsis(item: VodItem, titles: List<String>, providerPlot: suspend (VodItem) -> String?): Boolean {
        if (!item.providerPlot.isNullOrBlank() || plotsTried.containsKey(item.uid)) return false
        plotsTried[item.uid] = true
        val plot = runCatching { providerPlot(item) }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        if (!plot.isNullOrBlank()) {
            VodExtras.put(item.uid, VodExtras.Extra(plot, null))
            return true
        }
        return find(item, titles)?.let { it.description != null || it.background != null } == true
    }

    private suspend fun search(query: String, series: Boolean, year: Int?, language: String): Pair<Boolean, Int?> =
        withContext(Dispatchers.IO) {
            val key = com.nuvio.tv.BuildConfig.TMDB_API_KEY
            if (key.isBlank()) return@withContext false to null
            val wanted = VodTitleMatch.fold(query)
            if (wanted.length < 2) return@withContext false to null
            val path = if (series) "tv" else "movie"
            val url = java.net.URL(
                "https://api.themoviedb.org/3/search/$path?api_key=$key&language=$language&query=" +
                    java.net.URLEncoder.encode(query, "UTF-8")
            )
            val body = try {
                val c = (url.openConnection() as java.net.HttpURLConnection).apply { connectTimeout = 6_000; readTimeout = 6_000 }
                c.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withContext false to null
            }
            val results = runCatching { org.json.JSONObject(body).optJSONArray("results") }.getOrNull()
                ?: return@withContext true to null
            var best: Int? = null
            var bestScore = Int.MIN_VALUE
            for (i in 0 until results.length()) {
                val r = results.optJSONObject(i) ?: continue
                val names = if (series) listOf(r.optString("name"), r.optString("original_name"))
                else listOf(r.optString("title"), r.optString("original_title"))
                if (names.none { it.isNotBlank() && VodTitleMatch.fold(it) == wanted }) continue
                val date = r.optString(if (series) "first_air_date" else "release_date").take(4).toIntOrNull()
                if (!series && year != null && date != null && kotlin.math.abs(date - year) > 1) continue
                var score = r.optInt("vote_count", 0)
                if (year != null && date != null && kotlin.math.abs(date - year) <= 1) score += 100_000
                if (score > bestScore) { bestScore = score; best = r.optInt("id").takeIf { it > 0 } }
            }
            true to best
        }
}

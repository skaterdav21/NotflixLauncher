package com.notflix.mobile.detail

import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.watchprogress.WatchProgressClock
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.encodedPath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Exact public identifier only (the TV's `WikipediaIdentity`): a title never guesses an identity. */
data class WikipediaIdentity(val imdbId: String, val type: String) {
    companion object {
        fun resolve(contentId: String, imdbId: String?, type: String): WikipediaIdentity? {
            if (type !in setOf("movie", "series")) return null
            val ids = listOfNotNull(contentId, imdbId).filter { NotflixWikipediaPolicy.IMDB.matches(it) }.distinct()
            return ids.singleOrNull()?.let { WikipediaIdentity(it, type) }
        }
    }

    fun valid() = NotflixWikipediaPolicy.IMDB.matches(imdbId) && type in setOf("movie", "series")
}

/** The TV's `WikipediaExtract`, checked the same way before it is shown or kept. */
@Serializable
data class WikipediaExtract(
    val imdbId: String,
    val type: String,
    val entityId: String,
    val language: String,
    val articleTitle: String,
    val articleUrl: String,
    val section: String,
    val anchor: String,
    val pageId: Long,
    val revisionId: Long,
    val fetchedAtEpochMs: Long,
    val paragraphs: List<String>,
    val adapted: Boolean = true,
) {
    fun revisionUrl(): String = URLBuilder(articleUrl).apply {
        encodedPath = "/w/index.php"
        parameters.clear()
        parameters.append("oldid", revisionId.toString())
        fragment = anchor
    }.buildString()

    fun validFor(identity: WikipediaIdentity): Boolean = runCatching {
        identity.valid() && imdbId == identity.imdbId && type == identity.type &&
            Regex("Q[1-9][0-9]{0,15}").matches(entityId) && language in listOf("es", "en") &&
            NotflixWikipediaPolicy.safeLabel(articleTitle, 512) && NotflixWikipediaPolicy.safeLabel(section, 200) &&
            NotflixWikipediaPolicy.safeLabel(anchor, 300) && pageId > 0 && revisionId > 0 && fetchedAtEpochMs > 0 &&
            NotflixWikipediaPolicy.article(articleUrl, language)?.second == articleTitle &&
            paragraphs.size in 1..3 && paragraphs.all { NotflixWikipediaPolicy.safeLabel(it, 900) && it.length >= 60 } &&
            paragraphs.joinToString("\n\n").length <= 900 && adapted
    }.getOrDefault(false)
}

/** The TV's `WikipediaPolicy`. */
object NotflixWikipediaPolicy {
    const val PARSER_VERSION = 2
    val IMDB = Regex("tt[0-9]{7,12}")
    const val LICENSE_URL = "https://creativecommons.org/licenses/by-sa/4.0/"
    const val USER_AGENT = "NotflixLab/0.1 (private local evaluation; operator contact not published)"
    const val MAX_RESPONSE_BYTES = 1024 * 1024

    fun safeLabel(value: String, max: Int): Boolean = value.isNotBlank() && value.length <= max && value.none {
        it.isISOControl() || it.category == CharCategory.FORMAT
    }

    /** Returned URLs are data; only a fixed API address built here is requested. */
    fun article(raw: String, language: String): Pair<String, String>? {
        if (language !in listOf("es", "en") || raw.length > 2048) return null
        val url = runCatching { Url(raw) }.getOrNull() ?: return null
        if (url.protocol.name != "https" || url.host != "$language.wikipedia.org" || url.port != 443 ||
            url.user != null || url.password != null || url.encodedQuery.isNotEmpty() || url.encodedFragment.isNotEmpty()
        ) return null
        val segments = url.segments
        if (segments.size < 2 || segments.first() != "wiki") return null
        val title = segments.drop(1).joinToString("/").replace('_', ' ')
        if (!safeLabel(title, 512) || title.contains('\\') || title.startsWith(":") ||
            Regex("^(Special|User|Talk|Template|File|Media|Category|Wikipedia|Especial|Usuario|Discusión|Plantilla|Archivo|Categoría):", RegexOption.IGNORE_CASE)
                .containsMatchIn(title)
        ) return null
        return raw to title
    }

    private val accents = mapOf(
        'á' to 'a', 'à' to 'a', 'ä' to 'a', 'â' to 'a', 'é' to 'e', 'è' to 'e', 'ë' to 'e', 'ê' to 'e',
        'í' to 'i', 'ì' to 'i', 'ï' to 'i', 'î' to 'i', 'ó' to 'o', 'ò' to 'o', 'ö' to 'o', 'ô' to 'o',
        'ú' to 'u', 'ù' to 'u', 'ü' to 'u', 'û' to 'u', 'ñ' to 'n', 'ç' to 'c',
    )

    /** Lower case, no accents, single spaces (the TV removes every combining mark; here the Latin ones). */
    fun normalizedHeading(value: String): String = value.lowercase()
        .map { accents[it] ?: it }.joinToString("").replace(Regex("\\s+"), " ").trim()
}

/** HTML reading needs ksoup, present only in the full build (the TV's Play Store build has none either). */
internal expect object NotflixWikipediaHtml {
    val available: Boolean
    fun parse(payload: String, identity: WikipediaIdentity, entityId: String, language: String, articleUrl: String, fetchedAt: Long): WikipediaExtract?
}

/**
 * The TV's Wikipedia «what critics said» block: Wikidata finds the article from the IMDb id, Spanish
 * first and then English Wikipedia give the reception section. Same cache times and the same
 * evaluation budget (30 requests, 6 titles per device, never reset) as the TV.
 */
object NotflixWikipedia {
    /** The TV's `NotflixAppearanceStore.WIKIPEDIA_ENABLED`, per profile, on by default. */
    const val ENABLED_KEY = "wikipedia_enabled"
    private const val CACHE_KEY = "wikipedia_cache"
    private const val BUDGET_KEY = "wikipedia_budget"
    /** The budget is per device: kept outside the 1–6 profile slots. */
    private const val DEVICE_SLOT = 0
    const val POSITIVE_TTL = 3L * 24 * 60 * 60 * 1000
    const val NEGATIVE_TTL = 15L * 60 * 1000
    const val ERROR_TTL = 2L * 60 * 1000
    const val MAX_ENTRIES = 48
    const val MAX_REQUESTS = 30
    const val MAX_TITLES = 6

    private val json = Json { ignoreUnknownKeys = true }
    private val serial = Mutex()
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    fun enabled(profileId: Int = ProfileRepository.activeProfileId): Boolean =
        runCatching { NotflixProfileStorage.loadBoolean(profileId, ENABLED_KEY) }.getOrNull() ?: true

    fun setEnabled(value: Boolean, profileId: Int = ProfileRepository.activeProfileId) {
        runCatching { NotflixProfileStorage.saveBoolean(profileId, ENABLED_KEY, value) }
        _revision.value++
    }

    @Serializable
    data class Entry(val key: String, val created: Long, val expires: Long, val result: WikipediaExtract?, val outcome: String)

    @Serializable
    data class Budget(val schema: Int = 1, val requests: Int = 0, val identities: List<String> = emptyList(), val notBefore: Long = 0)

    private class Deferred : Exception()

    fun cacheKey(profileId: Int, identity: WikipediaIdentity) =
        "wiki:1:parser${NotflixWikipediaPolicy.PARSER_VERSION}:p$profileId:${identity.type}:${identity.imdbId}:es,en"

    /** The TV's budget rule: under 30 requests, after any «come back later», and at most 6 different titles. */
    fun reserve(budget: Budget, imdb: String, now: Long): Budget? {
        // Same validation as the TV's durable budget: corrupt state never grants a new quota.
        if (budget.schema != 1 || budget.requests !in 0..MAX_REQUESTS ||
            budget.identities.size > MAX_TITLES || budget.identities.distinct().size != budget.identities.size ||
            budget.requests < budget.identities.size || budget.identities.any { !NotflixWikipediaPolicy.IMDB.matches(it) } ||
            budget.notBefore < 0 || !NotflixWikipediaPolicy.IMDB.matches(imdb)
        ) return null
        if (budget.requests >= MAX_REQUESTS || now < budget.notBefore ||
            (imdb !in budget.identities && budget.identities.size >= MAX_TITLES)
        ) return null
        return budget.copy(requests = budget.requests + 1, identities = (budget.identities + imdb).distinct())
    }

    suspend fun find(identity: WikipediaIdentity, profileId: Int = ProfileRepository.activeProfileId): WikipediaExtract? {
        if (!NotflixWikipediaHtml.available || !identity.valid() || !enabled(profileId)) return null
        val authorized = { ProfileRepository.activeProfileId == profileId && enabled(profileId) }
        return serial.withLock {
            if (!authorized()) return@withLock null
            val key = cacheKey(profileId, identity)
            val now = WatchProgressClock.nowEpochMs()
            readCache(profileId)[key]?.takeIf { it.expires > now && it.created <= now }?.let { cached ->
                return@withLock cached.result?.takeIf { it.validFor(identity) }
            }
            try {
                val result = withTimeout(30_000) {
                    val links = resolve(request(wikidataUrl(identity.imdbId), identity, authorized)) ?: return@withTimeout null
                    var found: WikipediaExtract? = null
                    for (language in listOf("es", "en")) {
                        val article = links.second[language] ?: continue
                        val title = NotflixWikipediaPolicy.article(article, language)?.second ?: continue
                        val payload = request(articleUrl(language, title), identity, authorized)
                        found = NotflixWikipediaHtml.parse(payload, identity, links.first, language, article, WatchProgressClock.nowEpochMs())
                        if (found != null) break
                    }
                    found
                }
                if (authorized()) save(profileId, key, result, if (result == null) "absent" else "found")
                result
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Deferred) {
                null
            } catch (_: Exception) {
                if (authorized()) save(profileId, key, null, "error")
                null
            }
        }
    }

    private fun readCache(profileId: Int): Map<String, Entry> = runCatching {
        json.decodeFromString<List<Entry>>(NotflixProfileStorage.load(profileId, CACHE_KEY) ?: "[]").associateBy { it.key }
    }.getOrDefault(emptyMap())

    private fun save(profileId: Int, key: String, result: WikipediaExtract?, outcome: String) {
        val now = WatchProgressClock.nowEpochMs()
        val ttl = when (outcome) { "found" -> POSITIVE_TTL; "absent" -> NEGATIVE_TTL; else -> ERROR_TTL }
        val kept = readCache(profileId).values.filter { it.key != key && it.expires > now }.sortedBy { it.created }
        val entries = (kept + Entry(key, now, now + ttl, result, outcome)).takeLast(MAX_ENTRIES)
        runCatching { NotflixProfileStorage.save(profileId, CACHE_KEY, json.encodeToString(entries)) }
    }

    private fun budget(): Budget? = runCatching {
        NotflixProfileStorage.load(DEVICE_SLOT, BUDGET_KEY)?.let { json.decodeFromString<Budget>(it) } ?: Budget()
    }.getOrNull()

    private suspend fun request(url: String, identity: WikipediaIdentity, authorized: () -> Boolean): String {
        if (!authorized()) throw CancellationException("Wikipedia context revoked")
        // Reserved before sending, never given back (the TV's durable evaluation guard).
        val reserved = budget()?.let { reserve(it, identity.imdbId, WatchProgressClock.nowEpochMs()) } ?: throw Deferred()
        if (!NotflixProfileStorage.saveDurably(DEVICE_SLOT, BUDGET_KEY, json.encodeToString(reserved))) throw Deferred()
        if (!authorized()) throw CancellationException("Wikipedia context revoked")
        val response = httpRequestRaw(
            method = "GET",
            url = url,
            headers = mapOf("User-Agent" to NotflixWikipediaPolicy.USER_AGENT, "Accept" to "application/json"),
            body = "",
            maxResponseBodyBytes = NotflixWikipediaPolicy.MAX_RESPONSE_BYTES,
        )
        if (!authorized()) throw CancellationException("Wikipedia context revoked")
        if (response.status == 429 || response.status == 503) {
            val retry = response.headers.entries.firstOrNull { it.key.equals("Retry-After", true) }?.value?.trim()?.toLongOrNull()
            val now = WatchProgressClock.nowEpochMs()
            val seconds = retry?.coerceAtLeast(60) ?: 60
            val until = if (seconds > (Long.MAX_VALUE - now) / 1000) Long.MAX_VALUE else now + seconds * 1000
            budget()?.let { NotflixProfileStorage.saveDurably(DEVICE_SLOT, BUDGET_KEY, json.encodeToString(it.copy(notBefore = maxOf(it.notBefore, until)))) }
            throw Deferred()
        }
        if (response.status != 200) throw IllegalStateException("Wikipedia API status ${response.status}")
        val maxlag = runCatching {
            json.parseToJsonElement(response.body).jsonObject["error"]?.jsonObject?.get("code")?.jsonPrimitive?.content == "maxlag"
        }.getOrDefault(false)
        if (maxlag) {
            val until = WatchProgressClock.nowEpochMs() + 60_000
            budget()?.let { NotflixProfileStorage.saveDurably(DEVICE_SLOT, BUDGET_KEY, json.encodeToString(it.copy(notBefore = maxOf(it.notBefore, until)))) }
            throw Deferred()
        }
        return response.body
    }

    /** Wikidata answer: one entity and at most one article per language, or nothing. */
    internal fun resolve(payload: String): Pair<String, Map<String, String>>? = runCatching {
        val rows = json.parseToJsonElement(payload).jsonObject["results"]?.jsonObject?.get("bindings")?.jsonArray ?: return null
        if (rows.size !in 1..3) return null
        fun value(row: JsonObject, key: String): String? {
            val field = row[key]?.jsonObject ?: return null
            if (field["type"]?.jsonPrimitive?.content != "uri") throw IllegalStateException("Unexpected identity response")
            return field["value"]?.jsonPrimitive?.content
        }
        val entities = rows.map { value(it.jsonObject, "item") ?: return null }.distinct()
        if (entities.size != 1 || !Regex("https?://www\\.wikidata\\.org/entity/Q[1-9][0-9]{0,15}").matches(entities.single())) return null
        val links = mutableMapOf<String, String>()
        for (lang in listOf("es", "en")) {
            val urls = rows.mapNotNull { value(it.jsonObject, lang) }.distinct()
            if (urls.size > 1) return null
            urls.singleOrNull()?.let { url ->
                if (NotflixWikipediaPolicy.article(url, lang) == null) return null
                links[lang] = url
            }
        }
        entities.single().substringAfterLast('/') to links
    }.getOrNull()

    internal fun wikidataUrl(imdb: String): String {
        require(NotflixWikipediaPolicy.IMDB.matches(imdb))
        val query = """PREFIX wdt: <http://www.wikidata.org/prop/direct/>
            PREFIX schema: <http://schema.org/>
            SELECT ?item ?es ?en WHERE {
              { SELECT DISTINCT ?item WHERE { ?item wdt:P345 "$imdb" } LIMIT 2 }
              OPTIONAL { ?es schema:about ?item; schema:isPartOf <https://es.wikipedia.org/> }
              OPTIONAL { ?en schema:about ?item; schema:isPartOf <https://en.wikipedia.org/> }
            } LIMIT 3""".trimIndent()
        return URLBuilder("https://query.wikidata.org/sparql").apply {
            parameters.append("format", "json")
            parameters.append("query", query)
        }.buildString()
    }

    internal fun articleUrl(language: String, title: String): String {
        require(language in listOf("es", "en") && NotflixWikipediaPolicy.safeLabel(title, 512))
        return URLBuilder("https://$language.wikipedia.org/w/api.php").apply {
            listOf(
                "format" to "json", "formatversion" to "2", "action" to "parse", "prop" to "tocdata|text|revid",
                "disableeditsection" to "1", "disablelimitreport" to "1", "maxlag" to "5", "page" to title,
            ).forEach { (k, v) -> parameters.append(k, v) }
        }.buildString()
    }
}

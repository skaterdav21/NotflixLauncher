package com.nuvio.tv.livetv.ondemand

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

enum class VodKind(val key: String) { MOVIE("movie"), SERIES("series") }

/**
 * What makes two catalog entries the same title: the TMDB id when there is one, otherwise the
 * name and year. Used to show each title once ("Merge duplicates").
 */
/** items.fl: a title in another language for sure (TMDB, subtitles, another script), or only guessed (its group or label). */
internal const val FL_SURE = 1
internal const val FL_GUESS = 2

internal const val DUP_KEY = "CASE WHEN tmdb IS NOT NULL AND tmdb != '' THEN 't' || tmdb ELSE 'n' || norm || '|' || IFNULL(year, '') END"

/** How On Demand lists are sorted (the bar above the posters). */
enum class VodSort {
    DEFAULT,
    NAME_AZ,
    NAME_ZA,
    NEWEST,
    OLDEST,
    RECENTLY_ADDED,
    RATING,
    SHUFFLE;

    /**
     * The SQL order. Titles with no year (or no rating) go at the end, so they don't fill the
     * top. [seed] picks the Shuffle order, which stays the same while you scroll.
     */
    internal fun orderBy(fallback: String, seed: Long = 0): String = when (this) {
        DEFAULT -> fallback
        // Numbers and symbols sort before letters, so A–Z is #–Z and Z–A ends with them.
        NAME_AZ -> "norm ASC"
        NAME_ZA -> "norm DESC"
        NEWEST -> "year IS NULL, year DESC, added DESC"
        OLDEST -> "year IS NULL, year ASC, added ASC"
        RECENTLY_ADDED -> "added DESC"
        RATING -> "(rating IS NULL OR rating = '' OR CAST(rating AS REAL) <= 0), CAST(rating AS REAL) DESC, norm ASC"
        SHUFFLE -> "((rowid * 1103515245 + ${seed.coerceIn(1, 2_000_000_000)}) % 2147483647)"
    }

    companion object {
        /** A saved choice: "NAME_AZ", or "SHUFFLE:<seed>" (each pick of Shuffle is a new order). */
        fun parse(saved: String?): Pair<VodSort, Long>? {
            if (saved.isNullOrBlank()) return null
            val name = saved.substringBefore(':')
            val sort = entries.firstOrNull { it.name == name } ?: return null
            return sort to (saved.substringAfter(':', "").toLongOrNull() ?: 1L)
        }

        fun encode(sort: VodSort): String =
            if (sort == SHUFFLE) "SHUFFLE:" + (1L + kotlin.random.Random.nextLong(1_999_999_999L)) else sort.name
    }
}

/** One movie or series from a provider's On Demand catalog. */
data class VodItem(
    val playlistId: String,
    val kind: VodKind,
    /** stream_id for movies, series_id for series. */
    val id: String,
    val name: String,
    val icon: String?,
    val categoryId: String,
    /** Movies: the file type the provider serves (mp4, mkv…). */
    val ext: String?,
    val tmdbId: String?,
    val year: Int?,
    val rating: String?,
    val addedSec: Long,
    /** The provider's genres, as sent ("Action, Comedy"). Not every provider includes them. */
    val genre: String? = null,
    /** With duplicates merged: how many copies of this title there are (qualities, providers). */
    val copies: Int = 1,
    val stalkerRef: com.nuvio.stalker.StalkerStreamRef? = null,
    val stalkerSeriesVariant: String? = null,
    val providerPlot: String? = null,
    val providerDurationSeconds: Long? = null,
    /** Tidy View's genres ([TidyGenres] bits), null until they're worked out. */
    val tidyGenres: Int? = null
) {
    val uid: String get() = "${kind.key}:$playlistId:$id"
}

/** Tidy View's genre folders and Other, and Trending-first order (see [OnDemandDatabase.items]). */
data class TidyFilter(
    /** Only titles in any of these [TidyGenres] (0 = any). */
    val genreMask: Int = 0,
    /** Only titles in none of them ("Other"). */
    val other: Boolean = false,
    /** This week's trending titles first, in TMDB's order, then the rest in the sort asked for. */
    val trendFirst: Boolean = false,
    /**
     * The Adult folder: titles in the adult groups [adultGroups] (uids, "movie:<playlist>:<id>"),
     * plus adult titles in other groups when [adultTitles]. Every other Tidy View list leaves
     * adult titles out.
     */
    val adult: Boolean = false,
    val adultGroups: Set<String> = emptySet(),
    val adultTitles: Boolean = false
)

/** An episode listed in an M3U playlist (series built from the playlist's own entries). */
data class M3uEpisodeRow(
    val series: String,
    val season: Int,
    val episode: Int,
    val title: String,
    val url: String,
    val image: String?
)

data class VodCategory(
    val playlistId: String,
    val kind: VodKind,
    val id: String,
    val name: String,
    val count: Int
) {
    /** Also the key used for hiding and locking ("movie:<playlist>:<category>"). */
    val uid: String get() = "${kind.key}:$playlistId:$id"
}

/**
 * On-device index of every provider's movies and series. Providers can list 100,000+ titles,
 * which would be far too much to keep in memory, so they live in a small SQLite database and
 * are read a page at a time.
 */
@Singleton
class OnDemandDatabase @Inject constructor(@ApplicationContext internal val appContext: Context) :
    SQLiteOpenHelper(appContext, "livetv_on_demand.db", null, 16) {

    internal val browseCache = VodBrowseCache()

    /** The providers' learned title tags are in memory (see [ensurePrefixes]). */
    @Volatile internal var prefixesLoaded = false

    init {
        // Browsing On Demand doesn't wait while an import or genre lookup is writing.
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE items (
                pl TEXT NOT NULL, kind TEXT NOT NULL, id TEXT NOT NULL,
                name TEXT NOT NULL, norm TEXT NOT NULL, icon TEXT, cat TEXT NOT NULL,
                ext TEXT, tmdb TEXT, year INTEGER, rating TEXT, added INTEGER NOT NULL DEFAULT 0,
                genre TEXT, h INTEGER, stalker_ref TEXT, stalker_variant TEXT, provider_plot TEXT, provider_duration INTEGER,
                fl INTEGER, tg INTEGER, tr INTEGER, ad INTEGER, core TEXT, alt TEXT, alt2 TEXT,
                PRIMARY KEY (pl, kind, id))"""
        )
        createTidyGenreTable(db)
        db.execSQL("CREATE INDEX items_cat ON items(kind, pl, cat)")
        db.execSQL("CREATE INDEX items_norm ON items(kind, norm)")
        db.execSQL("CREATE INDEX items_tmdb ON items(kind, tmdb)")
        db.execSQL("CREATE INDEX items_added ON items(kind, added)")
        createTitleKeyIndexes(db)
        createLinkTable(db)
        createPosterTable(db)
        createPrefixTable(db)
        createPosterFixTable(db)
        createM3uEpisodeTable(db)
        createMatchTable(db)
        createLanguageTable(db)
        db.execSQL(
            """CREATE TABLE categories (
                pl TEXT NOT NULL, kind TEXT NOT NULL, id TEXT NOT NULL, name TEXT NOT NULL,
                position INTEGER NOT NULL, PRIMARY KEY (pl, kind, id))"""
        )
    }

    /**
     * A database written by the older Nuvio Plus based beta is version 11. That only added one extra
     * table over version 10 (M3U series episodes), which this build never reads, so keep everything
     * as it is instead of failing with "can't downgrade database from version 11 to 10".
     */
    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Version 2 only adds the poster cache; the imported catalogs are kept.
        if (oldVersion < 2) createPosterTable(db)
        // Version 3: titles are cleaned and matched by IMDb id now, so forget the old
        // "no poster found" answers (the catalogs themselves are kept).
        if (oldVersion < 3) db.execSQL("DELETE FROM posters")
        // Version 4: each provider's own title tags ("4K-D+ - ", "4k-NF - ") are learned and
        // removed, so look posters up again with the cleaner titles.
        if (oldVersion < 4) {
            createPrefixTable(db)
            db.execSQL("DELETE FROM posters")
        }
        // Version 5: genres (filled in by the next import).
        if (oldVersion < 5) runCatching { db.execSQL("ALTER TABLE items ADD COLUMN genre TEXT") }
        // Version 6: the matched title's proper name; titles like "007 - A View to a Kill" are
        // looked up again with the improved matching.
        if (oldVersion < 6) {
            runCatching { db.execSQL("ALTER TABLE posters ADD COLUMN title TEXT") }
            db.execSQL("DELETE FROM posters WHERE poster = ''")
        }
        // Version 7: release years taken from a number in the title by mistake ("2038 Origin
        // Unknown" came out as a 2038 release, "1917" as 1917) are worked out again.
        if (oldVersion < 7) runCatching { fixYearsFromNames(db) }
        // Version 8: titles are only matched to a same-named title from (about) the same year,
        // so look posters up again (some showed another film's poster and details).
        if (oldVersion < 8) db.execSQL("DELETE FROM posters")
        // Version 9: each title's fingerprint (imports only write what changed), titles you've
        // fixed by hand ("Fix poster"), and posters looked up again: matched by the provider's
        // TMDB id where it has one, and with cleaner titles.
        if (oldVersion < 9) {
            runCatching { db.execSQL("ALTER TABLE items ADD COLUMN h INTEGER") }
            createPosterFixTable(db)
            db.execSQL("DELETE FROM posters")
        }
        if (oldVersion < 10) {
            db.execSQL("ALTER TABLE items ADD COLUMN stalker_ref TEXT")
            db.execSQL("ALTER TABLE items ADD COLUMN stalker_variant TEXT")
            db.execSQL("ALTER TABLE items ADD COLUMN provider_plot TEXT")
            db.execSQL("ALTER TABLE items ADD COLUMN provider_duration INTEGER")
        }
        // Version 11: episodes of series read from an M3U playlist's own entries (a new table;
        // everything already imported is kept).
        if (oldVersion < 11) createM3uEpisodeTable(db)
        // Version 12: each title's match in your addons saved in full (so rows come back with
        // their backdrops, logos and details straight away), each title's original language,
        // and a mark on titles known to be in another language. New tables and one new column:
        // everything already imported and every saved poster is kept.
        if (oldVersion < 12) {
            runCatching { db.execSQL("ALTER TABLE items ADD COLUMN fl INTEGER") }
            // Titles are cleaned better now ("Elf 4K [4K]", "Barbie (Kor Sub)") and looked up on
            // TMDB when your addons don't have them: forget the old "no poster found" answers.
            runCatching { db.execSQL("DELETE FROM posters WHERE poster = ''") }
            createMatchTable(db)
            createLanguageTable(db)
        }
        // Version 13: Tidy View's genres (tg) and this week's trending order (tr) on each title,
        // and the genre file they're read from. Worked out again in the background: nothing lost.
        if (oldVersion < 13) {
            runCatching { db.execSQL("ALTER TABLE items ADD COLUMN tg INTEGER") }
            runCatching { db.execSQL("ALTER TABLE items ADD COLUMN tr INTEGER") }
            createTidyGenreTable(db)
        }
        // Version 14: adult titles marked (ad = 1) so Tidy View keeps them in its Adult folder only.
        // Existing titles are marked by [tagAdultTitles] before Tidy View is next shown.
        if (oldVersion < 14) runCatching { db.execSQL("ALTER TABLE items ADD COLUMN ad INTEGER") }
        // Version 15: each title's keys ([VodTitleKeys]), worked out in the background by
        // [fillTitleKeys] (until then titles are found without them), and which copy a title was
        // opened or played from. Only new columns and a new table: everything is kept.
        if (oldVersion < 15) {
            for (column in listOf("core", "alt", "alt2")) runCatching { db.execSQL("ALTER TABLE items ADD COLUMN $column TEXT") }
            createTitleKeyIndexes(db)
            createLinkTable(db)
        }
        // Version 16: Arabic names compare better, so the keys are worked out again.
        if (oldVersion == 15) db.execSQL("UPDATE items SET core = NULL, alt = NULL, alt2 = NULL WHERE core IS NOT NULL")
    }

    /**
     * Release years for titles imported before years were read from their names (imports read
     * them now). A one-time fix: it used to run on every start, scanning every title without a
     * year (often tens of thousands) and finding nothing new. Done once, then remembered.
     */
    internal val yearsFilledMark get() = java.io.File(appContext.noBackupFilesDir, "ondemand_years_filled")

    /** What the last [replace] actually changed: titles written, and titles removed. */
    @Volatile var lastChanges: Pair<Int, Int> = 0 to 0
        internal set

    internal class ImportedItem(var fingerprint: Long, var seen: Boolean = false)

    /** One title from the genre file: TMDB id, year, [TidyGenres] bits, title and original title. */
    class GenreFileRow(val kind: VodKind, val tmdb: String, val year: Int?, val bits: Int, val title: String, val original: String?)

    internal val matchJoin = "matches m ON m.uid = items.kind || ':' || items.pl || ':' || items.id"

    /** A page of items: in one category, or across all (optionally newest first). */
    fun items(
        kind: VodKind,
        category: VodCategory?,
        excludeCategories: Set<String>,
        newestFirst: Boolean,
        limit: Int,
        offset: Int,
        sort: VodSort = VodSort.DEFAULT,
        genre: String? = null,
        merge: Boolean = true,
        seed: Long = 0,
        hideForeign: Boolean = false,
        signal: android.os.CancellationSignal? = null,
        /** Only this playlist's titles (null = every playlist). */
        playlist: String? = null,
        /** Tidy View's genre folders, Other and Trending-first order. */
        tidy: TidyFilter? = null
    ): List<VodItem> {
        val where = StringBuilder("kind = ?")
        val args = arrayListOf(kind.key)
        if (hideForeign) where.append(" AND fl IS NULL")
        if (playlist != null) {
            where.append(" AND pl = ?")
            args += playlist
        }
        if (tidy != null) {
            if (tidy.genreMask != 0) {
                where.append(" AND (tg & ?) != 0")
                args += tidy.genreMask.toString()
            }
            if (tidy.other) where.append(" AND (tg IS NULL OR (tg & ${TidyGenres.ANY}) = 0)")
            if (tidy.adult) {
                val picks = tidy.adultGroups.sorted().mapNotNull { uid -> uid.split(':', limit = 3).takeIf { it.size == 3 && it[0] == kind.key } }
                // Only titles marked adult: regular movies and shows in an adult group go in their genres instead.
                when {
                    tidy.adultTitles -> where.append(" AND ad != 0")
                    picks.isEmpty() -> where.append(" AND 0")
                    else -> {
                        where.append(picks.joinToString(" OR ", " AND ad != 0 AND (", ")") { "(pl = ? AND cat = ?)" })
                        picks.forEach { args += it[1]; args += it[2] }
                    }
                }
            } else where.append(" AND IFNULL(ad, 0) = 0")
        }
        if (genre != null) {
            where.append(" AND genre LIKE ?")
            args += "%$genre%"
        }
        if (category != null) {
            where.append(" AND pl = ? AND cat = ?")
            args += category.playlistId; args += category.id
        }
        excludeCategories.sorted().forEach { uid ->
            val parts = uid.split(':', limit = 3)
            if (parts.size == 3 && parts[0] == kind.key) {
                where.append(" AND NOT (pl = ? AND cat = ?)")
                args += parts[1]; args += parts[2]
            }
        }
        val group = if (merge) " GROUP BY $DUP_KEY" else ""
        val trendFirst = when {
            tidy?.trendFirst != true -> ""
            merge -> "(MIN(tr) IS NULL), MIN(tr), "
            else -> "(tr IS NULL), tr, "
        }
        val order = trendFirst + sort.orderBy(if (newestFirst) "added DESC" else "rowid", seed)
        val copies = if (merge) ", COUNT(*) AS copies" else ""
        // A fixed last tie-break: titles that sort the same (same year, same date added) must
        // come back in the same order on every page, or a title shows on two pages and another
        // on none (that's how sorting seemed to undo "Merge Duplicates").
        val tieBreak = if (merge) "MIN(rowid)" else "rowid"
        val sql = "SELECT *$copies FROM items WHERE $where$group ORDER BY $order, $tieBreak LIMIT $limit OFFSET $offset"
        if (!merge) return query(sql, args, signal)

        // All/genre/category lists repeatedly grouped their matches for every page.
        // Cache exact ordered prefixes: 75k rows per query, 100k total (1.2 MB of arrays).
        // A large All query leaves room for categories instead of evicting it on every visit.
        // MIN(rowid) also selects the representative used by the original grouped query.
        val grouped = "SELECT MIN(rowid), COUNT(*) FROM items WHERE $where$group ORDER BY $order, MIN(rowid)"
        val key = grouped + args.joinToString(separator = "", prefix = "|") { "${it.length}:$it" }
        val revision = browseCache.revision()
        if (!browseCache.readable(revision)) return query(sql, args, signal)
        val cached = browseCache.get(key)
        // Preserve cold first paint: materializing the bounded id list is only worthwhile
        // once the user starts paging, then it also serves revisits to the first page.
        if (cached == null && offset == 0) return query(sql, args, signal)
        val rows = cached ?: readableDatabase.rawQuery(
            "$grouped LIMIT ${VodBrowseCache.MAX_ENTRY_ROWS + 1}", args.toTypedArray(), signal
        ).use { cursor ->
            run {
                val size = minOf(cursor.count, VodBrowseCache.MAX_ENTRY_ROWS)
                val ids = LongArray(size)
                val counts = IntArray(size)
                var i = 0
                while (i < size && cursor.moveToNext()) {
                    signal?.throwIfCanceled()
                    ids[i] = cursor.getLong(0)
                    counts[i++] = cursor.getInt(1)
                }
                VodBrowseCache.Rows(ids, counts, cursor.count > size).also { browseCache.put(key, it, revision) }
            }
        }
        if (!browseCache.readable(revision) || (rows.hasMore && offset.toLong() + limit > rows.ids.size)) return query(sql, args, signal)
        val start = offset.coerceAtLeast(0).coerceAtMost(rows.ids.size)
        val end = (start.toLong() + limit.coerceAtLeast(0)).coerceAtMost(rows.ids.size.toLong()).toInt()
        if (start == end) return emptyList()
        val ids = (start until end).map { rows.ids[it] }
        // Materialize in cache order; IN itself does not preserve that order. Read row ids
        // alongside the rows rather than relying on a provider id being numeric or unique.
        val page = ArrayList<VodItem>(end - start)
        val byRow = HashMap<Long, VodItem>()
        readableDatabase.rawQuery("SELECT rowid AS browse_id, * FROM items WHERE rowid IN (${ids.joinToString(",")})", null, signal).use { cursor ->
            while (cursor.moveToNext()) {
                signal?.throwIfCanceled()
                byRow[cursor.getLong(0)] = cursor.toItem()
            }
        }
        for (i in start until end) byRow[rows.ids[i]]?.let { page += it.copy(copies = rows.copies[i]) }
        return if (browseCache.readable(revision)) page else query(sql, args, signal)
    }

    /** One title from outside the catalog (TMDB's trending list, a director's films) to look for. */
    data class TitlePick(val tmdbId: String?, val title: String, val year: Int?)

    internal fun Cursor.toItem(): VodItem = VodItem(
        playlistId = getString(getColumnIndexOrThrow("pl")),
        kind = if (getString(getColumnIndexOrThrow("kind")) == VodKind.SERIES.key) VodKind.SERIES else VodKind.MOVIE,
        id = getString(getColumnIndexOrThrow("id")),
        name = getString(getColumnIndexOrThrow("name")),
        icon = getStringOrNull("icon"),
        categoryId = getString(getColumnIndexOrThrow("cat")),
        ext = getStringOrNull("ext"),
        tmdbId = getStringOrNull("tmdb"),
        year = getColumnIndexOrThrow("year").let { i -> if (isNull(i)) null else getInt(i) },
        rating = getStringOrNull("rating"),
        addedSec = getLong(getColumnIndexOrThrow("added")),
        genre = getColumnIndex("genre").takeIf { it >= 0 }?.let { i -> if (isNull(i)) null else getString(i) },
        copies = getColumnIndex("copies").takeIf { it >= 0 }?.let { i -> getInt(i) } ?: 1,
        stalkerRef = getStringOrNull("stalker_ref")?.let(com.nuvio.stalker.StalkerStreamRef::decode),
        stalkerSeriesVariant = getStringOrNull("stalker_variant"),
        providerPlot = getStringOrNull("provider_plot"),
        providerDurationSeconds = getColumnIndexOrThrow("provider_duration").let { i -> if (isNull(i)) null else getLong(i) },
        tidyGenres = getColumnIndex("tg").takeIf { it >= 0 }?.let { i -> if (isNull(i)) null else getInt(i) }
    )

    private fun Cursor.getStringOrNull(col: String): String? =
        getColumnIndexOrThrow(col).let { i -> if (isNull(i)) null else getString(i) }

    companion object {
        /** Goes up when the adult rules change, so every title's adult mark is worked out again. */
        internal const val ADULT_RULES = 2

        /** Lower case, letters and digits only, with years and quality tags taken out. */
        fun normalize(s: String): String = normalizeWords(s).joinToString("")

        /** A title's key for its original language: the same for every copy (as Merge duplicates). */
        fun languageKey(item: VodItem): String =
            item.kind.key + (item.tmdbId?.takeIf { it.isNotEmpty() }?.let { "t$it" } ?: ("n" + normalize(item.name) + "|" + (item.year?.toString() ?: "")))

        /** Made in a language other than English ("" = not known: shown). */
        fun isForeignLanguage(lang: String): Boolean = lang.isNotBlank() && !lang.equals("en", ignoreCase = true)

        private val PREFIX = Regex("""^(\[[^\]]*\]|\|[^|]*\||[A-Z]{2,4}\s*[-|:]\s+)+""")
        // Built once: building a pattern is slow, and these run for every title on screen.
        private val YEAR_IN_BRACKETS_TRAIL = Regex("""\s*\((19|20)\d{2}\)""")
        private val YEAR_AT_END = Regex("""\s*[-|]\s*(19|20)\d{2}\s*$""")
        private val QUALITY_AT_END = Regex("""(?i)\s*[\[(]?\b(4k|uhd|fhd|hd|sd|1080p|720p|2160p|hdr|multi|multi-?sub|vostfr|dub|sub)\b[\])]?\s*$""")
        private val YEAR_ANYWHERE = Regex("""\b(19|20)\d{2}\b""")
        private val YEAR_IN_BRACKETS = Regex("""\((19|20)\d{2}\)""")
        private val NON_WORD = Regex("""[^\p{L}\p{N}]+""")

        /** Cleaned titles already worked out, by provider title (the same names come up again and again). */
        private val displayTitles = com.nuvio.tv.livetv.data.boundedCache<String, String>(5_000)
        private val NOISE = Regex("""\b(4k|uhd|fhd|hd|sd|1080p|720p|2160p|multi|sub|dub|vostfr)\b""")

        /**
         * The title without the provider's decorations: language / country / service tags in
         * front ("EN - ", "|EN| ", "[US] ", "NF - "), a year in brackets, and quality tags.
         * "EN  - Coyote vs. Acme (2026) 4K" becomes "Coyote vs. Acme".
         */
        /** Every provider's learned title tags, lower case. */
        @Volatile var knownPrefixes: Set<String> = emptySet()
            set(value) { field = value; displayTitles.clear() }

        private val SEGMENT = Regex("""^\s*(.{1,30}?)\s*(?:\s[-–—|]\s|\s?\|\s?|:\s)""")

        /** The bit before the first separator, lower case, or null. */
        internal fun leadingSegment(name: String): String? =
            SEGMENT.find(name)?.groupValues?.get(1)?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

        /**
         * Looks like a provider tag even without learning it: one short "word" (no spaces),
         * mostly capitals, digits or symbols, like "4K-D+", "4k-NF", "EN", "NF", "UHD-DV".
         * Real titles ("Spider-Man", "Mission: Impossible") don't fit.
         */
        private fun looksLikeTag(segment: String): Boolean {
            val t = segment.trim()
            if (t.length !in 2..12 || t.any { it.isWhitespace() }) return false
            if (t.all { it.isDigit() }) return false // "2001 - A Space Odyssey"
            // Scripts without capitals (Arabic, Hebrew, Chinese…) can't look like one: "حدوتة - Hadoota".
            if (t.any { it.isLetter() && !it.isUpperCase() && !it.isLowerCase() }) return false
            val upper = t.count { it.isUpperCase() }
            val lower = t.count { it.isLowerCase() }
            return upper >= lower && t.any { it.isLetterOrDigit() }
        }

        private fun stripTags(s: String): String {
            var out = s.trim()
            repeat(3) {
                val m = SEGMENT.find(out) ?: return out
                val seg = m.groupValues[1].trim()
                if (seg.lowercase() in knownPrefixes || looksLikeTag(seg)) {
                    val rest = out.substring(m.range.last + 1).trim()
                    if (rest.isBlank()) return out
                    // Only a year left after it ("X-Men - (2000)", "W.E. - (2011)"): that was the title.
                    if (rest.replace(YEAR_IN_BRACKETS, " ").none { it.isLetterOrDigit() }) return out
                    out = rest
                } else return out
            }
            return out
        }

        fun displayTitle(s: String): String {
            displayTitles[s]?.let { return it }
            return cleanTitle(s).also { displayTitles[s] = it }
        }

        /**
         * Names written with dots instead of spaces, the way file names often are
         * ("EN-TOP -181.Mad.Max.Fury.Road.2015"): spaces back, a "TOP -181" list number in
         * front and the year at the end taken off, so it reads "Mad Max Fury Road" (the year is
         * still used for sorting). Other names are left as they are.
         */
        private fun undotted(s: String): String {
            if (DOTTED_WORDS.findAll(s).count() < 2 || s.count { it == ' ' } > s.count { it == '.' }) return s
            var t = s.replace(DOT_BETWEEN, " ").trim()
            t = t.replace(TOP_LIST_NUMBER, "").trim()
            val y = TRAILING_BARE_YEAR.find(t)
            if (y != null && t.substring(0, y.range.first).any { it.isLetter() }) t = t.substring(0, y.range.first).trim()
            return t.ifBlank { s }
        }
        private val DOTTED_WORDS = Regex("""[\p{L}\p{N}]\.[\p{L}]""")
        private val DOT_BETWEEN = Regex("""(?<=[\p{L}\p{N}])\.(?=[\p{L}\p{N}])""")
        private val TOP_LIST_NUMBER = Regex("""(?i)^\s*(?:[a-z]{2,4}\s*-\s*)?top\s*[-#]?\s*\d{0,4}\s*[-.:)]?\s*""")
        private val TRAILING_BARE_YEAR = Regex("""\s(?:19|20)\d{2}\s*$""")

        private fun cleanTitle(raw: String): String {
            val s = undotted(raw)
            var t = stripTags(s).replace(PREFIX, "")
                .replace(YEAR_IN_BRACKETS_TRAIL, "")
                .replace(YEAR_AT_END, "")
                // "(Kor Sub)", "(EN Subs)", "(CAM)", "(Telesync)": a whole bracket, before the
                // quality tags below took just "Sub)" off and left "Barbie (Kor".
                .replace(BRACKET_TAG) { m -> if (BRACKET_RELEASE.containsMatchIn(m.value)) " " else m.value }
                .trim()
            // Quality tags at the end, several deep: "Elf 4K [4K]" (a provider writes both) is "Elf".
            repeat(3) { t = t.replace(QUALITY_AT_END, "").trim() }
            // A name in another script after the English one ("Honeymoonish شهر زي العسل"): the English one.
            // Capitals alone are a tag, not a name ("4K حدوتة").
            if (t.any { it in 'a'..'z' }) t = t.replace(TRAILING_OTHER_SCRIPT, "").trim().ifBlank { t }
            // More of the decorations other IPTV apps take off (OwnTV's title cleaner): flags,
            // tags in brackets ("[MULTI-SUB]", "(VOSTFR)"), release words anywhere ("WEB-DL",
            // "x265", "5.1"), and a capital language tag at the very end ("Movie FR").
            // Never down to nothing.
            val before = t
            t = t.replace(EMOJI_FLAG, " ")
                .replace(BRACKET_TAG) { m -> if (RELEASE_WORDS.containsMatchIn(m.value) || SHORT_CAPS.matches(m.value)) " " else m.value }
                .replace(RELEASE_WORDS, " ")
                .replace(TRAILING_LANG_TAG, "")
                .replace(MULTI_SPACE, " ")
                .trim()
                .trim('-', '–', '—', '|', ':', '.', '_', ' ')
            if (t.isBlank() || t.none { it.isLetterOrDigit() }) t = before
            return t.ifBlank { s.trim() }
        }

        private val EMOJI_FLAG = Regex("[\\x{1F1E6}-\\x{1F1FF}]")
        private val BRACKET_TAG = Regex("""[\[{(][^\[\]{}()]*[\]})]""")
        private val SHORT_CAPS = Regex("""[\[{(]\s*[A-Z]{2,4}\s*[\]})]""")
        /** Words that make a bracket a release note, never part of the name ("(EN Subs)", "(CAM)"). */
        private val BRACKET_RELEASE = Regex("""(?i)^[\[{(]\s*(?:[a-z]{2,3}\s*)?(?:subs?|subtitled|cam|telesync|ts|hdts|hdcam|screener|scr|v)\s*(?:[a-z]{2,3})?\s*[\]})]$""")
        /** Arabic, Hebrew, Cyrillic, Greek, Devanagari, Thai, CJK and Hangul letters at the end of a name. */
        private val TRAILING_OTHER_SCRIPT = Regex("""[\s(（]*[\u0370-\u03FF\u0400-\u04FF\u0590-\u05FF\u0600-\u06FF\u0900-\u097F\u0E00-\u0E7F\u3040-\u30FF\u3400-\u9FFF\uAC00-\uD7AF][\u0370-\u03FF\u0400-\u04FF\u0590-\u05FF\u0600-\u06FF\u0900-\u097F\u0E00-\u0E7F\u3040-\u30FF\u3400-\u9FFF\uAC00-\uD7AF\s\p{P})）]*$""")
        private val RELEASE_WORDS = Regex(
            "(?i)\\b(uhd|fhd|hevc|h\\.?265|h\\.?264|x265|x264|hdr10\\+?|hdr|dolby\\s+vision|atmos|" +
                "multi[- ]?subs?|multisub|dual[- ]?audio|remux|web[- ]?dl|webrip|bluray|blu-ray|bdrip|dvdrip|hdrip|" +
                "vostfr|vost|subbed|dubbed|dublado|legendado|truefrench|hdlight|" +
                "10bit|8bit|60fps|50fps|aac|e?ac3|dts|ddp|[257]\\.1|hdtc|hdcam|camrip|1080p|720p|2160p|480p)\\b"
        )
        private val TRAILING_LANG_TAG = Regex("""\s+(?:FR|EN|DE|ES|PT|NL|PL|TR|AR|RU|LAT|SUB|DUB|MULTI)$""")
        private val MULTI_SPACE = Regex("""\s{2,}""")

        /** A year in a provider title ("Big Brother UK 2023"), if any. */
        fun yearInTitle(name: String): Int? = YEAR_ANYWHERE.findAll(name).lastOrNull()?.value?.toIntOrNull()

        /** The latest believable release year (next year, for titles listed early). */
        fun latestYear(): Int = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) + 1

        /**
         * A title's release year from its name, for sorting: only a year the provider added to
         * the name, in brackets ("Movie (2018)") or at the end ("Movie - 2018", "Movie 2018").
         * A number that's part of the title ("2038 Origin Unknown", "1917", "2001: A Space
         * Odyssey") isn't one, and neither is a year still to come.
         */
        fun releaseYearInName(name: String): Int? {
            val latest = latestYear()
            YEAR_IN_BRACKETS.findAll(name).lastOrNull()?.value?.trim('(', ')')?.toIntOrNull()
                ?.takeIf { it <= latest }?.let { return it }
            // At the end, after the title (quality tags like "4K" or "1080p" set aside).
            var rest = name.trim()
            repeat(3) { rest = rest.replace(QUALITY_AT_END, "").trim() }
            val m = TRAILING_YEAR.find(rest) ?: return null
            val before = rest.substring(0, m.range.first).trim()
            // Something has to come before it (a title that's only a year is a title).
            if (before.none { it.isLetter() }) return null
            return m.groupValues[1].toIntOrNull()?.takeIf { it <= latest }
        }

        private val TRAILING_YEAR = Regex("""(?:^|[\s\-|:,.])((?:19|20)\d{2})\s*$""")

        /**
         * A cleaned title without the release year some providers put at the end with just a
         * space ("Troll 2 2025" -> "Troll 2"), or null when it doesn't end with one. Only used as
         * a second try when looking a title up: "Wonder Woman 1984" is a real name.
         */
        fun withoutTrailingYear(title: String): String? {
            val m = TRAILING_YEAR.find(title.trim()) ?: return null
            val year = m.groupValues[1].toIntOrNull() ?: return null
            if (year > latestYear()) return null
            val before = title.trim().substring(0, m.range.first).trim().trimEnd('-', '–', '—', '|', ':', ',', '.').trim()
            return before.takeIf { b -> b.length >= 2 && b.any { it.isLetter() } }
        }

        fun normalizeWords(s: String): List<String> =
            s.replace(PREFIX, "")
                .replace(YEAR_IN_BRACKETS, " ")
                .lowercase()
                .replace(NOISE, " ")
                .split(NON_WORD)
                .filter { it.isNotBlank() }
    }
}

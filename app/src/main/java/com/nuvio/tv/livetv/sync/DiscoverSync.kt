package com.nuvio.tv.livetv.sync

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.ProfileDataStoreFactory
import com.nuvio.tv.data.local.decodeDiscoverMix
import com.nuvio.tv.domain.model.decodeDiscoverRating
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

/**
 * What a person put into Discover, for Setup Sync and backups, profile by profile: thumbs, its settings, own mixes,
 * hidden holiday rows, saved Ask rows and recent questions. The AI key, the queue for the trackers, ready-made mixes
 * and the suggestions themselves stay on each device.
 *
 * Every entry is a JSON object of id to value, so two devices' lists combine item by item (see [merge]).
 */
internal class DiscoverSync(private val factory: ProfileDataStoreFactory) {

    fun changes(ids: List<Int>): List<Flow<Any>> = ids.flatMap { id ->
        FEATURES.map { feature ->
            val lists = DiscoverList.values().filter { feature in it.features }
            factory.get(id, feature).data.map { prefs -> lists.map { it.read(prefs, feature) } }.distinctUntilChanged()
        }
    }

    suspend fun exportInto(data: JSONObject, ids: List<Int>) {
        for (id in ids) {
            if (factory.isProfileDeleted(id)) continue
            val notes = factory.get(id, NOTES)
            var known = notes.data.first()
            for (list in DiscoverList.values()) {
                val items = read(id, list)
                val inStep = known[inStepKey(list)] == true
                if (items.isEmpty() && !inStep && known[newKey(list)] == null) continue
                val entry = entry(items)
                if (!inStep) {
                    // Until a sync has written this list here, what is missing from it was never here: see [merge].
                    if (known[newKey(list)] == null) known = notes.edit { it[newKey(list)] = UUID.randomUUID().toString().take(12) }
                    entry.put(NEW, known[newKey(list)])
                }
                data.put(wire(id, list), entry)
            }
        }
        // A deleted profile's number can be used again, so its Discover is emptied in the saved copy too.
        for (id in 2..ProfileManager.MAX_PROFILES) if (factory.isProfileDeleted(id)) {
            DiscoverList.values().forEach { data.put(wire(id, it), entry(emptyMap()).put(GONE, true)) }
        }
    }

    fun validate(data: JSONObject) {
        data.keys().forEach { key ->
            if (isKey(key)) require(items(data.optJSONObject(key)) != null) { "Invalid Discover entry: $key" }
        }
    }

    /** Makes this device's lists the ones in [data]; a list [data] doesn't have is left as it is. */
    suspend fun restoreFrom(data: JSONObject, ids: List<Int>) {
        for (id in ids) for (list in DiscoverList.values()) {
            val entry = data.optJSONObject(wire(id, list)) ?: continue
            val items = items(entry) ?: continue
            if (factory.isProfileDeleted(id)) continue
            if (read(id, list).toList() != items.toList()) for (feature in list.features) {
                factory.get(id, feature).edit { if (!factory.isProfileDeleted(id)) list.write(it, feature, items) }
            }
            if (!entry.optBoolean(BACKUP)) factory.get(id, NOTES).let { notes ->
                if (notes.data.first()[inStepKey(list)] != true) notes.edit { it[inStepKey(list)] = true }
            }
        }
    }

    /** A backup adds to what is here now: ratings and rows made since it was saved are kept. */
    suspend fun combineBackup(data: JSONObject, ids: List<Int>) {
        val here = JSONObject().also { exportInto(it, ids) }
        for (id in ids) for (list in DiscoverList.values()) {
            val key = wire(id, list)
            if (!data.has(key)) continue
            data.put(key, (merge(key, null, here, data) ?: JSONObject(data.getJSONObject(key).toString())).put(BACKUP, true))
        }
    }

    private suspend fun read(id: Int, list: DiscoverList): Map<String, String> = buildMap {
        list.features.forEach { putAll(list.read(factory.get(id, it).data.first(), it)) }
    }

    companion object {
        const val PREFIX = TvSharedSettingsSync.PREFIX + "discover/"
        private const val NOTES = "discover_sync"
        private const val NEW = "new"
        private const val GONE = "gone"
        private const val BACKUP = "backup"
        private val FEATURES = DiscoverList.values().flatMap { it.features }.distinct()

        private fun inStepKey(list: DiscoverList) = booleanPreferencesKey("in_step_${list.wire}")
        private fun newKey(list: DiscoverList) = stringPreferencesKey("new_${list.wire}")

        fun isKey(key: String): Boolean = key.startsWith(PREFIX)
        fun wire(profileId: Int, list: DiscoverList): String = "${PREFIX}p$profileId/${list.wire}"
        private fun listFor(key: String): DiscoverList? =
            if (!isKey(key)) null else DiscoverList.values().firstOrNull { it.wire == key.substringAfterLast('/') }

        /** Lists always combine, even when the Discover part was just switched on; its settings take one side's value. */
        fun combines(key: String): Boolean = listFor(key).let { it != null && it != DiscoverList.SETTINGS }

        fun hasItems(entry: JSONObject): Boolean = !items(entry).isNullOrEmpty()

        private fun entry(items: Map<String, String>): JSONObject = JSONObject().put("t", "str")
            .put("v", JSONObject().also { json -> items.forEach { (id, value) -> json.put(id, value) } }.toString())

        private fun items(entry: JSONObject?): Map<String, String>? {
            if (entry?.opt("t") != "str") return null
            val json = runCatching { JSONObject(entry.getString("v")) }.getOrNull() ?: return null
            val out = LinkedHashMap<String, String>()
            json.keys().forEach { id -> (json.opt(id) as? String)?.let { out[id] = it } }
            return out
        }

        /**
         * The combined entry for [key], or null when it isn't Discover's or only one side has it. What either device
         * added is kept, and only what someone took off since [base] goes. A list no sync has written on this device
         * yet can't have had anything taken off, unless [base] is this device's own first upload.
         */
        fun merge(key: String, base: JSONObject?, local: JSONObject, remote: JSONObject): JSONObject? {
            val list = listFor(key) ?: return null
            val mine = local.optJSONObject(key)
            val here = items(mine) ?: return null
            val there = items(remote.optJSONObject(key)) ?: return null
            val agreed = base?.optJSONObject(key)
            if (agreed == null && mine?.optBoolean(GONE) == true) return entry(emptyMap())
            val firstTime = mine?.optString(NEW).orEmpty()
            val before = if (firstTime.isNotEmpty() && agreed?.optString(NEW) != firstTime) null else items(agreed)
            return entry(
                when {
                    before != null && here.toList() == before.toList() -> there
                    before != null && there.toList() == before.toList() -> here
                    else -> list.combine(before, here, there)
                }
            )
        }

        /** The saved copy for a device taking it for the first time, plus the thumbs and rows already made here. */
        fun withLocalItems(saved: JSONObject, local: JSONObject): JSONObject {
            val out = JSONObject(saved.toString())
            saved.keys().forEach { key -> if (combines(key)) merge(key, null, local, saved)?.let { out.put(key, it) } }
            return out
        }
    }
}

/** One kind of thing kept per profile, and how it is stored. */
internal enum class DiscoverList(val wire: String, val features: List<String>) {
    RATINGS("ratings", listOf("discover")) {
        override fun read(prefs: Preferences, feature: String) = prefixed(prefs, "rating:") { id, raw -> decodeDiscoverRating(id, raw) != null }
        override fun write(prefs: MutablePreferences, feature: String, items: Map<String, String>) =
            writePrefixed(prefs, "rating:", items) { id, raw -> decodeDiscoverRating(id, raw) != null }

        /** The newer thumb, also over a removal: a title rated again after it was taken off elsewhere stays rated. */
        override fun newer(id: String, here: String, there: String) =
            if (ratedAt(id, here) > ratedAt(id, there)) here else there
        override fun keepsRemoved(id: String, before: String, now: String) = ratedAt(id, now) > ratedAt(id, before)
        private fun ratedAt(id: String, raw: String) = decodeDiscoverRating(id, raw)?.ratedAt ?: 0L
        override val sorted = true
    },
    SETTINGS("settings", listOf("discover", "discover_mixes")) {
        override fun read(prefs: Preferences, feature: String): Map<String, String> = buildMap {
            BOOLEANS[feature].orEmpty().forEach { name -> prefs[booleanPreferencesKey(name)]?.let { put(name, it.toString()) } }
            if (feature == "discover") {
                TEXTS.forEach { name -> prefs[stringPreferencesKey(name)]?.let { put(name, it) } }
                SETS.forEach { name -> prefs[stringSetPreferencesKey(name)]?.let { put(name, JSONArray(it.sorted()).toString()) } }
            }
        }
        override fun write(prefs: MutablePreferences, feature: String, items: Map<String, String>) {
            BOOLEANS[feature].orEmpty().forEach { name -> items[name]?.toBooleanStrictOrNull()?.let { prefs[booleanPreferencesKey(name)] = it } }
            if (feature == "discover") {
                TEXTS.forEach { name -> items[name]?.let { prefs[stringPreferencesKey(name)] = it } }
                SETS.forEach { name ->
                    val saved = items[name]?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return@forEach
                    prefs[stringSetPreferencesKey(name)] = (0 until saved.length()).map { saved.getString(it) }.toSet()
                }
            }
        }
        /** A setting one side doesn't have yet was never "taken off". */
        override fun keepsRemoved(id: String, before: String, now: String) = true
        override val sorted = true
    },
    /** Titles already asked about, and thumbs taken off that a tracker shouldn't bring back. */
    ASKED("asked", listOf("discover")) {
        override fun read(prefs: Preferences, feature: String) = set(prefs, "asked")
        override fun write(prefs: MutablePreferences, feature: String, items: Map<String, String>) = writeSet(prefs, "asked", items)
        override val sorted = true
    },
    DISMISSED("dismissed", listOf("discover")) {
        override fun read(prefs: Preferences, feature: String) = set(prefs, "import_dismissed")
        override fun write(prefs: MutablePreferences, feature: String, items: Map<String, String>) = writeSet(prefs, "import_dismissed", items)
        override val sorted = true
    },
    MIXES("mixes", listOf("discover_mixes")) {
        override fun read(prefs: Preferences, feature: String) = prefixed(prefs, "mix:") { id, raw -> decodeDiscoverMix(raw)?.id == id }
        override fun write(prefs: MutablePreferences, feature: String, items: Map<String, String>) =
            writePrefixed(prefs, "mix:", items) { id, raw -> decodeDiscoverMix(raw)?.id == id }
        override val sorted = true
    },
    HIDDEN_SEASONS("hidden_seasons", listOf("discover_mixes")) {
        override fun read(prefs: Preferences, feature: String) =
            prefs[stringPreferencesKey("hidden_seasons")].orEmpty().split('|').filter(String::isNotBlank).associateWith { "" }
        override fun write(prefs: MutablePreferences, feature: String, items: Map<String, String>) {
            prefs[stringPreferencesKey("hidden_seasons")] = items.keys.joinToString("|")
        }
    },
    /** By question, as saving a row twice does: the same question kept on two TVs is one row. */
    ASK_ROWS("ask_rows", listOf("discover_ask")) {
        override fun read(prefs: Preferences, feature: String): Map<String, String> {
            val rows = array(prefs, "rows")
            return (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.filter(::usable)
                .associate { it.getString("question").trim().lowercase() to it.toString() }
        }
        override fun write(prefs: MutablePreferences, feature: String, items: Map<String, String>) {
            val rows = items.values.mapNotNull { runCatching { JSONObject(it) }.getOrNull() }.filter(::usable)
            prefs[stringPreferencesKey("rows")] = JSONArray(rows).toString()
        }
        /** Rows refill themselves, so the one filled last is the one to keep. */
        override fun newer(id: String, here: String, there: String): String {
            fun times(raw: String) = runCatching { JSONObject(raw) }.getOrNull().let { (it?.optLong("refreshedAt") ?: 0L) to (it?.optLong("attemptedAt") ?: 0L) }
            val a = times(here); val b = times(there)
            return if (a.first > b.first || a.first == b.first && a.second > b.second) here else there
        }
        private fun usable(row: JSONObject) = row.optString("id").isNotBlank() && row.optString("question").isNotBlank() &&
            row.has("name") && row.has("refreshedAt") && row.optJSONArray("items") != null
    },
    RECENT("recent", listOf("discover_ask")) {
        override fun read(prefs: Preferences, feature: String): Map<String, String> {
            val questions = array(prefs, "recent")
            return (0 until questions.length()).map { questions.optString(it) }.filter(String::isNotBlank).associateBy { it.lowercase() }
        }
        override fun write(prefs: MutablePreferences, feature: String, items: Map<String, String>) {
            prefs[stringPreferencesKey("recent")] = JSONArray(items.values.toList()).toString()
        }
        /** Newest first: this device's new questions go on top, and the list stays as short as the app keeps it. */
        override fun combine(before: Map<String, String>?, here: Map<String, String>, there: Map<String, String>): Map<String, String> {
            val all = super.combine(before, here, there)
            return (here.filterKeys { it in all && it !in there } + all).entries.take(com.nuvio.tv.core.discover.ask.ASK_MAX_RECENT).associate { it.key to it.value }
        }
    };

    abstract fun read(prefs: Preferences, feature: String): Map<String, String>
    abstract fun write(prefs: MutablePreferences, feature: String, items: Map<String, String>)

    /** Which of two different values stays, when both devices changed it or nothing says who did. */
    protected open fun newer(id: String, here: String, there: String): String? = null

    /** Whether an item one device took off stays because the other changed it since. */
    protected open fun keepsRemoved(id: String, before: String, now: String): Boolean = false
    protected open val sorted: Boolean = false

    open fun combine(before: Map<String, String>?, here: Map<String, String>, there: Map<String, String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (id in there.keys + here.keys) {
            val a = here[id]
            val b = there[id]
            val old = before?.get(id)
            val value = when {
                a != null && b != null -> when {
                    a == b -> a
                    a == old -> b
                    b == old -> a
                    else -> newer(id, a, b) ?: if (before == null || old == null) b else a
                }
                old == null || keepsRemoved(id, old, (a ?: b)!!) -> a ?: b
                else -> null
            }
            if (value != null) out[id] = value
        }
        return if (sorted) out.toSortedMap() else out
    }

    companion object {
        private val BOOLEANS = mapOf(
            "discover" to listOf(
                "ratings_enabled", "ask_after_film", "picked_row", "genre_rows", "because_row", "gems_row", "tiles_row_chosen",
                "mixes_row", "send_to_trackers", "use_tracker_ratings", "country_shelf"
            ),
            "discover_mixes" to listOf("pick_sources")
        )
        private val TEXTS = listOf("saved_slices", "taste_row", "shelf_country")
        private val SETS = listOf("leave_out_genres", "leave_out_languages")

        private fun prefixed(prefs: Preferences, prefix: String, usable: (String, String) -> Boolean): Map<String, String> =
            prefs.asMap().entries.mapNotNull { (key, value) ->
                val id = key.name.removePrefix(prefix)
                if (key.name.startsWith(prefix) && value is String && usable(id, value)) id to value else null
            }.toMap().toSortedMap()

        private fun writePrefixed(prefs: MutablePreferences, prefix: String, items: Map<String, String>, usable: (String, String) -> Boolean) {
            prefs.asMap().keys.filter { it.name.startsWith(prefix) && it.name.removePrefix(prefix) !in items }.forEach { prefs.remove(it) }
            items.forEach { (id, raw) -> if (usable(id, raw)) prefs[stringPreferencesKey(prefix + id)] = raw }
        }

        private fun set(prefs: Preferences, name: String): Map<String, String> =
            prefs[stringSetPreferencesKey(name)].orEmpty().sorted().associateWith { "" }

        private fun writeSet(prefs: MutablePreferences, name: String, items: Map<String, String>) {
            prefs[stringSetPreferencesKey(name)] = items.keys.toSet()
        }

        private fun array(prefs: Preferences, name: String): JSONArray =
            prefs[stringPreferencesKey(name)]?.let { runCatching { JSONArray(it) }.getOrNull() } ?: JSONArray()
    }
}

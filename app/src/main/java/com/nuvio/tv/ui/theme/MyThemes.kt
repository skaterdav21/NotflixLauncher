package com.nuvio.tv.ui.theme

import com.nuvio.tv.domain.model.AppSkin
import com.nuvio.tv.domain.model.ThemeChoice
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A theme someone made (docs/THEME_FILES.md), added to this profile. */
data class MyTheme(val id: String, val theme: UserTheme) : ThemeChoice {
    override val key get() = PREFIX + id

    companion object {
        const val PREFIX = "mine:"
    }
}

/** A profile's added themes as one saved text, which syncs with the rest of its appearance settings. */
object MyThemes {
    const val MOST = 12

    fun decode(saved: String?): List<MyTheme> {
        val list = saved?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() } as? JsonArray ?: return emptyList()
        return list.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val id = (o["id"] as? JsonPrimitive)?.content?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            MyTheme(id, ThemeFile.read(o["theme"]?.toString() ?: return@mapNotNull null)?.theme ?: return@mapNotNull null)
        }.distinctBy { it.id }.take(MOST)
    }

    /** [removed]: the ids of themes taken away, kept in the same text ([decode] passes over them) so no other device brings them back. */
    fun encode(themes: List<MyTheme>, removed: Set<String> = emptySet()): String = JsonArray(
        themes.map { t -> buildJsonObject { put("id", t.id); put("theme", ThemeFile.toJson(t.theme)) } } +
            removed.map { id -> buildJsonObject { put("id", id); put("removed", true) } }
    ).let { Json.encodeToString(JsonElement.serializer(), it) }

    /** The ids of the themes that were taken away, from the same saved text. */
    fun removed(saved: String?): Set<String> {
        val list = saved?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() } as? JsonArray ?: return emptySet()
        return list.mapNotNull { e ->
            (e as? JsonObject)?.takeIf { (it["removed"] as? JsonPrimitive)?.content == "true" }?.let { (it["id"] as? JsonPrimitive)?.content }
        }.toSet()
    }

    /**
     * What an account's copy ([remote]) and this device's ([local]) hold together, so a theme made on one device isn't lost to the
     * other's list. The account's version of a theme wins, and one removed on either is gone. Exactly [remote] when this device
     * has nothing to add: a different text would be sent back, and round again.
     */
    fun merge(remote: String?, local: String?): String? {
        val theirs = decode(remote)
        val known = theirs.map { it.id }.toSet()
        val goneThere = removed(remote)
        val gone = goneThere + removed(local)
        val all = (theirs + decode(local).filterNot { it.id in known }).filterNot { it.id in gone }.take(MOST)
        return if (gone == goneThere && all.map { it.id } == theirs.map { it.id }) remote else encode(all, gone)
    }

    /**
     * [themes] with [new] in it, and the entry it became. One of the same name and maker is an update: it keeps its place, and
     * stays in use. Null: there is no room.
     */
    fun add(themes: List<MyTheme>, new: UserTheme, id: String): Pair<List<MyTheme>, MyTheme>? {
        val old = themes.firstOrNull { it.theme.name == new.name && it.theme.author == new.author }
        if (old == null && themes.size >= MOST) return null
        val entry = MyTheme(old?.id ?: id, new)
        return (if (old == null) themes + entry else themes.map { if (it.id == old.id) entry else it }) to entry
    }

    /** The theme saved as [key]: a built-in one, one of [themes], or Classic for one that is gone. */
    fun choice(key: String?, themes: List<MyTheme>): ThemeChoice = themes.firstOrNull { it.key == key } ?: AppSkin.of(key)
}

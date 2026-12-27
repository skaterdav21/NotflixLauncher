// theme-check: off: reads and writes themes' own colours
package com.nuvio.tv.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/*
 * A theme as a file (docs/THEME_FILES.md): a [SkinSpec] written down, with a name and its maker. It holds settings only,
 * so a theme from someone else can't run anything. What is missing, unknown or out of range is Classic's, so an old file
 * keeps working in a later version and a newer one in this.
 */

/** A theme someone made. */
data class UserTheme(val name: String, val author: String, val spec: SkinSpec)

/** What reading a file gave: the [theme], and the settings in it that were left out or pulled into range. */
data class ReadTheme(val theme: UserTheme, val changed: List<String>)

object ThemeFile {
    /** Far more than a theme needs. */
    const val MAX_BYTES = 64 * 1024
    const val MAX_NAME = 40
    private const val MARK = "nuvioTheme"
    private const val VERSION = 1
    private val json = Json { prettyPrint = true; isLenient = true }

    /** Null: this isn't a theme file. */
    fun read(text: String): ReadTheme? {
        if (text.length > MAX_BYTES) return null
        // Deep nesting would overflow the parser before anything here could look at it.
        if (tooDeep(text)) return null
        val file = runCatching { json.parseToJsonElement(text.removePrefix("\uFEFF")) }.getOrNull() as? JsonObject ?: return null
        if (MARK !in file) return null
        val name = file.words("name").ifEmpty { return null }
        val reader = ThemeReader(file)
        return ReadTheme(UserTheme(name, file.words("author"), reader.spec()), reader.changed)
    }

    fun write(theme: UserTheme): String = json.encodeToString(JsonElement.serializer(), toJson(theme))

    fun toJson(theme: UserTheme): JsonObject = ThemeWriter(theme.spec).file(theme, MARK, VERSION)

    private fun JsonObject.words(key: String): String =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
            .filterNot { it.isISOControl() || it.category == CharCategory.FORMAT }.trim().take(MAX_NAME).trim()

    private fun tooDeep(text: String): Boolean {
        var depth = 0
        text.forEach { c ->
            if (c == '{' || c == '[') { if (++depth > 12) return true } else if (c == '}' || c == ']') depth--
        }
        return false
    }
}

/** Colours as words: `#RRGGBB`, `#AARRGGBB`, `accent`, `ring`, `hue(90, 82)`, `mix(#000000, accent, 60)`, `clear(accent, 30)`. */
internal object ToneWords {
    private const val MOST_NESTED = 4
    private val HEX = Regex("#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})")

    fun read(words: String, depth: Int = 0): SkinTone? {
        val text = words.trim()
        if (depth > MOST_NESTED) return null
        HEX.matchEntire(text)?.let { m ->
            val digits = m.groupValues[1]
            return SkinTone.Fixed(Color((if (digits.length == 6) "FF$digits" else digits).toLong(16)))
        }
        if (text.equals("accent", ignoreCase = true)) return SkinTone.Accent
        if (text.equals("ring", ignoreCase = true)) return SkinTone.Ring
        val open = text.indexOf('(')
        if (open < 0 || !text.endsWith(')')) return null
        val parts = split(text.substring(open + 1, text.length - 1))
        fun share(i: Int) = parts.getOrNull(i)?.trim()?.toFloatOrNull()?.takeIf { it in 0f..100f }?.div(100f)
        return when (text.substring(0, open).trim().lowercase()) {
            "hue" -> {
                val turn = if (parts.size > 2) parts[2].trim().toFloatOrNull()?.takeIf { it in 0f..360f } ?: return null else 0f
                SkinTone.Hue(share(0) ?: return null, share(1) ?: return null, turn).takeIf { parts.size <= 3 }
            }
            "mix" -> if (parts.size != 3) null else
                SkinTone.Mix(read(parts[0], depth + 1) ?: return null, read(parts[1], depth + 1) ?: return null, share(2) ?: return null)
            "clear" -> if (parts.size != 2) null else SkinTone.Clear(read(parts[0], depth + 1) ?: return null, share(1) ?: return null)
            else -> null
        }
    }

    fun write(tone: SkinTone): String = when (tone) {
        is SkinTone.Fixed -> "#%08X".format(java.util.Locale.ROOT, tone.color.toArgb()).let { if (it.startsWith("#FF")) "#" + it.drop(3) else it }
        SkinTone.Accent -> "accent"
        SkinTone.Ring -> "ring"
        is SkinTone.Hue -> "hue(${percent(tone.saturation)}, ${percent(tone.lightness)}${if (tone.turn == 0f) "" else ", ${number(tone.turn)}"})"
        is SkinTone.Mix -> "mix(${write(tone.from)}, ${write(tone.to)}, ${percent(tone.part)})"
        is SkinTone.Clear -> "clear(${write(tone.tone)}, ${percent(tone.alpha)})"
    }

    /** At the commas that aren't inside brackets. */
    private fun split(text: String): List<String> {
        val parts = mutableListOf(StringBuilder())
        var depth = 0
        text.forEach { c ->
            if (c == '(') depth++ else if (c == ')') depth--
            if (c == ',' && depth == 0) parts += StringBuilder() else parts.last().append(c)
        }
        return parts.map { it.toString() }
    }

    private fun percent(part: Float) = number(part * 100f)
}

/** Two decimals at most, and none that say nothing: 10.5, 82. */
private fun number(value: Float): String =
    java.math.BigDecimal(value.toString()).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()

private class ThemeReader(private val file: JsonObject) {
    val changed = mutableListOf<String>()
    private val plain = SkinSpec()

    fun spec(): SkinSpec {
        val colors = Part("colors")
        val menus = Part("menus")
        val art = Part("overArtwork")
        val controls = Part("controls")
        val panel = Part("quickPanel")
        val effects = Part("effects")
        val parts = Part("shapes")
        return SkinSpec(
            palette = SkinPaletteSpec(
                accent = colors.tone("accent"), accent2 = colors.tone("accent2"), onAccent = colors.tone("onAccent"), ring = colors.tone("ring"),
                highlight = colors.tone("highlight"), background = colors.tone("background"), panel = colors.tone("panel"), card = colors.tone("card"),
                raised = colors.tone("raised"), field = colors.tone("textBox"), playerOverlay = colors.tone("playerOverlay")
            ),
            border = colors.tone("border") ?: plain.border,
            textSecondary = colors.tone("text2") ?: plain.textSecondary,
            textTertiary = colors.tone("text3") ?: plain.textTertiary,
            inset = colors.tone("inset"),
            softRows = effects.flag("softRows"),
            panel = panels(),
            drawerScrim = panel.number("dim", 0f, 90f, plain.drawerScrim * 100f) / 100f,
            drawerCorner = panel.size("corner", 0f, 48f, plain.drawerCorner),
            navFocus = menus.entry("highlighted"),
            navSelected = menus.entry("current"),
            sideMenuPill = menus.flag("floating"),
            navIcon = menus.tone("icon"),
            overlayButton = art.tone("button") ?: plain.overlayButton,
            overlayInk = art.tone("ink") ?: plain.overlayInk,
            overlayEdge = art.tone("edge") ?: plain.overlayEdge,
            overlayRaised = art.tone("raised") ?: plain.overlayRaised,
            controlRim = controls.tone("edge"),
            controlFocusRing = controls.tone("ring"),
            pages = pages(),
            glow = effects.flag("glow"),
            outlinedTabs = effects.flag("outlinedTabs"),
            litPages = effects.flag("litPages"),
            pageLight = light(),
            headings = font(),
            parts = plain.parts.run {
                copy(
                    controlCorner = parts.corner("buttons", controlCorner), rowCorner = parts.corner("rows", rowCorner), fieldCorner = parts.corner("textBoxes", fieldCorner),
                    overlayCorner = parts.corner("overArtwork", overlayCorner), badgeCorner = parts.corner("badges", badgeCorner),
                    dialogCorner = parts.size("dialogs", 0f, 40f, dialogCorner),
                    // A highlight nobody can see would leave a TV without a cursor.
                    tileRing = parts.size("ring", 1f, 6f, tileRing), tileLift = parts.number("tileGrowth", 0f, 10f, (tileLift - 1f) * 100f).let { 1f + it / 100f },
                    buttonLift = parts.number("buttonGrowth", 0f, 15f, (buttonLift - 1f) * 100f).let { 1f + it / 100f },
                    panelRoom = parts.size("panelRoom", 12f, 32f, panelRoom), menuGap = parts.size("menuGap", 2f, 20f, menuGap)
                )
            }
        )
    }

    private fun panels(): SkinPanelSpec? {
        val part = Part("panels")
        val fill = part.paint("fill") ?: return null
        return SkinPanelSpec(
            fill, part.paint("fillOverFrost") ?: fill, part.paint("fillResting") ?: fill, part.paint("fillInPage") ?: fill,
            part.paint("edge") ?: SkinPaint(SkinTone.Fixed(Color.Transparent)), part.paint("sheen"), part.flag("frost")
        )
    }

    /** All five or none: they are only right together. */
    private fun pages(): SkinPagesSpec? {
        val part = Part("pages")
        return SkinPagesSpec(
            part.tone("card") ?: return null, part.tone("raised") ?: return null, part.tone("highlight") ?: return null,
            part.tone("line") ?: return null, part.tone("track") ?: return null
        )
    }

    private fun light(): SkinPageLight? {
        val part = Part("pageLight")
        val color = part.tone("color") ?: return null
        val stops = part.stops("stops") { (it as? JsonPrimitive)?.content?.toFloatOrNull()?.takeIf { n -> n in 0f..100f }?.div(100f) }
        return if (color is SkinTone.Fixed && stops != null && stops.size > 1) SkinPageLight(color.color, stops) else null.also { changed += "pageLight" }
    }

    private fun font(): SkinFont? {
        val name = (file["headingFont"] as? JsonPrimitive)?.content ?: return null
        return SkinFont.entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: null.also { changed += "headingFont" }
    }

    /** One group of settings. */
    private inner class Part(private val name: String) {
        private val values = file[name] as? JsonObject ?: JsonObject(emptyMap())

        private fun <T> value(key: String, read: (JsonElement) -> T?): T? {
            val found = values[key] ?: return null
            return read(found) ?: null.also { changed += "$name.$key" }
        }

        fun tone(key: String) = value(key, ::toneOf)

        fun flag(key: String): Boolean = value(key) { (it as? JsonPrimitive)?.content?.toBooleanStrictOrNull() } ?: false

        /** [usual] when there is none; pulled in to [least] or [most] when it is past them. */
        fun number(key: String, least: Float, most: Float, usual: Float): Float {
            val typed = value(key) { (it as? JsonPrimitive)?.content?.toFloatOrNull()?.takeIf(Float::isFinite) } ?: return usual
            return typed.coerceIn(least, most).also { if (it != typed) changed += "$name.$key" }
        }

        fun size(key: String, least: Float, most: Float, usual: Dp): Dp = number(key, least, most, usual.value).dp

        /** "round" is round ends, however tall it is. */
        fun corner(key: String, usual: Dp): Dp =
            if ((values[key] as? JsonPrimitive)?.content.equals("round", ignoreCase = true)) NuvioRadii.tokens.full else number(key, 0f, 40f, usual.value).let { if (key in values) it.dp else usual }

        fun entry(key: String): SkinNavSpec? = value(key) { e ->
            (e as? JsonObject)?.let { SkinNavSpec(it["fill"]?.let(::toneOf) ?: return@let null, it["text"]?.let(::toneOf) ?: return@let null) }
        }

        /** One colour, or `{"from": "corner", "stops": [[0, "#…"], [100, "#…"]]}`. */
        fun paint(key: String): SkinPaint? = value(key) { e ->
            toneOf(e)?.let { SkinPaint(it) } ?: (e as? JsonObject)?.let { o ->
                stopsOf(o["stops"], ::toneOf)?.let { SkinPaint(it, diagonal = (o["from"] as? JsonPrimitive)?.content == "corner") }
            }
        }

        fun <T> stops(key: String, read: (JsonElement) -> T?) = value(key) { stopsOf(it, read) }
    }

    private fun toneOf(e: JsonElement): SkinTone? = (e as? JsonPrimitive)?.takeIf { it.isString }?.let { ToneWords.read(it.content) }

    /** Places from 0 to 100, in order: a gradient with them mixed up can't be drawn. */
    private fun <T> stopsOf(e: JsonElement?, read: (JsonElement) -> T?): List<Pair<Float, T>>? {
        val rows = (e as? JsonArray)?.takeIf { it.size in 2..8 } ?: return null
        val stops = rows.map { row ->
            val (at, what) = (row as? JsonArray)?.takeIf { it.size == 2 } ?: return null
            val place = (at as? JsonPrimitive)?.content?.toFloatOrNull()?.takeIf { it in 0f..100f } ?: return null
            place / 100f to (read(what) ?: return null)
        }
        return stops.takeIf { it.zipWithNext().all { (a, b) -> a.first <= b.first } }
    }
}

/** Every setting, Classic's too, so the file shows its maker all there is to change. */
private class ThemeWriter(private val spec: SkinSpec) {
    fun file(theme: UserTheme, mark: String, version: Int) = buildJsonObject {
        put(mark, version)
        put("name", theme.name)
        put("author", theme.author)
        putJsonObject("colors") {
            spec.palette.run {
                tone("accent", accent); tone("accent2", accent2); tone("onAccent", onAccent); tone("ring", ring); tone("highlight", highlight)
                tone("background", background); tone("panel", panel); tone("card", card); tone("raised", raised); tone("textBox", field)
                tone("playerOverlay", playerOverlay)
            }
            tone("border", spec.border); tone("text2", spec.textSecondary); tone("text3", spec.textTertiary); tone("inset", spec.inset)
        }
        spec.panel?.run {
            putJsonObject("panels") {
                put("fill", paint(fill)); put("fillOverFrost", paint(fillOverFrost)); put("fillResting", paint(fillResting)); put("fillInPage", paint(fillInPage))
                put("edge", paint(rim)); sheen?.let { put("sheen", paint(it)) }; put("frost", frost)
            }
        }
        putJsonObject("quickPanel") { number("dim", spec.drawerScrim * 100f); number("corner", spec.drawerCorner.value) }
        putJsonObject("menus") {
            entry("highlighted", spec.navFocus); entry("current", spec.navSelected); tone("icon", spec.navIcon); put("floating", spec.sideMenuPill)
        }
        putJsonObject("overArtwork") {
            tone("button", spec.overlayButton); tone("ink", spec.overlayInk); tone("edge", spec.overlayEdge); tone("raised", spec.overlayRaised)
        }
        putJsonObject("controls") { tone("edge", spec.controlRim); tone("ring", spec.controlFocusRing) }
        spec.pages?.run { putJsonObject("pages") { tone("card", card); tone("raised", raised); tone("highlight", focus); tone("line", line); tone("track", track) } }
        putJsonObject("effects") {
            put("glow", spec.glow); put("outlinedTabs", spec.outlinedTabs); put("litPages", spec.litPages); put("softRows", spec.softRows)
        }
        spec.pageLight?.let { light ->
            putJsonObject("pageLight") {
                tone("color", SkinTone.Fixed(light.light))
                put("stops", buildJsonArray { light.stops.forEach { (at, part) -> addJsonArray { add(num(at * 100f)); add(num(part * 100f)) } } })
            }
        }
        spec.headings?.let { put("headingFont", it.name.lowercase()) }
        putJsonObject("shapes") {
            spec.parts.run {
                corner("buttons", controlCorner); corner("rows", rowCorner); corner("textBoxes", fieldCorner); corner("overArtwork", overlayCorner)
                corner("badges", badgeCorner); number("dialogs", dialogCorner.value); number("ring", tileRing.value)
                number("tileGrowth", (tileLift - 1f) * 100f); number("buttonGrowth", (buttonLift - 1f) * 100f)
                number("panelRoom", panelRoom.value); number("menuGap", menuGap.value)
            }
        }
    }

    private fun num(value: Float) = JsonPrimitive(java.math.BigDecimal(number(value)))
    private fun JsonObjectBuilder.number(key: String, value: Float) = put(key, num(value))
    private fun JsonObjectBuilder.tone(key: String, tone: SkinTone?) { if (tone != null) put(key, ToneWords.write(tone)) }
    private fun JsonObjectBuilder.corner(key: String, corner: Dp) { if (corner >= NuvioRadii.tokens.full) put(key, "round") else number(key, corner.value) }

    private fun JsonObjectBuilder.entry(key: String, entry: SkinNavSpec?) {
        if (entry != null) putJsonObject(key) { tone("fill", entry.fill); tone("text", entry.content) }
    }

    private fun paint(paint: SkinPaint): JsonElement = if (paint.stops.size == 1) JsonPrimitive(ToneWords.write(paint.stops[0].second)) else buildJsonObject {
        put("from", if (paint.diagonal) "corner" else "top")
        put("stops", buildJsonArray { paint.stops.forEach { (at, tone) -> addJsonArray { add(num(at * 100f)); add(ToneWords.write(tone)) } } })
    }
}

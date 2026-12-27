package com.nuvio.tv.radio

import androidx.compose.runtime.Immutable
import com.music.bitchord.data.model.Song
import org.json.JSONArray
import org.json.JSONObject

/**
 * An internet radio station, as Radio Browser (radio-browser.info) lists it.
 * Stations play through Music's player as a [Song] whose id starts with [ID_PREFIX] (see [toSong]).
 */
@Immutable
data class RadioStation(
    val id: String,
    val name: String,
    val streamUrl: String,
    val logoUrl: String? = null,
    val country: String = "",
    val countryCode: String = "",
    val tags: List<String> = emptyList(),
    val codec: String = "",
    val bitrate: Int = 0,
    /** The station's website, where a sharper logo is looked for (see [RadioLogos]). */
    val homepage: String = "",
    /** Radio Browser's likes for the station, and plays in the last day: how established it is. */
    val votes: Int = 0,
    val clicks: Int = 0
) {
    /** The country's short name ("United Kingdom"), not Radio Browser's long official one. */
    val place: String
        get() = countryCode.takeIf { it.length == 2 }?.let { java.util.Locale("", it).displayCountry }
            ?.takeIf { it.isNotBlank() && it != countryCode } ?: country

    /** What goes under the name: the country and the first two genres. */
    val subtitle: String
        get() = (listOf(place) + tags.take(2)).filter { it.isNotBlank() }.joinToString(" · ")

    fun toSong(): Song = Song(
        videoId = ID_PREFIX + id,
        title = name,
        artist = subtitle,
        thumbnailUrl = logoUrl,
        localUri = streamUrl
    )

    fun toJson(): JSONObject = JSONObject()
        .put("stationuuid", id)
        .put("name", name)
        .put("url_resolved", streamUrl)
        .put("favicon", logoUrl.orEmpty())
        .put("country", country)
        .put("countrycode", countryCode)
        .put("tags", tags.joinToString(","))
        .put("codec", codec)
        .put("bitrate", bitrate)
        .put("homepage", homepage)
        .put("votes", votes)
        .put("clickcount", clicks)

    companion object {
        const val ID_PREFIX = "radio:"

        /** True for a station playing in Music's player (it has no duration, no seek and no scrobbles). */
        fun isRadio(song: Song?): Boolean = song?.videoId?.startsWith(ID_PREFIX) == true

        /** Reads one station from Radio Browser's JSON (or from [toJson]); null when it has no usable stream. */
        fun fromJson(json: JSONObject): RadioStation? {
            val id = json.optString("stationuuid").trim()
            val name = json.optString("name").trim()
            val url = json.optString("url_resolved").trim().ifBlank { json.optString("url").trim() }
            if (id.isBlank() || name.isBlank() || !url.startsWith("http")) return null
            return RadioStation(
                id = id,
                name = name,
                streamUrl = url,
                logoUrl = json.optString("favicon").trim().takeIf { it.startsWith("http") },
                country = json.optString("country").trim(),
                countryCode = json.optString("countrycode").trim(),
                tags = json.optString("tags").split(',').map { it.trim() }.filter { it.isNotBlank() },
                codec = json.optString("codec").trim(),
                bitrate = json.optInt("bitrate", 0),
                homepage = json.optString("homepage").trim().takeIf { it.startsWith("http") }.orEmpty(),
                votes = json.optInt("votes", 0),
                clicks = json.optInt("clickcount", 0)
            )
        }

        /** Reads a JSON array of stations, leaving out broken entries and repeats. */
        fun listFromJson(text: String): List<RadioStation> {
            val array = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
            return (0 until array.length())
                .mapNotNull { array.optJSONObject(it)?.let(::fromJson) }
                .distinctBy { it.id }
        }
    }
}

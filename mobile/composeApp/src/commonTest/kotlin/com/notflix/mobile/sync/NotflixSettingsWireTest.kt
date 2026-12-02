package com.notflix.mobile.sync

import com.notflix.mobile.hidden.HiddenTitlesData
import com.nuvio.app.core.sync.encodeSyncBoolean
import com.nuvio.app.core.sync.encodeSyncInt
import com.nuvio.app.core.sync.encodeSyncString
import kotlinx.serialization.json.JsonObject
import kotlin.test.*

class NotflixSettingsWireTest {

    @Test
    fun inactiveProfilesAgeEditWinsOnItsFirstSynchronization() {
        val remote = settingsEnvelope(JsonObject(mapOf(AGE to JsonObject(mapOf(
            "level" to encodeSyncString("A16"), "future" to encodeSyncString("kept"),
        )))))
        val local = JsonObject(mapOf(AGE to JsonObject(mapOf("level" to encodeSyncString("TP")))))
        val merged = reconcileSettings(remote, local, local, 100, pendingAgeLimit = true)
        assertEquals("TP", merged.fields("features")?.fields(AGE)?.string("level"))
        assertEquals("kept", merged.fields("features")?.fields(AGE)?.string("future"))

        val cleared = JsonObject(mapOf(AGE to JsonObject(emptyMap())))
        val clearedBlob = reconcileSettings(remote, cleared, cleared, 100, pendingAgeLimit = true)
        assertEquals(null, clearedBlob.fields("features")?.fields(AGE)?.string("level"))
    }

    @Test
    fun localEditPreservesFieldsOnlyTheTvUnderstandsAndKeepsRemoteTimeout() {
        val remote = settingsEnvelope(JsonObject(mapOf(
            PRESENTATION to JsonObject(mapOf("appearance" to encodeSyncString("notflix"), "card_opening_ms" to encodeSyncInt(1200))),
            PLAYER to JsonObject(mapOf("stream_auto_play_timeout_seconds" to encodeSyncInt(13))),
            "future_feature" to JsonObject(mapOf("flag" to encodeSyncBoolean(true))),
        )))
        val before = JsonObject(mapOf(PRESENTATION to JsonObject(mapOf("appearance" to encodeSyncString("notflix"))),
            PLAYER to JsonObject(mapOf("stream_auto_play_timeout_seconds" to encodeSyncInt(15)))))
        val after = JsonObject(before + (PRESENTATION to JsonObject(mapOf("appearance" to encodeSyncString("nuvio")))))
        val merged = reconcileSettings(remote, before, after, 1L).fields("features")!!
        assertEquals(encodeSyncInt(1200), merged.fields(PRESENTATION)?.get("card_opening_ms"))
        assertEquals("nuvio", merged.fields(PRESENTATION)?.string("appearance"))
        assertEquals(remote.fields("features")?.get("future_feature"), merged["future_feature"])
        assertEquals(remote.fields("features")?.get(PLAYER), merged[PLAYER])
    }

    @Test
    fun showAndHideOnDifferentDevicesSurviveAndARepeatedReadIsStable() {
        val original = HiddenTitlesData().hide("movie:one", "One", null, 100)
        val phone = original.hide("movie:two", "Two", null, 200)
        val tv = original.show("movie:one", 250)
        val local = JsonObject(mapOf(HIDDEN to phone.encodeHidden()))
        val remote = settingsEnvelope(JsonObject(mapOf(HIDDEN to tv.encodeHidden())))
        val result = reconcileSettings(remote, local, local, 300)
        val features = result.fields("features")!!
        val hidden = features.fields(HIDDEN)!!.decodeHidden()
        assertEquals(setOf("movie:two"), hidden.keys)
        assertEquals(false, hidden.changes.getValue("movie:one").h)
        assertEquals(setOf("movie:two"), hidden.metadata.keys)
        assertEquals(result, reconcileSettings(result, features, features, 400))
    }

    @Test
    fun profileOpenDoesNotPushAndRemovingAnAgeLimitRetainsTheFeature() {
        val local = JsonObject(mapOf(AGE to JsonObject(mapOf("level" to encodeSyncString("TP")))))
        val remote = settingsEnvelope(local)
        assertEquals(remote, reconcileSettings(remote, local, local, 100))
        val changed = JsonObject(mapOf(AGE to JsonObject(emptyMap())))
        assertEquals(changed, reconcileSettings(remote, local, changed, 100).fields("features"))
    }

    @Test
    fun newerKeysKeepUnknownCredentialFieldsAndDisconnectDoesNotPropagate() {
        val keys = JsonObject(mapOf("updated_at" to encodeLong(10), "intro_db_base_url" to encodeSyncString("example")))
        val trakt = JsonObject(mapOf("created_at" to encodeLong(1), "access_token" to encodeSyncString("fixture")))
        val remote = settingsEnvelope(JsonObject(mapOf(KEYS to keys, TRAKT to trakt)))
        val before = JsonObject(mapOf(TRAKT to trakt))
        val after = JsonObject(mapOf(KEYS to JsonObject(mapOf("updated_at" to encodeLong(11),
            "tmdb_api_key" to encodeSyncString("fixture")))))
        val merged = reconcileSettings(remote, before, after, 100).fields("features")!!
        assertEquals("example", merged.fields(KEYS)?.string("intro_db_base_url"))
        assertEquals(trakt, merged.fields(TRAKT))
    }

    @Test
    fun posterScreensRoundTripWithTheTvFormatAndKeepTheLauncherFlag() {
        // All on: the TV stores nothing.
        assertEquals(null, posterScreensToTv(null, tvRecommendations = true))
        assertEquals(null to true, posterScreensFromTv(null))
        // All phone screens on, launcher off on the TV.
        assertEquals("home,continue_watching,collections,library,search,details", posterScreensToTv(null, false))
        assertEquals(null to false, posterScreensFromTv("home,continue_watching,collections,library,search,details"))
        // None.
        assertEquals("none", posterScreensToTv(setOf("none"), false))
        assertEquals(setOf("none") to false, posterScreensFromTv("none"))
        // Some, in the TV's order, launcher kept.
        assertEquals("home,details,tv_recommendations", posterScreensToTv(setOf("details", "home"), true))
        assertEquals(setOf("home", "details") to true, posterScreensFromTv("details,home,tv_recommendations"))
        // Only the launcher on the TV: the phone shows none but keeps the flag.
        assertEquals(setOf("none") to true, posterScreensFromTv("tv_recommendations"))
        assertEquals("tv_recommendations", posterScreensToTv(setOf("none"), true))
    }

    @Test
    fun posterPatternEditTravelsInTheLayoutSection() {
        val remote = settingsEnvelope(JsonObject(mapOf(LAYOUT to JsonObject(mapOf(POSTER_PATTERN to encodeSyncString("https://tv.example/{imdb_id}"))))))
        val before = JsonObject(mapOf(LAYOUT to JsonObject(mapOf(POSTER_PATTERN to encodeSyncString("https://tv.example/{imdb_id}")))))
        val after = JsonObject(mapOf(LAYOUT to JsonObject(mapOf(POSTER_PATTERN to encodeSyncString("https://phone.example/{imdb_id}"),
            POSTER_SCREENS to encodeSyncString("home")))))
        val merged = reconcileSettings(remote, before, after, 100).fields("features")!!
        assertEquals("https://phone.example/{imdb_id}", merged.fields(LAYOUT)?.string(POSTER_PATTERN))
        assertEquals("home", merged.fields(LAYOUT)?.string(POSTER_SCREENS))
        // No local edit: the TV's value stays.
        assertEquals(remote, reconcileSettings(remote, before, before, 100))
    }
}

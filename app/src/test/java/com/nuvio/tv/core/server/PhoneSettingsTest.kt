package com.nuvio.tv.core.server

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneSettingsTest {
    private fun e(t: String, v: Any) = JSONObject().put("t", t).put("v", v)

    @Test
    fun onlyPlainChoicesAreShown() {
        assertTrue(PhoneSettings.allowed("tv_setting_v1_launcher/notflix/hover_trailers", e("b", true)))
        assertTrue(PhoneSettings.allowed("audio_passthrough", e("b", false)))
        assertFalse(PhoneSettings.allowed("tmdb_api_key", e("str", "abc")))
        assertFalse(PhoneSettings.allowed("playlists", e("str", "[]")))
        assertFalse(PhoneSettings.allowed("trakt_token", e("str", "x")))
        assertFalse(PhoneSettings.allowed("home_row", e("str", "https://x")))
        assertFalse(PhoneSettings.allowed("tv_setting_v1_launcher/launcher_weather/lon", e("str", "1.5")))
        assertFalse(PhoneSettings.allowed("tags", e("s", org.json.JSONArray())))
    }

    @Test
    fun mergeChecksKeyAndType() {
        val full = JSONObject().put("a_on", e("b", false)).put("size", e("i", 3)).put("tmdb_api_key", e("str", "k"))
        val n = PhoneSettings.merge(full, JSONObject().put("a_on", true).put("size", "big").put("tmdb_api_key", "evil").put("new_key", true))
        assertEquals(1, n)
        assertEquals(true, full.getJSONObject("a_on").get("v"))
        assertEquals(3, full.getJSONObject("size").get("v"))
        assertEquals("k", full.getJSONObject("tmdb_api_key").get("v"))
        assertFalse(full.has("new_key"))
    }
}

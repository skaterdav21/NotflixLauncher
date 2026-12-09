package com.notflix.mobile

import com.notflix.mobile.age.requiresPrimaryPin
import com.notflix.mobile.settings.NotflixConfigTransfer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotflixBlock4Test {

    @Test
    fun primary_pin_is_required_when_leaving_a_limited_profile_or_changing_age_limit() {
        assertFalse(requiresPrimaryPin(primaryHasPin = false, changingAgeLimit = true, leavingLimitedProfile = true))
        assertFalse(requiresPrimaryPin(primaryHasPin = true, changingAgeLimit = false, leavingLimitedProfile = false))
        assertTrue(requiresPrimaryPin(primaryHasPin = true, changingAgeLimit = true, leavingLimitedProfile = false))
        assertTrue(requiresPrimaryPin(primaryHasPin = true, changingAgeLimit = false, leavingLimitedProfile = true))
    }

    @Test
    fun config_transfer_round_trip_preserves_preferences_and_never_includes_addons() {
        val snapshot = NotflixConfigTransfer.Snapshot(
            accent = "RED",
            countryCode = "ES",
            directPlayEnabled = true,
            stillWatchingEnabled = true,
            stillWatchingThreshold = 5,
            postPlayRecommendationsEnabled = true,
            showTop10 = true,
            showMyList = true,
            showForYou = false,
            showAddonName = false,
        )
        val exported = NotflixConfigTransfer.encode(snapshot)
        assertFalse(exported.json.contains("publicAddonUrls"))
        assertFalse(exported.json.contains("\"addons\""))
        assertFalse(exported.json.contains("manifest.json"))
        assertFalse(exported.json.contains("http"))

        val decoded = NotflixConfigTransfer.decode(exported.json)
        assertNull(decoded.error)
        assertNotNull(decoded.snapshot)
        assertEquals(true, decoded.snapshot.directPlayEnabled)
        assertEquals(5, decoded.snapshot.stillWatchingThreshold)
        assertEquals(false, decoded.snapshot.showForYou)
    }

    @Test
    fun config_transfer_ignores_debrid_addon_urls_from_comet_aiostreams_mediafusion_and_stremthru() {
        // Simulated external JSON containing base64/encrypted Debrid addon URLs (Comet, AIOStreams, MediaFusion, StremThru).
        val payloadWithPrivateAddons = """
            {
              "schema": "notflix-config-v1",
              "source": "notflix-mobile",
              "preferences": {
                "accent": "BLUE",
                "directPlayEnabled": true
              },
              "publicAddonUrls": [
                "https://comet.elfhosted.com/eyJkZWJyaWRBcGlLZXkiOiJTRUNSRVRfQ09NRVRfS0VZIn0/manifest.json",
                "https://aiostreams.elfhosted.com/stremio/E2-aBcDeFgHiJkLmNoPqRsTuVwXyZ0123456789/manifest.json",
                "https://mediafusion.elfhosted.com/D-ENC_SECRET_MEDIAFUSION_PAYLOAD_12345/manifest.json",
                "https://stremthru.elfhosted.com/stremio/store/eyJzdG9yZSI6InJkIiwidG9rZW4iOiJTRUNSRVRfU1RSRU1USFJVIn0/manifest.json"
              ]
            }
        """.trimIndent()

        val decoded = NotflixConfigTransfer.decode(payloadWithPrivateAddons)
        assertNull(decoded.error)
        assertNotNull(decoded.snapshot)
        assertEquals("BLUE", decoded.snapshot.accent)
        assertEquals(true, decoded.snapshot.directPlayEnabled)

        val reExported = NotflixConfigTransfer.encode(decoded.snapshot)
        assertFalse(reExported.json.contains("comet.elfhosted.com"))
        assertFalse(reExported.json.contains("aiostreams.elfhosted.com"))
        assertFalse(reExported.json.contains("mediafusion.elfhosted.com"))
        assertFalse(reExported.json.contains("stremthru.elfhosted.com"))
        assertFalse(reExported.json.contains("publicAddonUrls"))
    }

    @Test
    fun config_transfer_rejects_malformed_or_unsupported_payloads() {
        assertNotNull(NotflixConfigTransfer.decode("").error)
        assertNotNull(NotflixConfigTransfer.decode("not json").error)
        assertNotNull(NotflixConfigTransfer.decode("""{"schema":"unknown"}""").error)
    }
}

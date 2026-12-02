package com.notflix.mobile.trakt

import com.notflix.mobile.trakt.NotflixTraktDevice.Poll
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Same answers as the TV's `TraktAuthService.pollDeviceToken`. */
class NotflixTraktDeviceTest {
    @Test
    fun each_trakt_status_gets_the_tv_answer() {
        assertEquals(Poll.Approved("{}"), NotflixTraktDevice.pollResult(200, "{}", 5))
        assertEquals(Poll.Pending, NotflixTraktDevice.pollResult(400, "", 5))
        assertEquals(Poll.Invalid, NotflixTraktDevice.pollResult(404, "", 5))
        assertEquals(Poll.AlreadyUsed, NotflixTraktDevice.pollResult(409, "", 5))
        assertEquals(Poll.Expired, NotflixTraktDevice.pollResult(410, "", 5))
        assertEquals(Poll.Denied, NotflixTraktDevice.pollResult(418, "", 5))
        assertEquals(Poll.Failed(500), NotflixTraktDevice.pollResult(500, "", 5))
    }

    @Test
    fun too_many_polls_slow_down_by_five_seconds_up_to_a_minute() {
        assertEquals(Poll.SlowDown(10), NotflixTraktDevice.pollResult(429, "", 5))
        assertEquals(Poll.SlowDown(60), NotflixTraktDevice.pollResult(429, "", 58))
    }

    @Test
    fun the_login_page_keeps_the_code() {
        val code = NotflixTraktDevice.Code("d", "AB12CD34", "https://auth.trakt.tv/activate", 600, 5)
        assertEquals("https://auth.trakt.tv/activate/AB12CD34", code.loginUrl())
        assertFalse(code.toString().contains("AB12CD34"))
    }

    @Test
    fun only_a_build_without_secret_uses_the_device_code() {
        assertTrue(NotflixTraktDevice.active(""))
        assertFalse(NotflixTraktDevice.active("secret"))
    }

    @Test
    fun refresh_and_revoke_send_no_secret() {
        val refresh = NotflixTraktDevice.refreshBody("r")
        assertFalse(refresh.contains("client_secret"))
        assertTrue(refresh.contains("\"redirect_uri\":\"http://localhost\""))
        assertFalse(NotflixTraktDevice.revokeBody("t").contains("client_secret"))
    }
}

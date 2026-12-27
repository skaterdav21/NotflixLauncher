package com.nuvio.tv.cameras

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class CamerasTest {
    @Test
    fun takesOnlyStreamLinks() {
        assertEquals(Camera("Door", "rtsp://a:b@10.0.0.5/live"), cameraFrom(" Door ", " rtsp://a:b@10.0.0.5/live "))
        assertEquals("10.0.0.5", cameraFrom("", "rtsp://a:b@10.0.0.5/live")?.name)
        assertNull(cameraFrom("Door", "10.0.0.5"))
        assertNull(cameraFrom("Door", "file:///data/x"))
    }

    @Test
    fun picksTheSmallStreamWhereTheLinkShowsIt() {
        assertEquals("rtsp://h/cam/realmonitor?channel=1&subtype=1", lightLink("rtsp://h/cam/realmonitor?channel=1&subtype=0"))
        assertEquals("rtsp://h/Streaming/Channels/102", lightLink("rtsp://h/Streaming/Channels/101"))
        assertEquals("rtsp://h/live", lightLink("rtsp://h/live"))
    }

    @Test
    fun readsHomeAssistantsCameras() {
        val states = """[{"entity_id":"light.x","attributes":{}},{"entity_id":"camera.yard","attributes":{"friendly_name":"Yard"}},{"entity_id":"camera.b","attributes":{}}]"""
        assertEquals(listOf(Camera("camera.b", "ha://camera.b"), Camera("Yard", "ha://camera.yard")), HomeAssistantCameras.readStates(states))
        assertEquals("http://homeassistant.local:8123", HomeAssistantCameras.address(" homeassistant.local:8123/ "))
        assertNull(HomeAssistantCameras.address("  "))
    }

    @Test
    fun readsWhatACameraAnswers() {
        val found = OnvifCameras.readAnswer(
            "10.0.0.5",
            "<d:Scopes>onvif://www.onvif.org/type/video onvif://www.onvif.org/name/Front%20Door</d:Scopes><d:XAddrs>http://10.0.0.5/onvif/device_service</d:XAddrs>"
        )
        assertEquals("Front Door", found?.name)
        assertEquals("http://10.0.0.5/onvif/device_service", found?.service)
        assertNull(OnvifCameras.readAnswer("10.0.0.5", "<x/>"))
    }

    @Test
    fun playsTheBiggestStreamOfEveryInput() {
        fun profile(token: String, source: String, width: Int) = """<trt:Profiles token="$token" fixed="true"><tt:VideoSourceConfiguration token="v"><tt:SourceToken>$source</tt:SourceToken></tt:VideoSourceConfiguration><tt:VideoEncoderConfiguration token="e"><tt:Resolution><tt:Width>$width</tt:Width><tt:Height>100</tt:Height></tt:Resolution></tt:VideoEncoderConfiguration></trt:Profiles>"""
        assertEquals(listOf("main", "other"), OnvifCameras.mainStreams(profile("small", "1", 640) + profile("main", "1", 2560) + profile("other", "2", 640)))
    }

    @Test
    fun putsTheLoginInTheLink() {
        assertEquals("rtsp://admin:p%40ss%20w@10.0.0.5/live", OnvifCameras.withLogin("rtsp://10.0.0.5/live", "admin", "p@ss w"))
        assertEquals("rtsp://10.0.0.5/live", OnvifCameras.withLogin("rtsp://10.0.0.5/live", "", ""))
    }
}

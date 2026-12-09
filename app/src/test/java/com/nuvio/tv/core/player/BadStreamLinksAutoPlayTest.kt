package com.nuvio.tv.core.player

import android.app.Application
import com.nuvio.tv.data.local.BadStreamLinks
import com.nuvio.tv.data.local.StreamAutoPlayMode
import com.nuvio.tv.data.local.StreamAutoPlaySource
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import org.junit.Before
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Auto-play must never pick a link that was marked as not working (the dead-link list). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, manifest = Config.NONE, sdk = [34])
class BadStreamLinksAutoPlayTest {

    @Before
    fun setUp() {
        BadStreamLinks.init(RuntimeEnvironment.getApplication())
    }

    @Test
    fun `auto-play skips a link marked as not working and picks the next one`() {
        val dead = stream(addonName = "Torrentio", url = "https://example.com/dead.mkv", bingeGroup = "show-s1")
        val live = stream(addonName = "AIOStreams", url = "https://example.com/live.mkv", bingeGroup = "show-s1")
        BadStreamLinks.mark(dead)

        val selected = StreamAutoPlaySelector.selectAutoPlayStream(
            streams = listOf(dead, live),
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("Torrentio", "AIOStreams"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet()
        )

        assertEquals(live, selected)
    }

    @Test
    fun `binge group match never returns a marked link`() {
        val dead = stream(addonName = "Torrentio", url = "https://example.com/dead.mkv", bingeGroup = "show-s1")
        BadStreamLinks.mark(dead)

        val selected = StreamAutoPlaySelector.selectEarlyBingeGroupMatch(listOf(dead), "show-s1")

        assertNull(selected)
    }

    @Test
    fun `unmarked link is still picked by auto-play`() {
        val link = stream(addonName = "Torrentio", url = "https://example.com/ok.mkv", bingeGroup = "show-s1")

        val selected = StreamAutoPlaySelector.selectEarlyBingeGroupMatch(listOf(link), "show-s1")

        assertEquals(link, selected)
    }

    private fun stream(addonName: String, url: String, bingeGroup: String): Stream = Stream(
        name = "1080p",
        title = null,
        description = null,
        url = url,
        ytId = null,
        infoHash = null,
        fileIdx = null,
        externalUrl = null,
        behaviorHints = StreamBehaviorHints(
            notWebReady = null,
            bingeGroup = bingeGroup,
            countryWhitelist = null,
            proxyHeaders = null,
            filename = null
        ),
        addonName = addonName,
        addonLogo = null,
        debridCacheStatus = null
    )
}

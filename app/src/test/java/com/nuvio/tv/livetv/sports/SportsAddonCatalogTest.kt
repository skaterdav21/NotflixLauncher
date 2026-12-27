package com.nuvio.tv.livetv.sports

import com.nuvio.tv.data.remote.api.AddonApi
import com.nuvio.tv.data.remote.dto.CatalogResponseDto
import com.nuvio.tv.data.remote.dto.MetaPreviewDto
import com.nuvio.tv.data.remote.dto.StreamDto
import com.nuvio.tv.data.remote.dto.StreamResponseDto
import com.nuvio.tv.domain.model.Addon
import com.nuvio.tv.domain.model.CatalogDescriptor
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.repository.AddonRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import retrofit2.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsAddonCatalogTest {
    @Test fun `an add-on's message is not a channel, a stream that names its add-on is`() {
        assertTrue(SportsAddonSource.isAddonNotice("Please reinstall the addon · We have updated our free addon"))
        assertTrue(SportsAddonSource.isAddonNotice("Update your add-on to keep watching"))
        assertTrue(!SportsAddonSource.isAddonNotice("Nebula Sports · TSN SPORTS · ClearKey DASH Plays"))
        assertTrue(!SportsAddonSource.isAddonNotice("Sports Update · ESPN"))
    }

    @Test fun `a finished game requests replay by default and only an explicit live lookup returns the broadcast`() = runBlocking {
        val base = "https://sports.example.invalid"
        val game = SportsEvent("game", "nfl", System.currentTimeMillis(), true, GameState.POST,
            "North Owls vs South Bears", null, "Final", null, null)
        val catalogs = listOf("live", "replays").map { id -> CatalogDescriptor(ContentType.TV, "sport", id, id) }
        val addon = Addon(id = "fixture", name = "Fixture", version = "1", description = null, logo = null,
            baseUrl = base, catalogs = catalogs, types = emptyList(), resources = emptyList())
        val installed = mockk<AddonRepository>()
        every { installed.getInstalledAddons() } returns flowOf(listOf(addon))
        val api = mockk<AddonApi>()
        for (id in listOf("live", "replays")) {
            val meta = MetaPreviewDto(id = id, type = "sport", name = game.title)
            coEvery { api.getCatalog("$base/catalog/sport/$id.json") } returns Response.success(CatalogResponseDto(listOf(meta)))
            val stream = StreamDto(name = id, url = "$base/$id.m3u8")
            coEvery { api.getStreams("$base/stream/sport/$id.json") } returns Response.success(StreamResponseDto(listOf(stream)))
        }
        val source = SportsAddonSource(mockk(), api, installed)
        val ordinary = source.find(game)
        assertEquals(listOf("$base/replays.m3u8"), ordinary.vod.map { it.channel.url })
        assertTrue(ordinary.live.isEmpty())
        coVerify(exactly = 0) { api.getCatalog("$base/catalog/sport/live.json") }

        val requested = source.findLive(game)
        assertEquals(listOf("$base/live.m3u8"), requested.map { it.channel.url })
        coVerify(exactly = 1) { api.getStreams("$base/stream/sport/replays.json") }
    }

    private fun rank(id: String, name: String, sport: Sport, league: List<String>, days: Int?) =
        SportsAddonSource.catalogRank(id, name, sport, league.map { SportsAddonSource.words(it) }, days)

    @Test
    fun `date with no time is read`() {
        val nov8 = SportsAddonSource.parseDay(listOf("Status: Replay (Nov 8, 2026)"))
        assertNotNull(nov8)
        assertEquals(nov8, SportsAddonSource.parseDay(listOf("AMERICAN_FOOTBALL • Nov 8, 2026")))
        assertEquals(nov8, SportsAddonSource.parseDay(listOf("8 November 2026")))
        assertEquals(nov8, SportsAddonSource.parseDay(listOf("2026-11-08")))
        assertNull(SportsAddonSource.parseDay(listOf("League: NFL")))
    }

    @Test
    fun `american football lists are not soccer lists`() {
        assertEquals(setOf(Sport.AMERICAN_FOOTBALL), SportsAddonSource.sportsNamed(" nuvio sports replays american football nfl replays "))
        assertEquals(setOf(Sport.FOOTBALL), SportsAddonSource.sportsNamed(" nuvio sports replays football premier league "))
        assertEquals(-1, rank("nuvio_sports_replays_football", "⚽ All Football Replays", Sport.AMERICAN_FOOTBALL, listOf("NFL"), 7))
        assertEquals(-1, rank("nuvio_sports_replays_american_football", "All American Football Replays", Sport.FOOTBALL, listOf("Premier League", "EPL"), 7))
    }

    @Test
    fun `the game's own league list comes first, and day lists that can't hold it are skipped`() {
        val nfl = listOf("NFL", "NFL")
        val league = rank("nuvio_sports_replays_american_football_nfl", "🏈 NFL Replays", Sport.AMERICAN_FOOTBALL, nfl, 7)
        val all = rank("nuvio_sports_replays_american_football", "All American Football Replays", Sport.AMERICAN_FOOTBALL, nfl, 7)
        val week = rank("nuvio_sports_replays_american_football_this_week", "📅 This Week's Games", Sport.AMERICAN_FOOTBALL, nfl, 7)
        assertTrue(league > week && week > all && all >= 0)
        assertEquals(-1, rank("nuvio_sports_replays_american_football_today", "📅 Today's Games", Sport.AMERICAN_FOOTBALL, nfl, 7))
        assertEquals(-1, rank("nuvio_sports_replays_american_football_yesterday", "📅 Yesterday's Games", Sport.AMERICAN_FOOTBALL, nfl, 7))
        assertTrue(rank("nuvio_sports_replays_american_football_older", "📅 Older Games", Sport.AMERICAN_FOOTBALL, nfl, 7) > all)
        // Another league's own list goes after the sport's general list.
        assertTrue(rank("nuvio_sports_replays_football_premier_league", "Premier League Replays", Sport.FOOTBALL, listOf("La Liga", "LaLiga"), 3) <
            rank("nuvio_sports_replays_football", "⚽ All Football Replays", Sport.FOOTBALL, listOf("La Liga", "LaLiga"), 3))
    }

    // PenguPlay's lists, with its own words (its streams need its sign-in, so none are in here).
    private fun side(id: String, name: String, abbr: String, home: Boolean) =
        Side(TeamInfo("hockey/nhl", id, name.substringAfterLast(' '), name, abbr, null, null, null, null), null, null, false, home)
    private val oilers = SportsEvent("g", "hockey/nhl", System.currentTimeMillis(), true, GameState.LIVE, "Calgary Flames at Edmonton Oilers",
        null, null, side("1", "Calgary Flames", "CGY", false), side("2", "Edmonton Oilers", "EDM", true))
    private fun listed(name: String, about: String): SportsAddonSource.AddonGame {
        val addon = mockk<Addon>()
        return SportsAddonSource.AddonGame(addon, "tv", "pp-live:1", name, SportsCatalog.norm("$name $about"), SportsCatalog.norm(name), null)
    }

    @Test
    fun `a game listed by short names is found, in its own sport only`() {
        assertEquals(Sport.HOCKEY, SportsCatalog.league("hockey/nhl")?.sport)
        fun score(name: String, about: String) = SportsAddonSource.gameScore(oilers, listed(name, about), false)
        assertTrue(score("🔴 LIVE: EDM vs CGY", "NHL\nHockey\n🔴 Live now\nKickoff: Dec 24, 22:05") > 0)
        assertTrue(score("⏱️ CGY vs EDM", "ESPN+\nHockey") > 0)
        assertTrue(score("🔴 LIVE: Edmonton Oilers vs Calgary Flames", "Hockey") > 0)
        assertEquals(0, score("🔴 LIVE: EDM vs CGY", "CFL\nAmerican Football"))
        assertEquals(0, score("🔴 LIVE: EDM vs CGY", "Kickoff: Dec 24, 22:05"))
        assertEquals(0, score("🔴 LIVE: EDM vs VAN", "Hockey"))
    }

    @Test
    fun `a sport named twice is still only that sport`() {
        assertEquals(setOf(Sport.AMERICAN_FOOTBALL), SportsAddonSource.sportsNamed(" pp live american football american football tv "))
    }

    @Test
    fun `a game that isn't listed is searched for in its sport's own list, not in all of them`() = runBlocking {
        val base = "https://sports.example.invalid"
        val search = listOf(com.nuvio.tv.domain.model.CatalogExtra("search"))
        val catalogs = listOf("pp-live-now" to "Live Now - TV", "pp-live-hockey" to "Hockey - TV", "pp-live-football" to "Soccer - TV", "pp-live-upcoming" to "Upcoming - TV")
            .map { (id, name) -> CatalogDescriptor(ContentType.TV, "tv", id, name, extra = search) }
        val addon = Addon(id = "fixture", name = "Fixture", version = "1", description = null, logo = null,
            baseUrl = base, catalogs = catalogs, types = emptyList(), resources = emptyList())
        val installed = mockk<AddonRepository>()
        every { installed.getInstalledAddons() } returns flowOf(listOf(addon))
        val asked = java.util.Collections.synchronizedList(ArrayList<String>())
        val api = mockk<AddonApi>()
        coEvery { api.getCatalog(any()) } answers { asked += firstArg<String>(); Response.success(CatalogResponseDto(emptyList())) }
        assertTrue(SportsAddonSource(mockk(), api, installed).find(oilers).live.isEmpty())
        assertEquals(3, asked.count { "search=" !in it })
        assertEquals(2, asked.count { "search=" in it })
        assertTrue(asked.filter { "search=" in it }.all { "/pp-live-hockey/" in it })
    }
}

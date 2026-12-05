package tv.obsidian.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.obsidian.home.data.CinemaRepo
import tv.obsidian.home.data.SportsRepo
import tv.obsidian.home.data.WeatherRepo

class ParsersTest {
    private fun res(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()

    @Test
    fun espnNfl() {
        val games = SportsRepo.parseScoreboard("nfl", res("nfl.json"))
        assertTrue(games.size >= 10)
        val g = games.first()
        assertTrue(g.home.abbr.isNotBlank() && g.away.abbr.isNotBlank())
        assertTrue(g.state in setOf("pre", "in", "post"))
        assertTrue("start time parsed", g.start > 1_700_000_000_000L)
        assertTrue(g.home.logo!!.startsWith("https://"))
        println(games.take(3).joinToString("\n") { "${it.away.abbr} ${it.away.score} @ ${it.home.abbr} ${it.home.score} ${it.detail}" })
    }

    @Test
    fun espnNba() {
        val games = SportsRepo.parseScoreboard("nba", res("nba.json"))
        assertTrue(games.isNotEmpty())
        assertEquals("Prime Video", games.first().broadcast)
        assertTrue(games.first().home.record!!.contains("-"))
    }

    @Test
    fun weather() {
        val w = WeatherRepo.parse(res("weather.json"), "Chicago, IL", "°F")
        assertEquals(5, w.days.size)
        assertEquals("Today", w.days[0].day)
        assertTrue(w.temp in -60..130)
        println("${w.emoji} ${w.temp}${w.unit} ${w.text} H${w.hi} L${w.lo} ${w.days.joinToString { it.day }}")
    }

    @Test
    fun netflixAccountExport() {
        val csv = "Profile Name,Start Time,Duration,Attributes,Title,Supplemental Video Type,Device Type,Bookmark,Latest Bookmark,Country\n" +
            "Mike,2025-12-03 21:15:00,00:45:12,,\"The Diplomat: Season 3: Episode 1\",,Hisense TV,00:45:12,00:45:12,US (United States)\n" +
            "Mike,2025-12-02 20:00:00,00:00:30,,\"Season 3 Trailer: The Diplomat\",TRAILER,Hisense TV,00:00:30,00:00:30,US (United States)\n" +
            "Mike,2025-11-20 19:00:00,01:58:00,,\"Glass Onion: A Knives Out Mystery\",,Hisense TV,01:58:00,01:58:00,US (United States)\n"
        val items = CinemaRepo.parseNetflixCsv(csv)
        assertEquals(listOf("The Diplomat", "Glass Onion: A Knives Out Mystery"), items.map { it.title })
        assertTrue("dates parsed", items.all { it.lastWatched > 0 })
    }

    @Test
    fun netflixCsv() {
        val csv = "﻿Title,Date\r\n" +
            "\"Stranger Things: Season 4: Chapter One: The Hellfire Club\",\"7/2/22\"\r\n" +
            "\"Stranger Things: Season 4: Chapter Two: Vecna's Curse\",\"7/3/22\"\r\n" +
            "\"Spider-Man: Into the Spider-Verse\",\"1/5/23\"\r\n" +
            "\"Glass Onion: A Knives Out Mystery\",\"12/24/22\"\r\n" +
            "\"Wednesday: Season 1: Wednesday's Child Is Full of Woe\",\"11/30/22\"\r\n" +
            "\"Squid Game: Squid Game: Red Light, Green Light\",\"10/1/21\"\r\n" +
            "\"Avatar: The Last Airbender: Book 1: Water: The Boy in the Iceberg\",\"3/1/24\"\r\n"
        val items = CinemaRepo.parseNetflixCsv(csv)
        val byTitle = items.associateBy { it.title }
        assertEquals(2, byTitle["Stranger Things"]!!.count)
        assertEquals("tv", byTitle["Stranger Things"]!!.type)
        assertTrue("movie with a colon stays whole", "Spider-Man: Into the Spider-Verse" in byTitle)
        assertTrue("Glass Onion: A Knives Out Mystery" in byTitle)
        assertTrue("Wednesday" in byTitle)
        assertTrue("Squid Game" in byTitle)
        assertTrue("Avatar: The Last Airbender" in byTitle)
        assertEquals("most recent first", "Avatar: The Last Airbender", items.first().title)
        println(items.joinToString("\n") { "${it.title} x${it.count} ${it.type}" })
    }

    @Test
    fun serviceMatching() {
        assertTrue(CinemaRepo.sameService("Amazon Prime Video", "Prime Video"))
        assertTrue(CinemaRepo.sameService("Netflix Standard with Ads", "Netflix"))
        assertTrue(CinemaRepo.sameService("Disney Plus", "Disney+"))
        assertTrue(CinemaRepo.sameService("Max", "Max"))
        assertTrue(CinemaRepo.sameService("Paramount Plus", "Paramount+"))
        assertTrue(CinemaRepo.sameService("Apple TV Plus", "Apple TV"))
        assertTrue(CinemaRepo.sameService("Peacock Premium", "Peacock TV"))
        assertFalse(CinemaRepo.sameService("Netflix", "Hulu"))
        assertFalse(CinemaRepo.sameService("Max", "Amazon Music"))
        assertFalse(CinemaRepo.sameService("Apple TV Plus", "Apple Music"))
    }

    @Test
    fun versions() {
        val n = tv.obsidian.home.system.Updater.Companion
        assertTrue(n.isNewer("1.0.1", "1.0.0"))
        assertTrue(n.isNewer("1.10.0", "1.9.3"))
        assertTrue(n.isNewer("2", "1.9.9"))
        assertFalse(n.isNewer("1.0.0", "1.0.0"))
        assertFalse(n.isNewer("0.9", "1.0.0"))
    }
}

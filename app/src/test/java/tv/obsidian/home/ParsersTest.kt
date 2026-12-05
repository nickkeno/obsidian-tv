package tv.obsidian.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.obsidian.home.data.CinemaRepo
import tv.obsidian.home.data.SportsRepo
import tv.obsidian.home.data.WeatherRepo
import tv.obsidian.home.data.LyricsRepo
import tv.obsidian.home.data.Phase
import tv.obsidian.home.data.Quotes
import tv.obsidian.home.data.SportsState
import tv.obsidian.home.data.Spotlights
import tv.obsidian.home.data.Config
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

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
    fun collegeRanksAndBigGames() {
        val games = SportsRepo.parseScoreboard("ncaaf", res("ncaaf.json"))
        val sec = games.first { it.home.abbr == "UGA" || it.away.abbr == "UGA" }
        val uga = if (sec.home.abbr == "UGA") sec.home else sec.away
        val tex = if (sec.home.abbr == "UGA") sec.away else sec.home
        assertEquals(1, uga.rank)
        assertEquals(3, tex.rank)
        assertEquals("#1 UGA", uga.tag)
        assertEquals("SEC Championship", sec.note)
        assertTrue(sec.networks.contains("ABC"))
        // Unranked teams (ESPN's 99) carry no rank.
        val mac = games.first { it.home.abbr == "BUFF" || it.away.abbr == "BUFF" }
        assertEquals(null, mac.home.rank)
        assertEquals(null, mac.away.rank)
        assertEquals(mac.home.abbr, mac.home.tag)

        // Pretend it's the morning: the three ranked title games lead, biggest first.
        val now = games.filter { it.state == "pre" }.minOf { it.start } - 3_600_000L
        val big = tv.obsidian.home.data.BigGames.pick(games, now)
        println(big.joinToString("\n") { "${it.away.tag} vs ${it.home.tag}  ${it.note}  ${tv.obsidian.home.data.BigGames.score(it)}" })
        assertEquals(listOf("UGA", "MIA", "IU"), big.take(3).map { g -> listOf(g.home, g.away).minBy { it.rank ?: 99 }.abbr })
        assertTrue("finished games are not upcoming", big.none { it.state != "pre" })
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

    @Test
    fun espnGolf() {
        val events = SportsRepo.parseGolf(res("golf.json"))
        val e = events.first()
        assertEquals("in", e.state)
        assertTrue(e.leaders.size == 10)
        assertEquals("S. Scheffler", e.leaders[0].short)
        assertEquals("-10", e.leaders[0].score)
        assertTrue(e.end > e.start)
        println("${e.name}: " + e.leaders.take(5).joinToString { "${it.pos} ${it.short} ${it.score}" })
    }

    @Test
    fun espnUfc() {
        val c = SportsRepo.parseUfc(res("ufc.json")).first()
        assertEquals("pre", c.state)
        assertEquals(14, c.fights.size)
        assertEquals("Israel Adesanya", c.main!!.red)
        assertEquals("Roman Kopylov", c.main!!.blue)
        println("${c.name}: ${c.main}")
    }

    @Test
    fun lrcParsing() {
        val l = LyricsRepo.parseLrc("[ar:Someone]\n[00:12.34]First line\n[00:15.5]Second\n[01:02.000][01:30.00]Chorus\n[01:40.00]")
        assertEquals(listOf(12_340L, 15_500L, 62_000L, 90_000L, 100_000L), l.lines.map { it.at })
        assertEquals("Chorus", l.lines[2].text)
        assertEquals(-1, l.indexAt(5_000))
        assertEquals(1, l.indexAt(16_000))
        assertEquals(3, l.indexAt(95_000))
        val body = """[{"duration":250.0,"instrumental":false,"plainLyrics":"a","syncedLyrics":"[00:01.00]wrong length"},
            {"duration":181.0,"instrumental":false,"plainLyrics":"a","syncedLyrics":"[00:02.00]right one"}]"""
        assertEquals("right one", LyricsRepo.pick(body, 180_000)!!.lines[0].text)
        assertEquals("Eye of the Tiger", LyricsRepo.cleanTitle("Eye of the Tiger - 2004 Remaster"))
        assertEquals("Song", LyricsRepo.cleanTitle("Song (feat. Somebody)"))
        assertEquals("Drake", LyricsRepo.mainArtist("Drake, 21 Savage"))
    }

    @Test
    fun spotlightsPickLiveThenSoonThenTonight() {
        val zone = ZoneId.of("America/Chicago")
        val now = ZonedDateTime.of(2026, 12, 5, 17, 0, 0, 0, zone).toInstant().toEpochMilli()
        val base = SportsRepo.parseScoreboard("nba", res("nba.json")).first()
        val purdue = base.copy(id = "p", league = "ncaab", state = "pre", start = now + 2 * 3_600_000L + 30 * 60_000L, home = base.home.copy(abbr = "PUR", name = "Purdue"), away = base.away.copy(abbr = "IU", name = "Indiana"))
        val bears = base.copy(id = "b", league = "nfl", state = "pre", start = now + 20 * 3_600_000L, home = base.home.copy(abbr = "CHI", name = "Bears"))
        val ufc = SportsRepo.parseUfc(res("ufc.json")).first().copy(state = "pre", start = now + 4 * 3_600_000L)
        val s = SportsState(mapOf("ncaab" to listOf(purdue), "nfl" to listOf(bears)), now, ufc = listOf(ufc))
        val c = Config().migrated()
        val spots = Spotlights.compute(s, c.sports.favoriteTeams, c.sports.leagues, c.sports.spotlightOrder, now, zone)
        // Purdue tips in 2.5 hours (soon), the UFC card is at 9 PM (tonight), Bears are tomorrow (left out).
        assertEquals(listOf("game:ncaab:p", "ufc:${ufc.id}"), spots.map { it.key })
        assertEquals(Phase.SOON, spots[0].phase)
        assertEquals(listOf("ncaab:PUR", "purdue"), spots[0].tags)
        assertEquals("Purdue vs Indiana", spots[0].title)
        // Once the card goes live it jumps ahead of a game that's only starting soon.
        val live = Spotlights.compute(s.copy(ufc = listOf(ufc.copy(state = "in"))), c.sports.favoriteTeams, c.sports.leagues, c.sports.spotlightOrder, now, zone)
        assertEquals("ufc:${ufc.id}", live.first().key)
        assertTrue(Spotlights.isTonight(now + 10 * 3_600_000L, now, zone)) // 3 AM still counts as tonight
        assertFalse(Spotlights.isTonight(now + 12 * 3_600_000L, now, zone))
    }

    @Test
    fun quoteChangesDaily() {
        assertEquals(Quotes.forDay(LocalDate.of(2026, 12, 5)), Quotes.forDay(LocalDate.of(2026, 12, 5)))
        assertTrue(Quotes.forDay(LocalDate.of(2026, 12, 5)) != Quotes.forDay(LocalDate.of(2026, 12, 6)))
    }

    @Test
    fun configMigration() {
        val old = Config(version = 1, musicApp = "com.apple.android.music")
        val m = old.migrated()
        assertEquals(3, m.version)
        assertTrue(m.sports.leagues.containsAll(listOf("golf", "ufc", "ncaab")))
        assertTrue(m.sports.favoriteTeams.containsAll(listOf("ncaab:PUR", "ncaaf:PUR", "nfl:CHI", "mlb:CHC")))
        assertEquals("com.spotify.tv.android", m.musicApp)
        assertEquals(m, m.migrated())
    }

    @Test
    fun teamSchedule() {
        val body = javaClass.classLoader!!.getResource("sched_pur.json")!!.readText()
        val now = java.time.Instant.parse("2026-12-05T12:00:00Z").toEpochMilli()
        val c = tv.obsidian.home.data.SportsRepo.parseSchedule("ncaab:PUR", body, now)
        assertEquals("PUR", c.abbr)
        assertEquals("Purdue Boilermakers", c.name)
        assertTrue(c.record!!.isNotBlank())
        assertEquals("ISU", c.next!!.opp)
        assertEquals("ESPN", c.next!!.tv)
        assertTrue(c.last!!.start < now && c.last!!.won != null && c.last!!.us != null)
    }

    @Test
    fun spotifyLinks() {
        assertEquals("playlist" to "37i9dQZF1DXcBWIGoYBM5M", tv.obsidian.home.data.Spotify.parse("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc123"))
        assertEquals("album" to "4aawyAB9vmqN3uQ7FjRGTy", tv.obsidian.home.data.Spotify.parse("https://open.spotify.com/intl-de/album/4aawyAB9vmqN3uQ7FjRGTy"))
        assertEquals("playlist" to "37i9dQZF1DXcBWIGoYBM5M", tv.obsidian.home.data.Spotify.parse("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M"))
        assertEquals(null, tv.obsidian.home.data.Spotify.parse("https://example.com/nope"))
    }
}

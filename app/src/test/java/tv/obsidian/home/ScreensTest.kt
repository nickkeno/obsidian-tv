package tv.obsidian.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import tv.obsidian.home.data.AppInfo
import tv.obsidian.home.data.CinemaState
import tv.obsidian.home.data.DayForecast
import tv.obsidian.home.data.HomeLayout
import tv.obsidian.home.data.Library
import tv.obsidian.home.data.LibraryItem
import tv.obsidian.home.data.LyricsRepo
import tv.obsidian.home.ui.NowPlayingScreen
import tv.obsidian.home.ui.PlayerMode
import tv.obsidian.home.data.NowPlaying
import tv.obsidian.home.data.Place
import tv.obsidian.home.data.SportsRepo
import tv.obsidian.home.data.SportsState
import tv.obsidian.home.data.Title
import tv.obsidian.home.data.Weather
import tv.obsidian.home.ui.Backdrop
import tv.obsidian.home.ui.CleanScreen
import tv.obsidian.home.ui.HomeShell
import tv.obsidian.home.ui.HeroArt
import tv.obsidian.home.ui.ObsidianTheme
import tv.obsidian.home.ui.Tab
import tv.obsidian.home.ui.UiModel
import android.content.ComponentName

class PreviewApp : ObsidianApp() {
    override fun startBackground() {}
}

/** Renders the TV screens at 1920x1080 with sample data, so the layout can be checked without a TV. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi", application = PreviewApp::class)
class ScreensTest {
    @get:Rule
    val compose = createComposeRule()

    private val out = System.getProperty("user.dir") + "/../screenshots"

    private fun banner(name: String, c1: Int, c2: Int): Bitmap {
        val b = Bitmap.createBitmap(320, 180, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        cv.drawRect(0f, 0f, 320f, 180f, Paint().apply { shader = LinearGradient(0f, 0f, 320f, 180f, c1, c2, Shader.TileMode.CLAMP) })
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 40f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }
        cv.drawText(name, 160f, 104f, p)
        return b
    }

    @Before
    fun seed() {
        val apps = listOf(
            Triple("com.netflix.ninja", "Netflix", 0xFFE50914 to 0xFF5A0005),
            Triple("com.amazon.avod", "Prime Video", 0xFF1A98FF to 0xFF0B2A4A),
            Triple("com.amazon.firetv.youtube", "YouTube", 0xFFFF0033 to 0xFF3A0010),
            Triple("com.hulu.plus", "Hulu", 0xFF1CE783 to 0xFF0B3D25),
            Triple("com.disney.disneyplus", "Disney+", 0xFF113CCF to 0xFF061642),
            Triple("com.wbd.stream", "Max", 0xFF002BE7 to 0xFF000A3A),
            Triple("com.apple.android.music", "Apple Music", 0xFFFA2D48 to 0xFF5B0A1A),
            Triple("com.peacocktv.peacockandroid", "Peacock", 0xFF333333 to 0xFF000000),
            Triple("com.espn.gtv", "ESPN", 0xFFCC0000 to 0xFF330000),
            Triple("com.plexapp.android", "Plex", 0xFFE5A00D to 0xFF2B1E02),
        )
        App.apps.setForPreview(
            apps.map { (pkg, label, _) -> AppInfo(pkg, label, ComponentName(pkg, "$pkg.Main"), true, pkg == "com.apple.android.music", false) },
            apps.associate { (pkg, label, c) -> pkg to banner(label, c.first.toInt(), c.second.toInt()) },
        )
        App.config.update {
            it.copy(
                favorites = apps.map { a -> a.first }.take(8),
                favoritesSeeded = true,
                place = Place("Chicago, IL", 41.88, -87.63),
                sports = it.sports.copy(favoriteTeams = listOf("ncaab:PUR", "nfl:CHI", "nba:CHI")),
                cinema = it.cinema.copy(tmdbKey = "preview", services = listOf("Netflix", "Hulu", "Max")),
            )
        }
        App.weather.setForPreview(
            Weather("Chicago, IL", 31, 3, true, 12, 34, 25, "°F",
                listOf(DayForecast("Today", 3, 34, 25), DayForecast("Sat", 71, 30, 22), DayForecast("Sun", 73, 28, 19), DayForecast("Mon", 2, 33, 21), DayForecast("Tue", 0, 39, 27)))
        )
        val res = { n: String -> javaClass.classLoader!!.getResource(n)!!.readText() }
        val nfl = SportsRepo.parseScoreboard("nfl", res("nfl.json"))
        val nba = SportsRepo.parseScoreboard("nba", res("nba.json")).mapIndexed { i, g ->
            if (i == 0) g.copy(state = "in", detail = "3rd 4:12", home = g.home.copy(score = "78"), away = g.away.copy(score = "81")) else g
        }
        App.nowPlaying.setForPreview(null)
        val ufc = SportsRepo.parseUfc(res("ufc.json"))
        val golf = SportsRepo.parseGolf(res("golf.json"))
        val now = System.currentTimeMillis()
        val pur = nba[1].copy(id = "pur", league = "ncaab", state = "pre", start = now + 2 * 3_600_000L + 15 * 60_000L, broadcast = "BTN",
            home = nba[1].home.copy(abbr = "PUR", name = "Purdue"), away = nba[1].away.copy(abbr = "IU", name = "Indiana"))
        // Championship Saturday, moved so the upcoming games start a couple of hours from now.
        val cf = SportsRepo.parseScoreboard("ncaaf", res("ncaaf.json")).let { gs ->
            val first = gs.filter { it.state == "pre" }.minOf { it.start }
            gs.map { if (it.state == "pre") it.copy(start = it.start - first + now + 2 * 3_600_000L) else it }
        }
        App.sports.setForPreview(SportsState(mapOf("nfl" to nfl, "nba" to nba, "ncaab" to listOf(pur), "ncaaf" to cf), now, golf, ufc.map { it.copy(start = now + 6 * 3_600_000L) }))
        App.wallpapers.setForPreview(App.wallpapers.previewBuiltIn("purdue_bb_1.jpg"))
        App.sports.setTeamsForPreview(listOf(
            SportsRepo.parseSchedule("ncaab:PUR", res("sched_pur.json")),
            SportsRepo.parseSchedule("nfl:CHI", res("sched_chi.json")),
        ))
        App.config.update { it.copy(
            playlists = listOf("Workout", "Sunday Morning", "Old School Hip Hop", "Road Trip", "Chill Vibes").mapIndexed { i, n -> tv.obsidian.home.data.Playlist("playlist", "id$i", n) },
            recentSearches = listOf("Zach Bryan", "Drake", "Kendrick Lamar"),
        ) }
        App.lyrics.seed("Norworth & Von Tilzer", "Take Me Out to the Ball Game", LyricsRepo.parseLrc(
            "[01:02.00]Take me out to the ball game,\n[01:06.00]Take me out with the crowd;\n[01:10.00]Buy me some peanuts and Cracker Jack,\n[01:16.00]I don't care if I never get back.\n[01:20.00]Let me root, root, root for the home team,\n[01:25.00]If they don't win, it's a shame."
        ))
        val titles = listOf("Severance" to "tv", "The Bear" to "tv", "Dune: Part Two" to "movie", "Shōgun" to "tv", "Fallout" to "tv", "Oppenheimer" to "movie", "Arcane" to "tv", "Andor" to "tv")
        App.cinema.setForPreview(CinemaState(
            recs = titles.mapIndexed { i, (t, ty) -> Title(i + 1, ty, t, "202${i % 5}", overview = "A sample overview for $t.", rating = 8.0 + i * 0.1, because = "Stranger Things", services = listOf(listOf("Netflix", "Hulu", "Max")[i % 3])) },
        ))
        App.library.replace(Library(listOf(
            LibraryItem("tmdb:tv:1", "Stranger Things", "tv", 1, year = "2016", source = "netflix", count = 34, overview = "When a young boy vanishes, a small town uncovers a mystery involving secret experiments, terrifying supernatural forces and one strange little girl."),
            LibraryItem("tmdb:tv:2", "Wednesday", "tv", 2, source = "netflix", count = 8),
            LibraryItem("tmdb:movie:3", "Glass Onion", "movie", 3, source = "netflix"),
        )))
    }

    private fun shot(name: String, spinning: Boolean = false, content: @Composable () -> Unit) {
        // The record spins forever, so drive the clock by hand or Compose never looks idle.
        if (spinning) compose.mainClock.autoAdvance = false
        compose.setContent { ObsidianTheme { Box(Modifier.fillMaxSize()) { content() } } }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("$out/$name.png")
    }

    @Composable
    private fun homeAt(tab: Tab, focus: String? = "com.netflix.ninja") {
        val scope = rememberCoroutineScope()
        val ui = androidx.compose.runtime.remember { UiModel(scope).apply { clean = false; this.tab = tab; focus?.let { focusApp(it) } } }
        Backdrop(tint = null, extraDim = 0.25f)
        if (ui.tab == Tab.HOME) HeroArt(ui.heroArt)
        HomeShell(ui)
    }

    @Test
    fun clean() = shot("1_clean") {
        Backdrop(tint = null)
        CleanScreen()
    }

    @Test
    fun homeDock() = shot("2_home_dock") { homeAt(Tab.HOME) }

    @Test
    fun homeGrid() {
        App.config.update { it.copy(layout = HomeLayout.GRID) }
        shot("3_home_grid") { homeAt(Tab.HOME) }
    }

    @Test
    fun homeSidebar() {
        App.config.update { it.copy(layout = HomeLayout.SIDEBAR) }
        shot("4_home_sidebar") { homeAt(Tab.HOME) }
    }

    @Test
    fun cinema() = shot("5_cinema") { homeAt(Tab.CINEMA, null) }

    @Test
    fun sports() = shot("6_sports") { homeAt(Tab.SPORTS, null) }

    @Test
    fun music() = shot("7_music") { homeAt(Tab.MUSIC, "com.apple.android.music") }

    @Test
    fun settings() = shot("8_settings") { homeAt(Tab.SETTINGS, null) }

    private fun playing() = App.nowPlaying.setForPreview(NowPlaying(
        "com.spotify.tv.android", "Take Me Out to the Ball Game", "Norworth & Von Tilzer", "Game Day",
        banner("GAME DAY", 0xFFCFB991.toInt(), 0xFF3A2C14.toInt()), true, position = 72_500, duration = 178_000,
    ))

    @Test
    fun vinyl() { playing(); shot("9_vinyl", spinning = true) { NowPlayingScreen(PlayerMode.VINYL) } }

    @Test
    fun lyrics() { playing(); shot("10_lyrics") { NowPlayingScreen(PlayerMode.LYRICS) } }

    @Test
    fun musicPlaying() {
        playing()
        App.nowPlaying.history.replace(tv.obsidian.home.data.TrackHistory(listOf(
            "Something in the Orange" to "Zach Bryan", "Not Like Us" to "Kendrick Lamar", "Eye of the Tiger" to "Survivor", "Thunderstruck" to "AC/DC",
        ).mapIndexed { i, (t, a) -> tv.obsidian.home.data.Track(t, a, System.currentTimeMillis() - (i + 1) * 47 * 60_000L) }))
        shot("12_music_playing", spinning = true) { homeAt(Tab.MUSIC, null) }
    }

    @Test
    fun picksAreUnique() {
        val everywhere = Title(99, "movie", "Big Hit", services = listOf("Netflix", "Hulu", "Max", "Disney Plus", "Amazon Prime Video", "Peacock"))
        val recs = listOf(everywhere) + App.cinema.state.value.recs
        val picks = tv.obsidian.home.ui.picksPerApp(listOf("com.netflix.ninja", "com.amazon.avod", "com.hulu.plus", "com.disney.disneyplus", "com.wbd.stream", "com.peacocktv.peacockandroid"), recs, emptyList())
        val keys = picks.values.map { it.first.key }
        org.junit.Assert.assertEquals(keys.size, keys.toSet().size)
        org.junit.Assert.assertTrue(picks.size >= 4)
    }

    @Test
    fun cleanWhilePlaying() { playing(); shot("11_clean_music", spinning = true) { Backdrop(tint = null); CleanScreen() } }
}

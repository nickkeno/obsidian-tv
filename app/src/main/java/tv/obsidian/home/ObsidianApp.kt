package tv.obsidian.home

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import tv.obsidian.home.data.AppsRepo
import tv.obsidian.home.data.CinemaRepo
import tv.obsidian.home.data.Config
import tv.obsidian.home.data.JsonStore
import tv.obsidian.home.data.Library
import tv.obsidian.home.data.LyricsRepo
import tv.obsidian.home.data.NowPlayingRepo
import tv.obsidian.home.data.SportsRepo
import tv.obsidian.home.data.WallpaperRepo
import tv.obsidian.home.data.WeatherRepo
import tv.obsidian.home.system.AdbManager
import tv.obsidian.home.system.EventLog
import tv.obsidian.home.system.SystemTools
import tv.obsidian.home.system.Updater
import tv.obsidian.home.web.CompanionServer
import java.io.File

/** Holds every long-lived piece of the launcher. Reached through [App]. */
open class ObsidianApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var config: JsonStore<Config>
    lateinit var library: JsonStore<Library>
    lateinit var apps: AppsRepo
    lateinit var weather: WeatherRepo
    lateinit var sports: SportsRepo
    lateinit var cinema: CinemaRepo
    lateinit var nowPlaying: NowPlayingRepo
    val lyrics = LyricsRepo()
    lateinit var wallpapers: WallpaperRepo
    lateinit var adb: AdbManager
    lateinit var system: SystemTools
    lateinit var server: CompanionServer
    lateinit var updater: Updater

    override fun onCreate() {
        super.onCreate()
        App.instance = this
        config = JsonStore(File(filesDir, "config.json"), Config.serializer()) { Config() }
        config.update { it.migrated() }
        library = JsonStore(File(filesDir, "library.json"), Library.serializer()) { Library() }
        apps = AppsRepo(this)
        weather = WeatherRepo(this)
        sports = SportsRepo(this)
        cinema = CinemaRepo(this)
        nowPlaying = NowPlayingRepo(this)
        wallpapers = WallpaperRepo(this)
        adb = AdbManager(this)
        system = SystemTools(this)
        server = CompanionServer(this)
        updater = Updater(this)

        EventLog.add("Obsidian started")
        startBackground()
    }

    /** Network, polling and the phone server. Screenshot tests skip this. */
    protected open fun startBackground() {
        scope.launch { runCatching { server.startServer() }.onFailure { EventLog.add("Phone server failed: ${it.message}") } }
        weather.start()
        sports.start()
        cinema.start()
        wallpapers.start()
        nowPlaying.refresh()
        scope.launch { system.selfHeal() }
        updater.startAutoCheck()
    }
}

object App {
    lateinit var instance: ObsidianApp
    val config get() = instance.config
    val library get() = instance.library
    val apps get() = instance.apps
    val weather get() = instance.weather
    val sports get() = instance.sports
    val cinema get() = instance.cinema
    val nowPlaying get() = instance.nowPlaying
    val lyrics get() = instance.lyrics
    val wallpapers get() = instance.wallpapers
    val adb get() = instance.adb
    val system get() = instance.system
    val server get() = instance.server
    val updater get() = instance.updater
    val scope get() = instance.scope
}

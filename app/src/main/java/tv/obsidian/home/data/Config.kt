package tv.obsidian.home.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    prettyPrint = true
    coerceInputValues = true
}

@Serializable
enum class HomeLayout { DOCK, GRID, SIDEBAR }

@Serializable
enum class TileShape { ROUNDED, SQUARE, PILL }

@Serializable
data class Folder(val id: String, val name: String, val apps: List<String> = emptyList())

@Serializable
data class CleanConfig(
    val enabled: Boolean = true,
    /** Seconds without a button press before the home page fades back to clean mode. 0 = never. */
    val idleSeconds: Int = 45,
    val showWeather: Boolean = true,
    val showScores: Boolean = true,
    val showNowPlaying: Boolean = true,
    val startInClean: Boolean = true,
    val keepAwake: Boolean = false,
    /** A different quote every day, top center. */
    val showQuote: Boolean = true,
    /** When music is playing in the background, clean mode becomes a spinning record. */
    val vinylWhenPlaying: Boolean = true,
)

@Serializable
data class WallpaperConfig(
    val rotateMinutes: Int = 10,
    /** 0 = full brightness, 1 = black. */
    val dim: Float = 0.35f,
    val blackAndWhite: Boolean = true,
    /** Pick photos for whatever is live or about to start (Purdue tonight, UFC card...). */
    val gameDay: Boolean = true,
    /** Use the sports photos that come with the app, not only your uploads. */
    val builtIn: Boolean = true,
)

@Serializable
data class Place(val name: String, val lat: Double, val lon: Double)

@Serializable
data class SportsConfig(
    val leagues: List<String> = listOf("nfl", "nba", "mlb", "nhl", "ncaaf"),
    /** "league:ABBR", e.g. "nfl:CHI". */
    val favoriteTeams: List<String> = emptyList(),
    /** Who wins when two things are live (or starting) at once. Tags like "ncaab:PUR", "ufc", "golf". */
    val spotlightOrder: List<String> = listOf("ncaab:PUR", "ncaaf:PUR", "ufc", "nfl:CHI", "mlb:CHC", "golf"),
)

@Serializable
data class CinemaConfig(
    val tmdbKey: String = "",
    val region: String = "US",
    /** Streaming services you pay for, by name ("Netflix", "Hulu"...). Empty = show everything. */
    val services: List<String> = emptyList(),
    val notInterested: List<Int> = emptyList(),
)

@Serializable
data class Config(
    val version: Int = 1,
    val homeName: String = "Obsidian",
    val layout: HomeLayout = HomeLayout.DOCK,
    val tileScale: Float = 1f,
    val tileShape: TileShape = TileShape.ROUNDED,
    /** Package names, or "folder:<id>" for folders, in dock order. */
    val favorites: List<String> = emptyList(),
    val favoritesSeeded: Boolean = false,
    val folders: List<Folder> = emptyList(),
    val hidden: List<String> = emptyList(),
    val renamed: Map<String, String> = emptyMap(),
    val clean: CleanConfig = CleanConfig(),
    val wallpaper: WallpaperConfig = WallpaperConfig(),
    val place: Place? = null,
    val fahrenheit: Boolean = true,
    val use24h: Boolean = false,
    val sports: SportsConfig = SportsConfig(),
    val cinema: CinemaConfig = CinemaConfig(),
    val musicApp: String = "com.spotify.tv.android",
    /** Spotify playlists pinned on the Music tab, newest first. */
    val playlists: List<Playlist> = emptyList(),
    val recentSearches: List<String> = emptyList(),
    val homeHijack: Boolean = true,
    val amazonLaunchers: List<String> = listOf("com.amazon.tv.launcher"),
    val replaceScreensaver: Boolean = true,
) {
    /** Brings an older saved config up to date. */
    fun migrated(): Config {
        var c = this
        if (c.version < 2) {
            // 1.0.4: golf, UFC and college hoops; Purdue, Bears and Cubs as followed teams; Spotify for music.
            val leagues = (c.sports.leagues + listOf("ncaab", "golf", "ufc")).distinct()
            val favs = (c.sports.favoriteTeams + listOf("ncaab:PUR", "ncaaf:PUR", "nfl:CHI", "mlb:CHC")).distinct()
            c = c.copy(
                version = 2,
                sports = c.sports.copy(leagues = leagues, favoriteTeams = favs),
                musicApp = if (c.musicApp == "com.apple.android.music") "com.spotify.tv.android" else c.musicApp,
            )
        }
        if (c.version < 3) {
            // 1.0.6: the new big-preview home page is the dock layout, so land everyone on it once.
            c = c.copy(version = 3, layout = HomeLayout.DOCK)
        }
        return c
    }
}

@Serializable
data class LibraryItem(
    /** "tmdb:movie:123", "tmdb:tv:456" or "title:<lowercase title>" when not matched yet. */
    val key: String,
    val title: String,
    val type: String = "unknown",
    val tmdbId: Int? = null,
    val poster: String? = null,
    val year: String? = null,
    val source: String = "manual",
    val lastWatched: Long = System.currentTimeMillis(),
    val count: Int = 1,
    val lookedUp: Boolean = false,
    /** Filled in for recently watched titles so the home page can show their art and where they stream. */
    val backdrop: String? = null,
    val overview: String = "",
    val services: List<String> = emptyList(),
    val detailed: Boolean = false,
) {
    fun toTitle() = tmdbId?.let { Title(it, type, title, year, poster, backdrop, overview, services = services) }
}

@Serializable
data class Library(val items: List<LibraryItem> = emptyList())

/** A JSON file on disk mirrored by a StateFlow. Every update is saved right away. */
class JsonStore<T>(
    private val file: File,
    private val serializer: KSerializer<T>,
    private val default: () -> T,
) {
    private val _state = MutableStateFlow(load())
    val state: StateFlow<T> = _state
    val value: T get() = _state.value

    private fun load(): T = try {
        if (file.exists()) json.decodeFromString(serializer, file.readText()) else default()
    } catch (e: Exception) {
        file.copyTo(File(file.parentFile, file.name + ".broken"), overwrite = true)
        default()
    }

    @Synchronized
    fun update(change: (T) -> T): T {
        val next = change(_state.value)
        if (next != _state.value) {
            _state.value = next
            save(next)
        }
        return next
    }

    @Synchronized
    fun replace(next: T) = update { next }

    fun encode(): String = json.encodeToString(serializer, _state.value)
    fun decode(text: String): T = json.decodeFromString(serializer, text)

    private fun save(v: T) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(serializer, v))
        tmp.renameTo(file)
    }
}

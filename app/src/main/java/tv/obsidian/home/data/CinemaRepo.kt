package tv.obsidian.home.data

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import org.json.JSONObject
import tv.obsidian.home.App
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Serializable
data class Title(
    val tmdbId: Int,
    val type: String,
    val title: String,
    val year: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val overview: String = "",
    val rating: Double = 0.0,
    val because: String? = null,
    /** Streaming services carrying it in your region (subscription tier). */
    val services: List<String> = emptyList(),
    /** TMDB genre ids. */
    val genres: List<Int> = emptyList(),
) {
    val posterUrl get() = poster?.let { "https://image.tmdb.org/t/p/w342$it" }
    val backdropLarge get() = backdrop?.let { "https://image.tmdb.org/t/p/w1280$it" }
    val backdropUrl get() = backdrop?.let { "https://image.tmdb.org/t/p/w780$it" }
    val key get() = "tmdb:$type:$tmdbId"
}

@Serializable
data class CinemaCache(
    val recs: List<Title> = emptyList(),
    val trending: List<Title> = emptyList(),
    val builtFrom: Int = 0,
    val updated: Long = 0,
)

data class RecentApp(val pkg: String, val lastUsed: Long, val minutes: Long)

data class CinemaState(
    val recs: List<Title> = emptyList(),
    val trending: List<Title> = emptyList(),
    val recent: List<RecentApp> = emptyList(),
    val busy: Boolean = false,
    val message: String? = null,
)

/** The genre chips in Cinema and the TMDB genre ids (movie and TV) behind each. */
val GENRES: List<Pair<String, Set<Int>>> = listOf(
    "Action" to setOf(28, 12, 10759),
    "Comedy" to setOf(35),
    "Drama" to setOf(18),
    "Crime" to setOf(80),
    "Thriller" to setOf(53, 9648),
    "Sci-Fi" to setOf(878, 14, 10765),
    "Horror" to setOf(27),
    "Animation" to setOf(16),
    "Documentary" to setOf(99),
    "Family" to setOf(10751, 10762),
)

class CinemaRepo(private val ctx: Context) {
    private val cacheFile = File(ctx.filesDir, "cinema_cache.json")
    private val _state = MutableStateFlow(CinemaState())
    val state: StateFlow<CinemaState> = _state
    private val lock = Mutex()

    private val key get() = App.config.value.cinema.tmdbKey.trim()
    val hasKey get() = key.isNotEmpty()

    fun setForPreview(s: CinemaState) { _state.value = s }

    fun start() {
        val cache = runCatching { json.decodeFromString(CinemaCache.serializer(), cacheFile.readText()) }.getOrNull()
        if (cache != null) _state.value = _state.value.copy(recs = cache.recs, trending = cache.trending)
        refreshRecent()
        App.scope.launch { runCatching { enrichRecent() } }
        App.scope.launch {
            // Rebuild when the key, services or library change (debounced so a big import only triggers once).
            App.library.state.map { lib -> lib.items.filter { it.tmdbId != null }.map { it.key }.hashCode() + App.config.value.cinema.hashCode() }
                .distinctUntilChanged()
                .debounce(4_000)
                .collect { if (hasKey) { enrichRecent(); rebuild(force = false) } }
        }
        App.scope.launch {
            App.config.state.map { it.cinema }.distinctUntilChanged().collect { if (hasKey) { lookupLibrary(); enrichRecent(); rebuild(force = true) } }
        }
        App.scope.launch {
            while (true) {
                delay(6 * 3600_000L)
                if (hasKey) rebuild(force = true)
            }
        }
    }

    // ---------------------------------------------------------------- usage ("Jump back in")

    fun hasUsageAccess(): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun refreshRecent() {
        if (!hasUsageAccess()) return
        val usm = ctx.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val end = System.currentTimeMillis()
        val stats = try {
            usm.queryAndAggregateUsageStats(end - 7 * 24 * 3600_000L, end)
        } catch (e: Exception) {
            return
        }
        val launchable = App.apps.apps.value.associateBy { it.pkg }
        val skip = App.config.value.amazonLaunchers.toSet() + ctx.packageName
        val recent = stats.values.filter { it.packageName in launchable && it.packageName !in skip && it.totalTimeInForeground > 60_000 }
            .sortedByDescending { it.lastTimeUsed }
            .take(12)
            .map { RecentApp(it.packageName, it.lastTimeUsed, it.totalTimeInForeground / 60_000) }
        _state.value = _state.value.copy(recent = recent)
    }

    // ---------------------------------------------------------------- TMDB

    private suspend fun tmdb(path: String, params: String = ""): JSONObject {
        val k = key
        require(k.isNotEmpty()) { "No TMDB key" }
        val bearer = k.startsWith("eyJ")
        val sep = if (path.contains('?')) "&" else "?"
        val url = "https://api.themoviedb.org/3/$path$sep" + "language=en-US" + params + if (bearer) "" else "&api_key=${Http.enc(k)}"
        return JSONObject(Http.get(url, if (bearer) mapOf("Authorization" to "Bearer $k") else emptyMap()))
    }

    private fun parseTitle(o: JSONObject, fallbackType: String? = null, because: String? = null): Title? {
        val type = o.optString("media_type").ifBlank { fallbackType ?: return null }
        if (type != "movie" && type != "tv") return null
        val name = o.optString(if (type == "movie") "title" else "name").ifBlank { return null }
        val date = o.optString(if (type == "movie") "release_date" else "first_air_date")
        return Title(
            tmdbId = o.getInt("id"),
            type = type,
            title = name,
            year = date.take(4).ifBlank { null },
            poster = o.optString("poster_path").takeIf { it.isNotBlank() && it != "null" },
            backdrop = o.optString("backdrop_path").takeIf { it.isNotBlank() && it != "null" },
            overview = o.optString("overview"),
            rating = o.optDouble("vote_average", 0.0),
            because = because,
            genres = o.optJSONArray("genre_ids")?.let { a -> (0 until a.length()).map { a.optInt(it) } } ?: emptyList(),
        )
    }

    suspend fun search(query: String): List<Title> {
        val arr = tmdb("search/multi", "&include_adult=false&page=1&query=${Http.enc(query)}").optJSONArray("results") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { parseTitle(arr.getJSONObject(it)) }.take(12)
    }

    private suspend fun providers(t: Title): List<String> = try {
        val region = App.config.value.cinema.region.ifBlank { "US" }
        val r = tmdb("${t.type}/${t.tmdbId}/watch/providers").optJSONObject("results")?.optJSONObject(region)
        val names = mutableListOf<String>()
        for (tier in listOf("flatrate", "free", "ads")) {
            val arr = r?.optJSONArray(tier) ?: continue
            for (i in 0 until arr.length()) names += arr.getJSONObject(i).optString("provider_name")
        }
        names.distinct()
    } catch (e: Exception) {
        emptyList()
    }

    /** New picks: samples different titles from your library and mixes up the order. */
    fun refresh() = App.scope.launch { rebuild(force = true, shuffle = true) }

    suspend fun rebuild(force: Boolean, shuffle: Boolean = false) = lock.withLock {
        if (!hasKey) return@withLock
        val lib = App.library.value.items.filter { it.tmdbId != null }.sortedByDescending { it.lastWatched }
        val fingerprint = lib.map { it.key }.hashCode() + App.config.value.cinema.hashCode() + 2 // +2: cache format with genres
        val old = runCatching { json.decodeFromString(CinemaCache.serializer(), cacheFile.readText()) }.getOrNull()
        if (!force && old != null && old.builtFrom == fingerprint && System.currentTimeMillis() - old.updated < 6 * 3600_000L) return@withLock
        _state.value = _state.value.copy(busy = true, message = null)
        try {
            val owned = lib.mapNotNull { it.tmdbId }.toSet()
            val notInterested = App.config.value.cinema.notInterested.toSet()
            val score = HashMap<String, Double>()
            val byKey = HashMap<String, Title>()
            val seeds = if (shuffle) (lib.take(6) + lib.drop(6).take(30).shuffled().take(4)).shuffled() else lib.take(10)
            val page = if (shuffle) (1..2).random() else 1
            seeds.forEachIndexed { rank, item ->
                val type = item.type.takeIf { it == "movie" || it == "tv" } ?: return@forEachIndexed
                val arr = runCatching { tmdb("$type/${item.tmdbId}/recommendations", "&page=$page").optJSONArray("results") }.getOrNull() ?: return@forEachIndexed
                for (i in 0 until arr.length()) {
                    val t = parseTitle(arr.getJSONObject(i), type, because = item.title) ?: continue
                    if (t.tmdbId in owned || t.tmdbId in notInterested) continue
                    val weight = (10 - rank) * (1.0 - i * 0.03) + t.rating / 4 + if (shuffle) Math.random() * 4 else 0.0
                    score[t.key] = (score[t.key] ?: 0.0) + weight
                    byKey.putIfAbsent(t.key, t)
                }
            }
            val top = score.entries.sortedByDescending { it.value }.take(48).mapNotNull { byKey[it.key] }
            val mine = App.config.value.cinema.services
            val withProviders = top.map { it.copy(services = providers(it)) }
            val recs = if (mine.isEmpty()) withProviders else {
                val onMine = withProviders.filter { t -> t.services.any { s -> mine.any { sameService(it, s) } } }
                onMine + withProviders.filter { it !in onMine }.take(6)
            }
            val trendArr = tmdb("trending/all/week").optJSONArray("results")
            val trending = trendArr?.let { a -> (0 until a.length()).mapNotNull { parseTitle(a.getJSONObject(it)) } }
                ?.filter { it.tmdbId !in owned }?.take(20)?.map { it.copy(services = providers(it)) } ?: emptyList()
            val cache = CinemaCache(recs.take(42), trending, fingerprint, System.currentTimeMillis())
            cacheFile.writeText(json.encodeToString(CinemaCache.serializer(), cache))
            _state.value = _state.value.copy(recs = cache.recs, trending = cache.trending, busy = false)
        } catch (e: Exception) {
            _state.value = _state.value.copy(busy = false, message = if (e is HttpException && e.code == 401) "TMDB rejected the key. Check it on your phone." else "Couldn't reach TMDB: ${e.message}")
        }
    }

    // ---------------------------------------------------------------- library

    fun addToLibrary(t: Title, source: String = "manual") {
        App.library.update { lib ->
            val existing = lib.items.firstOrNull { it.key == t.key || (it.tmdbId == null && it.title.equals(t.title, true)) }
            val item = LibraryItem(
                key = t.key, title = t.title, type = t.type, tmdbId = t.tmdbId, poster = t.poster, year = t.year,
                backdrop = t.backdrop ?: existing?.backdrop, overview = t.overview.ifBlank { existing?.overview.orEmpty() }, services = t.services.ifEmpty { existing?.services.orEmpty() },
                source = existing?.source ?: source, lastWatched = System.currentTimeMillis(), count = (existing?.count ?: 0) + 1, lookedUp = true,
            )
            lib.copy(items = listOf(item) + lib.items.filter { it !== existing })
        }
    }

    fun removeFromLibrary(key: String) = App.library.update { lib -> lib.copy(items = lib.items.filter { it.key != key }) }

    fun notInterested(t: Title) {
        App.config.update { it.copy(cinema = it.cinema.copy(notInterested = (it.cinema.notInterested + t.tmdbId).takeLast(300))) }
        _state.value = _state.value.copy(recs = _state.value.recs.filter { it.tmdbId != t.tmdbId })
    }

    /** Imports Netflix's "Download all viewing activity" CSV. Returns how many shows/movies were added or updated. */
    fun importNetflix(csv: String): Int {
        val parsed = parseNetflixCsv(csv)
        if (parsed.isEmpty()) return 0
        App.library.update { lib ->
            val items = lib.items.toMutableList()
            for (p in parsed) {
                val idx = items.indexOfFirst { it.title.equals(p.title, true) }
                if (idx >= 0) {
                    val e = items[idx]
                    items[idx] = e.copy(count = maxOf(e.count, p.count), lastWatched = maxOf(e.lastWatched, p.lastWatched))
                } else items += p
            }
            lib.copy(items = items.sortedByDescending { it.lastWatched })
        }
        App.scope.launch { lookupLibrary() }
        return parsed.size
    }

    /** Matches imported titles to TMDB so they get posters and can drive recommendations. */
    suspend fun lookupLibrary() {
        if (!hasKey) return
        val todo = App.library.value.items.filter { !it.lookedUp }.sortedByDescending { it.lastWatched }.take(80)
        for (item in todo) {
            val match = runCatching { search(item.title) }.getOrNull()?.let { results ->
                results.firstOrNull { it.type == item.type && it.title.equals(item.title, true) }
                    ?: results.firstOrNull { it.title.equals(item.title, true) }
                    ?: results.firstOrNull { item.type == "unknown" || it.type == item.type }
            }
            App.library.update { lib ->
                lib.copy(items = lib.items.map {
                    if (it.key != item.key) it
                    else if (match == null) it.copy(lookedUp = true)
                    else it.copy(key = match.key, tmdbId = match.tmdbId, type = match.type, poster = match.poster, year = match.year, lookedUp = true)
                }.distinctBy { it.key })
            }
            delay(120)
        }
        enrichRecent()
    }

    /** Art, overview and where-it-streams for the most recently watched titles (the home page's Continue watching row). */
    suspend fun enrichRecent(count: Int = 15) {
        if (!hasKey) return
        val todo = App.library.value.items.filter { it.tmdbId != null && (it.type == "movie" || it.type == "tv") }
            .sortedByDescending { it.lastWatched }.take(count).filter { !it.detailed }
        for (item in todo) {
            val o = runCatching { tmdb("${item.type}/${item.tmdbId}") }.getOrNull() ?: continue
            val t = item.toTitle() ?: continue
            val services = providers(t)
            App.library.update { lib ->
                lib.copy(items = lib.items.map {
                    if (it.key != item.key) it
                    else it.copy(
                        backdrop = o.optString("backdrop_path").takeIf { b -> b.isNotBlank() && b != "null" } ?: it.backdrop,
                        poster = it.poster ?: o.optString("poster_path").takeIf { b -> b.isNotBlank() && b != "null" },
                        overview = o.optString("overview").ifBlank { it.overview },
                        services = services,
                        detailed = true,
                    )
                })
            }
            delay(120)
        }
    }

    // ---------------------------------------------------------------- opening a title

    /** Installed apps that carry this title, best guess by name. */
    fun appsFor(t: Title): List<String> {
        val installed = App.apps.apps.value
        return t.services.flatMap { service -> installed.filter { sameService(service, it.label) }.map { it.pkg } }.distinct()
    }

    companion object {
        private val ALIASES = mapOf(
            "amazonprimevideo" to "primevideo", "amazonprimevideowithads" to "primevideo", "primevideo" to "primevideo",
            "netflixstandardwithads" to "netflix", "netflixbasicwithads" to "netflix",
            "disneyplus" to "disney", "hbomax" to "max", "max" to "max", "maxamazonchannel" to "max",
            "paramountplus" to "paramount", "paramountpluspremium" to "paramount", "paramountplusessential" to "paramount",
            "peacockpremium" to "peacock", "peacockpremiumplus" to "peacock",
            "appletvplus" to "appletv", "appletv" to "appletv", "amcplus" to "amc", "espnplus" to "espn",
            "fubotv" to "fubo", "slingtv" to "sling", "tubitv" to "tubi", "plutotv" to "pluto", "youtubetv" to "youtubetv",
            "huluwithlivetv" to "hulu", "crunchyroll" to "crunchyroll", "starz" to "starz", "mgmplus" to "mgm",
        )

        private fun norm(s: String) = s.lowercase().replace("+", "plus").filter { it.isLetterOrDigit() }

        fun serviceKey(name: String): String {
            val n = norm(name)
            return ALIASES[n] ?: n.removeSuffix("withads").removeSuffix("standard").removeSuffix("premium")
        }

        /** True when two service/app names mean the same thing ("Amazon Prime Video" vs "Prime Video"). */
        fun sameService(a: String, b: String): Boolean {
            val x = serviceKey(a)
            val y = serviceKey(b)
            if (x.length < 3 || y.length < 3) return x == y
            return x == y || x.startsWith(y) || y.startsWith(x) || (y.length >= 4 && x.contains(y)) || (x.length >= 4 && y.contains(x))
        }

        private val EPISODE_MARKER = Regex("^(Season|Series|Part|Volume|Vol\\.|Chapter|Book|Limited Series|Miniseries|Collection|Episode)\\b", RegexOption.IGNORE_CASE)

        fun showName(title: String): Pair<String, Boolean> {
            val parts = title.split(": ")
            val marker = parts.indexOfFirst { EPISODE_MARKER.containsMatchIn(it) }
            return when {
                marker > 0 -> parts.take(marker).joinToString(": ") to true
                parts.size >= 3 -> parts[0] to true
                else -> title to false
            }
        }

        fun parseNetflixCsv(csv: String): List<LibraryItem> {
            val rows = csvRows(csv)
            if (rows.isEmpty()) return emptyList()
            // Two formats: NetflixViewingHistory.csv (Title, Date) from the Viewing activity page, and
            // ViewingActivity.csv from the full account-data download (Profile Name, Start Time, ..., Title,
            // Supplemental Video Type, ...), which also lists trailers and previews.
            val header = rows.first().map { it.trim().lowercase() }
            val ti = header.indexOf("title").takeIf { it >= 0 } ?: 0
            val di = header.indexOf("date").takeIf { it >= 0 } ?: header.indexOf("start time").takeIf { it >= 0 } ?: 1
            val si = header.indexOf("supplemental video type")
            val groups = LinkedHashMap<String, LibraryItem>()
            for (row in rows.drop(1)) {
                val raw = row.getOrNull(ti)?.trim().orEmpty()
                if (raw.isEmpty()) continue
                if (si >= 0 && row.getOrNull(si)?.isNotBlank() == true) continue
                val (name, episodic) = showName(raw)
                val time = parseDate(row.getOrNull(di)?.trim().orEmpty())
                val k = name.lowercase()
                val prev = groups[k]
                groups[k] = if (prev == null) LibraryItem(
                    key = "title:$k", title = name, type = if (episodic) "tv" else "unknown", source = "netflix", lastWatched = time, count = 1,
                ) else prev.copy(count = prev.count + 1, lastWatched = maxOf(prev.lastWatched, time), type = if (episodic) "tv" else prev.type)
            }
            return groups.values.sortedByDescending { it.lastWatched }
        }

        private fun parseDate(raw: String): Long {
            val zone = ZoneId.systemDefault()
            // "2025-12-03 21:15:00" -> the date part is enough.
            val s = if (raw.length > 10 && raw[4] == '-' && raw[7] == '-') raw.take(10) else raw
            for (p in listOf("M/d/yy", "M/d/yyyy", "yyyy-MM-dd", "d/M/yy", "dd.MM.yy")) {
                try {
                    return LocalDate.parse(s, DateTimeFormatter.ofPattern(p)).atStartOfDay(zone).toInstant().toEpochMilli()
                } catch (_: Exception) {
                }
            }
            return 0L
        }

        fun csvRows(text: String): List<List<String>> {
            val rows = mutableListOf<List<String>>()
            var row = mutableListOf<String>()
            val cell = StringBuilder()
            var quoted = false
            var i = 0
            val t = text.removePrefix("﻿")
            while (i < t.length) {
                val c = t[i]
                when {
                    quoted && c == '"' && i + 1 < t.length && t[i + 1] == '"' -> { cell.append('"'); i++ }
                    c == '"' -> quoted = !quoted
                    !quoted && c == ',' -> { row += cell.toString(); cell.clear() }
                    !quoted && (c == '\n' || c == '\r') -> {
                        if (c == '\r' && i + 1 < t.length && t[i + 1] == '\n') i++
                        row += cell.toString(); cell.clear()
                        if (row.any { it.isNotEmpty() }) rows += row
                        row = mutableListOf()
                    }
                    else -> cell.append(c)
                }
                i++
            }
            if (cell.isNotEmpty() || row.isNotEmpty()) {
                row += cell.toString()
                if (row.any { it.isNotEmpty() }) rows += row
            }
            return rows
        }
    }
}

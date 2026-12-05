package tv.obsidian.home.web

import android.content.Context
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.json.JSONArray
import tv.obsidian.home.data.Spotify
import org.json.JSONObject
import tv.obsidian.home.App
import tv.obsidian.home.BuildConfig
import tv.obsidian.home.data.LEAGUES
import tv.obsidian.home.data.LeagueKind
import tv.obsidian.home.data.SportsRepo
import tv.obsidian.home.data.Title
import tv.obsidian.home.data.WeatherRepo
import tv.obsidian.home.data.json
import tv.obsidian.home.system.BLOAT
import tv.obsidian.home.system.EventLog
import tv.obsidian.home.system.RestorePoint
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.Inet4Address
import java.net.NetworkInterface
import java.security.SecureRandom

/**
 * The phone companion: a small web server on the TV (port 8642). The QR code in Settings carries a random
 * token, and every API call needs it, so only someone who can see your TV screen can change anything.
 */
class CompanionServer(private val ctx: Context) : NanoHTTPD(PORT) {
    private val tokenFile = File(ctx.filesDir, "phone_token")
    val token: String = tokenFile.takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.length >= 16 } ?: newToken().also { tokenFile.writeText(it) }

    private fun newToken(): String {
        val chars = "abcdefghijkmnpqrstuvwxyz23456789"
        val r = SecureRandom()
        return (1..20).map { chars[r.nextInt(chars.length)] }.joinToString("")
    }

    fun startServer() {
        if (!isAlive) start(SOCKET_READ_TIMEOUT, true)
    }

    fun url(): String? = tv.obsidian.home.system.Net.lanIp()?.let { "http://$it:$PORT/?t=$token" }

    override fun serve(s: IHTTPSession): Response = try {
        route(s)
    } catch (e: IllegalArgumentException) {
        err(Response.Status.BAD_REQUEST, e.message ?: "Bad request")
    } catch (e: Exception) {
        EventLog.add("phone api error ${s.uri}: ${e.message}")
        err(Response.Status.INTERNAL_ERROR, e.message ?: e.javaClass.simpleName)
    }.also {
        // NanoHTTPD drops idle keep-alive sockets after a few seconds without saying so, and iPhone Safari
        // then reuses the dead socket and fails with "Load failed". One connection per request avoids that.
        it.closeConnection(true)
    }

    private fun route(s: IHTTPSession): Response {
        val path = s.uri.trimEnd('/').ifEmpty { "/" }
        if (path == "/" || path == "/index.html") {
            return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", ctx.assets.open("companion/index.html").bufferedReader().readText())
        }
        if (!path.startsWith("/api/")) return err(Response.Status.NOT_FOUND, "Not found")
        val t = s.parameters["t"]?.firstOrNull() ?: s.headers["x-token"]
        if (t != token) return err(Response.Status.FORBIDDEN, "Scan the QR code on the TV (Settings) to get a fresh link.")
        val q = { name: String -> s.parameters[name]?.firstOrNull().orEmpty() }
        val post = s.method == Method.POST || s.method == Method.PUT

        return when {
            path == "/api/state" -> ok(state())
            path == "/api/config" && post -> {
                App.config.replace(App.config.decode(bodyText(s)))
                ok(JSONObject().put("ok", true))
            }
            path == "/api/icon" -> runBlocking { App.apps.imagePng(q("pkg")) }?.let {
                newFixedLengthResponse(Response.Status.OK, "image/png", ByteArrayInputStream(it), it.size.toLong()).also { r -> r.addHeader("Cache-Control", "max-age=86400") }
            } ?: err(Response.Status.NOT_FOUND, "No icon")
            path == "/api/wallpaper/file" -> {
                val f = File(App.wallpapers.dir, File(q("name")).name)
                if (!f.exists()) err(Response.Status.NOT_FOUND, "No such wallpaper")
                else newFixedLengthResponse(Response.Status.OK, "image/jpeg", f.inputStream(), f.length())
            }
            path == "/api/wallpaper" && post -> {
                val name = runBlocking { App.wallpapers.add(bodyBytes(s), s.parameters["tag"]?.firstOrNull()) }
                ok(JSONObject().put("name", name))
            }
            path == "/api/wallpaper/delete" && post -> { runBlocking { App.wallpapers.remove(q("name")) }; ok(JSONObject().put("ok", true)) }
            path == "/api/wallpaper/next" && post -> { runBlocking { App.wallpapers.next() }; ok(JSONObject().put("ok", true)) }
            path == "/api/geo" -> {
                val places = runBlocking { WeatherRepo.geocode(q("q")) }
                ok(JSONArray(places.map { JSONObject().put("name", it.name).put("lat", it.lat).put("lon", it.lon) }))
            }
            path == "/api/teams" -> {
                val teams = runBlocking { SportsRepo.teams(q("league")) }
                ok(JSONArray(teams.map { JSONObject().put("league", it.league).put("abbr", it.abbr).put("name", it.name).put("logo", it.logo ?: "") }))
            }
            path == "/api/playlists/add" && post -> {
                val pl = runBlocking { Spotify.resolve(bodyText(s).ifBlank { q("url") }) }
                App.config.update { c -> c.copy(playlists = listOf(pl) + c.playlists.filterNot { it.id == pl.id }) }
                ok(JSONObject().put("name", pl.name))
            }
            path == "/api/playlists/remove" && post -> {
                App.config.update { c -> c.copy(playlists = c.playlists.filterNot { it.id == q("id") }) }
                ok(JSONObject().put("ok", true))
            }
            path == "/api/tmdb/search" -> {
                require(App.cinema.hasKey) { "Add your TMDB key first." }
                val res = runBlocking { App.cinema.search(q("q")) }
                okRaw(json.encodeToString(ListSerializer(Title.serializer()), res))
            }
            path == "/api/library" -> okRaw(App.library.encode())
            path == "/api/library/add" && post -> {
                App.cinema.addToLibrary(json.decodeFromString(Title.serializer(), bodyText(s)))
                ok(JSONObject().put("ok", true))
            }
            path == "/api/library/remove" && post -> { App.cinema.removeFromLibrary(q("key")); ok(JSONObject().put("ok", true)) }
            path == "/api/library/clear" && post -> { App.library.replace(App.library.decode("{}")); ok(JSONObject().put("ok", true)) }
            path == "/api/netflix" && post -> ok(JSONObject().put("added", App.cinema.importNetflix(bodyText(s))))
            path == "/api/cinema/refresh" && post -> {
                runBlocking { App.cinema.lookupLibrary(); App.cinema.rebuild(force = true) }
                ok(JSONObject().put("recs", App.cinema.state.value.recs.size).put("message", App.cinema.state.value.message ?: ""))
            }
            path == "/api/backup" -> {
                val b = buildJsonObject {
                    put("app", "obsidian-tv")
                    put("version", BuildConfig.VERSION_NAME)
                    put("config", json.parseToJsonElement(App.config.encode()))
                    put("library", json.parseToJsonElement(App.library.encode()))
                }
                newFixedLengthResponse(Response.Status.OK, "application/json", b.toString()).also {
                    it.addHeader("Content-Disposition", "attachment; filename=obsidian-backup.json")
                }
            }
            path == "/api/restore" && post -> {
                val o = json.parseToJsonElement(bodyText(s)).jsonObject
                App.system.createRestorePoint("Before restoring a backup")
                (o["config"] as? JsonObject)?.let { App.config.replace(App.config.decode(it.toString())) }
                (o["library"] as? JsonObject)?.let { App.library.replace(App.library.decode(it.toString())) }
                ok(JSONObject().put("ok", true))
            }
            path == "/api/restorepoints" -> okRaw(json.encodeToString(ListSerializer(RestorePoint.serializer()), App.system.listRestorePoints()))
            path == "/api/restorepoints/create" && post -> { App.system.createRestorePoint(q("label").ifBlank { "Saved from phone" }); ok(JSONObject().put("ok", true)) }
            path == "/api/restorepoints/restore" && post -> ok(JSONObject().put("report", JSONArray(runBlocking { App.system.restore(q("id")) })))
            path == "/api/setup" && post -> ok(JSONObject().put("report", JSONArray(runBlocking { App.system.setupAll() })))
            path == "/api/debloat" -> ok(JSONArray(BLOAT.filter { App.system.isPresent(it.pkg) }.map {
                JSONObject().put("pkg", it.pkg).put("title", it.title).put("why", it.why).put("group", it.group).put("off", App.system.isDisabled(it.pkg))
            }))
            path == "/api/debloat/toggle" && post -> {
                val p = q("pkg")
                val e = runBlocking { if (App.system.isDisabled(p)) App.system.enable(p) else App.system.disable(p) }
                ok(JSONObject().put("ok", e == null).put("error", e ?: ""))
            }
            path == "/api/update/check" && post -> {
                val u = runBlocking { App.updater.check() }
                ok(JSONObject().put("available", u.available).put("latest", u.latest ?: "").put("message", u.message ?: ""))
            }
            path == "/api/update/install" && post -> {
                // Runs in the background: installing restarts Obsidian, which ends this request.
                App.scope.launch { App.updater.install() }
                ok(JSONObject().put("message", "Updating. The TV will restart Obsidian in a minute."))
            }
            path == "/api/log" -> ok(JSONArray(EventLog.all()))
            else -> err(Response.Status.NOT_FOUND, "Unknown API $path")
        }
    }

    private fun state(): JSONObject {
        val st = App.system.refreshStatus()
        return JSONObject()
            .put("version", BuildConfig.VERSION_NAME)
            .put("config", JSONObject(App.config.encode()))
            .put("apps", JSONArray(App.apps.apps.value.map { JSONObject().put("pkg", it.pkg).put("label", it.label).put("audio", it.isAudio) }))
            .put("wallpapers", JSONArray(App.wallpapers.files().map { it.name }))
            .put("leagues", JSONArray(LEAGUES.map { JSONObject().put("key", it.key).put("label", it.label).put("teams", it.kind == LeagueKind.TEAMS) }))
            .put("libraryCount", App.library.value.items.size)
            .put("recs", App.cinema.state.value.recs.size)
            .put("cinemaMessage", App.cinema.state.value.message ?: "")
            .put("status", JSONObject()
                .put("homeButton", st.homeButton).put("nowPlaying", st.nowPlaying).put("usage", st.usage)
                .put("screensaver", st.screensaver).put("writeSecure", st.writeSecure))
    }

    private fun bodyBytes(s: IHTTPSession): ByteArray {
        val len = s.headers["content-length"]?.toIntOrNull() ?: throw IllegalArgumentException("Missing body")
        require(len in 1..(30 * 1024 * 1024)) { "File too big (30 MB max)" }
        val out = ByteArrayOutputStream(len)
        val buf = ByteArray(64 * 1024)
        var left = len
        val input = s.inputStream
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size, left))
            if (n < 0) break
            out.write(buf, 0, n)
            left -= n
        }
        return out.toByteArray()
    }

    private fun bodyText(s: IHTTPSession) = String(bodyBytes(s), Charsets.UTF_8)

    private fun ok(o: Any) = okRaw(o.toString())
    private fun okRaw(text: String) = newFixedLengthResponse(Response.Status.OK, "application/json; charset=utf-8", text).also { it.addHeader("Cache-Control", "no-store") }
    private fun err(status: Response.Status, msg: String) = newFixedLengthResponse(status, "application/json", JSONObject().put("error", msg).toString())

    companion object {
        const val PORT = 8642
    }
}


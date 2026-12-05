package tv.obsidian.home.data

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import org.json.JSONObject
import tv.obsidian.home.App
import java.net.HttpURLConnection
import java.net.URL

/** A Spotify playlist (or album / artist) pinned on the Music tab. Added from the phone page by pasting a share link. */
@Serializable
data class Playlist(val type: String, val id: String, val name: String, val image: String? = null) {
    val uri get() = "spotify:$type:$id"
    val web get() = "https://open.spotify.com/$type/$id"
}

/**
 * Spotify Free accounts can't use Spotify's Web API (since Feb 2026 it needs Premium), so there's no
 * way to list your playlists or search from here. Instead: pasted share links for playlists, the public
 * oEmbed endpoint for their names and covers, and intents into the Spotify TV app for opening and searching.
 */
object Spotify {
    const val PKG = "com.spotify.tv.android"
    private const val TAG = "Spotify"
    private val LINK = Regex("""(playlist|album|artist|show|track)[/:]([A-Za-z0-9]{22})""")

    /** "spotify:playlist:ID", "https://open.spotify.com/intl-de/playlist/ID?si=..." → (type, id). */
    fun parse(link: String): Pair<String, String>? = LINK.find(link)?.let { it.groupValues[1] to it.groupValues[2] }

    /** Turns any share link (including spotify.link short links) into a pinned playlist with a name and cover. */
    suspend fun resolve(link: String): Playlist {
        var text = link.trim()
        if (parse(text) == null && text.contains("spotify.link")) text = expand(text)
        val (type, id) = parse(text) ?: throw IllegalArgumentException("That doesn't look like a Spotify link. In Spotify: ⋯ ▸ Share ▸ Copy link.")
        val web = "https://open.spotify.com/$type/$id"
        return try {
            val o = JSONObject(Http.get("https://open.spotify.com/oembed?url=" + Http.enc(web)))
            Playlist(type, id, o.optString("title").ifBlank { type.replaceFirstChar { it.uppercase() } }, o.optString("thumbnail_url").takeIf { it.isNotBlank() })
        } catch (e: Exception) {
            Log.w(TAG, "oEmbed failed for $web", e)
            Playlist(type, id, type.replaceFirstChar { it.uppercase() })
        }
    }

    /** spotify.link short links redirect (sometimes through a web page) to the real open.spotify.com URL. */
    private suspend fun expand(url: String): String = withContext(Dispatchers.IO) {
        var u = url
        repeat(5) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 10_000; c.readTimeout = 10_000
            c.setRequestProperty("User-Agent", "Mozilla/5.0")
            try {
                val loc = c.getHeaderField("Location")
                if (c.responseCode in 300..399 && loc != null) {
                    u = URL(URL(u), loc).toString()
                    if (parse(u) != null) return@withContext u
                } else {
                    val body = runCatching { c.inputStream.bufferedReader().readText() }.getOrDefault("")
                    return@withContext Regex("""open\.spotify\.com/[^"'\s]*""").find(body)?.value ?: u
                }
            } finally { c.disconnect() }
        }
        u
    }

    private fun tryStart(ctx: Context, i: Intent): Boolean = try {
        ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (e: ActivityNotFoundException) { false } catch (e: SecurityException) { false }

    /** What the last open/search did, step by step, for the Spotify check in Settings. */
    @Volatile var lastLog: List<String> = emptyList()
        private set

    /**
     * Spotify's TV app ignores spotify: links (it just opens its home screen), so the main route is its
     * media session, the same "play this" channel voice assistants use: launch Spotify if it isn't running,
     * wait for its session, then ask it to play the URI or search. Links are only a last resort.
     */
    private fun viaSession(ctx: Context, what: String, send: (MediaController) -> Unit, fallback: () -> Boolean) {
        App.scope.launch(Dispatchers.Main) {
            val log = mutableListOf("Request: $what")
            App.nowPlaying.refresh()
            delay(150)
            var c = App.nowPlaying.controllerFor(PKG)
            if (c == null) {
                log += "Spotify had no media session, opening it"
                App.apps.launch(PKG)
                val t0 = SystemClock.uptimeMillis()
                while (c == null && SystemClock.uptimeMillis() - t0 < 10_000) {
                    delay(400); App.nowPlaying.refresh(); delay(100)
                    c = App.nowPlaying.controllerFor(PKG)
                }
                log += if (c == null) "Still no session after 10 s" else "Session appeared after ${(SystemClock.uptimeMillis() - t0) / 1000.0} s"
                if (c != null) delay(1200) // let Spotify finish starting before it gets a command
            } else {
                App.apps.launch(PKG)
            }
            if (c != null) {
                log += "Session actions: " + actionNames(c.playbackState?.actions ?: 0L)
                val before = c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                runCatching { send(c) }.onFailure { log += "Command failed: ${it.message}" }.onSuccess { log += "Command sent" }
                delay(4000)
                val after = c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                val state = c.playbackState?.state
                log += "Now: \"${after ?: "nothing"}\" (was \"${before ?: "nothing"}\"), ${if (state == PlaybackState.STATE_PLAYING) "playing" else "not playing"}"
            } else {
                log += if (fallback()) "Tried a link instead" else "No link worked either"
            }
            lastLog = log
            Log.i(TAG, log.joinToString(" | "))
        }
    }

    private fun actionNames(a: Long): String = listOf(
        PlaybackState.ACTION_PLAY_FROM_URI to "play-from-link", PlaybackState.ACTION_PLAY_FROM_SEARCH to "play-from-search",
        PlaybackState.ACTION_PLAY_FROM_MEDIA_ID to "play-from-id", PlaybackState.ACTION_PREPARE_FROM_URI to "prepare-from-link",
        PlaybackState.ACTION_SKIP_TO_NEXT to "next", PlaybackState.ACTION_PLAY_PAUSE to "play/pause",
    ).filter { a and it.first != 0L }.joinToString(", ") { it.second }.ifEmpty { "none listed" }

    private fun links(ctx: Context, p: Playlist) =
        tryStart(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(p.uri)).setPackage(PKG)) ||
            tryStart(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(p.web)).setPackage(PKG))

    /** Starts the playlist (or album / artist) playing in Spotify. */
    fun open(ctx: Context, p: Playlist) = viaSession(ctx, "play ${p.name} (${p.uri})", { it.transportControls.playFromUri(Uri.parse(p.uri), Bundle()) }) { links(ctx, p) }

    /** Liked Songs. */
    fun openLiked(ctx: Context) = viaSession(ctx, "play Liked Songs", { it.transportControls.playFromUri(Uri.parse("spotify:collection:tracks"), Bundle()) }) {
        tryStart(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("spotify:collection:tracks")).setPackage(PKG))
    }

    /** Plays the top hit for whatever you typed. */
    fun search(ctx: Context, query: String, remember: Boolean = true) {
        val q = query.trim()
        if (q.isEmpty()) { App.apps.launch(PKG); return }
        if (remember) App.config.update { c -> c.copy(recentSearches = (listOf(q) + c.recentSearches.filterNot { it.equals(q, true) }).take(8)) }
        viaSession(ctx, "search \"$q\"", { it.transportControls.playFromSearch(q, Bundle()) }) {
            tryStart(ctx, Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).setPackage(PKG).putExtra(SearchManager.QUERY, q)) ||
                tryStart(ctx, Intent(Intent.ACTION_SEARCH).setPackage(PKG).putExtra(SearchManager.QUERY, q))
        }
    }

    /** For Settings: what Spotify's TV app accepts, and what the last attempt did. */
    fun check(ctx: Context): List<String> {
        val pm = ctx.packageManager
        fun resolves(i: Intent) = if (pm.queryIntentActivities(i.setPackage(PKG), 0).isNotEmpty()) "yes" else "no"
        val c = App.nowPlaying.controllerFor(PKG)
        return listOf(
            "Spotify installed: " + if (App.apps.find(PKG) != null) "yes" else "no",
            "Media session open: " + if (c != null) "yes" else "no (open Spotify, play anything, then check again)",
            "Session accepts: " + (c?.let { actionNames(it.playbackState?.actions ?: 0L) } ?: "unknown"),
            "Takes spotify: links: " + resolves(Intent(Intent.ACTION_VIEW, Uri.parse("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M"))),
            "Takes open.spotify.com links: " + resolves(Intent(Intent.ACTION_VIEW, Uri.parse("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M"))),
            "Takes voice-style search: " + resolves(Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)),
            "Takes search: " + resolves(Intent(Intent.ACTION_SEARCH)),
            "",
            "Last try:",
        ) + lastLog.ifEmpty { listOf("(none yet: pick a playlist on the Music tab first)") }
    }
}

package tv.obsidian.home.data

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.Dispatchers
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

    /** Opens the playlist in Spotify. Deep links into the TV app aren't documented, so try a few, then just open Spotify. */
    fun open(ctx: Context, p: Playlist) {
        val ok = tryStart(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(p.uri)).setPackage(PKG)) ||
            tryStart(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(p.web)).setPackage(PKG)) ||
            tryStart(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(p.uri)))
        if (!ok) App.apps.launch(PKG)
    }

    /** Liked Songs. */
    fun openLiked(ctx: Context) {
        if (!tryStart(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("spotify:collection:tracks")).setPackage(PKG))) App.apps.launch(PKG)
    }

    /**
     * "Play something by name": the same intent voice assistants use, which plays the top hit. If Spotify's
     * TV app doesn't take it, fall back to its search screen, then just open the app.
     */
    fun search(ctx: Context, query: String) {
        val q = query.trim()
        if (q.isEmpty()) { App.apps.launch(PKG); return }
        App.config.update { c -> c.copy(recentSearches = (listOf(q) + c.recentSearches.filterNot { it.equals(q, true) }).take(8)) }
        val ok = tryStart(ctx, Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).setPackage(PKG).putExtra(SearchManager.QUERY, q).putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")) ||
            tryStart(ctx, Intent(Intent.ACTION_SEARCH).setPackage(PKG).putExtra(SearchManager.QUERY, q)) ||
            tryStart(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(q))).setPackage(PKG))
        if (!ok) App.apps.launch(PKG)
    }
}

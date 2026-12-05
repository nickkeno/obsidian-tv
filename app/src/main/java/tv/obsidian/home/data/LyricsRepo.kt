package tv.obsidian.home.data

import org.json.JSONArray

data class LyricLine(val at: Long, val text: String)

data class Lyrics(val lines: List<LyricLine>, val synced: Boolean) {
    /** Index of the line being sung at [pos] ms, or -1 before the first line. */
    fun indexAt(pos: Long): Int {
        if (!synced) return -1
        var i = -1
        for ((k, l) in lines.withIndex()) if (l.at <= pos) i = k else break
        return i
    }
}

/** Free synced lyrics from LRCLIB (lrclib.net), matched by artist, title and song length. */
class LyricsRepo {
    private val cache = object : LinkedHashMap<String, Lyrics?>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Lyrics?>?) = size > 60
    }

    fun seed(artist: String, title: String, lyrics: Lyrics?) = synchronized(cache) { cache["${artist.lowercase()}|${title.lowercase()}"] = lyrics }

    suspend fun find(artist: String, title: String, durationMs: Long): Lyrics? {
        if (title.isBlank()) return null
        val key = "${artist.lowercase()}|${title.lowercase()}"
        synchronized(cache) { if (cache.containsKey(key)) return cache[key] }
        val body = try {
            Http.get("https://lrclib.net/api/search?track_name=${Http.enc(cleanTitle(title))}&artist_name=${Http.enc(mainArtist(artist))}")
        } catch (e: Exception) {
            return null // offline or rate limited: try again next song, don't cache
        }
        val found = pick(body, durationMs)
        synchronized(cache) { cache[key] = found }
        return found
    }

    companion object {
        /** Prefers synced lyrics with a length closest to the song playing. */
        fun pick(body: String, durationMs: Long): Lyrics? {
            val arr = runCatching { JSONArray(body) }.getOrNull() ?: return null
            val items = (0 until arr.length()).map { arr.getJSONObject(it) }.filter { !it.optBoolean("instrumental", false) }
            fun off(o: org.json.JSONObject) = if (durationMs > 0) kotlin.math.abs(o.optDouble("duration", 0.0) * 1000 - durationMs) else 0.0
            val synced = items.filter { it.optString("syncedLyrics").isNotBlank() && it.optString("syncedLyrics") != "null" }
                .filter { durationMs <= 0 || off(it) < 8000 }
                .minByOrNull { off(it) }
            if (synced != null) return parseLrc(synced.getString("syncedLyrics")).takeIf { it.lines.isNotEmpty() }
            val plain = items.firstOrNull { it.optString("plainLyrics").isNotBlank() && it.optString("plainLyrics") != "null" } ?: return null
            return Lyrics(plain.getString("plainLyrics").lines().filter { it.isNotBlank() }.map { LyricLine(0, it.trim()) }, synced = false)
        }

        private val TAG = Regex("""\[(\d+):(\d{1,2})(?:[.:](\d{1,3}))?]""")

        fun parseLrc(text: String): Lyrics {
            val lines = mutableListOf<LyricLine>()
            for (raw in text.lines()) {
                val stamps = TAG.findAll(raw).toList()
                if (stamps.isEmpty()) continue
                val words = raw.substring(stamps.last().range.last + 1).trim()
                for (m in stamps) {
                    val (mm, ss, frac) = m.destructured
                    val ms = when (frac.length) { 0 -> 0; 1 -> frac.toInt() * 100; 2 -> frac.toInt() * 10; else -> frac.take(3).toInt() }
                    lines += LyricLine(mm.toLong() * 60_000 + ss.toLong() * 1000 + ms, words.ifEmpty { "♪" })
                }
            }
            return Lyrics(lines.sortedBy { it.at }, synced = true)
        }

        /** "Song (feat. X) - Remastered 2011" -> "Song". */
        fun cleanTitle(t: String) = t.replace(Regex("""\s*[(\[](feat\.?|ft\.?|with) [^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+-\s+.*(remaster|version|edit|live|mono|stereo).*$""", RegexOption.IGNORE_CASE), "").trim()

        fun mainArtist(a: String) = a.split(Regex(""",|&| feat\.? | ft\.? | x """, RegexOption.IGNORE_CASE)).first().trim()
    }
}

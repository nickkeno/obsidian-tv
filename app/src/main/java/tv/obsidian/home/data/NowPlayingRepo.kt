package tv.obsidian.home.data

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import tv.obsidian.home.App
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import tv.obsidian.home.system.MediaListenerService

data class NowPlaying(
    val pkg: String,
    val title: String,
    val artist: String,
    val album: String,
    val art: Bitmap?,
    val playing: Boolean,
    /** Position (ms) at [positionAt] (SystemClock.elapsedRealtime), moving at [speed]. */
    val position: Long = 0,
    val positionAt: Long = 0,
    val speed: Float = 1f,
    val duration: Long = 0,
) {
    fun positionNow(nowElapsed: Long = SystemClock.elapsedRealtime()): Long {
        if (!playing || positionAt == 0L) return position
        val p = position + ((nowElapsed - positionAt) * speed).toLong()
        return if (duration > 0) p.coerceIn(0, duration) else p.coerceAtLeast(0)
    }

    val isMusic get() = pkg in AppsRepo.MUSIC_APPS
}

/** A song that played on the TV, for "Recently played" on the Music tab. [art] is a small saved JPEG. */
@Serializable
data class Track(val title: String, val artist: String, val at: Long, val pkg: String = "", val art: String? = null)

@Serializable
data class TrackHistory(val tracks: List<Track> = emptyList())

/**
 * Watches media sessions (Apple Music, Spotify, YouTube, Plex...) through the notification-listener
 * permission, which the setup step grants over ADB.
 */
class NowPlayingRepo(private val ctx: Context) {
    private val _state = MutableStateFlow<NowPlaying?>(null)
    val state: StateFlow<NowPlaying?> = _state

    private val main = Handler(Looper.getMainLooper())
    private var manager: MediaSessionManager? = null
    private var controllers: List<MediaController> = emptyList()
    private var active: MediaController? = null
    var hasAccess = false
        private set

    // 1.0.9 starts a fresh list: 1.0.8 saved some covers one song late.
    val history = JsonStore(File(ctx.filesDir, "recent_tracks.json"), TrackHistory.serializer()) {
        File(ctx.filesDir, "tracks.json").delete()
        File(ctx.filesDir, "art").deleteRecursively()
        TrackHistory()
    }
    private var lastKey: String? = null
    @Volatile private var lastArt: Bitmap? = null

    private val callback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onSessionDestroyed() = refresh()
    }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        setControllers(list ?: emptyList())
    }

    fun setForPreview(np: NowPlaying?) { _state.value = np }

    fun refresh() {
        main.post {
            val mgr = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val component = ComponentName(ctx, MediaListenerService::class.java)
            try {
                val list = mgr.getActiveSessions(component)
                if (manager == null) {
                    mgr.addOnActiveSessionsChangedListener(sessionsListener, component, main)
                    manager = mgr
                }
                hasAccess = true
                setControllers(list)
            } catch (e: SecurityException) {
                hasAccess = false
                _state.value = null
            }
        }
    }

    private fun setControllers(list: List<MediaController>) {
        controllers.forEach { runCatching { it.unregisterCallback(callback) } }
        controllers = list.filter { it.packageName != ctx.packageName }
        controllers.forEach { it.registerCallback(callback, main) }
        publish()
    }

    private fun publish() {
        val playing = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        val c = playing ?: controllers.firstOrNull { it.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE) != null }
        active = c
        val md = c?.metadata
        val title = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        if (c == null || md == null || title.isNullOrBlank()) {
            _state.value = null
            return
        }
        _state.value = NowPlaying(
            pkg = c.packageName,
            title = title,
            artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: "",
            album = md.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "",
            art = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
            playing = c.playbackState?.state == PlaybackState.STATE_PLAYING,
            position = c.playbackState?.position?.coerceAtLeast(0) ?: 0,
            positionAt = c.playbackState?.lastPositionUpdateTime ?: 0,
            speed = c.playbackState?.playbackSpeed?.takeIf { it > 0f } ?: 1f,
            duration = md.getLong(MediaMetadata.METADATA_KEY_DURATION).coerceAtLeast(0),
        )
        _state.value?.let { np -> if (np.isMusic && np.playing) remember(np) }
    }

    /**
     * Adds the song to the history once it's playing. Spotify sends the new title a beat before the new
     * cover, so the row goes in right away without art and the cover is saved once it has actually changed
     * from the previous song's (or after 6 s, for two songs off the same album).
     */
    private fun remember(np: NowPlaying) {
        val key = "${np.title}|${np.artist}"
        if (key == lastKey) return
        lastKey = key
        val previousArt = lastArt
        history.update { h ->
            val old = h.tracks.firstOrNull { it.title == np.title && it.artist == np.artist }
            val t = Track(np.title, np.artist, System.currentTimeMillis(), np.pkg, old?.art)
            val next = (listOf(t) + h.tracks.filterNot { it === old }).take(40)
            cleanArt(h.tracks, next)
            h.copy(tracks = next)
        }
        App.scope.launch(Dispatchers.IO) {
            var art: Bitmap? = null
            for (attempt in 0 until 8) {
                delay(750)
                val cur = _state.value ?: return@launch
                if ("${cur.title}|${cur.artist}" != key) return@launch
                val a = cur.art ?: continue
                val changed = previousArt == null || (a !== previousArt && !runCatching { a.sameAs(previousArt) }.getOrDefault(false))
                if (changed || attempt == 7) { art = a; break }
            }
            val bmp = art ?: return@launch
            lastArt = bmp
            val file = runCatching {
                val dir = File(ctx.filesDir, "art").apply { mkdirs() }
                // A fresh name each time so the image cache never shows an old cover for this song.
                val f = File(dir, "${key.hashCode().toUInt()}_${System.currentTimeMillis()}.jpg")
                val scale = 240f / maxOf(bmp.width, bmp.height)
                val small = if (scale < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt(), (bmp.height * scale).toInt(), true) else bmp
                f.outputStream().use { o -> small.compress(Bitmap.CompressFormat.JPEG, 85, o) }
                f.absolutePath
            }.getOrNull() ?: return@launch
            history.update { h ->
                val next = h.tracks.map { if (it.title == np.title && it.artist == np.artist) it.copy(art = file) else it }
                cleanArt(h.tracks, next)
                h.copy(tracks = next)
            }
        }
    }

    private fun cleanArt(before: List<Track>, after: List<Track>) {
        val keep = after.mapNotNull { it.art }.toSet()
        (before.mapNotNull { it.art }.toSet() - keep).forEach { runCatching { File(it).delete() } }
    }

    /** The media session an app has open right now, if any (Spotify keeps one while it's running). */
    fun controllerFor(pkg: String): MediaController? = controllers.firstOrNull { it.packageName == pkg }

    fun playPause() {
        val c = active ?: return
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
    }

    fun next() = active?.transportControls?.skipToNext()
    fun previous() = active?.transportControls?.skipToPrevious()
}

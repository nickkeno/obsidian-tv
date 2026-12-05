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

    val history = JsonStore(File(ctx.filesDir, "tracks.json"), TrackHistory.serializer()) { TrackHistory() }
    private var lastKey: String? = null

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

    /** Adds the song to the history once it's actually playing (skipping repeats of the same song). */
    private fun remember(np: NowPlaying) {
        val key = "${np.title}|${np.artist}"
        if (key == lastKey) return
        lastKey = key
        val art = np.art
        App.scope.launch(Dispatchers.IO) {
            val file = art?.let {
                runCatching {
                    val dir = File(ctx.filesDir, "art").apply { mkdirs() }
                    val f = File(dir, "${key.hashCode().toUInt()}.jpg")
                    if (!f.exists()) {
                        val scale = 240f / maxOf(it.width, it.height)
                        val small = if (scale < 1f) Bitmap.createScaledBitmap(it, (it.width * scale).toInt(), (it.height * scale).toInt(), true) else it
                        f.outputStream().use { o -> small.compress(Bitmap.CompressFormat.JPEG, 85, o) }
                    }
                    f.absolutePath
                }.getOrNull()
            }
            history.update { h ->
                val t = Track(np.title, np.artist, System.currentTimeMillis(), np.pkg, file)
                val next = (listOf(t) + h.tracks.filterNot { it.title == np.title && it.artist == np.artist }).take(40)
                val keep = next.mapNotNull { it.art }.toSet()
                (h.tracks.mapNotNull { it.art }.toSet() - keep).forEach { File(it).delete() }
                h.copy(tracks = next)
            }
        }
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

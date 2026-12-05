package tv.obsidian.home.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import tv.obsidian.home.App
import java.io.File
import java.io.FileOutputStream

/** A photo that ships with the app. [focusY] is -1 (top) to 1 (bottom): where to crop on a 16:9 screen. */
data class BuiltInPhoto(val file: String, val tags: List<String>, val credit: String, val focusY: Float = 0f)

val BUILT_IN_PHOTOS = listOf(
    BuiltInPhoto("ufc_whitehouse_1.jpg", listOf("ufc"), "UFC at the White House · U.S. Dept. of the Interior · Public domain", -0.2f),
    BuiltInPhoto("ufc_whitehouse_2.jpg", listOf("ufc"), "UFC at the White House · U.S. Dept. of the Interior · Public domain"),
    BuiltInPhoto("ufc_whitehouse_3.jpg", listOf("ufc"), "UFC at the White House · U.S. Dept. of the Interior · Public domain", -0.3f),
    BuiltInPhoto("ufc_whitehouse_4.jpg", listOf("ufc"), "UFC at the White House · U.S. Dept. of the Interior · Public domain"),
    BuiltInPhoto("bears_1.jpg", listOf("nfl:CHI"), "Bears at Soldier Field · Jauerback · CC BY-SA 3.0"),
    BuiltInPhoto("bears_2.jpg", listOf("nfl:CHI"), "Soldier Field · U.S. Navy · Public domain"),
    BuiltInPhoto("bears_3.jpg", listOf("nfl:CHI"), "Soldier Field · Loco Steve · CC BY 2.0"),
    BuiltInPhoto("cubs_1.jpg", listOf("mlb:CHC"), "Wrigley Field · Sea Cow · CC BY-SA 4.0"),
    BuiltInPhoto("cubs_2.jpg", listOf("mlb:CHC"), "Wrigley Field · Unique View · CC BY-SA 2.0"),
    BuiltInPhoto("cubs_3.jpg", listOf("mlb:CHC"), "Wrigley Field · jimcchou · CC BY 2.0", 0.2f),
    BuiltInPhoto("purdue_fb_1.jpg", listOf("ncaaf:PUR", "purdue"), "Ross-Ade Stadium · Tstuddud · Public domain", 0.2f),
    BuiltInPhoto("purdue_fb_2.jpg", listOf("ncaaf:PUR", "purdue"), "Ross-Ade Stadium · Lectrician2 · CC BY-SA 4.0", 0.5f),
    BuiltInPhoto("purdue_fb_3.jpg", listOf("ncaaf:PUR", "purdue"), "Purdue All-American Marching Band · Ezipper · Public domain", -0.25f),
    BuiltInPhoto("purdue_bb_1.jpg", listOf("ncaab:PUR", "purdue"), "Purdue basketball · JJSnickers · CC BY-SA 2.0", -0.1f),
    BuiltInPhoto("purdue_bb_2.jpg", listOf("ncaab:PUR", "purdue"), "Mackey Arena · Julian Herzog · CC BY 4.0"),
)

/** What's on screen behind everything. */
data class Wall(val id: String, val bitmap: Bitmap, val credit: String?, val focusY: Float)

private data class Candidate(val id: String, val tags: List<String>, val credit: String?, val focusY: Float, val load: () -> Bitmap?)

/**
 * Your uploads plus the built-in sports photos. On game day it sticks to photos for whatever is live or about to
 * start (Purdue tipping off tonight, a UFC card in progress), otherwise it rotates through everything.
 */
class WallpaperRepo(private val ctx: Context) {
    val dir = File(ctx.filesDir, "wallpapers").apply { mkdirs() }
    private val _current = MutableStateFlow<Wall?>(null)
    val current: StateFlow<Wall?> = _current
    private var pool: List<Candidate> = emptyList()
    private var poolKey = ""
    private var index = -1
    private var shownAt = 0L
    /** Last remote button press (uptime ms), set by the activity. */
    @Volatile var lastInput = 0L
    private val lock = Mutex()

    fun files(): List<File> = dir.listFiles()?.filter { it.isFile && it.extension == "jpg" }?.sortedBy { it.name } ?: emptyList()

    /** Upload tags live in the file name: wp_<time>__nfl-CHI.jpg. */
    fun tagOf(f: File): String? = f.nameWithoutExtension.substringAfter("__", "").takeIf { it.isNotBlank() }?.replace('-', ':')

    fun start() {
        App.scope.launch {
            while (true) {
                runCatching { tick() }
                delay(30_000)
            }
        }
    }

    /** Re-picks the pool every 30 seconds; switches right away when what's live changes, else on the rotate timer. */
    private suspend fun tick(forceNext: Boolean = false) = lock.withLock {
        val (key, next) = choosePool()
        val minutes = App.config.value.wallpaper.rotateMinutes
        val due = minutes > 0 && System.currentTimeMillis() - shownAt > minutes * 60_000L
        // A full-screen crossfade while you're moving around costs frames, so a scheduled change waits
        // until the remote has been quiet for a few seconds (it's checked again every 30 s).
        val busy = !forceNext && _current.value != null && android.os.SystemClock.uptimeMillis() - lastInput < 8_000
        if (busy) return@withLock
        if (key != poolKey || next.map { it.id } != pool.map { it.id }) {
            pool = next
            poolKey = key
            index = if (next.isEmpty()) -1 else (0 until next.size).random()
            show()
        } else if (forceNext || due || _current.value == null) {
            index = if (pool.isEmpty()) -1 else (index + 1) % pool.size
            show()
        }
    }

    private fun choosePool(): Pair<String, List<Candidate>> {
        val cfg = App.config.value.wallpaper
        val uploads = files().map { f -> Candidate("file:${f.name}", listOfNotNull(tagOf(f)), null, 0f) { decodeFile(f) } }
        val builtIn = if (cfg.builtIn) BUILT_IN_PHOTOS.map { p -> Candidate("asset:${p.file}", p.tags, p.credit, p.focusY) { decodeAsset(p.file) } } else emptyList()
        val all = uploads + builtIn
        if (cfg.gameDay) {
            for (sp in App.sports.spotlights()) {
                for (tag in sp.tags) {
                    val match = all.filter { tag in it.tags }
                    if (match.isNotEmpty()) return "${sp.key}/$tag" to match
                }
            }
        }
        // Nothing live or coming up: rotate through everything.
        return "all" to all
    }

    suspend fun next() = tick(forceNext = true)

    fun setForPreview(w: Wall?) { _current.value = w }
    fun previewBuiltIn(file: String): Wall? = BUILT_IN_PHOTOS.firstOrNull { it.file == file }?.let { p -> decodeAsset(p.file)?.let { Wall("asset:${p.file}", it, p.credit, p.focusY) } }

    private suspend fun show() {
        val c = pool.getOrNull(index)
        if (c == null) {
            _current.value = null
            return
        }
        val bmp = withContext(Dispatchers.IO) { runCatching { c.load() }.getOrNull() } ?: return
        bmp.prepareToDraw() // upload to the GPU now, off the main thread, so the crossfade doesn't stall
        _current.value = Wall(c.id, bmp, c.credit, c.focusY)
        shownAt = System.currentTimeMillis()
    }

    /** Saves an uploaded image, scaled down to TV size. [tag] ties it to a team or sport ("nfl:CHI", "golf"). */
    suspend fun add(bytes: ByteArray, tag: String? = null): String = withContext(Dispatchers.IO) {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        require(opts.outWidth > 0) { "That file isn't an image Android can read (try JPG or PNG)." }
        var sample = 1
        while (opts.outWidth / (sample * 2) >= 1920) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("Could not decode image")
        val safeTag = tag?.trim()?.takeIf { it.isNotEmpty() }?.replace(':', '-')?.filter { it.isLetterOrDigit() || it == '-' }
        val name = "wp_${System.currentTimeMillis()}" + (safeTag?.let { "__$it" } ?: "") + ".jpg"
        FileOutputStream(File(dir, name)).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        poolKey = ""
        tick()
        name
    }

    suspend fun remove(name: String) {
        File(dir, File(name).name).delete()
        poolKey = ""
        tick()
    }

    private fun decodeAsset(name: String): Bitmap? = ctx.assets.open("photos/$name").use { BitmapFactory.decodeStream(it) }

    private fun decodeFile(f: File): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, opts)
        var sample = 1
        while (opts.outWidth / (sample * 2) >= 1920) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

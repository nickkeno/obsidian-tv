package tv.obsidian.home.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.obsidian.home.App
import java.io.File
import java.io.FileOutputStream

/** Your uploaded wallpapers, rotated on a timer. */
class WallpaperRepo(private val ctx: Context) {
    val dir = File(ctx.filesDir, "wallpapers").apply { mkdirs() }
    private val _current = MutableStateFlow<Bitmap?>(null)
    val current: StateFlow<Bitmap?> = _current
    private var index = 0

    fun files(): List<File> = dir.listFiles()?.filter { it.isFile && it.extension == "jpg" }?.sortedBy { it.name } ?: emptyList()

    fun start() {
        App.scope.launch {
            showIndex(0)
            while (true) {
                val minutes = App.config.value.wallpaper.rotateMinutes
                delay((if (minutes <= 0) 10 else minutes) * 60_000L)
                if (minutes > 0) next()
            }
        }
    }

    suspend fun next() = showIndex(index + 1)

    private suspend fun showIndex(i: Int) {
        val list = files()
        if (list.isEmpty()) {
            _current.value = null
            return
        }
        index = ((i % list.size) + list.size) % list.size
        _current.value = withContext(Dispatchers.IO) { decode(list[index], 1920) }
    }

    /** Saves an uploaded image, scaled down to TV size. */
    suspend fun add(bytes: ByteArray): String = withContext(Dispatchers.IO) {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        require(opts.outWidth > 0) { "That file isn't an image Android can read (try JPG or PNG)." }
        var sample = 1
        while (opts.outWidth / (sample * 2) >= 1920) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("Could not decode image")
        val name = "wp_${System.currentTimeMillis()}.jpg"
        FileOutputStream(File(dir, name)).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        showIndex(files().indexOfFirst { it.name == name })
        name
    }

    suspend fun remove(name: String) {
        File(dir, File(name).name).delete()
        showIndex(index)
    }

    private fun decode(f: File, maxW: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, opts)
        var sample = 1
        while (opts.outWidth / (sample * 2) >= maxW) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }
}

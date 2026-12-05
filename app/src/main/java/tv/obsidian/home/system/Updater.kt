package tv.obsidian.home.system

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import tv.obsidian.home.App
import tv.obsidian.home.BuildConfig
import tv.obsidian.home.data.Http
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class UpdateState(
    val busy: Boolean = false,
    val latest: String? = null,
    val apkUrl: String? = null,
    val notes: String = "",
    val available: Boolean = false,
    val progress: Int = -1,
    val message: String? = null,
)

/** Checks the GitHub repo's latest Release for a newer APK and installs it. */
class Updater(private val ctx: Context) {
    private val _state = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = _state
    val repo: String = BuildConfig.UPDATE_REPO
    val configured get() = repo.contains('/')

    fun startAutoCheck() {
        if (!configured) return
        App.scope.launch {
            delay(60_000)
            while (true) {
                runCatching { check() }
                delay(12 * 3600_000L)
            }
        }
    }

    suspend fun check(): UpdateState {
        if (!configured) return UpdateState(message = "Updates aren't set up in this build").also { _state.value = it }
        _state.value = _state.value.copy(busy = true, message = null)
        return try {
            val o = JSONObject(Http.get("https://api.github.com/repos/$repo/releases/latest", mapOf("Accept" to "application/vnd.github+json")))
            val tag = o.optString("tag_name").removePrefix("v")
            val assets = o.optJSONArray("assets")
            val apk = (0 until (assets?.length() ?: 0)).map { assets!!.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") }?.optString("browser_download_url")
            val newer = isNewer(tag, BuildConfig.VERSION_NAME) && apk != null
            UpdateState(
                latest = tag, apkUrl = apk, notes = o.optString("body").take(600), available = newer,
                message = if (newer) "Version $tag is ready" else "You're up to date (${BuildConfig.VERSION_NAME})",
            )
        } catch (e: Exception) {
            UpdateState(message = "Couldn't check: ${e.message?.take(80)}")
        }.also { _state.value = it }
    }

    /** Downloads the new APK, then installs over ADB (silent) or with Android's installer screen. */
    suspend fun install(): String {
        val url = _state.value.apkUrl ?: check().apkUrl ?: return "No update found"
        _state.value = _state.value.copy(busy = true, progress = 0, message = "Downloading…")
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        val file = File(dir, "obsidian-update.apk")
        try {
            download(url, file)
        } catch (e: Exception) {
            _state.value = _state.value.copy(busy = false, progress = -1, message = "Download failed: ${e.message?.take(80)}")
            return _state.value.message!!
        }
        _state.value = _state.value.copy(progress = 100, message = "Installing… Obsidian will restart")
        EventLog.add("Installing update ${_state.value.latest}")
        // Over ADB there's no confirmation screen. Obsidian gets restarted by Android when it finishes.
        val viaAdb = App.adb.status.value !is AdbStatus.Failed && runCatching { App.adb.install(file) }.getOrDefault(false)
        if (viaAdb) return "Installed"
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            // Fire OS would just say "not allowed to install unknown apps from this source". Go straight
            // to the switch instead, then the user presses Update again.
            withContext(Dispatchers.Main) {
                ctx.startActivity(
                    Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, android.net.Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }
            _state.value = _state.value.copy(busy = false, message = "Turn on \"Install unknown apps\" for Obsidian, then press Update again")
            return "Needs install permission"
        }
        withContext(Dispatchers.Main) {
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
            val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(intent)
        }
        _state.value = _state.value.copy(busy = false, message = "Confirm the install on screen")
        return "Opened Android's installer"
    }

    private suspend fun download(url: String, out: File) = withContext(Dispatchers.IO) {
        var target = URL(url)
        var conn: HttpURLConnection
        var hops = 0
        while (true) {
            conn = target.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("User-Agent", "ObsidianTV/${BuildConfig.VERSION_NAME}")
            val code = conn.responseCode
            if (code in 300..399 && hops++ < 5) {
                target = URL(target, conn.getHeaderField("Location"))
                conn.disconnect()
                continue
            }
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            break
        }
        val total = conn.contentLengthLong
        conn.inputStream.use { input ->
            out.outputStream().use { output ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    output.write(buf, 0, n)
                    done += n
                    if (total > 0) _state.value = _state.value.copy(progress = (done * 100 / total).toInt(), message = "Downloading ${done * 100 / total}%")
                }
            }
        }
        conn.disconnect()
    }

    companion object {
        fun isNewer(candidate: String, current: String): Boolean {
            val a = candidate.split('.', '-').map { it.toIntOrNull() ?: 0 }
            val b = current.split('.', '-').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}

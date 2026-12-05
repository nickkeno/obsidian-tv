package tv.obsidian.home.data

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import android.util.LruCache
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.obsidian.home.App
import java.io.ByteArrayOutputStream

data class AppInfo(
    val pkg: String,
    val label: String,
    val component: ComponentName,
    val hasBanner: Boolean,
    val isAudio: Boolean,
    val isGame: Boolean,
)

class AppsRepo(private val ctx: Context) {
    private val pm = ctx.packageManager
    private val _apps = MutableStateFlow<List<AppInfo>>(emptyList())
    val apps: StateFlow<List<AppInfo>> = _apps

    private val images = LruCache<String, Bitmap>(80)
    private val colors = HashMap<String, Int>()

    init {
        refresh()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        ctx.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                i.data?.schemeSpecificPart?.let { images.remove(it); colors.remove(it) }
                refresh()
            }
        }, filter)
    }

    private var frozen = false

    fun refresh() {
        if (frozen) return
        App.scope.launch(Dispatchers.IO) {
            val found = LinkedHashMap<String, AppInfo>()
            for (cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)) {
                val intent = Intent(Intent.ACTION_MAIN).addCategory(cat)
                for (ri in pm.queryIntentActivities(intent, 0)) {
                    val ai = ri.activityInfo ?: continue
                    if (ai.packageName == ctx.packageName || found.containsKey(ai.packageName)) continue
                    val appInfo = ai.applicationInfo
                    found[ai.packageName] = AppInfo(
                        pkg = ai.packageName,
                        label = ri.loadLabel(pm).toString().trim(),
                        component = ComponentName(ai.packageName, ai.name),
                        hasBanner = ai.banner != 0 || appInfo.banner != 0,
                        isAudio = appInfo.category == ApplicationInfo.CATEGORY_AUDIO || ai.packageName in MUSIC_APPS,
                        isGame = appInfo.category == ApplicationInfo.CATEGORY_GAME,
                    )
                }
            }
            val list = found.values.sortedBy { it.label.lowercase() }
            if (frozen) return@launch
            _apps.value = list
            seedFavorites(list)
        }
    }

    /** First run: put the usual streaming apps in the dock so it isn't empty. */
    private fun seedFavorites(list: List<AppInfo>) {
        val cfg = App.config.value
        if (cfg.favoritesSeeded || list.isEmpty()) return
        val installed = list.map { it.pkg }.toSet()
        val picks = DEFAULT_FAVORITES.filter { it in installed }.take(8).ifEmpty { list.take(6).map { it.pkg } }
        App.config.update { it.copy(favorites = picks, favoritesSeeded = true) }
    }

    fun setForPreview(list: List<AppInfo>, banners: Map<String, Bitmap>) {
        frozen = true
        banners.forEach { (k, v) -> images.put(k, v) }
        _apps.value = list
    }

    fun find(pkg: String): AppInfo? = _apps.value.firstOrNull { it.pkg == pkg }

    fun labelFor(pkg: String): String = App.config.value.renamed[pkg] ?: find(pkg)?.label ?: pkg

    fun isInstalled(pkg: String): Boolean = try {
        pm.getApplicationInfo(pkg, 0); true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    fun launch(pkg: String): Boolean {
        val intent = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return try {
            ctx.startActivity(intent); true
        } catch (e: Exception) {
            false
        }
    }

    fun openAppInfo(pkg: String) {
        try {
            ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    /** The app's TV banner (16:9) if it has one, otherwise its icon. */
    suspend fun image(pkg: String): Bitmap? {
        images.get(pkg)?.let { return it }
        return loadImage(pkg)
    }

    private suspend fun loadImage(pkg: String): Bitmap? = withContext(Dispatchers.IO) {
        val app = find(pkg)
        val drawable: Drawable? = try {
            if (app != null) {
                val ai = pm.getActivityInfo(app.component, 0)
                ai.loadBanner(pm) ?: ai.applicationInfo.loadBanner(pm) ?: ai.loadIcon(pm)
            } else pm.getApplicationIcon(pkg)
        } catch (e: Exception) {
            null
        }
        val bmp = drawable?.let { toBitmap(it, if (app?.hasBanner == true) 320 else 192) } ?: return@withContext null
        images.put(pkg, bmp)
        bmp
    }

    suspend fun color(pkg: String): Int? {
        colors[pkg]?.let { return it }
        val bmp = image(pkg) ?: return null
        val c = withContext(Dispatchers.Default) {
            val p = Palette.from(bmp).maximumColorCount(16).generate()
            (p.vibrantSwatch ?: p.darkVibrantSwatch ?: p.dominantSwatch)?.rgb
        } ?: return null
        colors[pkg] = c
        return c
    }

    suspend fun imagePng(pkg: String): ByteArray? {
        val bmp = image(pkg) ?: return null
        return withContext(Dispatchers.IO) {
            ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        }
    }

    private fun toBitmap(d: Drawable, maxWidth: Int): Bitmap {
        if (d is BitmapDrawable && d.bitmap != null && d.bitmap.width <= maxWidth * 2) return d.bitmap
        val iw = d.intrinsicWidth.takeIf { it > 0 } ?: maxWidth
        val ih = d.intrinsicHeight.takeIf { it > 0 } ?: maxWidth
        val scale = maxWidth.toFloat() / iw
        val w = maxWidth
        val h = (ih * scale).toInt().coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        d.setBounds(0, 0, w, h)
        d.draw(c)
        return bmp
    }

    companion object {
        val MUSIC_APPS = listOf(
            "com.apple.android.music",
            "com.amazon.bueller.music",
            "com.amazon.mp3",
            "com.spotify.tv.android",
            "com.spotify.music",
            "com.pandora.android.gtv",
            "com.google.android.youtube.tvmusic",
            "com.sirius.android.everest",
            "com.tidal.android.tv",
            "com.iheartradio.tv",
        )
        val DEFAULT_FAVORITES = listOf(
            "com.netflix.ninja",
            "com.amazon.firebat",
            "com.amazon.avod",
            "com.amazon.firetv.youtube",
            "com.google.android.youtube.tv",
            "com.hulu.plus",
            "com.disney.disneyplus",
            "com.wbd.stream",
            "com.hbo.hbonow",
            "com.peacocktv.peacockandroid",
            "com.cbs.ott",
            "com.apple.atve.amazon.appletv",
            "com.espn.score_center",
            "com.apple.android.music",
            "com.plexapp.android",
        )
    }
}

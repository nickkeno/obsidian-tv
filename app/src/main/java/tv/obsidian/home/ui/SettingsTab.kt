package tv.obsidian.home.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tv.obsidian.home.App
import tv.obsidian.home.BuildConfig
import tv.obsidian.home.data.BUILT_IN_PHOTOS
import tv.obsidian.home.data.TileShape
import tv.obsidian.home.system.AdbStatus

private val IDLE_STEPS = listOf(15, 30, 45, 60, 120, 300, 0)
private val SCALE_STEPS = listOf(0.8f, 0.9f, 1f, 1.15f, 1.3f)

@Composable
fun SettingsTab(ui: UiModel) {
    val cfg by App.config.state.collectAsState()
    val status by App.system.status.collectAsState()
    val adb by App.adb.status.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { App.system.refreshStatus() }

    fun cycle(cur: Int, steps: List<Int>) = steps[(steps.indexOf(cur).coerceAtLeast(0) + 1) % steps.size]

    Row(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(8.dp, 8.dp, 24.dp, 48.dp)) {
            val up = App.updater.state.value
            if (up.available) item { UpdateRow(ui) }
            item { Group("Setup") }
            if (status.allGood && !busy) {
                item { Setting("Everything's set up", "✓", good = true) { App.system.refreshStatus() } }
            } else {
                item {
                    Setting(
                        if (busy) "Setting up… watch for \"Allow USB debugging?\"" else "Finish setup",
                        if (busy) "Up to a minute" else "Grants Home button, Now Playing and usage access",
                        highlight = true,
                    ) {
                        if (!busy) scope.launch {
                            busy = true
                            val report = runCatching { App.system.setupAll() }.getOrElse { listOf("Failed: ${it.message}") }
                            busy = false
                            ui.dialog = Dialog.Report("Setup", report)
                        }
                    }
                }
                if (!status.nowPlaying) item { Setting("Now Playing access", "Missing") { App.system.refreshStatus() } }
                if (!status.usage) item { Setting("Usage access", "Missing") { App.system.refreshStatus() } }
                if (!status.writeSecure) item {
                    Setting("ADB connection", when (val a = adb) {
                        is AdbStatus.Connected -> "Connected ✓"
                        is AdbStatus.Connecting -> "Trying… accept the pop-up"
                        is AdbStatus.Failed -> a.message
                        AdbStatus.Unknown -> "Press to test"
                    }) { scope.launch { App.adb.test(); App.system.refreshStatus() } }
                }
            }
            item {
                Setting("Home button opens Obsidian", onOff(cfg.homeHijack && status.homeButton) + if (cfg.homeHijack && !status.homeButton) " (needs setup)" else "") {
                    scope.launch {
                        val on = !(cfg.homeHijack && status.homeButton)
                        App.config.update { it.copy(homeHijack = on) }
                        runCatching { App.system.enableWatcher(on) }.onFailure { ui.dialog = Dialog.Report("Home button", listOf(it.message ?: "Failed")) }
                    }
                }
            }
            item {
                Setting("Screensaver", if (status.screensaver) "Obsidian" else "Amazon's") {
                    scope.launch {
                        val on = !status.screensaver
                        App.config.update { it.copy(replaceScreensaver = on) }
                        runCatching { App.system.setScreensaver(on) }.onFailure { ui.dialog = Dialog.Report("Screensaver", listOf(it.message ?: "Failed")) }
                    }
                }
            }

            item { Group("Clean screen") }
            item { Setting("Clean screen", onOff(cfg.clean.enabled)) { App.config.update { it.copy(clean = it.clean.copy(enabled = !it.clean.enabled)) } } }
            item { Setting("Comes back after", if (cfg.clean.idleSeconds == 0) "Never" else if (cfg.clean.idleSeconds < 60) "${cfg.clean.idleSeconds} sec" else "${cfg.clean.idleSeconds / 60} min") { App.config.update { it.copy(clean = it.clean.copy(idleSeconds = cycle(it.clean.idleSeconds, IDLE_STEPS))) } } }
            item { Setting("Start on the clean screen", onOff(cfg.clean.startInClean)) { App.config.update { it.copy(clean = it.clean.copy(startInClean = !it.clean.startInClean)) } } }
            item { Setting("Scores", onOff(cfg.clean.showScores)) { App.config.update { it.copy(clean = it.clean.copy(showScores = !it.clean.showScores)) } } }
            item { Setting("Weather", onOff(cfg.clean.showWeather)) { App.config.update { it.copy(clean = it.clean.copy(showWeather = !it.clean.showWeather)) } } }
            item { Setting("Daily quote", onOff(cfg.clean.showQuote)) { App.config.update { it.copy(clean = it.clean.copy(showQuote = !it.clean.showQuote)) } } }
            item { Setting("Record player when music plays", onOff(cfg.clean.vinylWhenPlaying)) { App.config.update { it.copy(clean = it.clean.copy(vinylWhenPlaying = !it.clean.vinylWhenPlaying)) } } }
            item { Setting("Keep the screen awake", onOff(cfg.clean.keepAwake)) { App.config.update { it.copy(clean = it.clean.copy(keepAwake = !it.clean.keepAwake)) } } }
            item { Setting("Preview it", "▶") { ui.clean = true } }

            item { Group("Photos") }
            item { Setting("Next photo", "${App.wallpapers.files().size + if (cfg.wallpaper.builtIn) BUILT_IN_PHOTOS.size else 0} photos") { scope.launch { App.wallpapers.next() } } }
            item { Setting("Follow what's live", onOff(cfg.wallpaper.gameDay)) { App.config.update { it.copy(wallpaper = it.wallpaper.copy(gameDay = !it.wallpaper.gameDay)) }; scope.launch { App.wallpapers.next() } } }
            item { Setting("Black & white", onOff(cfg.wallpaper.blackAndWhite)) { App.config.update { it.copy(wallpaper = it.wallpaper.copy(blackAndWhite = !it.wallpaper.blackAndWhite)) } } }
            item { Setting("Built-in sports photos", onOff(cfg.wallpaper.builtIn)) { App.config.update { it.copy(wallpaper = it.wallpaper.copy(builtIn = !it.wallpaper.builtIn)) }; scope.launch { App.wallpapers.next() } } }

            item { Group("Home & apps") }
            item { Setting("Home layout", when (cfg.layout) { tv.obsidian.home.data.HomeLayout.DOCK -> "Big preview"; tv.obsidian.home.data.HomeLayout.GRID -> "App grid"; else -> "Sidebar" }) { App.config.update { it.copy(layout = tv.obsidian.home.data.HomeLayout.entries[(it.layout.ordinal + 1) % tv.obsidian.home.data.HomeLayout.entries.size]) } } }
            item { Setting("Tile size", "${(cfg.tileScale * 100).toInt()}%") { App.config.update { c -> c.copy(tileScale = SCALE_STEPS[(SCALE_STEPS.indexOfFirst { kotlin.math.abs(it - c.tileScale) < 0.01f } + 1) % SCALE_STEPS.size]) } } }
            item { Setting("Tile shape", cfg.tileShape.name.lowercase().replaceFirstChar { it.uppercase() }) { App.config.update { it.copy(tileShape = TileShape.entries[(it.tileShape.ordinal + 1) % TileShape.entries.size]) } } }
            item { Setting("Clock", if (cfg.use24h) "24-hour" else "12-hour") { App.config.update { it.copy(use24h = !it.use24h) } } }
            item { Setting("Temperature", if (cfg.fahrenheit) "°F" else "°C") { App.config.update { it.copy(fahrenheit = !it.fahrenheit) } } }

            item { Group("TV") }
            item { Setting("Inputs & Amazon home", "HDMI, Live TV") { App.system.openAmazonHome() } }
            item { Setting("Fire TV settings", "›") { App.system.openFireSettings() } }
            item { Setting("Remove Amazon bloat", "›") { ui.dialog = Dialog.Debloat } }
            item { Setting("Restore points", "›") { ui.dialog = Dialog.Restore } }
            item {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                Setting("Spotify check", "›") { ui.dialog = Dialog.Report("Spotify check", tv.obsidian.home.data.Spotify.check(ctx)) }
            }
            if (!up.available) item { UpdateRow(ui) }
        }
        Spacer(Modifier.width(24.dp))
        PhonePanel()
    }
}

private fun onOff(b: Boolean) = if (b) "On" else "Off"

@Composable
private fun Group(name: String) {
    T(name, Obs.H2.copy(fontSize = 26.sp), Modifier.padding(top = 22.dp, bottom = 4.dp, start = 4.dp))
}

@Composable
private fun UpdateRow(ui: UiModel) {
    val up by App.updater.state.collectAsState()
    val scope = rememberCoroutineScope()
    Setting(
        if (up.available) "Update to ${up.latest}" else "Check for updates",
        up.message ?: "Version ${BuildConfig.VERSION_NAME}",
        highlight = up.available,
    ) {
        if (!up.busy) scope.launch {
            if (up.available) {
                val r = App.updater.install()
                if (r != "Installed") ui.dialog = Dialog.Report("Update", listOf(r))
            } else App.updater.check()
        }
    }
}

/** One row: the setting on the left, its value on the right. On/Off values are colored so they read at a glance. */
@Composable
private fun Setting(title: String, value: String, highlight: Boolean = false, good: Boolean = false, onClick: () -> Unit) {
    Tile(onClick, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), focusedScale = 1.02f, idle = if (highlight) Obs.Accent.copy(alpha = 0.3f) else Obs.Glass) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 17.dp), verticalAlignment = Alignment.CenterVertically) {
            T(title, Obs.H3.copy(fontSize = 22.sp), Modifier.weight(1f))
            Spacer(Modifier.width(16.dp))
            val color = when {
                good || value == "On" || value.endsWith("✓") -> Obs.Good
                value == "Off" -> Obs.Faint
                else -> Obs.Dim
            }
            T(value, Obs.Body.copy(fontSize = 20.sp, color = color, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.End), Modifier.weight(0.8f), maxLines = 2)
        }
    }
}

@Composable
private fun PhonePanel() {
    val url = remember { App.server.url() }
    val qr by produceState<Bitmap?>(null, url) { value = withContext(Dispatchers.Default) { url?.let { qrBitmap(it, 480) } } }
    Glass(Modifier.width(380.dp)) {
        Label("Phone setup")
        Spacer(Modifier.height(8.dp))
        T("Scan with your phone camera", Obs.H3)
        T("Rearrange apps, upload wallpapers, pick teams, set your city, manage Cinema, back up.", Obs.Small, maxLines = 4)
        Spacer(Modifier.height(16.dp))
        val b = qr
        if (b != null) Image(b.asImageBitmap(), "QR code", Modifier.size(300.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(10.dp))
        else T("No network. Connect the TV to Wi-Fi.", Obs.Body, maxLines = 3)
        Spacer(Modifier.height(12.dp))
        T(url ?: "", Obs.Small, maxLines = 2)
        T("Phone and TV need to be on the same Wi-Fi.", Obs.Small, maxLines = 2)
    }
}

fun qrBitmap(text: String, size: Int): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val px = IntArray(size * size) { i -> if (m.get(i % size, i / size)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
}

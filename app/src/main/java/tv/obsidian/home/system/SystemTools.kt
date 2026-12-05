package tv.obsidian.home.system

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import tv.obsidian.home.App
import tv.obsidian.home.data.JsonStore
import tv.obsidian.home.data.json
import java.io.File

data class BloatItem(val pkg: String, val title: String, val why: String, val group: String)

/** Conservative list. Nothing here runs your TV inputs, Wi-Fi, remote, Alexa or apps. Everything is reversible. */
val BLOAT = listOf(
    BloatItem("com.amazon.kso", "Sponsored content", "Ads and sponsored rows on Amazon screens and the screensaver.", "Ads"),
    BloatItem("com.amazon.alexashopping", "Shopping prompts", "Amazon shopping suggestions.", "Ads"),
    BloatItem("com.amazon.device.software.ota", "System updates", "Amazon auto-updates. Updates can break the Home button takeover.", "Updates"),
    BloatItem("com.amazon.device.software.ota.override", "Update override", "Part of Amazon's updater.", "Updates"),
    BloatItem("com.amazon.tv.forcedotaupdater.v2", "Forced updater", "Forces updates on a schedule.", "Updates"),
    BloatItem("com.amazon.device.crashmanager", "Crash reports", "Sends crash reports to Amazon.", "Tracking"),
    BloatItem("com.amazon.client.metrics", "Usage metrics", "Sends usage data to Amazon.", "Tracking"),
    BloatItem("com.amazon.client.metrics.api", "Usage metrics API", "Sends usage data to Amazon.", "Tracking"),
    BloatItem("com.amazon.dp.logger", "Device logger", "Device logging for Amazon.", "Tracking"),
    BloatItem("com.amazon.ags.app", "GameCircle", "Old Amazon game service nobody uses.", "Extras"),
)

@Serializable
data class SystemState(
    val disabledByUs: List<String> = emptyList(),
    val screensaverOriginal: String? = null,
    val screensaverSaved: Boolean = false,
)

@Serializable
data class RestorePoint(
    val id: String,
    val created: Long,
    val label: String,
    val config: String,
    val disabled: List<String>,
)

data class SetupStatus(
    val adbOk: Boolean = false,
    val writeSecure: Boolean = false,
    val homeButton: Boolean = false,
    val nowPlaying: Boolean = false,
    val usage: Boolean = false,
    val screensaver: Boolean = false,
) {
    val allGood get() = homeButton && nowPlaying && usage
}

class SystemTools(private val ctx: Context) {
    private val pkg = ctx.packageName
    private val cr = ctx.contentResolver
    val state = JsonStore(File(ctx.filesDir, "system.json"), SystemState.serializer()) { SystemState() }
    private val restoreDir = File(ctx.filesDir, "restore").apply { mkdirs() }

    private val _status = MutableStateFlow(SetupStatus())
    val status: StateFlow<SetupStatus> = _status

    val watcherComponent = ComponentName(ctx, HomeWatcherService::class.java).flattenToString()
    private val dreamComponent = ComponentName(ctx, ObsidianDream::class.java).flattenToString()
    private val listenerComponent = ComponentName(ctx, MediaListenerService::class.java).flattenToString()

    // ------------------------------------------------------------------ status

    fun canWriteSecure() = ctx.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun secure(key: String): String? = try {
        Settings.Secure.getString(cr, key)
    } catch (e: Exception) {
        null
    }

    fun refreshStatus(adbOk: Boolean = _status.value.adbOk): SetupStatus {
        val s = SetupStatus(
            adbOk = adbOk,
            writeSecure = canWriteSecure(),
            homeButton = secure(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)?.contains(watcherComponent) == true,
            nowPlaying = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(pkg),
            usage = App.cinema.hasUsageAccess(),
            screensaver = secure("screensaver_components")?.contains(pkg) == true,
        )
        _status.value = s
        return s
    }

    // ------------------------------------------------------------------ one-button setup

    /** Grants everything Obsidian needs through the TV's own ADB. Returns a human-readable report. */
    suspend fun setupAll(): List<String> {
        val report = mutableListOf<String>()
        val adb = App.adb
        if (!adb.test()) {
            refreshStatus(adbOk = false)
            // Fire OS 8.1 hangs up on ADB from the TV to itself. A one-time grant from a computer
            // (README: "Setup from a laptop") gives WRITE_SECURE_SETTINGS, which covers the rest.
            if (!canWriteSecure()) {
                return listOf(
                    "This TV blocks apps from using ADB on themselves.",
                    "Do the one-time laptop setup (README: Setup from a laptop), then press Set up everything again.",
                    (adb.status.value as? AdbStatus.Failed)?.message ?: "",
                ).filter { it.isNotBlank() }
            }
            return setupWithoutAdb()
        }
        report += "Connected to ADB"
        adb.shell("pm grant $pkg android.permission.WRITE_SECURE_SETTINGS").let { report += if (it.isBlank()) "Settings permission granted" else "Settings permission: $it" }
        adb.shell("appops set $pkg REQUEST_INSTALL_PACKAGES allow")
        adb.shell("appops set $pkg SYSTEM_ALERT_WINDOW allow").let { report += if (it.isBlank()) "Open-at-boot permission granted" else "Open at boot: $it" }
        adb.shell("appops set $pkg GET_USAGE_STATS allow").let { report += if (it.isBlank()) "Usage access granted (Jump back in row)" else "Usage access: $it" }
        adb.shell("cmd notification allow_listener $listenerComponent").let { report += if (it.isBlank()) "Now Playing access granted" else "Now Playing: $it" }
        adb.shell("dumpsys deviceidle whitelist +$pkg")
        if (App.config.value.homeHijack) {
            enableWatcher(true)
            report += "Home button takeover on"
        }
        if (App.config.value.replaceScreensaver) {
            setScreensaver(true)
            report += "Screensaver replaced"
        }
        App.nowPlaying.refresh()
        App.cinema.refreshRecent()
        refreshStatus(adbOk = true)
        return report
    }

    /** Everything that only needs WRITE_SECURE_SETTINGS (granted once from a laptop). */
    private suspend fun setupWithoutAdb(): List<String> {
        val report = mutableListOf("Using the laptop-granted permission (ADB from the TV itself is blocked)")
        val cfg = App.config.value
        if (cfg.homeHijack) { enableWatcher(true); report += "Home button takeover on" }
        if (cfg.replaceScreensaver) { setScreensaver(true); report += "Screensaver replaced" }
        enableListener()
        App.nowPlaying.refresh()
        App.cinema.refreshRecent()
        val st = refreshStatus(adbOk = false)
        report += if (st.nowPlaying) "Now Playing access on" else "Now Playing: couldn't switch on"
        report += if (st.usage) "Usage access on" else "Usage access: missing (run the laptop commands again)"
        if (!android.provider.Settings.canDrawOverlays(ctx)) report += "Open at boot: missing (run the laptop commands again)"
        return report
    }

    /** Adds Obsidian's media listener to the secure setting Android reads notification listeners from. */
    private fun enableListener() {
        if (!canWriteSecure()) return
        val key = "enabled_notification_listeners"
        val parts = secure(key).orEmpty().split(':').filter { it.isNotBlank() }
        if (listenerComponent in parts) return
        try {
            Settings.Secure.putString(cr, key, (parts + listenerComponent).joinToString(":"))
        } catch (e: Exception) {
            EventLog.add("listener: ${e.message}")
        }
    }

    /** Called at app start and boot: Fire OS sometimes switches accessibility services off after updates. */
    suspend fun selfHeal() {
        refreshStatus()
        if (!canWriteSecure()) return
        val cfg = App.config.value
        if (cfg.homeHijack && !_status.value.homeButton) enableWatcher(true)
        if (cfg.replaceScreensaver && !_status.value.screensaver) setScreensaver(true)
        if (!_status.value.nowPlaying) enableListener()
        // Installs from before 1.0.1 never got this; ADB was already allowed during their setup.
        if (cfg.homeHijack && !android.provider.Settings.canDrawOverlays(ctx) && App.adb.status.value !is AdbStatus.Failed) {
            try {
                App.adb.shell("appops set $pkg SYSTEM_ALERT_WINDOW allow")
                EventLog.add("Granted open-at-boot permission")
            } catch (e: Exception) {
                EventLog.add("Open-at-boot permission: ${e.message}")
            }
        }
        refreshStatus()
    }

    suspend fun enableWatcher(on: Boolean) {
        val current = secure(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val parts = current.split(':').filter { it.isNotBlank() && it != watcherComponent }.toMutableList()
        if (on) parts += watcherComponent
        val value = parts.joinToString(":")
        if (canWriteSecure()) {
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, value)
            if (on) Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        } else {
            App.adb.shell("settings put secure enabled_accessibility_services '${value}'")
            if (on) App.adb.shell("settings put secure accessibility_enabled 1")
        }
        refreshStatus()
    }

    suspend fun setScreensaver(on: Boolean) {
        val st = state.value
        if (on) {
            val current = secure("screensaver_components")
            if (!st.screensaverSaved && current?.contains(pkg) != true) {
                state.update { it.copy(screensaverOriginal = current, screensaverSaved = true) }
            }
            putSecure("screensaver_components", dreamComponent)
            putSecure("screensaver_enabled", "1")
        } else if (st.screensaverSaved) {
            putSecure("screensaver_components", st.screensaverOriginal ?: "")
        }
        refreshStatus()
    }

    private suspend fun putSecure(key: String, value: String) {
        if (canWriteSecure()) {
            try {
                Settings.Secure.putString(cr, key, value)
                return
            } catch (_: Exception) {
            }
        }
        App.adb.shell("settings put secure $key '${value}'")
    }

    // ------------------------------------------------------------------ debloat

    fun isPresent(p: String) = try {
        ctx.packageManager.getApplicationInfo(p, PackageManager.MATCH_DISABLED_COMPONENTS); true
    } catch (e: Exception) {
        false
    }

    fun isDisabled(p: String): Boolean = try {
        val s = ctx.packageManager.getApplicationEnabledSetting(p)
        s == PackageManager.COMPONENT_ENABLED_STATE_DISABLED || s == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
    } catch (e: Exception) {
        false
    }

    /** Disables (never uninstalls) a package. Returns null on success or the error text. */
    suspend fun disable(p: String): String? {
        require(BLOAT.any { it.pkg == p }) { "Not on the debloat list" }
        if (state.value.disabledByUs.isEmpty() || listRestorePoints().isEmpty()) createRestorePoint("Before debloat")
        val out = App.adb.shell("pm disable-user --user 0 $p")
        return if (out.contains("disabled", true) && !out.contains("exception", true)) {
            state.update { it.copy(disabledByUs = (it.disabledByUs + p).distinct()) }
            null
        } else out.ifBlank { "No answer from the TV" }
    }

    suspend fun enable(p: String): String? {
        val out = App.adb.shell("pm enable $p")
        return if (out.contains("enabled", true) && !out.contains("exception", true)) {
            state.update { it.copy(disabledByUs = it.disabledByUs - p) }
            null
        } else out.ifBlank { "No answer from the TV" }
    }

    // ------------------------------------------------------------------ restore points

    fun listRestorePoints(): List<RestorePoint> = restoreDir.listFiles()?.mapNotNull {
        runCatching { json.decodeFromString(RestorePoint.serializer(), it.readText()) }.getOrNull()
    }?.sortedByDescending { it.created } ?: emptyList()

    fun createRestorePoint(label: String): RestorePoint {
        val rp = RestorePoint(
            id = System.currentTimeMillis().toString(),
            created = System.currentTimeMillis(),
            label = label,
            config = App.config.encode(),
            disabled = state.value.disabledByUs,
        )
        File(restoreDir, "${rp.id}.json").writeText(json.encodeToString(RestorePoint.serializer(), rp))
        // Keep the 15 newest.
        listRestorePoints().drop(15).forEach { File(restoreDir, "${it.id}.json").delete() }
        return rp
    }

    fun importRestorePoint(text: String): RestorePoint {
        val rp = json.decodeFromString(RestorePoint.serializer(), text)
        File(restoreDir, "${rp.id}.json").writeText(text)
        return rp
    }

    suspend fun restore(id: String): List<String> {
        val rp = listRestorePoints().firstOrNull { it.id == id } ?: return listOf("Restore point not found")
        val report = mutableListOf<String>()
        App.config.replace(App.config.decode(rp.config))
        report += "Settings restored"
        val now = state.value.disabledByUs
        for (p in now - rp.disabled.toSet()) report += "Re-enable $p: ${enable(p) ?: "ok"}"
        for (p in rp.disabled - now.toSet()) report += "Disable $p: ${disable(p) ?: "ok"}"
        return report
    }

    /** Puts the TV back the way Amazon shipped it (apart from Obsidian still being installed). */
    suspend fun undoEverything(): List<String> {
        val report = mutableListOf<String>()
        createRestorePoint("Before undo everything")
        for (p in state.value.disabledByUs) report += "Re-enable $p: ${runCatching { enable(p) }.getOrElse { it.message } ?: "ok"}"
        runCatching { setScreensaver(false) }.onSuccess { report += "Amazon screensaver restored" }
        runCatching { enableWatcher(false) }.onSuccess { report += "Home button back to Amazon" }
        App.config.update { it.copy(homeHijack = false, replaceScreensaver = false) }
        return report
    }

    // ------------------------------------------------------------------ navigation helpers

    /** Lets Amazon's home screen through for a while (for HDMI inputs and TV settings). */
    @Volatile
    var bypassUntil = 0L

    fun openAmazonHome() {
        bypassUntil = System.currentTimeMillis() + 10 * 60_000L
        val launcher = App.config.value.amazonLaunchers.firstOrNull() ?: "com.amazon.tv.launcher"
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(launcher).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val fallback = ctx.packageManager.getLaunchIntentForPackage(launcher)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(home)
        } catch (e: Exception) {
            fallback?.let { runCatching { ctx.startActivity(it) } }
        }
    }

    fun openFireSettings() {
        runCatching { ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

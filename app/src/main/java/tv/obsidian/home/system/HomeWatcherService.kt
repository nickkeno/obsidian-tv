package tv.obsidian.home.system

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import tv.obsidian.home.App
import tv.obsidian.home.ui.MainActivity

/**
 * Fire OS won't let you pick a different home app, so this watches for Amazon's launcher coming to the
 * front (which is what the Home button does) and immediately opens Obsidian instead. It only reads the
 * package/class of the window on screen.
 */
class HomeWatcherService : AccessibilityService() {
    private val activityCache = HashMap<String, Boolean>()
    private var lastLaunch = 0L

    override fun onServiceConnected() {
        EventLog.add("Home watcher connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString() ?: ""
        val cfg = App.config.value
        val isActivity = isActivity(pkg, cls)
        if (isActivity) EventLog.add("window: $pkg/$cls")
        if (pkg == packageName) return

        val system = App.system
        if (pkg in cfg.amazonLaunchers) {
            if (!cfg.homeHijack || !isActivity) return
            if (System.currentTimeMillis() < system.bypassUntil) return
            val now = System.currentTimeMillis()
            if (now - lastLaunch < 600) return
            lastLaunch = now
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                    .putExtra(MainActivity.EXTRA_FROM_HOME, true)
            )
        } else if (isActivity && pkg != "com.android.systemui" && !pkg.startsWith("com.amazon.tv.settings")) {
            // You left Amazon's home for an input or an app: next Home press comes back to Obsidian.
            system.bypassUntil = 0L
        }
    }

    /** Only real activities count; popups and overlays inside Amazon's launcher are left alone. */
    private fun isActivity(pkg: String, cls: String): Boolean {
        if (cls.isEmpty()) return false
        val key = "$pkg/$cls"
        return activityCache.getOrPut(key) {
            try {
                packageManager.getActivityInfo(ComponentName(pkg, cls), 0); true
            } catch (e: Exception) {
                false
            }
        }
    }

    override fun onInterrupt() {}
}

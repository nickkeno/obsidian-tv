package tv.obsidian.home.system

import android.accessibilityservice.AccessibilityService
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import tv.obsidian.home.App
import tv.obsidian.home.ui.MainActivity

/**
 * Fire OS won't let you pick a different home app, so this watches for Amazon's launcher coming to the
 * front (which is what the Home button does) and immediately opens Obsidian instead. It only reads the
 * package/class of the window on screen.
 *
 * Two cases never produce a window event: at boot Amazon's home is already up before this service
 * starts, and waking from standby can resume it silently. For those it checks what's in front
 * (from usage stats) when it connects and whenever the screen turns on.
 */
class HomeWatcherService : AccessibilityService() {
    private val activityCache = HashMap<String, Boolean>()
    private var lastLaunch = 0L
    private val main = Handler(Looper.getMainLooper())

    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            EventLog.add("Screen on")
            main.postDelayed({ checkFront("wake", launchIfUnknown = true) }, 1500)
        }
    }

    override fun onServiceConnected() {
        val uptimeMin = SystemClock.elapsedRealtime() / 60000
        EventLog.add("Home watcher connected (uptime ${uptimeMin}m)")
        registerReceiver(screenOn, IntentFilter(Intent.ACTION_SCREEN_ON))
        // Just booted (or the watcher was just switched on): take over if Amazon's home is showing.
        main.postDelayed({ checkFront("connect", launchIfUnknown = uptimeMin < 5) }, 2000)
        main.postDelayed({ checkFront("connect+8s", launchIfUnknown = false) }, 8000)
    }

    override fun onDestroy() {
        try { unregisterReceiver(screenOn) } catch (_: Exception) {}
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString() ?: ""
        val cfg = App.config.value
        val isActivity = isActivity(pkg, cls)
        if (isActivity) EventLog.add("window: $pkg/$cls")
        if (pkg == packageName) return

        if (pkg in cfg.amazonLaunchers) {
            if (isActivity) takeOver("home button")
        } else if (isActivity && pkg != "com.android.systemui" && !pkg.startsWith("com.amazon.tv.settings")) {
            // You left Amazon's home for an input or an app: next Home press comes back to Obsidian.
            App.system.bypassUntil = 0L
        }
    }

    private fun checkFront(why: String, launchIfUnknown: Boolean) {
        val front = frontPackage()
        EventLog.add("Front check ($why): ${front ?: "unknown"}")
        when {
            front == null -> if (launchIfUnknown) takeOver(why)
            front in App.config.value.amazonLaunchers -> takeOver(why)
        }
    }

    private fun takeOver(why: String) {
        val cfg = App.config.value
        if (!cfg.homeHijack) return
        val now = System.currentTimeMillis()
        if (now < App.system.bypassUntil) return
        if (now - lastLaunch < 600) return
        lastLaunch = now
        EventLog.add("Opening Obsidian ($why)")
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(MainActivity.EXTRA_FROM_HOME, true)
        )
    }

    /** The package of the last activity that came to the front, or null without usage access / history. */
    private fun frontPackage(): String? = try {
        val usm = getSystemService(UsageStatsManager::class.java)
        val end = System.currentTimeMillis()
        val events = usm.queryEvents(end - 6 * 60 * 60 * 1000L, end)
        val e = UsageEvents.Event()
        var last: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) last = e.packageName
        }
        last
    } catch (e: Exception) {
        null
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

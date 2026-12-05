package tv.obsidian.home.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.obsidian.home.App
import tv.obsidian.home.ui.MainActivity

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        EventLog.add("Boot: ${intent.action}")
        // Starting the process brings up the phone server, scores and weather; selfHeal re-arms the Home button.
        val pending = goAsync()
        App.scope.launch {
            try {
                App.system.selfHeal()
            } finally {
                pending.finish()
            }
        }
        // Open Obsidian straight away. Android only allows this from the background when the app may
        // draw over other apps (Set up everything grants that); the Home watcher covers it otherwise.
        if (App.config.value.homeHijack && Settings.canDrawOverlays(context)) {
            App.scope.launch {
                delay(1500)
                try {
                    context.applicationContext.startActivity(
                        Intent(context, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            .putExtra(MainActivity.EXTRA_FROM_HOME, true)
                    )
                    EventLog.add("Boot: opened Obsidian")
                } catch (e: Exception) {
                    EventLog.add("Boot: couldn't open Obsidian: ${e.message}")
                }
            }
        }
    }
}

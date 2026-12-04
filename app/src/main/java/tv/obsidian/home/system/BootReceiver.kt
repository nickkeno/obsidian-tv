package tv.obsidian.home.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.launch
import tv.obsidian.home.App

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Starting the process brings up the phone server, scores and weather; selfHeal re-arms the Home button.
        val pending = goAsync()
        App.scope.launch {
            try {
                App.system.selfHeal()
            } finally {
                pending.finish()
            }
        }
    }
}

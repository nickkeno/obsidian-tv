package tv.obsidian.home.system

import android.service.notification.NotificationListenerService
import tv.obsidian.home.App

/** Exists only so Android lets Obsidian read media sessions for Now Playing. */
class MediaListenerService : NotificationListenerService() {
    override fun onListenerConnected() {
        App.nowPlaying.refresh()
    }
}

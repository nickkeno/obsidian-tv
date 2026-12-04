package tv.obsidian.home.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import tv.obsidian.home.App

const val APPLE_MUSIC = "com.apple.android.music"

@Composable
fun MusicTab(ui: UiModel) {
    val cfg by App.config.state.collectAsState()
    val np by App.nowPlaying.state.collectAsState()
    val apps by App.apps.apps.collectAsState()
    val ctx = LocalContext.current
    val music = remember(apps, cfg.musicApp) {
        val audio = apps.filter { it.isAudio }.map { it.pkg }
        (listOf(cfg.musicApp, APPLE_MUSIC).filter { p -> apps.any { it.pkg == p } } + audio).distinct()
    }
    Column(Modifier.fillMaxSize()) {
        val n = np
        if (n != null) NowPlayingCard(n, Modifier.width(900.dp), controls = true, large = true)
        else Hint(
            if (App.nowPlaying.hasAccess) "Nothing playing. Start something in Apple Music and it shows up here with controls."
            else "Run Settings ▸ Set up everything so Obsidian can show what's playing.",
            Modifier.width(800.dp),
        )
        Spacer(Modifier.height(34.dp))
        SectionTitle("Music apps")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(22.dp), contentPadding = PaddingValues(12.dp)) {
            items(music, key = { it }) { p ->
                AppTile(p, 230.dp, shapeFor(cfg.tileShape), { ui.launch(p) }, { ui.dialog = Dialog.AppMenu(p) }, { if (it) ui.focusApp(p) })
            }
            if (apps.none { it.pkg == APPLE_MUSIC }) item {
                Tile({
                    // Amazon Appstore page for Apple Music.
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("amzn://apps/android?p=$APPLE_MUSIC")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }, Modifier.width(230.dp).height(130.dp)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        T("", Obs.H1)
                        T("Get Apple Music", Obs.H3)
                    }
                }
            }
        }
    }
}

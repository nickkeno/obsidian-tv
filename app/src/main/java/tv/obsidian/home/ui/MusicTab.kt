package tv.obsidian.home.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.obsidian.home.App

const val SPOTIFY = "com.spotify.tv.android"

@Composable
fun MusicTab(ui: UiModel) {
    val cfg by App.config.state.collectAsState()
    val np by App.nowPlaying.state.collectAsState()
    val apps by App.apps.apps.collectAsState()
    val ctx = LocalContext.current
    val hasSpotify = apps.any { it.pkg == SPOTIFY }
    val music = remember(apps, cfg.musicApp) {
        val audio = apps.filter { it.isAudio }.map { it.pkg }
        (listOf(SPOTIFY, cfg.musicApp).filter { p -> apps.any { it.pkg == p } } + audio).distinct()
    }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.Top) {
            val n = np
            if (n != null) {
                Column {
                    NowPlayingCard(n, Modifier.width(900.dp), controls = true, large = true)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Pill("◉  Vinyl") { ui.player = PlayerMode.VINYL }
                        Pill("≡  Lyrics") { ui.player = PlayerMode.LYRICS }
                    }
                }
            } else {
                Hint(
                    if (App.nowPlaying.hasAccess) "Nothing playing. Start a playlist in Spotify and press Home: the record player shows up here and on the clean screen."
                    else "Run Settings ▸ Set up everything so Obsidian can see what's playing.",
                    Modifier.width(900.dp),
                )
            }
            Spacer(Modifier.width(40.dp))
            Glass(Modifier.width(620.dp), RoundedCornerShape(20.dp)) {
                Label("Your Apple Music playlists on Spotify")
                Spacer(Modifier.height(10.dp))
                listOf(
                    "1. On your phone, go to tunemymusic.com",
                    "2. From: Apple Music  ▸  To: Spotify",
                    "3. Pick your playlists and start the transfer",
                    "4. Open Spotify here: they're in Your Library",
                ).forEach { T(it, Obs.Body.copy(fontSize = 17.sp), maxLines = 2) }
                Spacer(Modifier.height(8.dp))
                T("Added songs in Apple Music later? Run the transfer again.", Obs.Small, maxLines = 2)
            }
        }
        Spacer(Modifier.height(34.dp))
        SectionTitle("Music apps")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(22.dp), contentPadding = PaddingValues(12.dp)) {
            if (!hasSpotify) item {
                Tile({
                    // Amazon Appstore page for Spotify.
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("amzn://apps/android?p=$SPOTIFY")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }, Modifier.width(230.dp).height(130.dp), idle = Obs.Accent.copy(alpha = 0.3f)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        T("♫", Obs.H1)
                        T("Get Spotify", Obs.H3)
                    }
                }
            }
            items(music, key = { it }) { p ->
                AppTile(p, 230.dp, shapeFor(cfg.tileShape), { ui.launch(p) }, { ui.dialog = Dialog.AppMenu(p) }, { if (it) ui.focusApp(p) })
            }
        }
    }
}

package tv.obsidian.home.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.obsidian.home.App
import tv.obsidian.home.data.weatherEmoji

/** The default screen: wallpaper, big clock, date, weather, live scores. Any button opens the home page. */
@Composable
fun CleanScreen(showHint: Boolean = true) {
    val cfg by App.config.state.collectAsState()
    val now = rememberNow()
    val weather by App.weather.state.collectAsState()
    val sports by App.sports.state.collectAsState()
    val np by App.nowPlaying.state.collectAsState()
    val games = remember(sports, cfg.sports) { App.sports.headline(4) }
    val (time, ampm) = clockText(now, cfg.use24h)

    Box(Modifier.fillMaxSize().padding(horizontal = 72.dp, vertical = 56.dp)) {
        // Weather, top left.
        val w = weather
        if (cfg.clean.showWeather && w != null) {
            Column(Modifier.align(Alignment.TopStart)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(w.emoji, Obs.H1.copy(fontSize = 48.sp))
                    Spacer(Modifier.width(14.dp))
                    Column {
                        T("${w.temp}${w.unit}", Obs.H1.copy(fontSize = 44.sp))
                        T("${w.text} • H ${w.hi}° L ${w.lo}° • ${w.place}", Obs.Body)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                    w.days.drop(1).take(4).forEach { d ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            T(d.day, Obs.Small)
                            T(weatherEmoji(d.code), Obs.H3)
                            T("${d.hi}° / ${d.lo}°", Obs.Small)
                        }
                    }
                }
            }
        } else if (cfg.clean.showWeather && cfg.place == null) {
            T("Set your city from your phone (Settings ▸ Phone setup) to see weather", Obs.Small, Modifier.align(Alignment.TopStart))
        }

        // Clock + date, bottom left.
        Column(Modifier.align(Alignment.BottomStart)) {
            Row(verticalAlignment = Alignment.Bottom) {
                T(time, Obs.Huge)
                if (ampm.isNotEmpty()) T(ampm, Obs.H1.copy(fontSize = 38.sp), Modifier.padding(start = 10.dp, bottom = 34.dp))
            }
            T(dateText(now), Obs.H1.copy(fontSize = 30.sp, color = Obs.Dim), Modifier.padding(start = 6.dp))
        }

        // Scores, right side.
        if (cfg.clean.showScores && games.isNotEmpty()) {
            Column(Modifier.align(Alignment.TopEnd), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.End) {
                Label(if (games.any { it.live }) "Live now" else "Your teams")
                games.forEach { ScoreCard(it, favorite = it.hasTeam(cfg.sports.favoriteTeams), use24 = cfg.use24h) }
            }
        }

        // Now playing, bottom right.
        val n = np
        if (cfg.clean.showNowPlaying && n != null) {
            Glass(Modifier.align(Alignment.BottomEnd).widthIn(max = 420.dp), RoundedCornerShape(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (n.art != null) Image(n.art.asImageBitmap(), null, Modifier.size(54.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        T(if (n.playing) "♪ ${n.title}" else "Paused: ${n.title}", Obs.H3.copy(fontSize = 17.sp))
                        T(n.artist, Obs.Small)
                    }
                }
            }
        }

        if (showHint) {
            val pulse by rememberInfiniteTransition(label = "hint").animateFloat(0.25f, 0.7f, infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "a")
            T("Press any button", Obs.Small.copy(fontWeight = FontWeight.Medium), Modifier.align(Alignment.BottomCenter).alpha(pulse))
        }
    }
}

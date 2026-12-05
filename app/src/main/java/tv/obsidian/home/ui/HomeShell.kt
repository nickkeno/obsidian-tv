package tv.obsidian.home.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.compose.foundation.BorderStroke
import tv.obsidian.home.App

@Composable
fun HomeShell(ui: UiModel) {
    val cfg by App.config.state.collectAsState()
    val weather by App.weather.state.collectAsState()
    val now = rememberNow()
    Column(Modifier.fillMaxSize().padding(start = 56.dp, end = 56.dp, top = 28.dp)) {
        Box(Modifier.fillMaxWidth().height(64.dp)) {
            weather?.let { T("${it.emoji} ${it.temp}°", Obs.H3.copy(fontSize = 24.sp), Modifier.align(Alignment.CenterStart)) }
            TabBar(ui, Modifier.align(Alignment.Center))
            val (time, ampm) = clockText(now, cfg.use24h)
            T("$time $ampm".trim(), Obs.Date.copy(fontSize = 34.sp), Modifier.align(Alignment.CenterEnd))
        }
        Spacer(Modifier.height(18.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // Slide in from the side you moved toward.
            AnimatedContent(
                ui.tab,
                transitionSpec = {
                    val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                    (slideInHorizontally(tween(320)) { it / 10 * dir } + fadeIn(tween(320))) togetherWith
                        (slideOutHorizontally(tween(240)) { -it / 10 * dir } + fadeOut(tween(200)))
                },
                label = "tab",
            ) { tab ->
                when (tab) {
                    Tab.HOME -> HomeTab(ui)
                    Tab.CINEMA -> CinemaTab(ui)
                    Tab.SPORTS -> SportsTab(ui)
                    Tab.MUSIC -> MusicTab(ui)
                    Tab.APPS -> AppsTab(ui)
                    Tab.SETTINGS -> SettingsTab(ui)
                }
            }
        }
    }
    Dialogs(ui)
}

/** Home · Cinema · Sports · Music · Apps · gear. Moving across doesn't switch tabs; pressing OK does. */
@Composable
private fun TabBar(ui: UiModel, modifier: Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(Color(0x8C141414)).border(1.dp, Obs.Edge, RoundedCornerShape(50)).padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tab.entries.forEach { t ->
            val selected = ui.tab == t
            val shape = RoundedCornerShape(50)
            Surface(
                onClick = { if (ui.tab != t) { ui.tab = t; ui.tint = null; ui.focusedTitle = null } },
                shape = ClickableSurfaceDefaults.shape(shape),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = if (selected) Color.White else Color.Transparent,
                    contentColor = if (selected) Color.Black else Obs.Dim,
                    focusedContainerColor = if (selected) Color.White else Color(0x40FFFFFF),
                    focusedContentColor = if (selected) Color.Black else Color.White,
                ),
                border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = shape)),
            ) {
                if (t == Tab.SETTINGS) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { GearIcon(if (selected) Color.Black else Color.White) }
                else androidx.tv.material3.Text(t.label, style = Obs.H3.copy(fontSize = 21.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = androidx.compose.ui.graphics.Color.Unspecified), modifier = Modifier.padding(horizontal = 24.dp, vertical = 11.dp))
            }
        }
    }
}

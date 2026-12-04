package tv.obsidian.home.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.obsidian.home.App

@Composable
fun HomeShell(ui: UiModel) {
    val cfg by App.config.state.collectAsState()
    val weather by App.weather.state.collectAsState()
    val now = rememberNow()
    Column(Modifier.fillMaxSize().padding(start = 56.dp, end = 56.dp, top = 30.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tab.entries.forEach { t ->
                    Pill(t.label, selected = ui.tab == t, onFocus = { if (it) ui.tab = t }) { ui.tab = t }
                }
            }
            Spacer(Modifier.weight(1f))
            weather?.let { T("${it.emoji} ${it.temp}°", Obs.H3.copy(fontSize = 20.sp)) }
            Spacer(Modifier.width(22.dp))
            val (time, ampm) = clockText(now, cfg.use24h)
            T("$time $ampm".trim(), Obs.H2)
        }
        Spacer(Modifier.height(22.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AnimatedContent(ui.tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "tab") { tab ->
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

package tv.obsidian.home.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import tv.obsidian.home.App

@Composable
fun AppsTab(ui: UiModel) {
    val cfg by App.config.state.collectAsState()
    val apps by App.apps.apps.collectAsState()
    var showHidden by rememberSaveable { mutableStateOf(false) }
    val list = remember(apps, cfg.hidden, cfg.renamed, showHidden) {
        apps.filter { showHidden || it.pkg !in cfg.hidden }.sortedBy { App.apps.labelFor(it.pkg).lowercase() }
    }
    val width = (200 * cfg.tileScale).dp
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("${list.size} apps  •  hold OK on an app for options", Obs.Small)
            Spacer(Modifier.width(20.dp))
            if (cfg.hidden.isNotEmpty()) Pill(if (showHidden) "Hide hidden apps" else "Show ${cfg.hidden.size} hidden", selected = showHidden) { showHidden = !showHidden }
        }
        Spacer(Modifier.height(10.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(width + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 40.dp),
        ) {
            items(list, key = { it.pkg }) { a ->
                AppTile(a.pkg, width, shapeFor(cfg.tileShape), { ui.launch(a.pkg) }, { ui.dialog = Dialog.AppMenu(a.pkg) }, { if (it) ui.focusApp(a.pkg) }, dimmed = a.pkg in cfg.hidden)
            }
        }
    }
}

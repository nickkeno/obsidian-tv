package tv.obsidian.home.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import tv.obsidian.home.App
import tv.obsidian.home.data.Config
import tv.obsidian.home.data.HomeLayout

/** One thing in the dock: an app, a folder, or a built-in shortcut. */
sealed class DockEntry(val key: String) {
    class AppE(val pkg: String) : DockEntry(pkg)
    class FolderE(val id: String, val name: String, val apps: List<String>) : DockEntry("folder:$id")
    object AmazonHome : DockEntry("builtin:amazon")
}

fun dockEntries(c: Config, installed: Set<String>): List<DockEntry> {
    val out = c.favorites.mapNotNull { key ->
        if (key.startsWith("folder:")) {
            c.folders.firstOrNull { "folder:${it.id}" == key }?.let { f ->
                DockEntry.FolderE(f.id, f.name, f.apps.filter { it in installed && it !in c.hidden })
            }?.takeIf { it.apps.isNotEmpty() }
        } else if (key in installed && key !in c.hidden) DockEntry.AppE(key) else null
    }
    return out + DockEntry.AmazonHome
}

@Composable
fun HomeTab(ui: UiModel) {
    val cfg by App.config.state.collectAsState()
    val apps by App.apps.apps.collectAsState()
    val installed = remember(apps) { apps.map { it.pkg }.toSet() }
    val entries = remember(cfg, installed) { dockEntries(cfg, installed) }
    val first = remember { FocusRequester() }
    LaunchedEffect(ui.homeEpoch, entries.isNotEmpty()) {
        delay(80)
        runCatching { first.requestFocus() }
    }
    when (cfg.layout) {
        HomeLayout.DOCK -> DockLayout(ui, cfg, entries, first)
        HomeLayout.GRID -> GridLayout(ui, cfg, entries, first)
        HomeLayout.SIDEBAR -> SidebarLayout(ui, cfg, entries, first)
    }
}

@Composable
private fun Entry(ui: UiModel, e: DockEntry, cfg: Config, width: Dp, modifier: Modifier = Modifier, showLabel: Boolean = true) {
    val shape = shapeFor(cfg.tileShape)
    Box(modifier) {
        when (e) {
            is DockEntry.AppE -> AppTile(
                e.pkg, width, shape,
                onClick = { ui.launch(e.pkg) },
                onLongClick = { ui.dialog = Dialog.AppMenu(e.pkg) },
                onFocus = { if (it) ui.focusApp(e.pkg) },
                showLabel = showLabel,
            )
            is DockEntry.FolderE -> FolderTile(e.name, e.apps, width, shape, onClick = { ui.dialog = Dialog.OpenFolder(e.id) }, onLongClick = { ui.dialog = Dialog.OpenFolder(e.id) }, onFocus = { if (it) { ui.focusedPkg = null; ui.tint = null } })
            DockEntry.AmazonHome -> Column(Modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
                Tile({ App.system.openAmazonHome() }, Modifier.width(width).height(width * 9 / 16), shape = shape, onFocus = { if (it) { ui.focusedPkg = null; ui.tint = null } }) {
                    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        T("⌂", Obs.H1.copy(fontSize = 30.sp))
                        T("Inputs & Amazon", Obs.Small.copy(color = Obs.Text))
                    }
                }
                if (showLabel) Spacer(Modifier.height(8.dp + 17.dp))
            }
        }
    }
}

private fun focusedLabel(ui: UiModel) = ui.focusedPkg?.let { App.apps.labelFor(it) } ?: ""

@Composable
private fun DockLayout(ui: UiModel, cfg: Config, entries: List<DockEntry>, first: FocusRequester) {
    val np by App.nowPlaying.state.collectAsState()
    val sports by App.sports.state.collectAsState()
    val games = remember(sports, cfg.sports) { App.sports.headline(3) }
    val width = (210 * cfg.tileScale).dp
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom) {
                Label(cfg.homeName)
                T(focusedLabel(ui).ifEmpty { "Welcome home" }, Obs.H1.copy(fontSize = 64.sp))
                Spacer(Modifier.height(18.dp))
                np?.let { NowPlayingCard(it, Modifier.width(560.dp), controls = false) }
                Spacer(Modifier.height(24.dp))
            }
            if (games.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 4.dp)) {
                    games.forEach { ScoreCard(it, favorite = it.hasTeam(cfg.sports.favoriteTeams), use24 = cfg.use24h) }
                }
            }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 20.dp),
        ) {
            itemsIndexed(entries, key = { _, e -> e.key }) { i, e ->
                Entry(ui, e, cfg, width, if (i == 0) Modifier.focusRequester(first) else Modifier)
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun GridLayout(ui: UiModel, cfg: Config, entries: List<DockEntry>, first: FocusRequester) {
    val width = (230 * cfg.tileScale).dp
    LazyVerticalGrid(
        columns = GridCells.Adaptive(width + 26.dp),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        itemsIndexed(entries, key = { _, e -> e.key }) { i, e ->
            Entry(ui, e, cfg, width, if (i == 0) Modifier.focusRequester(first) else Modifier)
        }
    }
}

@Composable
private fun SidebarLayout(ui: UiModel, cfg: Config, entries: List<DockEntry>, first: FocusRequester) {
    val np by App.nowPlaying.state.collectAsState()
    Row(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.width(360.dp).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 12.dp, horizontal = 8.dp),
        ) {
            itemsIndexed(entries, key = { _, e -> e.key }) { i, e ->
                val m = if (i == 0) Modifier.focusRequester(first) else Modifier
                when (e) {
                    is DockEntry.AppE -> SidebarRow(App.apps.labelFor(e.pkg), e.pkg, m, { ui.launch(e.pkg) }, { ui.dialog = Dialog.AppMenu(e.pkg) }) { if (it) ui.focusApp(e.pkg) }
                    is DockEntry.FolderE -> SidebarRow("📁 ${e.name}", null, m, { ui.dialog = Dialog.OpenFolder(e.id) }, { ui.dialog = Dialog.OpenFolder(e.id) }) { if (it) { ui.focusedPkg = null; ui.tint = null } }
                    DockEntry.AmazonHome -> SidebarRow("⌂ Inputs & Amazon home", null, m, { App.system.openAmazonHome() }, {}) { if (it) { ui.focusedPkg = null; ui.tint = null } }
                }
            }
        }
        Spacer(Modifier.width(40.dp))
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            val pkg = ui.focusedPkg
            if (pkg != null) {
                val bmp = rememberAppImage(pkg)
                if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.width(520.dp).height(292.dp), contentScale = ContentScale.Fit)
                Spacer(Modifier.height(16.dp))
                T(App.apps.labelFor(pkg), Obs.H1.copy(fontSize = 54.sp))
            } else T(cfg.homeName, Obs.H1.copy(fontSize = 54.sp))
            Spacer(Modifier.height(20.dp))
            np?.let { NowPlayingCard(it, Modifier.width(560.dp), controls = false) }
        }
    }
}

@Composable
private fun SidebarRow(text: String, pkg: String?, modifier: Modifier, onClick: () -> Unit, onLong: () -> Unit, onFocus: (Boolean) -> Unit) {
    Tile(onClick, modifier.fillMaxWidth().height(58.dp), onLongClick = onLong, shape = RoundedCornerShape(12.dp), focusedScale = 1.03f, onFocus = onFocus) {
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (pkg != null) {
                val bmp = rememberAppImage(pkg)
                if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.size(width = 56.dp, height = 32.dp), contentScale = ContentScale.Fit)
                Spacer(Modifier.width(14.dp))
            }
            T(text, Obs.H3.copy(fontSize = 17.sp))
        }
    }
}

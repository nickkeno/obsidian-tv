package tv.obsidian.home.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.obsidian.home.App
import tv.obsidian.home.system.BLOAT
import java.text.DateFormat
import java.util.Date

@Composable
fun Dialogs(ui: UiModel) {
    val d = ui.dialog ?: return
    val close = { ui.dialog = null }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) { DesignScale {
        Box(
            Modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xF0101018)).border(1.dp, Obs.Edge, RoundedCornerShape(24.dp)).padding(28.dp)
        ) {
            when (d) {
                is Dialog.AppMenu -> AppMenu(ui, d.pkg)
                is Dialog.OpenFolder -> FolderView(ui, d.id)
                is Dialog.TitleInfo -> TitleView(ui, d)
                Dialog.Debloat -> DebloatView()
                Dialog.Restore -> RestoreView(ui)
                is Dialog.Report -> ReportView(d, close)
            }
        }
    } }
}

@Composable
private fun FirstFocus(content: @Composable (Modifier) -> Unit) {
    val r = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); runCatching { r.requestFocus() } }
    content(Modifier.focusRequester(r))
}

@Composable
private fun MenuButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Tile(onClick, modifier.width(420.dp), shape = RoundedCornerShape(12.dp), focusedScale = 1.03f) {
        T(text, Obs.H3.copy(fontSize = 17.sp), Modifier.padding(horizontal = 20.dp, vertical = 13.dp))
    }
}

@Composable
private fun AppMenu(ui: UiModel, pkg: String) {
    val cfg by App.config.state.collectAsState()
    var mode by remember { mutableStateOf("main") }
    val inDock = pkg in cfg.favorites
    val folder = Ops.folderOf(cfg, pkg)
    Column(Modifier.width(460.dp)) {
        T(App.apps.labelFor(pkg), Obs.H2)
        T(pkg, Obs.Small)
        Spacer(Modifier.height(16.dp))
        LazyColumn(Modifier.heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(6.dp)) {
            when (mode) {
                "main" -> {
                    item { FirstFocus { m -> MenuButton("Open", m) { ui.dialog = null; ui.launch(pkg) } } }
                    if (inDock) {
                        item { MenuButton("◀  Move left") { Ops.moveFavorite(pkg, -1) } }
                        item { MenuButton("Move right  ▶") { Ops.moveFavorite(pkg, 1) } }
                    }
                    item { MenuButton(if (inDock) "Remove from Home" else "Add to Home") { Ops.toggleFavorite(pkg) } }
                    item { MenuButton("Move to folder…") { mode = "folder" } }
                    if (folder != null) item { MenuButton("Take out of “${folder.name}”") { Ops.removeFromFolder(pkg); ui.dialog = null } }
                    item { MenuButton("Rename…") { mode = "rename" } }
                    item { MenuButton(if (pkg in cfg.hidden) "Unhide" else "Hide") { Ops.setHidden(pkg, pkg !in cfg.hidden); ui.dialog = null } }
                    item { MenuButton("App info") { ui.dialog = null; App.apps.openAppInfo(pkg) } }
                }
                "folder" -> {
                    item { FirstFocus { m -> MenuButton("+ New folder", m) { Ops.moveToFolder(pkg, null); ui.dialog = null } } }
                    items(cfg.folders, key = { it.id }) { f -> MenuButton("📁 ${f.name}") { Ops.moveToFolder(pkg, f.id); ui.dialog = null } }
                    item { MenuButton("Back") { mode = "main" } }
                }
                "rename" -> item { RenameBox(App.apps.labelFor(pkg)) { name -> Ops.rename(pkg, name); mode = "main" } }
            }
        }
    }
}

@Composable
private fun RenameBox(initial: String, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        T("Type a new name (empty = original). Folder names can be changed on your phone.", Obs.Small, maxLines = 2)
        FirstFocus { m ->
            BasicTextField(
                text, { text = it }, m.width(420.dp).clip(RoundedCornerShape(10.dp)).background(Obs.Glass).border(BorderStroke(2.dp, Obs.Accent), RoundedCornerShape(10.dp)).padding(14.dp),
                textStyle = Obs.H3.copy(color = Obs.Text), singleLine = true, cursorBrush = SolidColor(Obs.Accent),
            )
        }
        MenuButton("Save") { onSave(text) }
    }
}

@Composable
private fun FolderView(ui: UiModel, id: String) {
    val cfg by App.config.state.collectAsState()
    val f = cfg.folders.firstOrNull { it.id == id } ?: run { ui.dialog = null; return }
    val apps = f.apps.filter { App.apps.find(it) != null && it !in cfg.hidden }
    Column(Modifier.width(980.dp)) {
        T("📁 ${f.name}", Obs.H2)
        T("Hold OK on an app to move it out or rename it", Obs.Small)
        Spacer(Modifier.height(16.dp))
        LazyVerticalGrid(GridCells.Fixed(4), Modifier.heightIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(12.dp)) {
            items(apps, key = { it }) { p ->
                AppTile(p, 210.dp, shapeFor(cfg.tileShape), { ui.dialog = null; ui.launch(p) }, { ui.dialog = Dialog.AppMenu(p) }, { if (it) ui.focusApp(p) })
            }
        }
    }
}

@Composable
private fun TitleView(ui: UiModel, d: Dialog.TitleInfo) {
    val t = d.title
    val apps = remember(t) { App.cinema.appsFor(t) }
    Row(Modifier.width(1100.dp)) {
        Box(Modifier.width(260.dp).height(390.dp).clip(RoundedCornerShape(14.dp)).background(Obs.Glass)) {
            if (t.posterUrl != null) AsyncImage(t.posterUrl, t.title, Modifier.fillMaxWidth().height(390.dp), contentScale = ContentScale.Crop)
        }
        Spacer(Modifier.width(30.dp))
        Column(Modifier.weight(1f)) {
            T(t.title, Obs.H1, maxLines = 2)
            T(listOfNotNull(t.year, if (t.type == "tv") "Series" else if (t.type == "movie") "Movie" else null, if (t.rating > 0) "★ %.1f".format(t.rating) else null).joinToString("  •  "), Obs.Body)
            t.because?.let { T("Because you watched $it", Obs.Small) }
            Spacer(Modifier.height(12.dp))
            if (t.overview.isNotBlank()) T(t.overview, Obs.Body, maxLines = 6)
            Spacer(Modifier.height(12.dp))
            T(if (t.services.isEmpty()) "Not streaming on a subscription service right now (or unknown)." else "Streaming on: ${t.services.joinToString(", ")}", Obs.Small, maxLines = 2)
            Spacer(Modifier.height(18.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                apps.forEachIndexed { i, p ->
                    if (i == 0) FirstFocus { m -> MenuButton("▶  Open ${App.apps.labelFor(p)}", m) { ui.dialog = null; ui.launch(p) } }
                    else MenuButton("▶  Open ${App.apps.labelFor(p)}") { ui.dialog = null; ui.launch(p) }
                }
                if (d.inLibrary) {
                    val key = t.key
                    if (apps.isEmpty()) FirstFocus { m -> MenuButton("Watched again", m) { App.cinema.addToLibrary(t); ui.dialog = null } }
                    else MenuButton("Watched again") { App.cinema.addToLibrary(t); ui.dialog = null }
                    MenuButton("Remove from library") {
                        val item = App.library.value.items.firstOrNull { it.key == key || it.title == t.title }
                        item?.let { App.cinema.removeFromLibrary(it.key) }
                        ui.dialog = null
                    }
                } else {
                    if (apps.isEmpty()) FirstFocus { m -> MenuButton("✓  I've watched this", m) { App.cinema.addToLibrary(t); ui.dialog = null } }
                    else MenuButton("✓  I've watched this") { App.cinema.addToLibrary(t); ui.dialog = null }
                    MenuButton("Not interested") { App.cinema.notInterested(t); ui.dialog = null }
                }
            }
        }
    }
}

@Composable
private fun DebloatView() {
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var working by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val present = remember(tick) { BLOAT.filter { App.system.isPresent(it.pkg) } }
    Column(Modifier.width(900.dp)) {
        T("Remove Amazon bloat", Obs.H2)
        T("Turns things off without deleting them. A restore point is saved first, and every item can be turned back on here.", Obs.Small, maxLines = 2)
        error?.let { T(it, Obs.Small.copy(color = Obs.Warn), maxLines = 3) }
        Spacer(Modifier.height(14.dp))
        if (present.isEmpty()) T("None of the known bloat is on this TV.", Obs.Body)
        LazyColumn(Modifier.heightIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(6.dp)) {
            items(present, key = { it.pkg }) { b ->
                val off = remember(tick) { App.system.isDisabled(b.pkg) }
                val content: @Composable (Modifier) -> Unit = { m ->
                    Tile({
                        if (working == null) scope.launch {
                            working = b.pkg
                            error = runCatching { if (off) App.system.enable(b.pkg) else App.system.disable(b.pkg) }.getOrElse { it.message }
                            working = null
                            tick++
                        }
                    }, m.fillMaxWidth(), shape = RoundedCornerShape(12.dp), focusedScale = 1.02f) {
                        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                T("${b.group}  •  ${b.title}", Obs.H3.copy(fontSize = 17.sp))
                                T(b.why, Obs.Small, maxLines = 2)
                            }
                            T(if (working == b.pkg) "Working…" else if (off) "Off ✓  (press to turn on)" else "On  (press to turn off)", Obs.Body.copy(color = if (off) Obs.Good else Obs.Dim))
                        }
                    }
                }
                if (b == present.first()) FirstFocus(content) else content(Modifier)
            }
        }
    }
}

@Composable
private fun RestoreView(ui: UiModel) {
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var confirmUndo by remember { mutableStateOf(false) }
    val points = remember(tick) { App.system.listRestorePoints() }
    val fmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    Column(Modifier.width(760.dp)) {
        T("Restore points", Obs.H2)
        T("A restore point saves your layout, apps, teams and which bloat is off.", Obs.Small)
        Spacer(Modifier.height(14.dp))
        LazyColumn(Modifier.heightIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(6.dp)) {
            item { FirstFocus { m -> MenuButton("+ Save a restore point now", m) { App.system.createRestorePoint("Saved by you"); tick++ } } }
            items(points, key = { it.id }) { p ->
                MenuButton("↺  ${p.label} — ${fmt.format(Date(p.created))}") {
                    scope.launch { ui.dialog = Dialog.Report("Restored", App.system.restore(p.id)) }
                }
            }
            item {
                MenuButton(if (confirmUndo) "Press again: put the TV back to stock" else "Undo everything") {
                    if (!confirmUndo) confirmUndo = true
                    else scope.launch { ui.dialog = Dialog.Report("Undo everything", App.system.undoEverything() + "You can uninstall Obsidian from Fire TV settings if you want it gone.") }
                }
            }
        }
    }
}

@Composable
private fun ReportView(d: Dialog.Report, close: () -> Unit) {
    Column(Modifier.width(760.dp)) {
        T(d.heading, Obs.H2)
        Spacer(Modifier.height(12.dp))
        LazyColumn(Modifier.heightIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(d.lines) { T("• $it", Obs.Body, maxLines = 4) }
        }
        Spacer(Modifier.height(16.dp))
        FirstFocus { m -> MenuButton("OK", m, close) }
    }
}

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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import coil3.compose.AsyncImage
import tv.obsidian.home.App
import tv.obsidian.home.data.CinemaRepo
import tv.obsidian.home.data.Config
import tv.obsidian.home.data.Title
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
            is DockEntry.FolderE -> FolderTile(e.name, e.apps, width, shape, onClick = { ui.dialog = Dialog.OpenFolder(e.id) }, onLongClick = { ui.dialog = Dialog.OpenFolder(e.id) }, onFocus = { if (it) ui.clearFocus() })
            DockEntry.AmazonHome -> Column(Modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
                Tile({ App.system.openAmazonHome() }, Modifier.width(width).height(width * 9 / 16), shape = shape, onFocus = { if (it) ui.clearFocus() }) {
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

/** What the top of the home page says about whatever is focused. */
data class HeroInfo(val label: String, val title: String, val meta: String = "", val body: String = "", val art: String? = null, val live: Boolean = false)

private fun metaOf(t: Title) = listOfNotNull(
    t.year, if (t.type == "tv") "Series" else if (t.type == "movie") "Movie" else null, if (t.rating > 0) "★ %.1f".format(t.rating) else null,
).joinToString("  ·  ")

private fun appLabelMatches(t: Title, label: String) = t.services.any { CinemaRepo.sameService(it, label) }

/**
 * One suggestion per dock app, never the same show twice. Apps with the fewest options choose first, and a
 * show that only streams on one of your apps goes to that app, so a show on five services can't win them all.
 */
fun picksPerApp(pkgs: List<String>, recs: List<Title>, trending: List<Title>): Map<String, Pair<Title, Boolean>> {
    val labels = pkgs.associateWith { App.apps.labelFor(it) }
    fun carriers(t: Title) = labels.count { (_, l) -> appLabelMatches(t, l) }
    val used = mutableSetOf<String>()
    val out = mutableMapOf<String, Pair<Title, Boolean>>()
    fun options(pkg: String, pool: List<Title>) = pool.filter { appLabelMatches(it, labels.getValue(pkg)) }
    val order = pkgs.sortedBy { options(it, recs).size + options(it, trending).size }
    for (pkg in order) {
        val pick = options(pkg, recs).filter { it.key !in used }.minByOrNull { carriers(it) }?.let { it to false }
            ?: options(pkg, trending).filter { it.key !in used }.minByOrNull { carriers(it) }?.let { it to true }
            ?: continue
        used += pick.first.key
        out[pkg] = pick
    }
    return out
}

/** The installed app that has this title, if any. */
private fun appOf(t: Title): String? = App.cinema.appsFor(t).firstOrNull()

/**
 * Suggestions dealt out app by app (Netflix, Hulu, Max, Netflix, Hulu...) so a row isn't all one service.
 * Titles nothing installed carries go last.
 */
fun mixedPicks(recs: List<Title>, trending: List<Title>, max: Int = 20): List<Pair<Title, String?>> {
    val pool = (recs + trending).distinctBy { it.key }.map { it to appOf(it) }
    val buckets = pool.filter { it.second != null }.groupBy { it.second }.values.map { it.toMutableList() }
    val out = mutableListOf<Pair<Title, String?>>()
    while (out.size < max && buckets.any { it.isNotEmpty() }) {
        for (b in buckets) if (b.isNotEmpty() && out.size < max) out += b.removeAt(0)
    }
    return out + pool.filter { it.second == null }.take((max - out.size).coerceAtLeast(0))
}

/**
 * The home page: a big preview on top that follows focus (the art fills the screen), your apps, then
 * suggestions spread across your apps. Game-day and now-playing chips sit on the right.
 */
@Composable
private fun DockLayout(ui: UiModel, cfg: Config, entries: List<DockEntry>, first: FocusRequester) {
    val np by App.nowPlaying.state.collectAsState()
    val sports by App.sports.state.collectAsState()
    val cinema by App.cinema.state.collectAsState()
    val apps by App.apps.apps.collectAsState()
    val now = rememberNow() / 60_000 * 60_000
    val row = remember(cinema.recs, cinema.trending, apps) { mixedPicks(cinema.recs, cinema.trending) }
    val spots = remember(sports, cfg.sports, now) { App.sports.spotlights(now) }
    val perApp = remember(entries, cinema.recs, cinema.trending, apps) {
        picksPerApp(entries.filterIsInstance<DockEntry.AppE>().map { it.pkg }, cinema.recs, cinema.trending)
    }

    val hero: HeroInfo = remember(ui.focusedPkg, ui.focusedTitle, perApp, np, spots, now) {
        val t = ui.focusedTitle
        val pkg = ui.focusedPkg
        when {
            t != null -> {
                val where = appOf(t)?.let { App.apps.labelFor(it) } ?: t.services.firstOrNull()
                HeroInfo(where?.let { "Watch on $it" } ?: "Picked for you", t.title, metaOf(t), t.overview, t.backdropLarge)
            }
            pkg != null -> {
                val label = App.apps.labelFor(pkg)
                val n = np
                val pick = perApp[pkg]
                when {
                    pick != null -> pick.first.let { HeroInfo(if (pick.second) "Trending on $label" else "For you on $label", it.title, metaOf(it), it.overview, it.backdropLarge) }
                    n != null && n.pkg == pkg -> HeroInfo("Now playing on $label", n.title, n.artist)
                    pkg in setOf("com.espn.gtv", "com.espn.score_center", "com.espn.androidtv") && spots.isNotEmpty() ->
                        spotTile(spots.first(), now, cfg.use24h).let { HeroInfo(it.label, it.title, it.sub, live = it.live) }
                    else -> HeroInfo("", label)
                }
            }
            else -> spots.firstOrNull()?.let { sp -> spotTile(sp, now, cfg.use24h).let { HeroInfo(it.label, it.title, it.sub, live = it.live) } }
                ?: np?.let { HeroInfo("Now playing", it.title, it.artist) }
                ?: HeroInfo(dateText(now), "Welcome home")
        }
    }
    // Let the art settle for a beat so flicking across the row doesn't strobe backdrops.
    LaunchedEffect(hero.art) { delay(if (hero.art == null) 150 else 280); ui.heroArt = hero.art }
    DisposableEffect(Unit) { onDispose { ui.heroArt = null } }

    val width = (250 * cfg.tileScale).dp
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AnimatedContent(hero, transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(160)) }, contentKey = { it.title + it.label }, label = "heroText",
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp, bottom = 10.dp)) { h ->
                Column(Modifier.width(1080.dp)) {
                    if (h.label.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                        if (h.live) { LiveDot(); Spacer(Modifier.width(10.dp)) }
                        T(h.label.uppercase(), Obs.Label.copy(fontSize = 19.sp, color = Obs.Accent, letterSpacing = 3.sp))
                    }
                    Spacer(Modifier.height(8.dp))
                    T(h.title, Obs.H1.copy(fontSize = 86.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-2).sp, lineHeight = 90.sp), maxLines = 2)
                    if (h.meta.isNotEmpty()) { Spacer(Modifier.height(10.dp)); T(h.meta, Obs.H3.copy(fontSize = 26.sp, color = Obs.Text)) }
                    if (h.body.isNotEmpty()) { Spacer(Modifier.height(10.dp)); T(h.body, Obs.Body.copy(fontSize = 22.sp, lineHeight = 31.sp, color = Obs.Dim), Modifier.width(900.dp), maxLines = 3) }
                }
            }
            // Game-day and music chips, out of the way on the right.
            val chips = remember(spots, np, now, hero) {
                val out = mutableListOf<StripInfo>()
                spots.take(2).map { spotTile(it, now, cfg.use24h) }.filter { it.title != hero.title }.forEach { out += it }
                np?.takeIf { it.title != hero.title }?.let { out += StripInfo("♫ Now playing", it.title, it.artist) }
                out.take(2)
            }
            if (chips.isNotEmpty()) Column(Modifier.align(Alignment.BottomEnd).padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                chips.forEach { StripTile(it, Modifier.width(380.dp)) }
            }
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 18.dp),
        ) {
            itemsIndexed(entries, key = { _, e -> e.key }) { i, e ->
                Entry(ui, e, cfg, width, if (i == 0) Modifier.focusRequester(first) else Modifier, showLabel = false)
            }
        }
        if (row.isNotEmpty()) {
            T("PICKED FOR YOU", Obs.Label.copy(fontSize = 17.sp, letterSpacing = 3.sp), Modifier.padding(start = 12.dp, top = 4.dp))
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 14.dp, bottom = 30.dp),
            ) {
                items(row, key = { it.first.key }) { (t, pkg) -> WatchCard(ui, t, pkg) }
            }
        } else Spacer(Modifier.height(30.dp))
    }
}

/** A wide card with the title's backdrop. OK opens the app that has it; hold OK for details. */
@Composable
private fun WatchCard(ui: UiModel, t: Title, pkg: String?) {
    val details = { ui.dialog = Dialog.TitleInfo(t, inLibrary = false) }
    val where = pkg?.let { App.apps.labelFor(it) } ?: t.services.firstOrNull()
    Tile({ if (pkg != null) ui.launch(pkg) else details() }, Modifier.width(340.dp).height(191.dp), onLongClick = details, shape = RoundedCornerShape(16.dp), focusedScale = 1.1f, onFocus = { if (it) ui.focusTitle(t) }) {
        Box(Modifier.fillMaxSize()) {
            val art = t.backdropUrl ?: t.posterUrl
            if (art != null) AsyncImage(art, t.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000)), startY = 60f)))
            if (where != null) Box(Modifier.align(Alignment.TopStart).padding(10.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xCC000000))) {
                T(where, Obs.Small.copy(color = Obs.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold), Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
            }
            T(t.title, Obs.H3.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White), Modifier.align(Alignment.BottomStart).padding(16.dp))
        }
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
                    is DockEntry.FolderE -> SidebarRow("📁 ${e.name}", null, m, { ui.dialog = Dialog.OpenFolder(e.id) }, { ui.dialog = Dialog.OpenFolder(e.id) }) { if (it) ui.clearFocus() }
                    DockEntry.AmazonHome -> SidebarRow("⌂ Inputs & Amazon home", null, m, { App.system.openAmazonHome() }, {}) { if (it) ui.clearFocus() }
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
            } else T(dateText(System.currentTimeMillis()), Obs.H1.copy(fontSize = 54.sp))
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

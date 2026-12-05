package tv.obsidian.home.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import tv.obsidian.home.App
import tv.obsidian.home.data.FightCard
import tv.obsidian.home.data.GolfEvent
import tv.obsidian.home.data.league
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight

private val ESPN_APPS = listOf("com.espn.gtv", "com.espn.score_center", "com.espn.androidtv")

@Composable
fun SportsTab(ui: UiModel) {
    val cfg by App.config.state.collectAsState()
    val sports by App.sports.state.collectAsState()
    var sel by rememberSaveable { mutableStateOf("mine") }
    val ctx = LocalContext.current
    val favs = cfg.sports.favoriteTeams
    val games = remember(sports, sel, favs) {
        val list = when (sel) {
            "mine" -> sports.all.filter { it.hasTeam(favs) || it.live }
            else -> sports.games[sel] ?: emptyList()
        }
        list.sortedWith(compareBy({ !it.live }, { !it.hasTeam(favs) }, { it.state == "post" }, { it.start }))
    }
    Column(Modifier.fillMaxSize()) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp)) {
            item { Pill("★ Your teams & live", selected = sel == "mine", onFocus = { if (it) sel = "mine" }) { sel = "mine" } }
            items(cfg.sports.leagues) { k ->
                val live = when (k) {
                    "golf" -> sports.golf.count { it.live }
                    "ufc" -> sports.ufc.count { it.live }
                    else -> sports.games[k]?.count { it.live } ?: 0
                }
                Pill((league(k)?.label ?: k.uppercase()) + if (live > 0) "  • live" else "", selected = sel == k, onFocus = { if (it) sel = k }) { sel = k }
            }
            item {
                // No free live data for college wrestling, so this just opens the app that streams it.
                Pill("🤼 Wrestling ↗") { openWrestling(ctx) }
            }
        }
        if (sel == "golf") { GolfView(sports.golf); return@Column }
        if (sel == "ufc") { UfcView(sports.ufc, cfg.use24h); return@Column }
        Spacer(Modifier.height(12.dp))
        Row {
            T(if (sports.updated > 0) "Updated ${timeShort(sports.updated, cfg.use24h)}" else "Loading scores…", Obs.Small)
            if (favs.isEmpty()) {
                Spacer(Modifier.width(16.dp))
                T("Pick your teams on your phone (Settings ▸ Phone setup)", Obs.Small)
            }
        }
        Spacer(Modifier.height(10.dp))
        if (games.isEmpty()) {
            Hint(if (sel == "mine") "No live games and none for your teams today." else "No games today.", Modifier.width(600.dp))
        } else {
            val espn = ESPN_APPS.firstOrNull { App.apps.find(it) != null }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(330.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 40.dp),
            ) {
                items(games, key = { it.league + it.id }) { g ->
                    Tile({ espn?.let { App.apps.launch(it) } }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), focusedScale = 1.04f, idle = Obs.Glass, onFocus = { if (it) ui.tint = null }) {
                        Box(Modifier.padding(18.dp)) { ScoreBody(g, favorite = g.hasTeam(favs), use24 = cfg.use24h) }
                    }
                }
            }
        }
    }
}

private fun openWrestling(ctx: Context) {
    val flo = App.apps.apps.value.firstOrNull { it.label.contains("Flo", ignoreCase = true) }
    if (flo != null) { App.apps.launch(flo.pkg); return }
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("amzn://apps/android?s=FloWrestling")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

@Composable
private fun GolfView(events: List<GolfEvent>) {
    val e = events.firstOrNull { it.live } ?: events.firstOrNull()
    if (e == null) { Spacer(Modifier.height(12.dp)); Hint("No PGA Tour event this week.", Modifier.width(600.dp)); return }
    Spacer(Modifier.height(16.dp))
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        if (e.live) { LiveDot(); Spacer(Modifier.width(10.dp)) }
        T(e.name, Obs.H1.copy(fontSize = 36.sp))
        Spacer(Modifier.width(18.dp))
        T(e.detail, Obs.Body)
    }
    Spacer(Modifier.height(16.dp))
    if (e.leaders.isEmpty() || e.state == "pre") { Hint("Leaderboard shows up once the first round starts.", Modifier.width(600.dp)); return }
    Glass(Modifier.width(900.dp), RoundedCornerShape(20.dp)) {
        e.leaders.forEachIndexed { i, l ->
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                T(l.pos, Obs.H3.copy(color = Obs.Faint), Modifier.width(70.dp))
                T(l.name, Obs.H3.copy(fontSize = 22.sp, fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Medium), Modifier.weight(1f))
                T(l.score, Obs.H2.copy(fontSize = 24.sp, color = if (l.score.startsWith("-")) Obs.Live else Obs.Text, fontWeight = FontWeight.Bold))
            }
        }
    }
}

@Composable
private fun UfcView(cards: List<FightCard>, use24: Boolean) {
    val c = cards.firstOrNull { it.live } ?: cards.firstOrNull { it.state == "pre" } ?: cards.firstOrNull()
    if (c == null) { Spacer(Modifier.height(12.dp)); Hint("No UFC card on ESPN's schedule right now.", Modifier.width(600.dp)); return }
    Spacer(Modifier.height(16.dp))
    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        if (c.live) { LiveDot(); Spacer(Modifier.width(10.dp)) }
        T(c.name, Obs.H1.copy(fontSize = 36.sp))
        Spacer(Modifier.width(18.dp))
        T(if (c.state == "pre") gameTime(c.start, use24) else c.detail, Obs.Body)
    }
    Spacer(Modifier.height(16.dp))
    LazyVerticalGrid(
        columns = GridCells.Adaptive(520.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(4.dp, 4.dp, 4.dp, 40.dp),
    ) {
        items(c.fights.reversed()) { f ->
            val main = f == c.main
            Glass(Modifier.fillMaxWidth(), RoundedCornerShape(16.dp)) {
                T(if (main) "MAIN EVENT · ${f.weight}" else f.weight.uppercase(), Obs.Label.copy(color = if (main) Obs.Accent else Obs.Faint))
                Spacer(Modifier.height(6.dp))
                Row {
                    T(f.red, Obs.H3.copy(fontSize = 20.sp, color = if (f.winner == null || f.winner == f.red) Obs.Text else Obs.Faint), Modifier.weight(1f))
                    T("vs", Obs.Small, Modifier.padding(horizontal = 10.dp))
                    T(f.blue, Obs.H3.copy(fontSize = 20.sp, color = if (f.winner == null || f.winner == f.blue) Obs.Text else Obs.Faint), Modifier.weight(1f))
                }
                f.winner?.let { T("Winner: $it", Obs.Small.copy(color = Obs.Good)) }
            }
        }
    }
}

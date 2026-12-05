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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import coil3.compose.AsyncImage
import tv.obsidian.home.data.BigGames
import tv.obsidian.home.data.Game
import tv.obsidian.home.data.SportsState
import tv.obsidian.home.data.TeamCard
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight

private val ESPN_APPS = listOf("com.espn.gtv", "com.espn.score_center", "com.espn.androidtv")

@Composable
fun SportsTab(ui: UiModel) {
    val cfg by App.config.state.collectAsState()
    val sports by App.sports.state.collectAsState()
    val cards by App.sports.teamCards.collectAsState()
    var sel by rememberSaveable { mutableStateOf("mine") }
    val favs = cfg.sports.favoriteTeams
    Column(Modifier.fillMaxSize()) {
        // Pills only switch on click, so moving across them doesn't flip the page under you.
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 4.dp)) {
            item { Pill("★ Your teams & live", selected = sel == "mine") { sel = "mine" } }
            items(cfg.sports.leagues) { k ->
                val live = when (k) {
                    "golf" -> sports.golf.count { it.live }
                    "ufc" -> sports.ufc.count { it.live }
                    else -> sports.games[k]?.count { it.live } ?: 0
                }
                Pill((league(k)?.label ?: k.uppercase()) + if (live > 0) "  • live" else "", selected = sel == k) { sel = k }
            }
        }
        when (sel) {
            "mine" -> MineView(sports, cards, favs, cfg.use24h) { sel = it }
            "golf" -> GolfView(sports.golf)
            "ufc" -> UfcView(sports.ufc, cfg.use24h)
            else -> LeagueView(sports, sel, favs, cfg.use24h)
        }
    }
}

private fun espnApp() = ESPN_APPS.firstOrNull { App.apps.find(it) != null }
private fun openEspn() { espnApp()?.let { App.apps.launch(it) } }

/** Everything worth knowing at a glance: what's live, your teams' last and next games, today's slate, golf and UFC. */
@Composable
private fun MineView(sports: SportsState, cards: List<TeamCard>, favs: List<String>, use24: Boolean, open: (String) -> Unit) {
    val now = System.currentTimeMillis()
    val live = remember(sports, favs) {
        val all = sports.all.filter { it.live }
        all.filter { it.hasTeam(favs) } + BigGames.rank(all.filterNot { it.hasTeam(favs) })
    }
    val big = remember(sports, now / 600_000L) { BigGames.pick(sports.all, now) }
    val today = remember(sports, favs, big) {
        val day = java.time.LocalDate.now()
        val shown = big.map { it.league + it.id }.toSet()
        sports.all.filter { g ->
            !g.live && !g.hasTeam(favs) && (g.league + g.id) !in shown &&
                java.time.Instant.ofEpochMilli(g.start).atZone(java.time.ZoneId.systemDefault()).toLocalDate() == day
        }.sortedWith(compareBy({ it.state == "post" }, { it.start })).take(16)
    }
    val golf = sports.golf.firstOrNull { it.live } ?: sports.golf.firstOrNull()
    val card = sports.ufc.firstOrNull { it.live } ?: sports.ufc.firstOrNull { it.state == "pre" }
    LazyColumn(
        verticalArrangement = Arrangement.spacedBy(26.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 60.dp),
    ) {
        if (live.isNotEmpty() || golf?.live == true || card?.live == true) item {
            SectionTitle("Live now", trailing = if (sports.updated > 0) "Updated ${timeShort(sports.updated, use24)}" else null)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)) {
                items(live, key = { it.league + it.id }) { g -> GameTile(g, g.hasTeam(favs), use24) }
                if (golf?.live == true) item { GolfTile(golf) { open("golf") } }
                if (card?.live == true) item { UfcTile(card, use24) { open("ufc") } }
            }
        }
        if (big.isNotEmpty()) item {
            SectionTitle("Biggest games")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)) {
                items(big, key = { "big" + it.league + it.id }) { g -> BigGameTile(g, g.hasTeam(favs), use24, now) }
            }
        }
        item {
            SectionTitle("Your teams")
            if (favs.isEmpty()) Hint("Pick your teams on your phone (Settings ▸ Phone setup).", Modifier.width(640.dp))
            else if (cards.isEmpty()) Hint("Loading your teams…", Modifier.width(400.dp))
            else LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)) {
                items(cards, key = { it.key }) { c ->
                    val liveGame = sports.games[c.league]?.firstOrNull { it.live && (it.home.abbr == c.abbr || it.away.abbr == c.abbr) }
                    TeamTile(c, liveGame, use24, now)
                }
            }
        }
        // Whatever is live already sits up top, so only the rest goes here.
        val restGolf = golf?.takeIf { !it.live }
        val restCard = card?.takeIf { !it.live }
        if (restGolf != null || restCard != null) item {
            SectionTitle("Golf & fights")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)) {
                if (restGolf != null) item { GolfTile(restGolf) { open("golf") } }
                if (restCard != null) item { UfcTile(restCard, use24) { open("ufc") } }
            }
        }
        if (today.isNotEmpty()) item {
            SectionTitle("Today around the leagues", trailing = "${today.size} games")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)) {
                items(today, key = { it.league + it.id }) { g -> GameTile(g, false, use24) }
            }
        }
    }
}

@Composable
private fun GameTile(g: Game, favorite: Boolean, use24: Boolean) {
    Tile({ openEspn() }, Modifier.width(360.dp), shape = RoundedCornerShape(18.dp), focusedScale = 1.06f) {
        Box(Modifier.padding(20.dp)) { ScoreBody(g, favorite = favorite, use24 = use24) }
    }
}

/** A marquee matchup: what it is ("SEC Championship"), ranked teams, when and where to watch. */
@Composable
private fun BigGameTile(g: Game, favorite: Boolean, use24: Boolean, now: Long) {
    val tint = g.home.color?.let { runCatching { Color(android.graphics.Color.parseColor("#$it")) }.getOrNull() } ?: Obs.Accent
    Tile({ openEspn() }, Modifier.width(520.dp).height(290.dp), shape = RoundedCornerShape(22.dp), focusedScale = 1.05f) {
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(tint.copy(alpha = 0.40f), Color.Transparent)))) {
            Column(Modifier.padding(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T((g.note ?: league(g.league)?.label ?: g.league).uppercase(), Obs.Label.copy(color = Obs.Accent), Modifier.weight(1f), maxLines = 1)
                    Spacer(Modifier.width(12.dp))
                    T(league(g.league)?.label ?: g.league.uppercase(), Obs.Label)
                }
                Spacer(Modifier.height(16.dp))
                for (t in listOf(g.away, g.home)) {
                    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        AsyncImage(t.logo, t.abbr, Modifier.size(50.dp))
                        Spacer(Modifier.width(14.dp))
                        t.rank?.let { T("#$it", Obs.H3.copy(fontSize = 24.sp, color = Obs.Accent, fontWeight = FontWeight.ExtraBold)); Spacer(Modifier.width(8.dp)) }
                        T(t.name, Obs.H2.copy(fontSize = 28.sp), Modifier.weight(1f, fill = false), maxLines = 1)
                        Spacer(Modifier.width(10.dp))
                        T(t.record ?: "", Obs.Body)
                    }
                }
                Spacer(Modifier.weight(1f))
                val tv = g.networks.firstOrNull() ?: g.broadcast
                T(listOfNotNull(dayTime(g.start, use24, now), tv, if (favorite) "★ Your team" else null).joinToString("  ·  "), Obs.Body.copy(color = Obs.Text))
            }
        }
    }
}

@Composable
private fun TeamTile(c: TeamCard, liveGame: Game?, use24: Boolean, now: Long) {
    val tint = c.color?.let { runCatching { Color(android.graphics.Color.parseColor("#$it")) }.getOrNull() } ?: Obs.Accent
    Tile({ openEspn() }, Modifier.width(560.dp).height(330.dp), shape = RoundedCornerShape(22.dp), focusedScale = 1.05f) {
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(tint.copy(alpha = 0.45f), Color.Transparent)))) {
            Column(Modifier.padding(24.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(c.logo, c.abbr, Modifier.size(78.dp))
                    Spacer(Modifier.width(18.dp))
                    Column(Modifier.weight(1f)) {
                        T(c.rank?.let { "#$it ${c.name}" } ?: c.name, Obs.H2.copy(fontSize = 30.sp))
                        T(listOfNotNull(c.record, c.standing).joinToString("  ·  "), Obs.Body.copy(color = Obs.Text))
                    }
                    T(league(c.league)?.label ?: c.league.uppercase(), Obs.Label)
                }
                Spacer(Modifier.height(20.dp))
                if (liveGame != null) {
                    val us = if (liveGame.home.abbr == c.abbr) liveGame.home else liveGame.away
                    val them = if (liveGame.home.abbr == c.abbr) liveGame.away else liveGame.home
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LiveDot(); Spacer(Modifier.width(10.dp))
                        T("LIVE  ·  ${liveGame.detail}", Obs.Label.copy(color = Obs.Live))
                    }
                    Spacer(Modifier.height(6.dp))
                    T("${us.score ?: "0"} – ${them.score ?: "0"}  ${if (liveGame.home.abbr == c.abbr) "vs" else "at"} ${them.name}", Obs.H2.copy(fontSize = 34.sp))
                } else {
                    c.next?.let { n ->
                        T("NEXT", Obs.Label.copy(color = Obs.Accent))
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(n.oppLogo, n.opp, Modifier.size(34.dp))
                            Spacer(Modifier.width(10.dp))
                            T("${if (n.home) "vs" else "at"} ${n.oppRank?.let { "#$it " } ?: ""}${n.oppName}", Obs.H3.copy(fontSize = 26.sp), Modifier.weight(1f, fill = false))
                        }
                        T(listOfNotNull(dayTime(n.start, use24, now), n.tv).joinToString("  ·  "), Obs.Body)
                    } ?: T("No games scheduled", Obs.Body)
                }
                Spacer(Modifier.weight(1f))
                c.last?.let { l ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        T("LAST", Obs.Label, Modifier.width(64.dp))
                        val wl = when (l.won) { true -> "W"; false -> "L"; null -> "" }
                        T(wl, Obs.H3.copy(color = if (l.won == true) Obs.Good else if (l.won == false) Obs.Live else Obs.Text, fontWeight = FontWeight.ExtraBold), Modifier.width(30.dp))
                        T("${l.us ?: "-"}–${l.them ?: "-"}  ${if (l.home) "vs" else "at"} ${l.oppName}", Obs.Body.copy(color = Obs.Text), Modifier.weight(1f))
                        T(java.text.SimpleDateFormat("MMM d", java.util.Locale.getDefault()).format(java.util.Date(l.start)), Obs.Small)
                    }
                }
            }
        }
    }
}

/** "Tonight 8:00 PM", "Tomorrow 1:00 PM", "Sat Dec 13 · 7:30 PM". */
private fun dayTime(ms: Long, use24: Boolean, now: Long): String {
    val zone = java.time.ZoneId.systemDefault()
    val d = java.time.Instant.ofEpochMilli(ms).atZone(zone)
    val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val t = timeShort(ms, use24)
    return when (d.toLocalDate()) {
        today -> (if (d.hour >= 17) "Tonight " else "Today ") + t
        today.plusDays(1) -> "Tomorrow $t"
        else -> if (d.toLocalDate().isBefore(today.plusDays(7))) java.text.SimpleDateFormat("EEEE", java.util.Locale.getDefault()).format(java.util.Date(ms)) + " $t"
        else java.text.SimpleDateFormat("EEE MMM d", java.util.Locale.getDefault()).format(java.util.Date(ms)) + "  ·  $t"
    }
}

@Composable
private fun GolfTile(e: GolfEvent, onClick: () -> Unit) {
    Tile(onClick, Modifier.width(460.dp), shape = RoundedCornerShape(18.dp), focusedScale = 1.05f) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (e.live) { LiveDot(); Spacer(Modifier.width(8.dp)) }
                T("GOLF", Obs.Label.copy(color = Obs.Accent))
                Spacer(Modifier.weight(1f))
                T(e.detail, Obs.Small)
            }
            Spacer(Modifier.height(6.dp))
            T(e.name, Obs.H3.copy(fontSize = 24.sp))
            Spacer(Modifier.height(8.dp))
            if (e.leaders.isEmpty() || e.state == "pre") T("Starts ${java.text.SimpleDateFormat("EEE MMM d", java.util.Locale.getDefault()).format(java.util.Date(e.start))}", Obs.Body)
            else e.leaders.take(4).forEach { l ->
                Row {
                    T(l.pos, Obs.Body, Modifier.width(52.dp))
                    T(l.name, Obs.Body.copy(color = Obs.Text), Modifier.weight(1f))
                    T(l.score, Obs.Body.copy(color = if (l.score.startsWith("-")) Obs.Live else Obs.Text, fontWeight = FontWeight.Bold))
                }
            }
        }
    }
}

@Composable
private fun UfcTile(c: FightCard, use24: Boolean, onClick: () -> Unit) {
    Tile(onClick, Modifier.width(460.dp), shape = RoundedCornerShape(18.dp), focusedScale = 1.05f) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (c.live) { LiveDot(); Spacer(Modifier.width(8.dp)) }
                T("UFC", Obs.Label.copy(color = Obs.Accent))
                Spacer(Modifier.weight(1f))
                T(if (c.state == "pre") dayTime(c.start, use24, System.currentTimeMillis()) else c.detail, Obs.Small)
            }
            Spacer(Modifier.height(6.dp))
            T(c.name, Obs.H3.copy(fontSize = 24.sp))
            c.main?.let { m ->
                Spacer(Modifier.height(10.dp))
                T("MAIN EVENT", Obs.Label)
                T("${m.red}  vs  ${m.blue}", Obs.Body.copy(color = Obs.Text), maxLines = 2)
            }
            T("${c.fights.size} fights on the card", Obs.Small)
        }
    }
}

@Composable
private fun LeagueView(sports: SportsState, key: String, favs: List<String>, use24: Boolean) {
    val games = remember(sports, key, favs) {
        (sports.games[key] ?: emptyList()).sortedWith(compareBy({ !it.live }, { !it.hasTeam(favs) }, { it.state == "post" }, { it.start }))
    }
    Spacer(Modifier.height(12.dp))
    T(if (sports.updated > 0) "Updated ${timeShort(sports.updated, use24)}" else "Loading scores…", Obs.Small)
    Spacer(Modifier.height(10.dp))
    if (games.isEmpty()) { Hint("No games today.", Modifier.width(600.dp)); return }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(360.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(12.dp, 12.dp, 12.dp, 40.dp),
    ) {
        items(games, key = { it.league + it.id }) { g ->
            Tile({ openEspn() }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), focusedScale = 1.04f) {
                Box(Modifier.padding(18.dp)) { ScoreBody(g, favorite = g.hasTeam(favs), use24 = use24) }
            }
        }
    }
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

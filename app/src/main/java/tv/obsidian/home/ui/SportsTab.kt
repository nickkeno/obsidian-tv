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
import tv.obsidian.home.data.league

private val ESPN_APPS = listOf("com.espn.gtv", "com.espn.score_center", "com.espn.androidtv")

@Composable
fun SportsTab(ui: UiModel) {
    val cfg by App.config.state.collectAsState()
    val sports by App.sports.state.collectAsState()
    var sel by rememberSaveable { mutableStateOf("mine") }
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
                val live = sports.games[k]?.count { it.live } ?: 0
                Pill((league(k)?.label ?: k.uppercase()) + if (live > 0) "  • $live live" else "", selected = sel == k, onFocus = { if (it) sel = k }) { sel = k }
            }
        }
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

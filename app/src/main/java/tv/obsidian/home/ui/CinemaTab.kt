package tv.obsidian.home.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.obsidian.home.App
import tv.obsidian.home.data.CinemaRepo
import tv.obsidian.home.data.LibraryItem
import tv.obsidian.home.data.Title

fun LibraryItem.asTitle() = Title(tmdbId = tmdbId ?: 0, type = type, title = title, year = year, poster = poster)

/** First service you have that carries the title, for the poster badge. */
fun badgeFor(t: Title, mine: List<String>): String? =
    t.services.firstOrNull { s -> mine.isEmpty() || mine.any { CinemaRepo.sameService(it, s) } } ?: t.services.firstOrNull()

@Composable
fun CinemaTab(ui: UiModel) {
    val cfg by App.config.state.collectAsState()
    val cinema by App.cinema.state.collectAsState()
    val lib by App.library.state.collectAsState()
    LaunchedEffect(Unit) { App.cinema.refreshRecent() }
    val mine = cfg.cinema.services

    Column(Modifier.fillMaxSize()) {
        // Header: whatever poster is focused.
        Box(Modifier.fillMaxWidth().height(120.dp)) {
            val t = ui.focusedTitle
            if (t != null) Column {
                T(t.title, Obs.H1.copy(fontSize = 38.sp))
                val meta = listOfNotNull(t.year, if (t.type == "tv") "Series" else if (t.type == "movie") "Movie" else null, if (t.rating > 0) "★ %.1f".format(t.rating) else null, t.because?.let { "Because you watched $it" }).joinToString("  •  ")
                T(meta, Obs.Body)
                if (t.overview.isNotBlank()) T(t.overview, Obs.Small, maxLines = 2, modifier = Modifier.width(900.dp))
            } else Column {
                T("Cinema", Obs.H1.copy(fontSize = 38.sp))
                T("Your library, what to watch next, and where it's streaming", Obs.Body)
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(26.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
            if (!App.cinema.hasKey) item {
                Hint("Recommendations need a free TMDB key. Get one at themoviedb.org (Settings ▸ API), then paste it on your phone under Cinema. Your library and Jump back in work without it.", Modifier.width(900.dp))
            }
            cinema.message?.let { msg -> item { Hint(msg, Modifier.width(900.dp)) } }

            item {
                SectionTitle("Jump back in", trailing = "Apps you've watched this week")
                if (!App.cinema.hasUsageAccess()) Hint("Run Settings ▸ Set up everything to turn this on.", Modifier.width(700.dp))
                else if (cinema.recent.isEmpty()) T("Nothing yet. Watch something and it shows up here.", Obs.Small)
                else LazyRow(horizontalArrangement = Arrangement.spacedBy(20.dp), contentPadding = PaddingValues(12.dp)) {
                    items(cinema.recent, key = { it.pkg }) { r ->
                        Column {
                            AppTile(r.pkg, 200.dp, shapeFor(cfg.tileShape), { ui.launch(r.pkg) }, { ui.dialog = Dialog.AppMenu(r.pkg) }, { if (it) { ui.focusApp(r.pkg); ui.focusedTitle = null } }, showLabel = false)
                            Spacer(Modifier.height(6.dp))
                            T("${App.apps.labelFor(r.pkg)} • ${hours(r.minutes)}", Obs.Small)
                        }
                    }
                }
            }

            if (cinema.recs.isNotEmpty()) item {
                SectionTitle("Recommended for you", trailing = if (mine.isEmpty()) "Pick your services on your phone to filter" else "On ${mine.joinToString(", ")}")
                TitleRow(ui, cinema.recs, mine, inLibrary = false)
            } else if (App.cinema.hasKey && cinema.busy) item { T("Finding recommendations…", Obs.Body) }
            else if (App.cinema.hasKey && lib.items.none { it.tmdbId != null }) item {
                Hint("Add shows and movies you've watched (phone ▸ Cinema, or import your Netflix history) and recommendations show up here.", Modifier.width(900.dp))
            }

            if (lib.items.isNotEmpty()) item {
                SectionTitle("Your library", trailing = "${lib.items.size} titles")
                TitleRow(ui, lib.items.sortedByDescending { it.lastWatched }.take(40).map { it.asTitle() }, mine, inLibrary = true, keys = lib.items.sortedByDescending { it.lastWatched }.take(40).map { it.key })
            }

            if (cinema.trending.isNotEmpty()) item {
                SectionTitle("Trending this week")
                TitleRow(ui, cinema.trending, mine, inLibrary = false)
            }
        }
    }
}

@Composable
private fun TitleRow(ui: UiModel, titles: List<Title>, mine: List<String>, inLibrary: Boolean, keys: List<String>? = null) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(12.dp)) {
        items(titles.size, key = { keys?.getOrNull(it) ?: titles[it].key }) { i ->
            val t = titles[i]
            PosterCard(
                title = t.title,
                posterUrl = t.posterUrl,
                subtitle = t.year,
                badge = if (inLibrary) null else badgeFor(t, mine),
                onClick = { ui.dialog = Dialog.TitleInfo(t, inLibrary) },
                onFocus = { if (it) { ui.focusedTitle = t; ui.tint = null } },
            )
        }
    }
}

fun hours(minutes: Long) = if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"

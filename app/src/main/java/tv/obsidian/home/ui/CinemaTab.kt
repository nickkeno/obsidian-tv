package tv.obsidian.home.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import tv.obsidian.home.App
import tv.obsidian.home.data.CinemaRepo
import tv.obsidian.home.data.GENRES
import tv.obsidian.home.data.LibraryItem
import tv.obsidian.home.data.Title

fun LibraryItem.asTitle() = Title(tmdbId = tmdbId ?: 0, type = type, title = title, year = year, poster = poster)

/** First service you have that carries the title, for the poster badge. */
fun badgeFor(t: Title, mine: List<String>): String? =
    t.services.firstOrNull { s -> mine.isEmpty() || mine.any { CinemaRepo.sameService(it, s) } } ?: t.services.firstOrNull()

private val POSTER = 200.dp

/** Full-screen art for the focused title, behind the Cinema tab. */
@Composable
fun CinemaHero(t: Title?) = HeroArt(t?.backdropLarge)

/** A full-screen backdrop that crossfades as focus moves, shaded so text on the left stays readable. */
@Composable
fun HeroArt(art: String?) {
    Crossfade(art, animationSpec = tween(700), label = "hero") { url ->
        if (url != null) AsyncImage(
            url, null,
            Modifier.fillMaxSize().drawWithContent {
                drawContent()
                drawRect(Brush.horizontalGradient(listOf(Color(0xF2000000), Color(0x99000000), Color(0x00000000)), endX = size.width * 0.75f))
                drawRect(Brush.verticalGradient(listOf(Color(0x66000000), Color(0x00000000), Color(0xE6000000)), startY = 0f, endY = size.height))
            },
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
fun CinemaTab(ui: UiModel) {
    val cfg by App.config.state.collectAsState()
    val cinema by App.cinema.state.collectAsState()
    val lib by App.library.state.collectAsState()
    LaunchedEffect(Unit) { App.cinema.refreshRecent() }
    val mine = cfg.cinema.services
    var view by rememberSaveable { mutableStateOf("suggested") }
    var kind by rememberSaveable { mutableStateOf("all") }
    var genre by rememberSaveable { mutableStateOf("") }
    var onMine by rememberSaveable { mutableStateOf(false) }

    fun keep(t: Title): Boolean {
        if (kind != "all" && t.type != kind) return false
        if (genre.isNotEmpty() && GENRES.firstOrNull { it.first == genre }?.second?.let { ids -> t.genres.any { it in ids } } != true) return false
        if (onMine && mine.isNotEmpty() && t.services.none { s -> mine.any { CinemaRepo.sameService(it, s) } }) return false
        return true
    }

    Column(Modifier.fillMaxSize()) {
        // The focused title, big, over its own art.
        Box(Modifier.fillMaxWidth().height(250.dp)) {
            val t = ui.focusedTitle
            if (t != null) Column(Modifier.width(1050.dp)) {
                T(t.title, Obs.H1.copy(fontSize = 60.sp, letterSpacing = (-1).sp), maxLines = 1)
                Spacer(Modifier.height(6.dp))
                val meta = listOfNotNull(
                    t.year, if (t.type == "tv") "Series" else if (t.type == "movie") "Movie" else null,
                    if (t.rating > 0) "★ %.1f".format(t.rating) else null, badgeFor(t, mine),
                ).joinToString("  ·  ")
                T(meta, Obs.H3.copy(color = Obs.Accent))
                Spacer(Modifier.height(10.dp))
                if (t.overview.isNotBlank()) T(t.overview, Obs.Body.copy(color = Obs.Text.copy(alpha = 0.85f), lineHeight = 28.sp), maxLines = 3)
                t.because?.let { Spacer(Modifier.height(8.dp)); T("Because you watched $it", Obs.Small) }
            } else Column {
                T("Cinema", Obs.H1.copy(fontSize = 60.sp))
                T("What to watch next, and where it's streaming", Obs.Body)
            }
        }

        // Suggested | Library, then filters. Moving across doesn't change anything; OK does.
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 10.dp, horizontal = 4.dp)) {
            item { Pill("Suggested", selected = view == "suggested") { view = "suggested" } }
            item { Pill("Library · ${lib.items.size}", selected = view == "library") { view = "library" } }
            item { Spacer(Modifier.width(24.dp)) }
            item { Pill("All", selected = kind == "all") { kind = "all" } }
            item { Pill("Movies", selected = kind == "movie") { kind = "movie" } }
            item { Pill("Shows", selected = kind == "tv") { kind = "tv" } }
            if (view == "suggested") {
                if (mine.isNotEmpty()) item { Pill("On my services", selected = onMine) { onMine = !onMine } }
                items(GENRES.map { it.first }) { g -> Pill(g, selected = genre == g) { genre = if (genre == g) "" else g } }
                item { Pill(if (cinema.busy) "Refreshing…" else "↻  New picks") { if (!cinema.busy) App.cinema.refresh() } }
            }
        }

        if (view == "library") {
            val items = remember(lib, kind) { lib.items.sortedByDescending { it.lastWatched }.filter { kind == "all" || it.type == kind } }
            if (items.isEmpty()) Hint("Nothing here yet. Add shows and movies from your phone (Cinema), or import your Netflix history.", Modifier.width(900.dp))
            else LazyVerticalGrid(
                columns = GridCells.Adaptive(POSTER + 20.dp),
                verticalArrangement = Arrangement.spacedBy(26.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                contentPadding = PaddingValues(12.dp, 16.dp, 12.dp, 60.dp),
            ) {
                items(items, key = { it.key }) { item ->
                    val t = item.asTitle()
                    PosterCard(t.title, t.posterUrl, item.year, onClick = { ui.dialog = Dialog.TitleInfo(t, true) }, onFocus = { if (it) ui.focusedTitle = t }, width = POSTER)
                }
            }
            return@Column
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(22.dp), contentPadding = PaddingValues(bottom = 60.dp)) {
            if (!App.cinema.hasKey) item {
                Hint("Suggestions need a free TMDB key. Get one at themoviedb.org (Settings ▸ API), then paste it on your phone under Cinema.", Modifier.width(900.dp))
            }
            cinema.message?.let { msg -> item { Hint(msg, Modifier.width(900.dp)) } }
            val recs = cinema.recs.filter(::keep)
            val trending = cinema.trending.filter(::keep)
            if (recs.isNotEmpty()) item {
                SectionTitle("For you")
                TitleRow(ui, recs, mine)
            } else if (App.cinema.hasKey && cinema.busy) item { T("Finding picks…", Obs.Body) }
            else if (cinema.recs.isNotEmpty()) item { Hint("Nothing matches those filters. Try another genre or New picks.", Modifier.width(800.dp)) }
            else if (App.cinema.hasKey && lib.items.none { it.tmdbId != null }) item {
                Hint("Add shows and movies you've watched (phone ▸ Cinema, or import your Netflix history) and picks show up here.", Modifier.width(900.dp))
            }
            if (trending.isNotEmpty()) item {
                SectionTitle("Trending this week")
                TitleRow(ui, trending, mine)
            }
        }
    }
}

@Composable
private fun TitleRow(ui: UiModel, titles: List<Title>, mine: List<String>) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(22.dp), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 18.dp)) {
        items(titles, key = { it.key }) { t ->
            PosterCard(
                title = t.title,
                posterUrl = t.posterUrl,
                subtitle = null,
                badge = badgeFor(t, mine),
                onClick = { ui.dialog = Dialog.TitleInfo(t, false) },
                onFocus = { if (it) ui.focusedTitle = t },
                width = POSTER,
            )
        }
    }
}

fun hours(minutes: Long) = if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"

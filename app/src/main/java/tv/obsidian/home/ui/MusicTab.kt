package tv.obsidian.home.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import tv.obsidian.home.App
import tv.obsidian.home.data.Playlist
import tv.obsidian.home.data.Spotify

const val SPOTIFY = Spotify.PKG

/** Search bar, what's playing, and your pinned Spotify playlists. No app tiles. */
@Composable
fun MusicTab(ui: UiModel) {
    val cfg by App.config.state.collectAsState()
    val np by App.nowPlaying.state.collectAsState()
    val apps by App.apps.apps.collectAsState()
    val ctx = LocalContext.current
    val hasSpotify = apps.any { it.pkg == SPOTIFY }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(230.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        horizontalArrangement = Arrangement.spacedBy(26.dp),
        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 60.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    SearchBar { Spotify.search(ctx, it) }
                    if (cfg.recentSearches.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 6.dp, horizontal = 2.dp)) {
                            rowItems(cfg.recentSearches) { q -> Pill("↺  $q") { Spotify.search(ctx, q) } }
                        }
                    }
                }
                val n = np
                if (n != null) {
                    Spacer(Modifier.width(30.dp))
                    Column(Modifier.width(720.dp)) {
                        NowPlayingCard(n, Modifier.fillMaxWidth(), controls = true)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Pill("◉  Record player") { ui.player = PlayerMode.VINYL }
                            Pill("≡  Full-screen lyrics") { ui.player = PlayerMode.LYRICS }
                        }
                    }
                }
            }
        }
        if (!hasSpotify) item(span = { GridItemSpan(maxLineSpan) }) {
            Pill("Spotify isn't installed: get it from the Appstore") {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("amzn://apps/android?p=$SPOTIFY")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Your playlists", Modifier.padding(top = 12.dp), trailing = if (cfg.playlists.isEmpty()) null else "${cfg.playlists.size}") }
        item { LikedTile { Spotify.openLiked(ctx) } }
        items(cfg.playlists, key = { it.id }) { p -> PlaylistTile(p) { Spotify.open(ctx, p) } }
        if (cfg.playlists.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Hint(
                "Add your playlists from your phone: in Spotify tap ⋯ ▸ Share ▸ Copy link on a playlist, then paste it on the phone page " +
                    "(Settings ▸ Phone setup ▸ Music). They show up here with their covers.",
                Modifier.width(980.dp),
            )
        }
    }
}

/** Looks like a text box. OK opens the keyboard, the keyboard's search key plays the top hit in Spotify. */
@Composable
private fun SearchBar(onSearch: (String) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    val shape = RoundedCornerShape(50)
    if (!editing) {
        Tile({ editing = true }, Modifier.fillMaxWidth().height(84.dp), shape = shape, focusedScale = 1.02f) {
            Row(Modifier.fillMaxSize().padding(horizontal = 30.dp), verticalAlignment = Alignment.CenterVertically) {
                SearchGlyph()
                Spacer(Modifier.width(18.dp))
                T(text.ifBlank { "Search Spotify: a song, artist or album" }, Obs.H3.copy(fontSize = 26.sp, color = if (text.isBlank()) Obs.Faint else Obs.Text))
            }
        }
    } else {
        val fr = remember { FocusRequester() }
        val kb = LocalSoftwareKeyboardController.current
        LaunchedEffect(Unit) { delay(50); runCatching { fr.requestFocus() }; kb?.show() }
        Row(
            Modifier.fillMaxWidth().height(84.dp).clip(shape).background(Obs.GlassHi).border(BorderStroke(3.dp, Color.White), shape).padding(horizontal = 30.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SearchGlyph()
            Spacer(Modifier.width(18.dp))
            BasicTextField(
                text, { text = it },
                Modifier.weight(1f).focusRequester(fr).onFocusChanged { if (!it.isFocused && !it.hasFocus) editing = false },
                textStyle = Obs.H3.copy(fontSize = 26.sp, color = Obs.Text),
                singleLine = true,
                cursorBrush = SolidColor(Obs.Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { kb?.hide(); editing = false; onSearch(text) }, onDone = { kb?.hide(); editing = false; onSearch(text) }),
            )
        }
    }
}

@Composable
private fun SearchGlyph() {
    androidx.compose.foundation.Canvas(Modifier.size(30.dp)) {
        val r = size.minDimension * 0.34f
        val c = androidx.compose.ui.geometry.Offset(r + 3f, r + 3f)
        drawCircle(Obs.Text, r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(size.minDimension * 0.11f))
        drawLine(Obs.Text, c + androidx.compose.ui.geometry.Offset(r * 0.72f, r * 0.72f), androidx.compose.ui.geometry.Offset(size.width - 2f, size.height - 2f), size.minDimension * 0.12f, androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

@Composable
private fun PlaylistTile(p: Playlist, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column {
        Tile(onClick, Modifier.fillMaxWidth().aspectRatio(1f), shape = RoundedCornerShape(16.dp), focusedScale = 1.08f, onFocus = { focused = it }) {
            if (p.image != null) AsyncImage(p.image, p.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Obs.Accent.copy(alpha = 0.6f), Color(0xFF1A1A1A)))), contentAlignment = Alignment.Center) {
                T(p.name, Obs.H3, Modifier.padding(16.dp), maxLines = 3)
            }
        }
        Spacer(Modifier.height(if (focused) 16.dp else 10.dp))
        T(p.name, Obs.H3.copy(fontSize = 20.sp, color = if (focused) Obs.Text else Obs.Dim))
        if (p.type != "playlist") T(p.type.replaceFirstChar { it.uppercase() }, Obs.Small)
    }
}

@Composable
private fun LikedTile(onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column {
        Tile(onClick, Modifier.fillMaxWidth().aspectRatio(1f), shape = RoundedCornerShape(16.dp), focusedScale = 1.08f, onFocus = { focused = it }) {
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF4B2BD6), Color(0xFF9FD3C7)))), contentAlignment = Alignment.Center) {
                T("♥", Obs.H1.copy(fontSize = 84.sp, color = Color.White, fontWeight = FontWeight.Bold))
            }
        }
        Spacer(Modifier.height(if (focused) 16.dp else 10.dp))
        T("Liked Songs", Obs.H3.copy(fontSize = 20.sp, color = if (focused) Obs.Text else Obs.Dim))
    }
}

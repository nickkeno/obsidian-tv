package tv.obsidian.home.ui

import androidx.compose.ui.graphics.drawscope.rotate as rotateBy
import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Glow
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import tv.obsidian.home.App
import tv.obsidian.home.data.Game
import tv.obsidian.home.data.NowPlaying
import tv.obsidian.home.data.TileShape
import tv.obsidian.home.data.league
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun shapeFor(s: TileShape): Shape = when (s) {
    TileShape.ROUNDED -> RoundedCornerShape(14.dp)
    TileShape.SQUARE -> RoundedCornerShape(3.dp)
    TileShape.PILL -> RoundedCornerShape(50)
}

/** Every focusable thing on screen: glass when idle, bright edge + glow when focused. */
@Composable
fun Tile(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    shape: Shape = RoundedCornerShape(14.dp),
    focusedScale: Float = 1.08f,
    idle: Color = Obs.Glass,
    onFocus: (Boolean) -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.onFocusChanged { onFocus(it.isFocused || it.hasFocus) },
        shape = ClickableSurfaceDefaults.shape(shape = shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = focusedScale),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = idle,
            focusedContainerColor = Obs.GlassHi,
            pressedContainerColor = Obs.GlassHi,
            contentColor = Obs.Text,
            focusedContentColor = Color.White,
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, Obs.Edge), shape = shape),
            focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = shape),
        ),
        glow = ClickableSurfaceDefaults.glow(focusedGlow = Glow(Color.White.copy(alpha = 0.35f), 20.dp)),
        content = content,
    )
}

@Composable
fun Glass(modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(20.dp), content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier
            .clip(shape)
            .background(Color(0x80101010))
            .border(1.dp, Obs.Edge, shape)
            .padding(18.dp),
        content = content,
    )
}

@Composable
fun Label(text: String, modifier: Modifier = Modifier) = Text(text.uppercase(), style = Obs.Label, modifier = modifier)

@Composable
fun T(text: String, style: TextStyle = Obs.Body, modifier: Modifier = Modifier, maxLines: Int = 1, color: Color = Color.Unspecified) =
    Text(text, style = style, modifier = modifier, maxLines = maxLines, overflow = TextOverflow.Ellipsis, color = if (color == Color.Unspecified) style.color else color)

/** Ticks once a second. */
@Composable
fun rememberNow(): Long {
    // Nothing on screen shows seconds, so only hand out a new value when the minute changes: everything
    // that reads the time then redraws once a minute instead of every second. It still checks every
    // second so the clock is right straight after the TV wakes up.
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            val t = System.currentTimeMillis()
            if (t / 60_000 != value / 60_000) value = t
            delay(1000 - t % 1000)
        }
    }
    return now
}

fun clockText(ms: Long, use24: Boolean): Pair<String, String> {
    val d = Date(ms)
    return if (use24) SimpleDateFormat("H:mm", Locale.getDefault()).format(d) to ""
    else SimpleDateFormat("h:mm", Locale.getDefault()).format(d) to SimpleDateFormat("a", Locale.getDefault()).format(d)
}

fun dateText(ms: Long): String = SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(Date(ms))

fun timeShort(ms: Long, use24: Boolean): String = SimpleDateFormat(if (use24) "H:mm" else "h:mm a", Locale.getDefault()).format(Date(ms))

@Composable
fun rememberAppImage(pkg: String): Bitmap? {
    val bmp by produceState<Bitmap?>(null, pkg) { value = App.apps.image(pkg) }
    return bmp
}

/** An app as a 16:9 tile: its TV banner, or its icon + name if it has no banner. */
@Composable
fun AppTile(
    pkg: String,
    width: Dp,
    shape: Shape,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onFocus: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    dimmed: Boolean = false,
    showLabel: Boolean = true,
) {
    val app = App.apps.find(pkg)
    val label = App.apps.labelFor(pkg)
    val bmp = rememberAppImage(pkg)
    var focused by remember { mutableStateOf(false) }
    Column(modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
        Tile(
            onClick = onClick,
            onLongClick = onLongClick,
            shape = shape,
            modifier = Modifier.width(width).height(width * 9 / 16),
            onFocus = { focused = it; onFocus(it) },
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                when {
                    bmp != null && app?.hasBanner == true -> Image(bmp.asImageBitmap(), label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    bmp != null -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(bmp.asImageBitmap(), label, Modifier.size(width * 0.28f))
                        Spacer(Modifier.height(6.dp))
                        T(label, Obs.Small.copy(color = Obs.Text), Modifier.padding(horizontal = 8.dp))
                    }
                    else -> T(label, Obs.H3, Modifier.padding(8.dp))
                }
                if (dimmed) Box(Modifier.fillMaxSize().background(Color(0xAA000000)), contentAlignment = Alignment.Center) { T("Hidden", Obs.Small) }
            }
        }
        if (showLabel) {
            Spacer(Modifier.height(8.dp))
            T(if (focused) label else "", Obs.Small.copy(color = Obs.Text, fontSize = 14.sp))
        }
    }
}

@Composable
fun FolderTile(name: String, apps: List<String>, width: Dp, shape: Shape, onClick: () -> Unit, onLongClick: () -> Unit, onFocus: (Boolean) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
        Tile(onClick, Modifier.width(width).height(width * 9 / 16), onLongClick = onLongClick, shape = shape, onFocus = { focused = it; onFocus(it) }) {
            Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    apps.take(4).forEach { p ->
                        val b = rememberAppImage(p)
                        Box(Modifier.size(width * 0.18f).clip(RoundedCornerShape(6.dp)).background(Obs.Glass)) {
                            if (b != null) Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                    }
                }
                T("📁 $name", Obs.H3)
            }
        }
        Spacer(Modifier.height(8.dp))
        T(if (focused) "${apps.size} apps" else "", Obs.Small)
    }
}

@Composable
fun LiveDot() = Box(Modifier.size(9.dp).clip(CircleShape).background(Obs.Live))

@Composable
fun ScoreCard(game: Game, modifier: Modifier = Modifier, favorite: Boolean = false, use24: Boolean = false) {
    Glass(modifier.width(300.dp), RoundedCornerShape(16.dp)) { ScoreBody(game, favorite, use24) }
}

/** "Sun 12:00 PM" for later days, just the time for today. */
fun gameTime(ms: Long, use24: Boolean): String {
    val today = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
    val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(ms))
    val t = timeShort(ms, use24)
    return if (day == today) t else SimpleDateFormat("EEE", Locale.getDefault()).format(Date(ms)) + " " + t
}

@Composable
fun ScoreBody(game: Game, favorite: Boolean, use24: Boolean) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (game.live) {
                LiveDot(); Spacer(Modifier.width(6.dp))
            }
            T(league(game.league)?.label ?: game.league.uppercase(), Obs.Label)
            Spacer(Modifier.weight(1f))
            val status = if (game.state == "pre") gameTime(game.start, use24) else game.detail
            T(status, Obs.Small.copy(color = if (game.live) Obs.Live else Obs.Faint, fontWeight = FontWeight.SemiBold))
        }
        Spacer(Modifier.height(10.dp))
        TeamRow(game, away = true)
        Spacer(Modifier.height(6.dp))
        TeamRow(game, away = false)
        val extra = listOfNotNull(game.broadcast, if (favorite) "★ Your team" else null).joinToString("  •  ")
        if (extra.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            T(extra, Obs.Small)
        }
    }
}

@Composable
private fun TeamRow(game: Game, away: Boolean) {
    val t = if (away) game.away else game.home
    val other = if (away) game.home else game.away
    val leading = game.state != "pre" && (t.winner || ((t.score?.toIntOrNull() ?: 0) > (other.score?.toIntOrNull() ?: 0)))
    Row(verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(t.logo, t.abbr, Modifier.size(30.dp))
        Spacer(Modifier.width(10.dp))
        t.rank?.let { T("#$it", Obs.Small.copy(color = Obs.Accent, fontWeight = FontWeight.Bold)); Spacer(Modifier.width(6.dp)) }
        T(t.abbr, Obs.H3.copy(fontSize = 18.sp, color = if (leading || game.state == "pre") Obs.Text else Obs.Dim))
        Spacer(Modifier.width(8.dp))
        T(t.record ?: "", Obs.Small)
        Spacer(Modifier.weight(1f))
        if (game.state != "pre") T(t.score ?: "", Obs.H2.copy(fontSize = 24.sp, fontWeight = if (leading) FontWeight.Bold else FontWeight.Normal, color = if (leading) Obs.Text else Obs.Dim))
    }
}

@Composable
fun NowPlayingCard(np: NowPlaying, modifier: Modifier = Modifier, controls: Boolean, large: Boolean = false) {
    val art = 1.dp * if (large) 220 else 84
    Glass(modifier, RoundedCornerShape(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(art).clip(RoundedCornerShape(12.dp)).background(Obs.Glass), contentAlignment = Alignment.Center) {
                if (np.art != null) Image(np.art.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else T("♪", Obs.H1)
            }
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Label(if (np.playing) "Now playing • ${appName(np.pkg)}" else "Paused • ${appName(np.pkg)}")
                Spacer(Modifier.height(6.dp))
                T(np.title, if (large) Obs.H1 else Obs.H3, maxLines = 2)
                T(listOf(np.artist, np.album).filter { it.isNotBlank() }.joinToString(" — "), Obs.Body)
                if (controls) {
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        IconButton("⏮") { App.nowPlaying.previous() }
                        IconButton(if (np.playing) "❚❚" else "▶") { App.nowPlaying.playPause() }
                        IconButton("⏭") { App.nowPlaying.next() }
                    }
                }
            }
        }
    }
}

@Composable
fun IconButton(symbol: String, onClick: () -> Unit) {
    Tile(onClick, Modifier.size(52.dp), shape = CircleShape) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { T(symbol, Obs.H3.copy(fontSize = 20.sp)) }
    }
}

/** A text button. */
@Composable
fun Pill(text: String, modifier: Modifier = Modifier, selected: Boolean = false, onFocus: (Boolean) -> Unit = {}, onClick: () -> Unit) {
    Tile(
        onClick, modifier, shape = RoundedCornerShape(50), focusedScale = 1.05f,
        idle = if (selected) Obs.Accent.copy(alpha = 0.35f) else Obs.Glass, onFocus = onFocus,
    ) {
        T(text, Obs.H3.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold), Modifier.padding(horizontal = 22.dp, vertical = 11.dp))
    }
}

@Composable
fun PosterCard(title: String, posterUrl: String?, subtitle: String?, onClick: () -> Unit, onFocus: (Boolean) -> Unit = {}, badge: String? = null, width: Dp = 150.dp) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width(width)) {
        Tile(onClick, Modifier.width(width).height(width * 1.5f), shape = RoundedCornerShape(14.dp), focusedScale = 1.14f, onFocus = { focused = it; onFocus(it) }) {
            Box(Modifier.fillMaxSize()) {
                if (posterUrl != null) AsyncImage(posterUrl, title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) { T(title, Obs.H3, maxLines = 4) }
                if (badge != null) {
                    Box(Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xCC000000))) {
                        T(badge, Obs.Small.copy(color = Obs.Text, fontSize = 11.sp), Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Spacer(Modifier.height(if (focused) 10.dp else 0.dp))
        T(title, Obs.Small.copy(color = if (focused) Obs.Text else Obs.Dim, fontSize = 17.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
        if (subtitle != null) T(subtitle, Obs.Small)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: String? = null) {
    Row(modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.Bottom) {
        T(text, Obs.H2)
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            T(trailing, Obs.Small, Modifier.padding(bottom = 3.dp))
        }
    }
}

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) {
    Glass(modifier, RoundedCornerShape(14.dp)) { T(text, Obs.Body, maxLines = 4) }
}

/** Settings gear, drawn so it stays crisp at any size. */
@Composable
fun GearIcon(color: Color, size: Dp = 26.dp) {
    androidx.compose.foundation.Canvas(Modifier.size(size)) {
        val r = this.size.minDimension / 2
        val c = center
        for (i in 0 until 8) {
            rotateBy(i * 45f, c) {
                drawRoundRect(color, androidx.compose.ui.geometry.Offset(c.x - r * 0.17f, c.y - r * 0.98f), androidx.compose.ui.geometry.Size(r * 0.34f, r * 0.4f), androidx.compose.ui.geometry.CornerRadius(r * 0.08f))
            }
        }
        drawCircle(color, r * 0.52f, c, style = androidx.compose.ui.graphics.drawscope.Stroke(r * 0.34f))
    }
}

package tv.obsidian.home.ui

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import tv.obsidian.home.data.LyricLine
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import tv.obsidian.home.App
import tv.obsidian.home.data.Lyrics
import tv.obsidian.home.data.NowPlaying

enum class PlayerMode { VINYL, LYRICS }

/**
 * Full-screen now playing for whatever music app is playing (Spotify, Amazon Music...): a spinning record with
 * the album art as its label, or big synced lyrics. [ambient] = shown on clean mode, so no remote hints.
 */
@Composable
fun NowPlayingScreen(mode: PlayerMode, ambient: Boolean = false) {
    val npState by App.nowPlaying.state.collectAsState()
    val np = npState
    val glow by produceState(Color(0xFF6B5532), np?.art) {
        val art = np?.art
        value = if (art == null) Color(0xFF6B5532) else withContext(Dispatchers.Default) { paletteColor(art) }
    }
    Box(
        Modifier.fillMaxSize().background(Color(0xFF070605)).drawBehind {
            drawRect(Brush.radialGradient(listOf(glow.copy(alpha = 0.55f), Color.Transparent), Offset(size.width * 0.25f, size.height * 0.45f), size.width * 0.5f))
            drawRect(Brush.radialGradient(listOf(glow.copy(alpha = 0.25f), Color.Transparent), Offset(size.width * 0.85f, size.height * 0.8f), size.width * 0.45f))
        }
    ) {
        if (np == null) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                T("Nothing playing", Obs.H1)
                T("Start a playlist in Spotify, then come back here.", Obs.Body)
            }
            return@Box
        }
        val lyrics by produceState<Lyrics?>(null, np.title, np.artist) { value = App.lyrics.find(np.artist, np.title, np.duration) }
        val clock by produceState(SystemClock.elapsedRealtime()) {
            while (true) { value = SystemClock.elapsedRealtime(); delay(200) }
        }
        val pos = np.positionNow(clock)
        when (mode) {
            PlayerMode.VINYL -> VinylLayout(np, lyrics, pos)
            PlayerMode.LYRICS -> LyricsLayout(np, lyrics, pos)
        }
        if (!ambient) {
            T(
                "OK play / pause   ◀ ▶ skip   ▲ ▼ " + (if (mode == PlayerMode.VINYL) "lyrics" else "vinyl") + "   BACK close",
                Obs.Small.copy(fontSize = 15.sp, color = Obs.Faint),
                Modifier.align(Alignment.BottomCenter).padding(bottom = 26.dp),
            )
        }
    }
}

fun appName(pkg: String): String = when (pkg) {
    "com.spotify.tv.android", "com.spotify.music" -> "Spotify"
    "com.amazon.bueller.music", "com.amazon.mp3" -> "Amazon Music"
    "com.apple.android.music" -> "Apple Music"
    else -> App.apps.labelFor(pkg)
}

private fun paletteColor(b: Bitmap): Color {
    val p = Palette.from(b).maximumColorCount(12).generate()
    val c = p.getVibrantColor(p.getDominantColor(0xFF6B5532.toInt()))
    return Color(c)
}

@Composable
private fun VinylLayout(np: NowPlaying, lyrics: Lyrics?, pos: Long) {
    Row(Modifier.fillMaxSize().padding(start = 90.dp, end = 90.dp), verticalAlignment = Alignment.CenterVertically) {
        Record(np, Modifier.size(660.dp))
        Spacer(Modifier.width(90.dp))
        Column(Modifier.weight(1f)) {
            Label("Now playing · ${appName(np.pkg)}")
            Spacer(Modifier.height(10.dp))
            T(np.title, Obs.H1.copy(fontSize = 54.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 58.sp, letterSpacing = (-1).sp), maxLines = 2)
            Spacer(Modifier.height(6.dp))
            T(listOf(np.artist, np.album).filter { it.isNotBlank() }.joinToString(" · "), Obs.H2.copy(fontSize = 26.sp, fontWeight = FontWeight.Normal, color = Obs.Dim))
            Spacer(Modifier.height(24.dp))
            Progress(pos, np.duration)
            Spacer(Modifier.height(30.dp))
            // Only the line number goes in, so the lyrics redraw when the line changes, not 5 times a second.
            LyricBlock(lyrics, if (lyrics?.synced == true) lyrics.indexAt(pos) else 0)
        }
    }
}

/** Seven lines around the one being sung, current line big and gold. Unsynced lyrics just show the start. */
@Composable
private fun LyricBlock(lyrics: Lyrics?, i: Int) {
    val lines = lyrics?.lines
    if (lines.isNullOrEmpty()) {
        T(if (lyrics == null) "Looking for lyrics…" else "No lyrics for this one", Obs.Body.copy(color = Obs.Faint))
        return
    }
    if (!lyrics.synced) {
        lines.take(7).forEach { T(it.text, Obs.H3.copy(fontSize = 26.sp, color = Obs.Dim), Modifier.padding(vertical = 4.dp)) }
        return
    }
    for (k in i - 2..i + 4) {
        val cur = k == i
        val d = kotlin.math.abs(k - i)
        val text = lines.getOrNull(k)?.text ?: ""
        T(
            text,
            Obs.H3.copy(
                fontSize = if (cur) 36.sp else 27.sp,
                fontWeight = if (cur) FontWeight.ExtraBold else FontWeight.SemiBold,
                color = (if (cur) Obs.Accent else Obs.Text).copy(alpha = if (cur) 1f else (0.6f - d * 0.1f).coerceAtLeast(0.2f)),
            ),
            Modifier.padding(vertical = if (cur) 8.dp else 5.dp),
            maxLines = 1,
        )
    }
}

/** Three lines of the song as it plays (previous, current in gold, next), for the Music tab. */
@Composable
fun LyricPeek(np: NowPlaying, modifier: Modifier = Modifier) {
    val lyrics by produceState<Lyrics?>(null, np.title, np.artist) { value = App.lyrics.find(np.artist, np.title, np.duration) }
    val clock = remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) { while (true) { clock.longValue = SystemClock.elapsedRealtime(); delay(250) } }
    // Read the clock inside derivedStateOf so only a change of line redraws, not every tick.
    val index by remember(lyrics, np) { derivedStateOf { lyrics?.takeIf { it.synced }?.indexAt(np.positionNow(clock.longValue)) ?: 0 } }
    val lines = lyrics?.lines
    Column(modifier) {
        if (lines.isNullOrEmpty()) {
            T(if (lyrics == null) "Looking for lyrics…" else "No lyrics for this one", Obs.Body.copy(color = Obs.Faint))
            return@Column
        }
        val i = index
        for (k in i - 1..i + 1) {
            val cur = k == i
            T(
                lines.getOrNull(k)?.text ?: "",
                Obs.H3.copy(fontSize = if (cur) 28.sp else 22.sp, fontWeight = if (cur) FontWeight.ExtraBold else FontWeight.SemiBold, color = if (cur) Obs.Accent else Obs.Text.copy(alpha = 0.45f)),
                Modifier.padding(vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun Progress(pos: Long, duration: Long) {
    if (duration <= 0) return
    Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x33FFFFFF))) {
        Box(Modifier.fillMaxWidth((pos.toFloat() / duration).coerceIn(0f, 1f)).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Obs.Accent))
    }
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth()) {
        T(mmss(pos), Obs.Small)
        Spacer(Modifier.weight(1f))
        T(mmss(duration), Obs.Small)
    }
}

private fun mmss(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

/** The record: grooves and a light sheen stay put, the album-art label spins, the tonearm drops while playing. */
@Composable
private fun Record(np: NowPlaying, modifier: Modifier) {
    val angle = remember { Animatable(0f) }
    LaunchedEffect(np.playing) {
        while (np.playing) {
            angle.snapTo(angle.value % 360f)
            angle.animateTo(angle.value + 360f, tween(7000, easing = LinearEasing))
        }
    }
    // Swung off the record when paused. While playing the stylus rides the grooves and creeps inward
    // with the song, from about 0.85r at the start to about 0.7r at the end (the label ends at 0.62r).
    val frac = if (np.duration > 0) (np.positionNow().toFloat() / np.duration).coerceIn(0f, 1f) else 0f
    val arm by animateFloatAsState(if (np.playing) -2f + 6f * frac else -22f, tween(900), label = "arm")
    val art = remember(np.art) { np.art?.asImageBitmap() }
    BoxWithConstraints(modifier) {
        val d = maxWidth
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            val c = Offset(size.width / 2, size.height / 2)
            drawCircle(Color(0x99000000), r * 1.02f, c + Offset(0f, r * 0.05f))
            drawCircle(Color(0xFF0C0C0C), r, c)
            var gr = r * 0.64f
            var k = 0
            while (gr < r * 0.97f) {
                drawCircle(if (k % 2 == 0) Color(0x14FFFFFF) else Color(0x08FFFFFF), gr, c, style = Stroke(1.2f))
                gr += 3.2f; k++
            }
            drawCircle(Color(0x22FFFFFF), r * 0.985f, c, style = Stroke(2f))
            drawCircle(
                Brush.sweepGradient(listOf(Color.Transparent, Color(0x1FFFFFFF), Color.Transparent, Color.Transparent, Color(0x14FFFFFF), Color.Transparent), c),
                r * 0.97f, c,
            )
        }
        // Label: album art, spinning.
        // Big label so you can actually see the album art.
        val label = d * 0.62f
        Box(Modifier.align(Alignment.Center).size(label).rotate(angle.value).clip(CircleShape).background(Brush.linearGradient(listOf(Obs.Accent, Color(0xFF3A2C14))))) {
            if (art != null) Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else T(np.title, Obs.H3.copy(textAlign = TextAlign.Center, color = Color.Black), Modifier.align(Alignment.Center).padding(20.dp), maxLines = 3)
        }
        Box(Modifier.align(Alignment.Center).size(d * 0.025f).clip(CircleShape).background(Color(0xFF050505)))
        // Tonearm, pivoting from the top right corner.
        Canvas(Modifier.fillMaxSize()) {
            val pivot = Offset(size.width * 0.98f, size.height * 0.04f)
            rotate(arm, pivot) {
                val len = size.height * 0.62f
                val end = Offset(pivot.x - len * 0.18f, pivot.y + len)
                drawLine(Color(0xFFB8B8B8), pivot, end, strokeWidth = size.width * 0.016f, cap = StrokeCap.Round)
                drawLine(Color(0x66FFFFFF), pivot, end, strokeWidth = size.width * 0.005f, cap = StrokeCap.Round)
                rotate(-10f, end) { drawRoundRect(Color(0xFFD0D0D0), end - Offset(size.width * 0.02f, 0f), Size(size.width * 0.045f, size.height * 0.07f), androidx.compose.ui.geometry.CornerRadius(6f)) }
            }
            drawCircle(Color(0xFF2A2A2A), size.width * 0.045f, pivot)
            drawCircle(Color(0xFFBDBDBD), size.width * 0.022f, pivot)
        }
    }
}

/** The five big lines of full-screen lyrics. Takes the line number so it only redraws when the line changes. */
@Composable
private fun SyncedLines(lines: List<LyricLine>, i: Int, modifier: Modifier) {
    Column(modifier.fillMaxWidth().offset(y = (-30).dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        for (k in i - 2..i + 2) {
            val text = lines.getOrNull(k)?.text ?: ""
            val cur = k == i
            val alpha = when (kotlin.math.abs(k - i)) { 0 -> 1f; 1 -> 0.5f; else -> 0.25f }
            T(
                text, Obs.H1.copy(
                    fontSize = if (cur) 68.sp else 56.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center,
                    color = (if (cur) Obs.Accent else Obs.Text).copy(alpha = alpha), letterSpacing = (-1).sp,
                ), Modifier.padding(horizontal = 120.dp), maxLines = 1,
            )
        }
    }
}

@Composable
private fun LyricsLayout(np: NowPlaying, lyrics: Lyrics?, pos: Long) {
    Box(Modifier.fillMaxSize()) {
        val lines = lyrics?.lines
        if (lines.isNullOrEmpty()) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                T("No lyrics found for this one", Obs.H1)
                T("Lyrics come from LRCLIB, a free lyrics library. Popular songs usually have them.", Obs.Body)
            }
        } else if (!lyrics.synced) {
            Column(Modifier.align(Alignment.Center).padding(horizontal = 200.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                lines.take(9).forEach { T(it.text, Obs.H2.copy(fontSize = 34.sp, textAlign = TextAlign.Center)) }
                T("(these lyrics aren't synced to the song)", Obs.Small)
            }
        } else {
            SyncedLines(lines, lyrics.indexAt(pos), Modifier.align(Alignment.Center))
        }
        Row(Modifier.align(Alignment.BottomStart).padding(start = 60.dp, bottom = 60.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(100.dp).clip(RoundedCornerShape(12.dp)).background(Obs.Glass)) {
                np.art?.let { Image(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
            Spacer(Modifier.width(22.dp))
            Column {
                T(np.title, Obs.H2.copy(fontWeight = FontWeight.Bold))
                T("${np.artist} · ${mmss(pos)}" + if (np.duration > 0) " / ${mmss(np.duration)}" else "", Obs.Body)
            }
        }
        T("Lyrics: LRCLIB", Obs.Small.copy(fontSize = 12.sp), Modifier.align(Alignment.BottomEnd).padding(end = 60.dp, bottom = 66.dp))
    }
}

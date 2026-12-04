package tv.obsidian.home.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

object Obs {
    val Ink = Color(0xFF07070B)
    val Night = Color(0xFF0E0E16)
    val Glass = Color(0x1AFFFFFF)
    val GlassHi = Color(0x33FFFFFF)
    val Edge = Color(0x26FFFFFF)
    val Text = Color(0xFFF3F2F8)
    val Dim = Color(0xB3E6E4EE)
    val Faint = Color(0x73E6E4EE)
    val Accent = Color(0xFF9B8CFF)
    val Accent2 = Color(0xFF5EE6D0)
    val Live = Color(0xFFFF4D5E)
    val Good = Color(0xFF5BE38C)
    val Warn = Color(0xFFFFC857)

    val Huge = TextStyle(fontSize = 150.sp, fontWeight = FontWeight.Thin, color = Text, letterSpacing = (-4).sp)
    val H1 = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Light, color = Text)
    val H2 = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Medium, color = Text)
    val H3 = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = Text)
    val Body = TextStyle(fontSize = 16.sp, color = Dim)
    val Small = TextStyle(fontSize = 13.sp, color = Faint)
    val Label = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Faint, letterSpacing = 1.5.sp)
}

/** Lets every size in the app be written for a 1920x1080 screen, whatever density the TV reports. */
@Composable
fun DesignScale(content: @Composable () -> Unit) {
    val m = LocalContext.current.resources.displayMetrics
    val px = maxOf(m.widthPixels, m.heightPixels).coerceAtLeast(1)
    CompositionLocalProvider(LocalDensity provides Density(px / 1920f, 1f), content = content)
}

@Composable
fun ObsidianTheme(content: @Composable () -> Unit) = DesignScale {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Obs.Accent,
            secondary = Obs.Accent2,
            background = Obs.Ink,
            surface = Obs.Night,
            onSurface = Obs.Text,
            onBackground = Obs.Text,
            border = Obs.Edge,
        ),
        content = content,
    )
}

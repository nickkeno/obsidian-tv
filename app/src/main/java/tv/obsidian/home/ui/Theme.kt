package tv.obsidian.home.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import tv.obsidian.home.R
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
    val Faint = Color(0x99E6E4EE)
    /** Old gold: reads well on black-and-white photos. */
    val Accent = Color(0xFFCFB991)
    val Accent2 = Color(0xFF5EE6D0)
    val Live = Color(0xFFFF4D5E)
    val Good = Color(0xFF5BE38C)
    val Warn = Color(0xFFFFC857)

    /** Big Shoulders Display (SIL Open Font License). */
    val ClockFont = FontFamily(Font(R.font.clock_light, FontWeight.Light), Font(R.font.clock_semibold, FontWeight.SemiBold))
    /** Playfair Display Italic (SIL Open Font License). */
    val QuoteFont = FontFamily(Font(R.font.quote_italic, FontWeight.Normal, FontStyle.Italic))

    val Huge = TextStyle(fontSize = 330.sp, fontFamily = ClockFont, fontWeight = FontWeight.Light, color = Text, lineHeight = 300.sp)
    val Date = TextStyle(fontSize = 38.sp, fontFamily = ClockFont, fontWeight = FontWeight.SemiBold, color = Text, letterSpacing = 2.sp)
    val Quote = TextStyle(fontSize = 30.sp, fontFamily = QuoteFont, fontStyle = FontStyle.Italic, color = Text)
    // Sized for a couch: bigger and heavier than phone UI.
    val H1 = TextStyle(fontSize = 46.sp, fontWeight = FontWeight.Bold, color = Text)
    val H2 = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Text)
    val H3 = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = Text)
    val Body = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Medium, color = Dim)
    val Small = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Faint)
    val Label = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Faint, letterSpacing = 1.8.sp)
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

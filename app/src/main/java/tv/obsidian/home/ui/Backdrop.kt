package tv.obsidian.home.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import tv.obsidian.home.App

/** Wallpaper (or the default obsidian glow), dimmed, with a color wash that follows the focused app. */
@Composable
fun Backdrop(tint: Color?, extraDim: Float = 0f) {
    val wp by App.wallpapers.current.collectAsState()
    val cfg by App.config.state.collectAsState()
    val wash by animateColorAsState(tint ?: Color.Transparent, tween(700), label = "wash")
    Box(Modifier.fillMaxSize().background(Obs.Ink)) {
        Crossfade(wp, animationSpec = tween(1200), label = "wallpaper") { bmp ->
            if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else DefaultArt()
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = (cfg.wallpaper.dim + extraDim).coerceIn(0f, 0.92f))))
        Box(
            Modifier.fillMaxSize().drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(wash.copy(alpha = wash.alpha * 0.55f), Color.Transparent),
                        center = Offset(size.width * 0.15f, size.height * 0.2f),
                        radius = size.width * 0.9f,
                    )
                )
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)), startY = size.height * 0.45f))
            }
        )
    }
}

@Composable
private fun DefaultArt() {
    Box(
        Modifier.fillMaxSize().drawBehind {
            drawRect(Brush.linearGradient(listOf(Color(0xFF12101C), Color(0xFF050508)), Offset.Zero, Offset(size.width, size.height)))
            drawRect(Brush.radialGradient(listOf(Color(0x557B5CFF), Color.Transparent), Offset(size.width * 0.85f, size.height * 0.1f), size.width * 0.55f))
            drawRect(Brush.radialGradient(listOf(Color(0x3329C7B0), Color.Transparent), Offset(size.width * 0.05f, size.height * 0.95f), size.width * 0.5f))
            drawRect(Brush.radialGradient(listOf(Color(0x22FF5AA5), Color.Transparent), Offset(size.width * 0.55f, size.height * 0.65f), size.width * 0.35f))
        }
    )
}

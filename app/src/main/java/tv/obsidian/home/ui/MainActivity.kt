package tv.obsidian.home.ui

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.obsidian.home.App

class MainActivity : ComponentActivity() {
    private lateinit var ui: UiModel
    private var swallowUp = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = UiModel(lifecycleScope)
        setContent {
            ObsidianTheme {
                val cfg by App.config.state.collectAsState()
                LaunchedEffect(ui.clean, cfg.clean.keepAwake) {
                    if (ui.clean && cfg.clean.keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
                Box(Modifier.fillMaxSize()) {
                    Backdrop(tint = null, extraDim = if (ui.clean) 0f else 0.25f)
                    if (!ui.clean && ui.tab == Tab.CINEMA) CinemaHero(ui.focusedTitle)
                    if (!ui.clean && ui.tab == Tab.HOME) HeroArt(ui.heroArt)
                    AnimatedContent(ui.clean, transitionSpec = { fadeIn(tween(450)) togetherWith fadeOut(tween(450)) }, label = "clean") { clean ->
                        if (clean) CleanScreen() else HomeShell(ui)
                    }
                    ui.player?.let { mode -> if (!ui.clean) NowPlayingScreen(mode) }
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    ui.player != null -> ui.player = null
                    ui.dialog != null -> ui.dialog = null
                    ui.tab != Tab.HOME -> { ui.tab = Tab.HOME; ui.homeEpoch++ }
                    App.config.value.clean.enabled -> ui.clean = true
                }
            }
        })

        // Fade back to clean mode after a while with no button presses.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(1000)
                    val c = App.config.value.clean
                    val idleMs = SystemClock.uptimeMillis() - ui.lastInput
                    if (!ui.clean && ui.player == null && c.enabled && c.idleSeconds > 0 && ui.dialog == null && idleMs > c.idleSeconds * 1000L) ui.clean = true
                }
            }
        }
        handleIntent(intent, first = true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent, first = false)
    }

    private fun handleIntent(intent: Intent?, first: Boolean) {
        val fromHome = intent?.getBooleanExtra(EXTRA_FROM_HOME, false) == true || intent?.hasCategory(Intent.CATEGORY_HOME) == true
        if (!first || fromHome && !App.config.value.clean.startInClean) ui.goHome()
    }

    override fun onResume() {
        super.onResume()
        ui.lastInput = SystemClock.uptimeMillis()
        App.cinema.refreshRecent()
        App.nowPlaying.refresh()
        App.system.refreshStatus()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        ui.lastInput = SystemClock.uptimeMillis()
        App.wallpapers.lastInput = ui.lastInput
        val passThrough = event.keyCode in PASS_THROUGH
        if (!passThrough) {
            if (event.action == KeyEvent.ACTION_UP && event.keyCode == swallowUp) {
                swallowUp = -1
                return true
            }
            val mode = ui.player
            if (mode != null && !ui.clean && event.keyCode != KeyEvent.KEYCODE_BACK) {
                // Remote controls the music while the record player is open.
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) when (event.keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> App.nowPlaying.playPause()
                    KeyEvent.KEYCODE_DPAD_LEFT -> App.nowPlaying.previous()
                    KeyEvent.KEYCODE_DPAD_RIGHT -> App.nowPlaying.next()
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> ui.player = if (mode == PlayerMode.VINYL) PlayerMode.LYRICS else PlayerMode.VINYL
                }
                return true
            }
            if (ui.clean && event.action == KeyEvent.ACTION_DOWN) {
                // Any button on clean mode just reveals the home page.
                swallowUp = event.keyCode
                ui.goHome()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        const val EXTRA_FROM_HOME = "from_home"
        private val PASS_THROUGH = setOf(
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND,
        )
    }
}

package tv.obsidian.home.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tv.obsidian.home.App
import tv.obsidian.home.data.Config
import tv.obsidian.home.data.Phase
import tv.obsidian.home.data.Quotes
import tv.obsidian.home.data.Spotlight
import tv.obsidian.home.data.SportsState
import tv.obsidian.home.data.Weather
import tv.obsidian.home.data.league
import java.time.Instant
import java.time.ZoneId

private val CLOCK_SHADOW = Shadow(Color(0xCC000000), blurRadius = 60f)

/**
 * The default screen: daily quote on top, a big centered clock, and a strip of widgets along the bottom
 * (weather, what's live or coming up for your teams, golf / UFC). While music plays it turns into a record player.
 */
@Composable
fun CleanScreen(showHint: Boolean = true) {
    val cfg by App.config.state.collectAsState()
    val np by App.nowPlaying.state.collectAsState()
    val n = np
    val vinyl = cfg.clean.vinylWhenPlaying && n != null && n.playing && n.isMusic
    AnimatedContent(vinyl, transitionSpec = { fadeIn(tween(700)) togetherWith fadeOut(tween(700)) }, label = "vinyl") { v ->
        if (v && n != null) NowPlayingScreen(PlayerMode.VINYL, ambient = true) else ClockScreen(cfg)
    }
}

@Composable
private fun ClockScreen(cfg: Config) {
    val now = rememberNow()
    val weather by App.weather.state.collectAsState()
    val sports by App.sports.state.collectAsState()
    val np by App.nowPlaying.state.collectAsState()
    val wall by App.wallpapers.current.collectAsState()
    val minute = now / 60_000
    val spots = remember(sports, cfg.sports, minute) { App.sports.spotlights(now) }
    val (time, ampm) = clockText(now, cfg.use24h)
    val day = remember(minute) { Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate() }

    Box(Modifier.fillMaxSize().padding(horizontal = 60.dp, vertical = 40.dp)) {
        if (cfg.clean.showQuote) {
            val q = remember(day) { Quotes.forDay(day) }
            Column(Modifier.align(Alignment.TopCenter).widthIn(max = 1200.dp).padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T("“${q.text}”", Obs.Quote.copy(textAlign = TextAlign.Center, shadow = CLOCK_SHADOW), maxLines = 2)
                Spacer(Modifier.height(8.dp))
                T(q.by.uppercase(), Obs.Label.copy(color = Obs.Accent, letterSpacing = 4.sp, fontSize = 15.sp))
            }
        }

        Column(Modifier.align(Alignment.Center).padding(bottom = 120.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.Bottom) {
                T(time, Obs.Huge.copy(shadow = CLOCK_SHADOW))
                if (ampm.isNotEmpty()) T(ampm, Obs.Date.copy(fontSize = 48.sp, shadow = CLOCK_SHADOW), Modifier.padding(start = 12.dp, bottom = 58.dp))
            }
            T(dateText(now).uppercase(), Obs.Date.copy(color = Obs.Text.copy(alpha = 0.9f), shadow = CLOCK_SHADOW))
        }

        val tiles = remember(weather, sports, spots, np, cfg, minute) { stripTiles(cfg, weather, sports, spots, now, np?.takeIf { it.playing }?.let { "${it.title} · ${it.artist}" }) }
        if (tiles.isNotEmpty()) {
            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
            ) {
                tiles.forEach { StripTile(it, Modifier.weight(1f).widthIn(max = 420.dp)) }
            }
        }

        wall?.credit?.let { T(it, Obs.Small.copy(fontSize = 12.sp, color = Obs.Faint.copy(alpha = 0.6f)), Modifier.align(Alignment.BottomEnd).padding(top = 8.dp)) }
    }
}

data class StripInfo(val label: String, val title: String, val sub: String, val live: Boolean = false, val gold: Boolean = false)

@Composable
fun StripTile(s: StripInfo, modifier: Modifier) {
    Glass(modifier, RoundedCornerShape(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (s.live) { LiveDot(); Spacer(Modifier.width(8.dp)) }
            T(s.label.uppercase(), Obs.Label.copy(color = if (s.gold) Obs.Accent else Obs.Faint, letterSpacing = 2.5.sp))
        }
        Spacer(Modifier.height(8.dp))
        T(s.title, Obs.H2.copy(fontSize = 28.sp))
        Spacer(Modifier.height(2.dp))
        T(s.sub, Obs.Small.copy(fontSize = 15.sp, color = Obs.Dim))
    }
}

/** Up to four widgets: weather, the top spotlight, the next one (or music), then golf / UFC / other live games. */
fun stripTiles(cfg: Config, w: Weather?, sports: SportsState, spots: List<Spotlight>, now: Long, music: String?): List<StripInfo> {
    val out = mutableListOf<StripInfo>()
    if (cfg.clean.showWeather && w != null) {
        val next = w.days.getOrNull(1)
        out += StripInfo("Weather", "${w.emoji} ${w.temp}${w.unit}", "H ${w.hi}° · L ${w.lo}°" + (next?.let { " · ${it.day} ${it.hi}°" } ?: ""))
    }
    if (cfg.clean.showScores) {
        val used = mutableSetOf<String>()
        spots.take(2).forEach { sp -> out += spotTile(sp, now, cfg.use24h); used += sp.key }
        if (music != null && cfg.clean.showNowPlaying) out += StripInfo("Now playing", music.substringBefore(" · "), music.substringAfter(" · "))
        // Golf leaderboard during a tournament, else the next UFC card, else other live games.
        val golf = sports.golf.firstOrNull { it.live && "golf:${it.id}" !in used && it.leaders.isNotEmpty() }
        if (golf != null && "golf" in cfg.sports.leagues) {
            val l = golf.leaders.first()
            out += StripInfo("⛳ Leader", "${l.short} ${l.score}", golf.name, live = true)
        }
        val card = sports.ufc.firstOrNull { "ufc:${it.id}" !in used && it.state != "post" }
        if (card != null && "ufc" in cfg.sports.leagues && out.size < 4) {
            out += StripInfo("🥊 UFC", card.main?.let { "${last(it.red)} vs ${last(it.blue)}" } ?: card.name, if (card.live) "Live now" else gameTime(card.start, cfg.use24h), live = card.live)
        }
        sports.all.filter { it.live && spots.none { s -> s.game?.id == it.id } }.take(4 - out.size.coerceAtMost(4)).forEach { g ->
            out += StripInfo(league(g.league)?.label ?: g.league, "${g.away.tag} ${g.away.score ?: ""} · ${g.home.tag} ${g.home.score ?: ""}", g.detail, live = true)
        }
    } else if (music != null && cfg.clean.showNowPlaying) {
        out += StripInfo("Now playing", music.substringBefore(" · "), music.substringAfter(" · "))
    }
    return out.take(4)
}

/** "vs Indiana" at home, "@ Iowa" away. */
private fun opponent(sp: Spotlight): String {
    val g = sp.game ?: return sp.title
    val home = sp.tags.any { it == "${g.league}:${g.home.abbr}" }
    return if (home) "vs ${g.away.ranked(g.away.name)}" else "@ ${g.home.ranked(g.home.name)}"
}

private fun last(name: String) = name.trim().substringAfterLast(' ')

fun spotTile(sp: Spotlight, now: Long, use24: Boolean): StripInfo {
    val who = sp.tags.firstOrNull()?.let { tagLabel(it) } ?: "Up next"
    val g = sp.game
    if (g != null) {
        return when (sp.phase) {
            Phase.LIVE -> StripInfo(who, "${g.away.tag} ${g.away.score ?: "0"} · ${g.home.tag} ${g.home.score ?: "0"}", g.detail + (g.broadcast?.let { " · $it" } ?: ""), live = true, gold = true)
            else -> StripInfo("$who next", opponent(sp), "${gameTime(g.start, use24)} · in ${countdown(g.start - now)}" + (g.broadcast?.let { " · $it" } ?: ""), gold = true)
        }
    }
    sp.card?.let { c ->
        val fight = c.main?.let { "${last(it.red)} vs ${last(it.blue)}" } ?: c.name
        return if (sp.phase == Phase.LIVE) StripInfo("🥊 UFC live", fight, c.name.substringBefore(':'), live = true, gold = true)
        else StripInfo(if (hourOf(c.start) >= 17) "🥊 UFC tonight" else "🥊 UFC today", fight, "${gameTime(c.start, use24)} · in ${countdown(c.start - now)}", gold = true)
    }
    sp.golf?.let { e ->
        val l = e.leaders.firstOrNull()
        return StripInfo("⛳ " + if (sp.phase == Phase.LIVE) "Live" else "Golf", l?.let { "${it.short} ${it.score}" } ?: e.name, e.name, live = sp.phase == Phase.LIVE)
    }
    return StripInfo(who, sp.title, "")
}

fun tagLabel(tag: String): String = when (tag) {
    "ncaab:PUR" -> "🏀 Purdue"
    "ncaaf:PUR" -> "🏈 Purdue"
    "nfl:CHI" -> "🐻 Bears"
    "mlb:CHC" -> "⚾ Cubs"
    "ufc" -> "🥊 UFC"
    "golf" -> "⛳ Golf"
    else -> tag.substringAfter(':')
}

private fun hourOf(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).hour

fun countdown(ms: Long): String {
    if (ms <= 60_000) return "a minute"
    val m = ms / 60_000
    return if (m < 60) "${m}m" else "${m / 60}h ${m % 60}m"
}

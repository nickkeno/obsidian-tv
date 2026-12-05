package tv.obsidian.home.data

import java.time.Instant
import java.time.ZoneId

enum class Phase { LIVE, SOON, TONIGHT }

/** Something worth putting on screen right now: a live game, a card starting soon, a game later today. */
data class Spotlight(
    val key: String,
    /** Photo tags, most specific first ("ncaab:PUR", then "purdue"). */
    val tags: List<String>,
    val phase: Phase,
    val start: Long,
    val title: String,
    val game: Game? = null,
    val golf: GolfEvent? = null,
    val card: FightCard? = null,
)

object Spotlights {
    private const val HOUR = 3_600_000L
    const val SOON_MS = 3 * HOUR

    /** Live first, then starting within 3 hours, then later today. Ties go by [order]. */
    fun compute(
        s: SportsState,
        favs: List<String>,
        leagues: List<String>,
        order: List<String>,
        now: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): List<Spotlight> {
        val out = mutableListOf<Spotlight>()
        fun phaseOf(state: String, start: Long): Phase? = when {
            state == "in" -> Phase.LIVE
            state != "pre" -> null
            start - now <= SOON_MS -> if (now - start < 6 * HOUR) Phase.SOON else null
            isTonight(start, now, zone) -> Phase.TONIGHT
            else -> null
        }

        for (g in s.all) {
            val mine = listOf(g.away, g.home).filter { "${g.league}:${it.abbr}" in favs }
            if (mine.isEmpty()) continue
            val phase = phaseOf(g.state, g.start) ?: continue
            val tags = mine.map { "${g.league}:${it.abbr}" } + mine.mapNotNull { if (it.abbr == "PUR" && g.league.startsWith("ncaa")) "purdue" else null }
            val me = mine.first()
            val other = if (me == g.home) g.away else g.home
            out += Spotlight("game:${g.league}:${g.id}", tags.distinct(), phase, g.start, "${me.ranked(me.name)} ${if (me == g.home) "vs" else "@"} ${other.ranked(other.name)}", game = g)
        }
        if ("ufc" in leagues) for (c in s.ufc) {
            val phase = phaseOf(c.state, c.start) ?: continue
            out += Spotlight("ufc:${c.id}", listOf("ufc"), phase, c.start, c.name, card = c)
        }
        if ("golf" in leagues) for (e in s.golf) {
            // A tournament is "in progress" Thursday to Sunday, nights included. Only call it live in daylight.
            val hour = Instant.ofEpochMilli(now).atZone(zone).hour
            val phase = when {
                e.live && hour in 7..19 -> Phase.LIVE
                e.live -> Phase.TONIGHT
                else -> phaseOf(e.state, e.start)
            } ?: continue
            out += Spotlight("golf:${e.id}", listOf("golf"), phase, e.start, e.name, golf = e)
        }
        fun rank(sp: Spotlight) = sp.tags.map { t -> order.indexOf(t).let { if (it < 0) order.size else it } }.minOrNull() ?: order.size
        return out.sortedWith(compareBy({ it.phase.ordinal }, { rank(it) }, { it.start }))
    }

    /** Later today, counting the small hours after midnight as tonight too. */
    fun isTonight(start: Long, now: Long, zone: ZoneId): Boolean {
        if (start < now) return false
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val cutoff = today.plusDays(1).atTime(4, 0).atZone(zone).toInstant().toEpochMilli()
        return start < cutoff
    }
}

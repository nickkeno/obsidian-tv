package tv.obsidian.home.data

/**
 * Picks the games most people will care about, using only what ESPN's scoreboard says:
 * the game's billing (championships, playoffs, bowls, cup knockouts), college rankings,
 * how good both teams are, and how big the TV window is.
 */
object BigGames {
    private val BIG_NOTE = Regex("championship|final|playoff|bowl|super bowl|world series|stanley cup|title|semifinal|quarterfinal", RegexOption.IGNORE_CASE)
    private val BROADCAST = setOf("ABC", "CBS", "FOX", "NBC")
    private val CABLE = setOf("ESPN", "TNT", "TBS", "PRIME VIDEO", "NETFLIX", "TRUTV")
    private val LEAGUE_WEIGHT = mapOf("nfl" to 12.0, "ncaaf" to 8.0, "nba" to 4.0, "ncaab" to 2.0)

    /** Wins over games played from "10-2" or "7-3-1", or null early in a season. */
    private fun pct(record: String?): Double? {
        val p = record?.split('-')?.mapNotNull { it.trim().toIntOrNull() } ?: return null
        if (p.size < 2) return null
        val played = p.sum()
        return if (played < 4) null else p[0].toDouble() / played
    }

    fun score(g: Game, standalone: Boolean = false): Double {
        var s = LEAGUE_WEIGHT[g.league] ?: 0.0
        g.note?.let { s += if (BIG_NOTE.containsMatchIn(it)) 40 else 8 }
        val ranks = listOfNotNull(g.home.rank, g.away.rank)
        s += when (ranks.size) {
            2 -> ranks.sumOf { 26 - it } + 15.0
            // A top team against an unranked one is rarely a big game.
            1 -> (26 - ranks[0]) * 0.5
            else -> 0.0
        }
        val a = pct(g.home.record)
        val b = pct(g.away.record)
        if (a != null && b != null) s += minOf(a, b) * 20 + (a + b) / 2 * 10
        val nets = g.networks.map { it.uppercase() } + listOfNotNull(g.broadcast?.uppercase())
        s += when {
            nets.any { n -> BROADCAST.any { n.split('/', ' ').contains(it) } } -> 8.0
            nets.any { n -> CABLE.any { n.contains(it) } } -> 6.0
            nets.isNotEmpty() -> 2.0
            else -> 0.0
        }
        // NFL prime time: the only game in its window.
        if (standalone && g.league == "nfl") s += 10
        return s
    }

    /** Upcoming games in the next day and a half, biggest first. */
    fun pick(all: List<Game>, now: Long, max: Int = 6, minScore: Double = 30.0): List<Game> {
        val soon = all.filter { it.state == "pre" && it.start in (now - 15 * 60_000L)..(now + 36 * 3600_000L) }
        return soon
            .map { g -> g to score(g, standalone = all.count { it.league == g.league && it.start == g.start } == 1) }
            .filter { it.second >= minScore }
            .sortedByDescending { it.second }
            .take(max)
            .map { it.first }
    }

    /** Live games ordered by how big they are, for the Live now row. */
    fun rank(games: List<Game>): List<Game> = games.sortedByDescending { score(it) }
}

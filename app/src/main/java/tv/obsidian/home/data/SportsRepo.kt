package tv.obsidian.home.data

import android.content.Context
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONObject
import tv.obsidian.home.App
import java.time.Instant

enum class LeagueKind { TEAMS, GOLF, UFC }

/** [query] widens ESPN's college scoreboards, which otherwise only list ranked / featured games. */
data class League(val key: String, val label: String, val path: String, val kind: LeagueKind = LeagueKind.TEAMS, val query: String = "")

val LEAGUES = listOf(
    League("nfl", "NFL", "football/nfl"),
    League("nba", "NBA", "basketball/nba"),
    League("mlb", "MLB", "baseball/mlb"),
    League("nhl", "NHL", "hockey/nhl"),
    League("ncaaf", "NCAAF", "football/college-football", query = "?groups=80&limit=300"),
    League("ncaab", "NCAAB", "basketball/mens-college-basketball", query = "?groups=50&limit=500"),
    League("golf", "Golf", "golf/pga", LeagueKind.GOLF),
    League("ufc", "UFC", "mma/ufc", LeagueKind.UFC),
    League("wnba", "WNBA", "basketball/wnba"),
    League("mls", "MLS", "soccer/usa.1"),
    League("epl", "Premier League", "soccer/eng.1"),
)

fun league(key: String) = LEAGUES.firstOrNull { it.key == key }

data class TeamLine(
    val abbr: String,
    val name: String,
    val logo: String?,
    val score: String?,
    val color: String?,
    val record: String?,
    val winner: Boolean,
    /** AP / committee rank for college teams, null when unranked or for pro leagues. */
    val rank: Int? = null,
) {
    /** "#1 UGA" for ranked college teams, plain "UGA" otherwise. */
    val tag get() = ranked(abbr)
    fun ranked(text: String) = rank?.let { "#$it $text" } ?: text
}

data class Game(
    val id: String,
    val league: String,
    /** "pre", "in" or "post". */
    val state: String,
    val detail: String,
    val start: Long,
    val home: TeamLine,
    val away: TeamLine,
    val broadcast: String?,
    /** ESPN's note on the game, e.g. "SEC Championship" or "NBA Cup - Quarterfinals". */
    val note: String? = null,
    /** TV networks carrying it nationally. */
    val networks: List<String> = emptyList(),
) {
    val live get() = state == "in"
    fun hasTeam(favs: Collection<String>) = "$league:${home.abbr}" in favs || "$league:${away.abbr}" in favs
}

data class TeamOption(val league: String, val abbr: String, val name: String, val logo: String?, val id: String = "")

/** One game from a team's schedule, seen from that team's side. */
data class SchedGame(
    val start: Long,
    /** "pre", "in" or "post". */
    val state: String,
    val detail: String,
    val home: Boolean,
    val opp: String,
    val oppName: String,
    val oppLogo: String?,
    val us: String?,
    val them: String?,
    val won: Boolean?,
    val tv: String?,
    val oppRank: Int? = null,
    val usRank: Int? = null,
)

/** A favorite team's page: record, standing, the last result and what's next. */
data class TeamCard(
    val key: String,
    val league: String,
    val abbr: String,
    val name: String,
    val logo: String?,
    val color: String?,
    val record: String?,
    val standing: String?,
    val last: SchedGame?,
    val next: SchedGame?,
    /** The rest of the upcoming games, a few of them. */
    val upcoming: List<SchedGame>,
    /** Current college rank, if any. */
    val rank: Int? = null,
)

data class GolfLeader(val pos: String, val name: String, val short: String, val score: String)

data class GolfEvent(
    val id: String,
    val name: String,
    /** "pre", "in" or "post". */
    val state: String,
    val detail: String,
    val start: Long,
    val end: Long,
    val leaders: List<GolfLeader>,
) {
    val live get() = state == "in"
}

data class Fight(val red: String, val blue: String, val weight: String, val winner: String?)

data class FightCard(
    val id: String,
    val name: String,
    val state: String,
    val detail: String,
    /** First fight (prelims). */
    val start: Long,
    /** Last fight on ESPN's list is the main event. */
    val main: Fight?,
    val fights: List<Fight>,
) {
    val live get() = state == "in"
}

data class SportsState(
    val games: Map<String, List<Game>> = emptyMap(),
    val updated: Long = 0,
    val golf: List<GolfEvent> = emptyList(),
    val ufc: List<FightCard> = emptyList(),
) {
    val all get() = games.values.flatten()
    val anyLive get() = all.any { it.live } || golf.any { it.live } || ufc.any { it.live }
}

class SportsRepo(private val ctx: Context) {
    private val _state = MutableStateFlow(SportsState())
    val state: StateFlow<SportsState> = _state

    private val _teams = MutableStateFlow<List<TeamCard>>(emptyList())
    /** Favorite teams' schedules, refreshed every 20 minutes or when favorites change. */
    val teamCards: StateFlow<List<TeamCard>> = _teams
    private val teamIds = mutableMapOf<String, Map<String, String>>()

    fun setForPreview(s: SportsState) { _state.value = s }
    fun setTeamsForPreview(t: List<TeamCard>) { _teams.value = t }

    fun start() {
        App.scope.launch {
            App.config.state.map { it.sports.leagues }.distinctUntilChanged().collect { refresh() }
        }
        App.scope.launch {
            App.config.state.map { it.sports.favoriteTeams }.distinctUntilChanged().collect { refreshTeams(it) }
        }
        App.scope.launch {
            while (true) {
                delay(20 * 60_000L)
                refreshTeams(App.config.value.sports.favoriteTeams)
            }
        }
        App.scope.launch {
            while (true) {
                // Poll fast while anything is live, slowly otherwise.
                delay(if (_state.value.anyLive) 30_000L else 5 * 60_000L)
                refresh()
            }
        }
    }

    suspend fun refresh() = coroutineScope {
        val leagues = App.config.value.sports.leagues.mapNotNull { league(it) }
        fun url(lg: League) = "https://site.api.espn.com/apis/site/v2/sports/${lg.path}/scoreboard${lg.query}"
        val old = _state.value
        val teams = leagues.filter { it.kind == LeagueKind.TEAMS }.map { lg ->
            async {
                lg.key to try {
                    parseScoreboard(lg.key, Http.get(url(lg)))
                } catch (e: Exception) {
                    old.games[lg.key] ?: emptyList()
                }
            }
        }
        val golf = leagues.firstOrNull { it.kind == LeagueKind.GOLF }?.let { lg ->
            async { runCatching { parseGolf(Http.get(url(lg))) }.getOrDefault(old.golf) }
        }
        val ufc = leagues.firstOrNull { it.kind == LeagueKind.UFC }?.let { lg ->
            async { runCatching { parseUfc(Http.get(url(lg))) }.getOrDefault(old.ufc) }
        }
        _state.value = SportsState(teams.awaitAll().toMap(), System.currentTimeMillis(), golf?.await() ?: emptyList(), ufc?.await() ?: emptyList())
    }

    /** ESPN's schedule endpoint wants the numeric team id for college teams, so look it up from the teams list. */
    private suspend fun teamId(leagueKey: String, abbr: String): String? {
        val map = teamIds[leagueKey] ?: runCatching { teams(leagueKey).associate { it.abbr.uppercase() to it.id } }.getOrNull()?.also { teamIds[leagueKey] = it }
        return map?.get(abbr.uppercase()) ?: abbr.lowercase()
    }

    suspend fun refreshTeams(favs: List<String>) = coroutineScope {
        val old = _teams.value.associateBy { it.key }
        val cards = favs.map { key ->
            async {
                val lg = league(key.substringBefore(':'))?.takeIf { it.kind == LeagueKind.TEAMS } ?: return@async null
                val abbr = key.substringAfter(':')
                runCatching {
                    val id = teamId(lg.key, abbr) ?: return@runCatching null
                    parseSchedule(key, Http.get("https://site.api.espn.com/apis/site/v2/sports/${lg.path}/teams/$id/schedule"))
                }.getOrNull() ?: old[key]
            }
        }.awaitAll().filterNotNull()
        _teams.value = cards
    }

    fun spotlights(now: Long = System.currentTimeMillis()): List<Spotlight> {
        val c = App.config.value.sports
        return Spotlights.compute(_state.value, c.favoriteTeams, c.leagues, c.spotlightOrder, now)
    }

    /** The handful of games worth showing on clean mode: live favorites, other live games, then today's favorites. */
    fun headline(max: Int = 5): List<Game> {
        val favs = App.config.value.sports.favoriteTeams
        val all = _state.value.all
        val now = System.currentTimeMillis()
        val hour = 3600_000L
        val ranked = all.filter { g ->
            g.live || (g.hasTeam(favs) && when (g.state) {
                "pre" -> g.start - now < 4 * 24 * hour
                else -> now - g.start < 20 * hour
            })
        }.sortedWith(compareBy<Game>({ !(it.live && it.hasTeam(favs)) }, { !it.live }, { !it.hasTeam(favs) }, { it.state == "post" }, { it.start }))
        return ranked.take(max)
    }

    companion object {
        fun parseScoreboard(leagueKey: String, body: String): List<Game> {
            val events = JSONObject(body).optJSONArray("events") ?: return emptyList()
            return (0 until events.length()).mapNotNull { i ->
                try {
                    val e = events.getJSONObject(i)
                    val comp = e.getJSONArray("competitions").getJSONObject(0)
                    val st = e.getJSONObject("status").getJSONObject("type")
                    val cs = comp.getJSONArray("competitors")
                    var home: TeamLine? = null
                    var away: TeamLine? = null
                    for (k in 0 until cs.length()) {
                        val c = cs.getJSONObject(k)
                        val t = c.getJSONObject("team")
                        val records = c.optJSONArray("records")
                        val line = TeamLine(
                            abbr = t.optString("abbreviation"),
                            name = t.optString("shortDisplayName", t.optString("name")),
                            logo = t.optString("logo").takeIf { it.isNotBlank() },
                            score = c.optString("score").takeIf { it.isNotBlank() },
                            color = t.optString("color").takeIf { it.isNotBlank() },
                            record = records?.optJSONObject(0)?.optString("summary")?.takeIf { it.isNotBlank() },
                            winner = c.optBoolean("winner", false),
                            rank = rankOf(c),
                        )
                        if (c.optString("homeAway") == "home") home = line else away = line
                    }
                    Game(
                        id = e.getString("id"),
                        league = leagueKey,
                        state = st.optString("state", "pre"),
                        detail = st.optString("shortDetail"),
                        start = parseTime(e.optString("date")),
                        home = home ?: return@mapNotNull null,
                        away = away ?: return@mapNotNull null,
                        broadcast = comp.optString("broadcast").takeIf { it.isNotBlank() },
                        note = comp.optJSONArray("notes")?.optJSONObject(0)?.optString("headline")?.takeIf { it.isNotBlank() },
                        networks = nationalNetworks(comp),
                    )
                } catch (ex: Exception) {
                    null
                }
            }
        }

        fun parseGolf(body: String): List<GolfEvent> {
            val events = JSONObject(body).optJSONArray("events") ?: return emptyList()
            return (0 until events.length()).mapNotNull { i ->
                runCatching {
                    val e = events.getJSONObject(i)
                    val st = e.getJSONObject("status").getJSONObject("type")
                    val comp = e.getJSONArray("competitions").getJSONObject(0)
                    val cs = comp.optJSONArray("competitors")
                    val players = (0 until (cs?.length() ?: 0)).map { cs!!.getJSONObject(it) }
                        .sortedBy { it.optInt("order", 9999) }
                    // ESPN only gives a running order, so tied players share the position of the first one.
                    val leaders = mutableListOf<GolfLeader>()
                    for (p in players.take(10)) {
                        val a = p.getJSONObject("athlete")
                        val score = p.optString("score").ifBlank { "E" }
                        val tied = players.count { it.optString("score") == p.optString("score") } > 1
                        val firstAt = players.indexOfFirst { it.optString("score") == p.optString("score") } + 1
                        leaders += GolfLeader(if (tied) "T$firstAt" else "${p.optInt("order", firstAt)}", a.optString("displayName"), a.optString("shortName", a.optString("displayName")), score)
                    }
                    GolfEvent(
                        id = e.getString("id"),
                        name = e.optString("shortName", e.optString("name")).ifBlank { e.optString("name") },
                        state = st.optString("state", "pre"),
                        detail = st.optString("shortDetail", st.optString("description")),
                        start = parseTime(e.optString("date")),
                        end = parseTime(e.optString("endDate")),
                        leaders = leaders,
                    )
                }.getOrNull()
            }
        }

        fun parseUfc(body: String): List<FightCard> {
            val events = JSONObject(body).optJSONArray("events") ?: return emptyList()
            return (0 until events.length()).mapNotNull { i ->
                runCatching {
                    val e = events.getJSONObject(i)
                    val st = e.getJSONObject("status").getJSONObject("type")
                    val comps = e.getJSONArray("competitions")
                    val fights = (0 until comps.length()).mapNotNull { k ->
                        val c = comps.getJSONObject(k)
                        val cs = c.optJSONArray("competitors") ?: return@mapNotNull null
                        if (cs.length() < 2) return@mapNotNull null
                        val list = (0 until cs.length()).map { cs.getJSONObject(it) }.sortedBy { it.optInt("order", 0) }
                        fun name(o: JSONObject) = o.optJSONObject("athlete")?.optString("displayName").orEmpty()
                        Fight(
                            red = name(list[0]),
                            blue = name(list[1]),
                            weight = c.optJSONObject("type")?.optString("abbreviation").orEmpty(),
                            winner = list.firstOrNull { it.optBoolean("winner", false) }?.let { name(it) },
                        )
                    }
                    FightCard(
                        id = e.getString("id"),
                        name = e.optString("name"),
                        state = st.optString("state", "pre"),
                        detail = st.optString("shortDetail", st.optString("description")),
                        start = parseTime(e.optString("date")),
                        main = fights.lastOrNull(),
                        fights = fights,
                    )
                }.getOrNull()
            }
        }

        fun parseSchedule(key: String, body: String, now: Long = System.currentTimeMillis()): TeamCard {
            val o = JSONObject(body)
            val t = o.getJSONObject("team")
            val me = t.optString("abbreviation").uppercase()
            val events = o.optJSONArray("events")
            val games = (0 until (events?.length() ?: 0)).mapNotNull { i ->
                runCatching {
                    val e = events!!.getJSONObject(i)
                    val c = e.getJSONArray("competitions").getJSONObject(0)
                    val st = (c.optJSONObject("status") ?: e.getJSONObject("status")).getJSONObject("type")
                    val cs = c.getJSONArray("competitors")
                    val list = (0 until cs.length()).map { cs.getJSONObject(it) }
                    val us = list.firstOrNull { it.getJSONObject("team").optString("abbreviation").uppercase() == me } ?: return@runCatching null
                    val them = list.firstOrNull { it !== us } ?: return@runCatching null
                    val tt = them.getJSONObject("team")
                    fun score(x: JSONObject): String? = x.optJSONObject("score")?.optString("displayValue")?.takeIf { it.isNotBlank() }
                        ?: x.optString("score").takeIf { it.isNotBlank() && !it.startsWith("{") }
                    val state = st.optString("state", "pre")
                    val bc = c.optJSONArray("broadcasts")
                    SchedGame(
                        start = parseTime(e.optString("date")),
                        state = state,
                        detail = st.optString("shortDetail"),
                        home = us.optString("homeAway") == "home",
                        opp = tt.optString("abbreviation"),
                        oppName = tt.optString("shortDisplayName", tt.optString("displayName")),
                        oppLogo = tt.optJSONArray("logos")?.optJSONObject(0)?.optString("href") ?: tt.optString("logo").takeIf { it.isNotBlank() },
                        us = score(us),
                        them = score(them),
                        won = if (state == "post" && us.has("winner")) us.optBoolean("winner") else null,
                        tv = bc?.optJSONObject(0)?.optJSONObject("media")?.optString("shortName")?.takeIf { it.isNotBlank() },
                        oppRank = rankOf(them),
                        usRank = rankOf(us),
                    )
                }.getOrNull()
            }.sortedBy { it.start }
            val last = games.lastOrNull { it.state == "post" }
            val ahead = games.filter { it.state != "post" && (it.state == "in" || it.start > now - 6 * 3600_000L) }
            return TeamCard(
                key = key,
                league = key.substringBefore(':'),
                abbr = me,
                name = t.optString("displayName"),
                logo = t.optString("logo").takeIf { it.isNotBlank() },
                color = t.optString("color").takeIf { it.isNotBlank() },
                record = t.optString("recordSummary").takeIf { it.isNotBlank() },
                standing = t.optString("standingSummary").takeIf { it.isNotBlank() },
                last = last,
                next = ahead.firstOrNull(),
                upcoming = ahead.drop(1).take(3),
                // The latest rank ESPN attached to one of our games: the next one if it has it, else the last.
                rank = (ahead.firstOrNull()?.usRank ?: last?.usRank),
            )
        }

        /** ESPN marks unranked teams 99. */
        private fun rankOf(c: JSONObject): Int? = c.optJSONObject("curatedRank")?.optInt("current", 99)?.takeIf { it in 1..25 }

        private fun nationalNetworks(comp: JSONObject): List<String> {
            val out = mutableListOf<String>()
            val geo = comp.optJSONArray("geoBroadcasts")
            for (k in 0 until (geo?.length() ?: 0)) {
                val g = geo!!.optJSONObject(k) ?: continue
                if (g.optJSONObject("market")?.optString("type") != "National") continue
                g.optJSONObject("media")?.optString("shortName")?.takeIf { it.isNotBlank() }?.let { out += it }
            }
            if (out.isEmpty()) {
                val bc = comp.optJSONArray("broadcasts")
                for (k in 0 until (bc?.length() ?: 0)) {
                    val b = bc!!.optJSONObject(k) ?: continue
                    if (b.optString("market") != "national") continue
                    val names = b.optJSONArray("names")
                    for (n in 0 until (names?.length() ?: 0)) names!!.optString(n).takeIf { it.isNotBlank() }?.let { out += it }
                }
            }
            return out.distinct()
        }

        private fun parseTime(s: String): Long = try {
            // ESPN sends "2026-12-04T01:15Z" (no seconds).
            Instant.parse(if (s.length == 17) s.dropLast(1) + ":00Z" else s).toEpochMilli()
        } catch (e: Exception) {
            0L
        }

        suspend fun teams(leagueKey: String): List<TeamOption> {
            val lg = league(leagueKey)?.takeIf { it.kind == LeagueKind.TEAMS } ?: return emptyList()
            val o = JSONObject(Http.get("https://site.api.espn.com/apis/site/v2/sports/${lg.path}/teams?limit=1000"))
            val arr = o.getJSONArray("sports").getJSONObject(0).getJSONArray("leagues").getJSONObject(0).getJSONArray("teams")
            return (0 until arr.length()).map { i ->
                val t = arr.getJSONObject(i).getJSONObject("team")
                TeamOption(leagueKey, t.getString("abbreviation"), t.optString("displayName"), t.optJSONArray("logos")?.optJSONObject(0)?.optString("href"), t.optString("id"))
            }.sortedBy { it.name }
        }
    }
}

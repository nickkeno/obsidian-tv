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

data class League(val key: String, val label: String, val path: String)

val LEAGUES = listOf(
    League("nfl", "NFL", "football/nfl"),
    League("nba", "NBA", "basketball/nba"),
    League("mlb", "MLB", "baseball/mlb"),
    League("nhl", "NHL", "hockey/nhl"),
    League("ncaaf", "NCAAF", "football/college-football"),
    League("ncaab", "NCAAB", "basketball/mens-college-basketball"),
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
)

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
) {
    val live get() = state == "in"
    fun hasTeam(favs: Collection<String>) = "$league:${home.abbr}" in favs || "$league:${away.abbr}" in favs
}

data class TeamOption(val league: String, val abbr: String, val name: String, val logo: String?)

data class SportsState(val games: Map<String, List<Game>> = emptyMap(), val updated: Long = 0) {
    val all get() = games.values.flatten()
}

class SportsRepo(private val ctx: Context) {
    private val _state = MutableStateFlow(SportsState())
    val state: StateFlow<SportsState> = _state

    fun setForPreview(s: SportsState) { _state.value = s }

    fun start() {
        App.scope.launch {
            App.config.state.map { it.sports.leagues }.distinctUntilChanged().collect { refresh() }
        }
        App.scope.launch {
            while (true) {
                // Poll fast while anything is live, slowly otherwise.
                delay(if (_state.value.all.any { it.live }) 30_000L else 5 * 60_000L)
                refresh()
            }
        }
    }

    suspend fun refresh() = coroutineScope {
        val leagues = App.config.value.sports.leagues.mapNotNull { league(it) }
        val results = leagues.map { lg ->
            async {
                lg.key to try {
                    parseScoreboard(lg.key, Http.get("https://site.api.espn.com/apis/site/v2/sports/${lg.path}/scoreboard"))
                } catch (e: Exception) {
                    _state.value.games[lg.key] ?: emptyList()
                }
            }
        }.awaitAll()
        _state.value = SportsState(results.toMap(), System.currentTimeMillis())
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
                    )
                } catch (ex: Exception) {
                    null
                }
            }
        }

        private fun parseTime(s: String): Long = try {
            // ESPN sends "2026-12-04T01:15Z" (no seconds).
            Instant.parse(if (s.length == 17) s.dropLast(1) + ":00Z" else s).toEpochMilli()
        } catch (e: Exception) {
            0L
        }

        suspend fun teams(leagueKey: String): List<TeamOption> {
            val lg = league(leagueKey) ?: return emptyList()
            val o = JSONObject(Http.get("https://site.api.espn.com/apis/site/v2/sports/${lg.path}/teams?limit=1000"))
            val arr = o.getJSONArray("sports").getJSONObject(0).getJSONArray("leagues").getJSONObject(0).getJSONArray("teams")
            return (0 until arr.length()).map { i ->
                val t = arr.getJSONObject(i).getJSONObject("team")
                TeamOption(leagueKey, t.getString("abbreviation"), t.optString("displayName"), t.optJSONArray("logos")?.optJSONObject(0)?.optString("href"))
            }.sortedBy { it.name }
        }
    }
}

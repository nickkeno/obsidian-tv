package tv.obsidian.home.data

import android.content.Context
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONObject
import tv.obsidian.home.App
import kotlin.math.roundToInt

data class DayForecast(val day: String, val code: Int, val hi: Int, val lo: Int)

data class Weather(
    val place: String,
    val temp: Int,
    val code: Int,
    val isDay: Boolean,
    val wind: Int,
    val hi: Int,
    val lo: Int,
    val unit: String,
    val days: List<DayForecast>,
    val updated: Long = System.currentTimeMillis(),
) {
    val emoji get() = weatherEmoji(code, isDay)
    val text get() = weatherText(code)
}

class WeatherRepo(private val ctx: Context) {
    private val _state = MutableStateFlow<Weather?>(null)
    val state: StateFlow<Weather?> = _state

    fun setForPreview(w: Weather?) { _state.value = w }

    fun start() {
        App.scope.launch {
            App.config.state.map { it.place to it.fahrenheit }.distinctUntilChanged().collect { load() }
        }
        App.scope.launch {
            while (true) {
                delay(15 * 60_000L)
                load()
            }
        }
    }

    suspend fun load() {
        val cfg = App.config.value
        val place = cfg.place ?: run { _state.value = null; return }
        val unit = if (cfg.fahrenheit) "fahrenheit" else "celsius"
        val wind = if (cfg.fahrenheit) "mph" else "kmh"
        try {
            val body = Http.get(
                "https://api.open-meteo.com/v1/forecast?latitude=${place.lat}&longitude=${place.lon}" +
                    "&current=temperature_2m,weather_code,is_day,wind_speed_10m" +
                    "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
                    "&temperature_unit=$unit&wind_speed_unit=$wind&timezone=auto&forecast_days=5"
            )
            _state.value = parse(body, place.name, if (cfg.fahrenheit) "°F" else "°C")
        } catch (_: Exception) {
            // Keep the last good forecast on screen.
        }
    }

    companion object {
        fun parse(body: String, place: String, unit: String): Weather {
            val o = JSONObject(body)
            val cur = o.getJSONObject("current")
            val daily = o.getJSONObject("daily")
            val times = daily.getJSONArray("time")
            val codes = daily.getJSONArray("weather_code")
            val max = daily.getJSONArray("temperature_2m_max")
            val min = daily.getJSONArray("temperature_2m_min")
            val days = (0 until times.length()).map { i ->
                val date = java.time.LocalDate.parse(times.getString(i))
                DayForecast(
                    day = if (i == 0) "Today" else date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()),
                    code = codes.optInt(i),
                    hi = max.optDouble(i).roundToInt(),
                    lo = min.optDouble(i).roundToInt(),
                )
            }
            return Weather(
                place = place,
                temp = cur.optDouble("temperature_2m").roundToInt(),
                code = cur.optInt("weather_code"),
                isDay = cur.optInt("is_day", 1) == 1,
                wind = cur.optDouble("wind_speed_10m").roundToInt(),
                hi = days.firstOrNull()?.hi ?: 0,
                lo = days.firstOrNull()?.lo ?: 0,
                unit = unit,
                days = days,
            )
        }

        /** Search by city name, or by US ZIP code. */
        suspend fun geocode(query: String): List<Place> {
            val q = query.trim()
            if (q.matches(Regex("\\d{5}"))) {
                val o = JSONObject(Http.get("https://api.zippopotam.us/us/$q"))
                val p = o.getJSONArray("places").getJSONObject(0)
                return listOf(Place("${p.getString("place name")}, ${p.getString("state abbreviation")}", p.getString("latitude").toDouble(), p.getString("longitude").toDouble()))
            }
            val o = JSONObject(Http.get("https://geocoding-api.open-meteo.com/v1/search?count=6&language=en&name=${Http.enc(q)}"))
            val arr = o.optJSONArray("results") ?: return emptyList()
            return (0 until arr.length()).map { i ->
                val r = arr.getJSONObject(i)
                val region = listOfNotNull(r.optString("admin1").takeIf { it.isNotBlank() }, r.optString("country_code").takeIf { it.isNotBlank() && it != "US" })
                Place(listOf(r.getString("name")).plus(region).joinToString(", "), r.getDouble("latitude"), r.getDouble("longitude"))
            }
        }
    }
}

fun weatherText(code: Int): String = when (code) {
    0 -> "Clear"
    1 -> "Mostly clear"
    2 -> "Partly cloudy"
    3 -> "Cloudy"
    45, 48 -> "Fog"
    51, 53, 55, 56, 57 -> "Drizzle"
    61, 63, 66 -> "Rain"
    65, 67 -> "Heavy rain"
    71, 73, 77 -> "Snow"
    75 -> "Heavy snow"
    80, 81 -> "Showers"
    82 -> "Heavy showers"
    85, 86 -> "Snow showers"
    95 -> "Thunderstorms"
    96, 99 -> "Storms & hail"
    else -> "—"
}

fun weatherEmoji(code: Int, day: Boolean = true): String = when (code) {
    0 -> if (day) "☀️" else "🌙"
    1, 2 -> if (day) "⛅" else "☁️"
    3 -> "☁️"
    45, 48 -> "🌫️"
    51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> "🌧️"
    71, 73, 75, 77, 85, 86 -> "❄️"
    95, 96, 99 -> "⛈️"
    else -> "🌡️"
}

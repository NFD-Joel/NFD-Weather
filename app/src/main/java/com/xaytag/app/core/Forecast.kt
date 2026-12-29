package com.xaytag.app.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** Eine Stunde ab [at]. Regen, Wetter und Böen gelten für die Stunde, die dann beginnt. */
data class Hour(val at: LocalDateTime, val temp: Double, val feels: Double, val rain: Double, val chance: Int?, val code: Int, val light: Boolean, val wind: Double, val gust: Double, val from: Int, val uv: Double)
data class Day(val date: LocalDate, val code: Int, val low: Double, val high: Double, val rain: Double, val chance: Int?, val gust: Double, val uv: Double)
data class Forecast(val zone: ZoneId, val loaded: Long, val now: Hour?, val hours: List<Hour>, val days: List<Day>) {
    /** Gemessenes Jetzt nur, solange es frisch ist, sonst die passende Stunde aus der Vorhersage. */
    fun at(t: LocalDateTime): Hour? {
        val h = hours.lastOrNull { it.at <= t && it.at.plusHours(1) > t }
        val n = now?.takeIf { ChronoUnit.MINUTES.between(it.at, t) in -30..75 } ?: return h
        // Regen und UV stehen nur in den Stunden
        return n.copy(rain = h?.rain ?: 0.0, chance = h?.chance, uv = h?.uv ?: n.uv)
    }
    fun next(t: LocalDateTime, n: Int): List<Hour> = hours.filter { it.at.plusHours(1) > t }.take(n)
    fun of(d: LocalDate): List<Hour> = hours.filter { it.at.toLocalDate() == d }
    fun day(d: LocalDate): Day? = days.firstOrNull { it.date == d }
}

enum class Sky(val label: String) {
    CLEAR("Clear"), PARTLY("Partly cloudy"), CLOUDY("Cloudy"), FOG("Fog"), DRIZZLE("Light rain"), RAIN("Rain"), SNOW("Snow"), STORM("Thunderstorm")
}
/** Nummern der Weltwetterorganisation (WMO). */
fun sky(code: Int): Sky = when (code) {
    0 -> Sky.CLEAR; 1, 2 -> Sky.PARTLY; 3 -> Sky.CLOUDY; 45, 48 -> Sky.FOG
    in 51..57, 61, 80 -> Sky.DRIZZLE; in 71..77, 85, 86 -> Sky.SNOW; in 95..99 -> Sky.STORM
    in 58..67, 81, 82 -> Sky.RAIN; else -> Sky.CLOUDY
}
fun skyText(code: Int, light: Boolean) = if (code == 1) (if (light) "Mostly sunny" else "Mostly clear") else if (code == 0 && light) "Sunny" else sky(code).label
val Sky.wet get() = this >= Sky.DRIZZLE

const val FORECAST = "https://api.open-meteo.com/v1/forecast"
const val SEARCH = "https://geocoding-api.open-meteo.com/v1/search"

private const val PER_HOUR = "temperature_2m,apparent_temperature,precipitation_probability,precipitation,weather_code,is_day,wind_speed_10m,wind_gusts_10m,wind_direction_10m,uv_index"
private const val PER_DAY = "weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum,precipitation_probability_max,wind_gusts_10m_max,uv_index_max"
private const val CURRENT = "temperature_2m,apparent_temperature,weather_code,is_day,wind_speed_10m,wind_gusts_10m,wind_direction_10m"

/** Zwei Stellen sind etwa ein Kilometer. Genauer erfährt es der Wetterdienst nie. */
fun rounded(x: Double) = (x * 100).roundToInt() / 100.0
fun forecastUrl(lat: Double, lon: Double) = "$FORECAST?latitude=${rounded(lat)}&longitude=${rounded(lon)}&current=$CURRENT&hourly=$PER_HOUR&daily=$PER_DAY&timezone=auto&forecast_days=10"
fun searchUrl(text: String) = "$SEARCH?name=${java.net.URLEncoder.encode(text.trim().take(80), "UTF-8")}&count=20&language=en&format=json"

private class Table(any: Any?) {
    val m = any as? Map<*, *> ?: throw IllegalArgumentException("Tabelle fehlt")
    fun list(k: String) = m[k] as? List<*> ?: emptyList<Any>()
    fun num(k: String, i: Int): Double? = (list(k).getOrNull(i) as? Number)?.toDouble()
    fun one(k: String): Double? = (m[k] as? Number)?.toDouble()
}

/** Liest die Antwort von Open-Meteo. Lücken am Ende der Vorhersage werden weggelassen, nicht mit Nullen gefüllt. */
fun readForecast(any: Any?, loaded: Long): Forecast {
    val top = Table(any)
    val zone = ZoneId.of(top.m["timezone"] as String)
    val h = Table(top.m["hourly"])
    val times = h.list("time").map { LocalDateTime.parse(it as String) }
    val hours = times.mapIndexedNotNull { i, t ->
        // Regen, Böen und Wetter nennt der Dienst für die vergangene Stunde. Für die kommende steht es also eins weiter.
        val n = if (i + 1 < times.size) i + 1 else i
        val temp = h.num("temperature_2m", i) ?: return@mapIndexedNotNull null
        Hour(
            t, temp, h.num("apparent_temperature", i) ?: temp, h.num("precipitation", n) ?: 0.0, h.num("precipitation_probability", n)?.toInt(), (h.num("weather_code", n) ?: h.num("weather_code", i) ?: return@mapIndexedNotNull null).toInt(),
            h.num("is_day", i) != 0.0, h.num("wind_speed_10m", i) ?: 0.0, h.num("wind_gusts_10m", n) ?: 0.0, h.num("wind_direction_10m", i)?.toInt() ?: 0, h.num("uv_index", i) ?: 0.0,
        )
    }
    require(hours.isNotEmpty()) { "Keine Stunden" }
    val d = Table(top.m["daily"])
    val days = d.list("time").mapIndexedNotNull { i, t ->
        val date = LocalDate.parse(t as String)
        val low = d.num("temperature_2m_min", i) ?: return@mapIndexedNotNull null; val high = d.num("temperature_2m_max", i) ?: return@mapIndexedNotNull null
        val rain = d.num("precipitation_sum", i) ?: 0.0; val chance = d.num("precipitation_probability_max", i)?.toInt()
        val worst = d.num("weather_code", i)?.toInt() ?: return@mapIndexedNotNull null
        Day(date, typical(worst, rain, chance, hours.filter { it.at.toLocalDate() == date && it.light }), low, high, rain, chance, d.num("wind_gusts_10m_max", i) ?: 0.0, d.num("uv_index_max", i) ?: 0.0)
    }
    val now = runCatching {
        val c = Table(top.m["current"])
        Hour(LocalDateTime.parse(c.m["time"] as String), c.one("temperature_2m")!!, c.one("apparent_temperature")!!, 0.0, null, c.one("weather_code")!!.toInt(), c.one("is_day") != 0.0, c.one("wind_speed_10m") ?: 0.0, c.one("wind_gusts_10m") ?: 0.0, c.one("wind_direction_10m")?.toInt() ?: 0, 0.0)
    }.getOrNull()
    return Forecast(zone, loaded, now, hours, days)
}

/** Der Dienst nennt das schlimmste Wetter des Tages. Ein paar Tropfen in der Nacht sollen aus einem Sonnentag keinen Regentag machen. */
private fun typical(worst: Int, rain: Double, chance: Int?, light: List<Hour>): Int {
    if (!sky(worst).wet || rain >= 1 || (chance ?: 100) >= 40) return worst
    return light.map { it.code }.filter { !sky(it).wet }.sorted().let { it.getOrNull(it.size / 2) } ?: worst
}

/** Ein Ort. [here] ist der eigene Standort, er wandert mit. */
data class Place(val id: String, val name: String, val region: String, val lat: Double, val lon: Double) { val here get() = id == HERE }
const val HERE = "here"
fun Place.same(o: Place) = here == o.here && rounded(lat) == rounded(o.lat) && rounded(lon) == rounded(o.lon)

fun readPlaces(any: Any?): List<Place> = ((any as? Map<*, *>)?.get("results") as? List<*>).orEmpty().mapNotNull { r ->
    val m = r as? Map<*, *> ?: return@mapNotNull null
    fun text(k: String) = (m[k] as? String).orEmpty().take(100)
    Place("g${(m["id"] as? Number)?.toLong() ?: return@mapNotNull null}", text("name"), listOf(text("admin1"), text("country")).filter { it.isNotEmpty() && it != text("name") }.distinct().joinToString(), (m["latitude"] as? Number)?.toDouble() ?: return@mapNotNull null, (m["longitude"] as? Number)?.toDouble() ?: return@mapNotNull null).takeIf { it.name.isNotEmpty() }
}.distinctBy { it.id }

/** Entfernung in Kilometern. */
fun distance(a: Place, b: Place): Double {
    val r = Math.PI / 180
    val x = (b.lon - a.lon).let { if (it > 180) it - 360 else if (it < -180) it + 360 else it } * r * kotlin.math.cos((a.lat + b.lat) / 2 * r); val y = (b.lat - a.lat) * r
    return kotlin.math.sqrt(x * x + y * y) * 6371
}
/** Wo man ist, ohne jemanden zu fragen: der nächste gespeicherte Ort, sonst die Koordinaten. */
fun whereabouts(p: Place, all: List<Place>): String = all.filter { !it.here }.minByOrNull { distance(p, it) }?.takeIf { distance(p, it) <= 25 }?.let { if (distance(p, it) < 5) it.name else "Near ${it.name}" }
    ?: "%.1f° %s, %.1f° %s".format(java.util.Locale.ENGLISH, kotlin.math.abs(p.lat), if (p.lat < 0) "S" else "N", kotlin.math.abs(p.lon), if (p.lon < 0) "W" else "E")

package com.xaytag.app

import java.time.LocalDateTime

/** Erfundene Vorhersage im Format von Open-Meteo, für Tests hier und im Emulator. */
object Sample {
    /** Wie viel es in der Stunde ab [hour] am Tag [day] regnet. Die Antwort nennt es, wie der Dienst, eine Stunde später. */
    class Wet(val day: Int, val hour: Int, val mm: Double, val code: Int = 63, val gust: Double = 30.0, val chance: Int = 90)

    val STORMY = listOf(Wet(0, 18, 9.2, 95, 78.0), Wet(0, 19, 6.1, 65, 40.0), Wet(0, 20, 2.1, 61), Wet(1, 12, 2.4), Wet(1, 13, 4.0), Wet(1, 14, 5.8), Wet(1, 16, 7.1, 95, 54.0), Wet(1, 18, 3.0), Wet(6, 15, 0.3, 80, 20.0, 20), Wet(7, 17, 11.0, 96, 66.0, 65), Wet(8, 9, 4.0, 63, 30.0, 55))

    fun json(now: LocalDateTime, wet: List<Wet> = STORMY, warm: Double = 0.0, zone: String = "Europe/Lisbon"): String {
        val first = now.toLocalDate().atStartOfDay()
        val times = (0 until 240).map { first.plusHours(it.toLong()) }
        fun w(i: Int) = wet.firstOrNull { it.day * 24 + it.hour == i - 1 }
        fun temp(i: Int): Double { val h = i % 24; val d = i / 24; val base = 28.5 + warm + listOf(0.0, -4.0, -3.0, 0.0, 1.5, 2.5, 2.0, 0.5, -3.0, -1.0)[d]; return base + 6.5 * kotlin.math.sin((h - 9) * Math.PI / 12) - (if (wet.any { it.day == d && h > it.hour && h - it.hour < 6 }) 4 else 0) }
        fun code(i: Int) = w(i)?.code ?: listOf(2, 3, 1, 0, 0, 0, 2, 2, 3, 2)[i / 24]
        fun <T> list(f: (Int) -> T) = times.indices.joinToString(",", "[", "]") { f(it).let { x -> if (x is Double) "%.1f".format(java.util.Locale.ENGLISH, x) else if (x is String) "\"$x\"" else "$x" } }
        fun <T> daily(f: (Int) -> T) = (0 until 10).joinToString(",", "[", "]") { f(it).let { x -> if (x is Double) "%.1f".format(java.util.Locale.ENGLISH, x) else if (x is String) "\"$x\"" else "$x" } }
        fun of(d: Int) = wet.filter { it.day == d }
        val i = now.hour
        return """{"latitude":1.0,"longitude":2.0,"utc_offset_seconds":0,"timezone":"$zone",
"current":{"time":"$now","interval":900,"temperature_2m":${"%.1f".format(java.util.Locale.ENGLISH, temp(i))},"apparent_temperature":${"%.1f".format(java.util.Locale.ENGLISH, temp(i) + 4.6)},"weather_code":${code(i + 1)},"is_day":${if (i in 6..19) 1 else 0},"wind_speed_10m":22.0,"wind_gusts_10m":35.0,"wind_direction_10m":8},
"hourly":{"time":${list { times[it].toString() }},"temperature_2m":${list(::temp)},"apparent_temperature":${list { temp(it) + 4.0 }},"precipitation_probability":${list { w(it)?.chance ?: if (w(it + 1) != null) 20 else 3 }},"precipitation":${list { w(it)?.mm ?: 0.0 }},"weather_code":${list(::code)},"is_day":${list { if (it % 24 in 6..19) 1 else 0 }},"wind_speed_10m":${list { 8.0 + (it % 24) / 2 }},"wind_gusts_10m":${list { w(it)?.gust ?: (12.0 + it % 24 / 2) }},"wind_direction_10m":${list { 8 }},"uv_index":${list { maxOf(0.0, 10.4 * kotlin.math.sin((it % 24 - 6) * Math.PI / 13)).takeIf { _ -> it % 24 in 6..19 } ?: 0.0 }}},
"daily":{"time":${daily { first.toLocalDate().plusDays(it.toLong()).toString() }},"weather_code":${daily { d -> of(d).maxOfOrNull { it.code } ?: code(d * 24 + 12) }},"temperature_2m_max":${daily { d -> (0..23).maxOf { temp(d * 24 + it) } }},"temperature_2m_min":${daily { d -> (0..23).minOf { temp(d * 24 + it) } }},"precipitation_sum":${daily { d -> of(d).sumOf { it.mm } }},"precipitation_probability_max":${daily { d -> of(d).maxOfOrNull { it.chance } ?: 3 }},"wind_gusts_10m_max":${daily { d -> of(d).maxOfOrNull { it.gust } ?: 24.0 }},"uv_index_max":${daily { 10.4 }}}}"""
    }
}

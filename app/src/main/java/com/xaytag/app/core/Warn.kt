package com.xaytag.app.core

import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.math.roundToInt

enum class Kind { STORM, GUSTS, RAIN }
/** Zusammenhängende Stunden, [to] ist das Ende der letzten. */
data class Event(val kind: Kind, val from: LocalDateTime, val to: LocalDateTime, val gust: Double, val rain: Double, val hail: Boolean)

private fun Hour.thunder() = sky(code) == Sky.STORM && (chance ?: 100) >= 40
private fun Hour.wet() = rain >= 0.2 && (chance ?: 100) >= 50

/** Gleiche Stunden hintereinander. Eine Stunde Pause trennt sie nicht. */
private fun spells(hours: List<Hour>, test: (Hour) -> Boolean): List<List<Hour>> {
    val out = ArrayList<MutableList<Hour>>()
    for (h in hours) if (test(h)) { val l = out.lastOrNull(); if (l != null && l.last().at.plusHours(2) >= h.at) l += h else out += mutableListOf(h) }
    return out
}
private fun event(kind: Kind, l: List<Hour>, all: List<Hour>): Event {
    val from = l.first().at; val to = l.last().at.plusHours(1); val whole = all.filter { it.at >= from && it.at < to }
    return Event(kind, from, to, whole.maxOf { it.gust }, whole.sumOf { it.rain }, whole.any { it.code == 96 || it.code == 99 })
}

/** Nächstes Gewitter oder Sturmböen ab [limit] km/h, das in den nächsten [within] Stunden beginnt. */
fun storm(f: Forecast, now: LocalDateTime, limit: Int, within: Long = 12): Event? {
    val all = f.next(now, 48)
    return spells(all) { it.thunder() || it.gust >= limit }.firstOrNull { it.first().at < now.plusHours(within) }?.let { l -> event(if (l.any { it.thunder() }) Kind.STORM else Kind.GUSTS, l, all) }
}
/** Der nächste Regen. Regnet es schon, ist es der laufende. */
fun rain(f: Forecast, now: LocalDateTime, within: Long = 24): Event? {
    val all = f.next(now, 48)
    return spells(all) { it.wet() }.firstOrNull { it.first().at < now.plusHours(within) }?.let { event(Kind.RAIN, it, all) }
}

/** Was in den Meldungen und auf der Startseite steht. */
fun title(e: Event, now: LocalDateTime, time: (LocalTime) -> String): String {
    val what = when (e.kind) { Kind.STORM -> "Thunderstorm"; Kind.GUSTS -> "Strong gusts"; Kind.RAIN -> "Rain" }
    val day = if (e.from.toLocalDate() == now.toLocalDate()) "" else " tomorrow"
    return if (e.from <= now) "$what likely until ${time(e.to.toLocalTime())}" else "$what$day around ${time(e.from.toLocalTime())}"
}
fun text(e: Event, now: LocalDateTime, wind: String, time: (LocalTime) -> String): String = when (e.kind) {
    Kind.RAIN -> (if (e.from <= now) "" else "Until about ${time(e.to.toLocalTime())}, ") + "${mm(e.rain)} in total"
    else -> listOfNotNull("Gusts up to ${speed(e.gust, wind)}", "${mm(e.rain)} of rain".takeIf { e.rain >= 1 }, "hail possible".takeIf { e.hail }).joinToString()
}

/** Für kleine Widgets. */
fun brief(e: Event, now: LocalDateTime, time: (LocalTime) -> String): String =
    when (e.kind) { Kind.STORM -> "Storm"; Kind.GUSTS -> "Gusts"; Kind.RAIN -> "Rain" } + if (e.from <= now) " until ${time(e.to.toLocalTime())}" else " at ${time(e.from.toLocalTime())}"

/** Wovor schon gewarnt wurde, damit dasselbe Gewitter nicht zweimal kommt. */
data class Told(val stormFrom: LocalDateTime? = null, val stormTo: LocalDateTime? = null, val gust: Double = 0.0, val rainTo: LocalDateTime? = null)
class Plan(val now: List<Event>, val told: Told, /** Dann noch einmal nachsehen. */ val again: LocalDateTime?)

/** So lange vorher kommt die Regenmeldung. Die Vorhersage kennt nur ganze Stunden, genauer wäre erfunden. */
const val AHEAD = 45L

/** Entscheidet, was jetzt gemeldet wird. [now] ist die Zeit am Ort, [night] sagt, ob gerade Ruhe ist. */
fun plan(f: Forecast, now: LocalDateTime, s: Settings, told: Told, night: Boolean): Plan {
    val out = ArrayList<Event>(); var t = told; var again: LocalDateTime? = null
    val old = java.time.Duration.ofMillis(maxOf(0, now.atZone(f.zone).toInstant().toEpochMilli() - f.loaded)).toHours()
    if (s.storms && old < 6) storm(f, now, s.gusts)?.let { e ->
        // Nachts weckt nur, was bald kommt. Alles andere hat Zeit bis zum Morgen.
        if (night && e.from > now.plusHours(3)) return@let
        val known = t.stormTo != null && e.from < t.stormTo!!.plusHours(3) && e.to > t.stormFrom!!.minusHours(3)
        if (!known || e.gust >= t.gust + 20) out += e
        t = if (known) t.copy(stormFrom = minOf(t.stormFrom!!, e.from), stormTo = maxOf(t.stormTo!!, e.to), gust = maxOf(t.gust, e.gust)) else t.copy(stormFrom = e.from, stormTo = e.to, gust = e.gust)
    }
    if (s.rains && old < 6) rain(f, now)?.let { e ->
        // Regnet es schon, sieht man das selbst.
        if (e.from <= now) { t = t.copy(rainTo = maxOf(t.rainTo ?: e.to, e.to)); return@let }
        val at = e.from.minusMinutes(AHEAD)
        if (at > now) { again = at; return@let }
        val known = t.rainTo != null && e.from < t.rainTo!!.plusHours(2)
        // Kommt der Regen mit dem gemeldeten Gewitter, reicht die eine Meldung.
        val inStorm = t.stormTo != null && e.from >= t.stormFrom!!.minusHours(2) && e.from <= t.stormTo!!
        if (!known && !night && !inStorm) out += e
        t = t.copy(rainTo = if (known) maxOf(t.rainTo!!, e.to) else e.to)
    }
    return Plan(out, t, again)
}

fun quiet(s: Settings, t: LocalTime): Boolean = s.quiet && (if (s.quietFrom <= s.quietTo) t.hour in s.quietFrom until s.quietTo else t.hour >= s.quietFrom || t.hour < s.quietTo)

// Einheiten

fun degrees(c: Double, fahrenheit: Boolean) = "${(if (fahrenheit) c * 9 / 5 + 32 else c).roundToInt()}°"
fun speedOf(kmh: Double, unit: String) = when (unit) { "m/s" -> kmh / 3.6; "mph" -> kmh / 1.609344; else -> kmh }.roundToInt()
fun speed(kmh: Double, unit: String) = "${speedOf(kmh, unit)} $unit"
fun mm(x: Double) = if (x >= 10 || x == 0.0) "${x.roundToInt()} mm" else if (x < 0.1) "0.1 mm" else "%.1f mm".format(java.util.Locale.ENGLISH, x)
fun compass(deg: Int) = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")[((deg % 360 + 360 + 22.5) / 45).toInt() % 8]
fun uvText(uv: Double) = when { uv.roundToInt() < 3 -> "low"; uv.roundToInt() < 6 -> "moderate"; uv.roundToInt() < 8 -> "high"; uv.roundToInt() < 11 -> "very high"; else -> "extreme" }

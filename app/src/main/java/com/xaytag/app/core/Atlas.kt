package com.xaytag.app.core

import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.tan

/** Lage auf der Karte (Web-Mercator), beides zwischen 0 und 1. So rechnen auch die Radarbilder. */
fun mapX(lon: Double) = (lon + 180) / 360
fun mapY(lat: Double) = Math.toRadians(lat.coerceIn(-85.0, 85.0)).let { (1 - ln(tan(it / 2 + PI / 4)) / PI) / 2 }

/** Eine Linie als x, y, x, y. Der Rahmen sagt schnell, ob man sie gerade sieht. */
class Trail(val points: FloatArray) {
    val left: Float; val right: Float; val top: Float; val bottom: Float
    init {
        var l = 2f; var r = -1f; var t = 2f; var b = -1f
        for (i in points.indices step 2) { l = minOf(l, points[i]); r = maxOf(r, points[i]); t = minOf(t, points[i + 1]); b = maxOf(b, points[i + 1]) }
        left = l; right = r; top = t; bottom = b
    }
}
/** [rank] 0 ist am wichtigsten. */
class Town(val name: String, val x: Float, val y: Float, val rank: Int)
class Atlas(val coast: List<Trail>, val borders: List<Trail>, val regions: List<Trail>, val rivers: List<Trail>, val towns: List<Town>)

/** Liest die Datei aus scripts/map.py. */
fun readAtlas(b: ByteArray): Atlas {
    require(String(b, 0, 5, Charsets.US_ASCII) == "NFDM1") { "Keine Karte" }
    var at = 5
    fun num(): Int { var n = 0; var s = 0; while (true) { val x = b[at++].toInt(); n = n or ((x and 127) shl s); if (x >= 0) return n; s += 7 } }
    fun signed(): Int = num().let { (it ushr 1) xor -(it and 1) }
    val step = 0.002
    fun layer() = List(num()) {
        val n = num(); var x = 0; var y = 0
        Trail(FloatArray(n * 2).also { p -> for (i in 0 until n) { x += signed(); y += signed(); p[i * 2] = mapX(x * step).toFloat(); p[i * 2 + 1] = mapY(y * step).toFloat() } })
    }
    val c = layer(); val o = layer(); val r = layer(); val w = layer()
    val t = List(num()) { val x = signed() * step; val y = signed() * step; val rank = num(); val n = num(); Town(String(b, at, n, Charsets.UTF_8), mapX(x).toFloat(), mapY(y).toFloat(), rank).also { at += n } }
    require(at == b.size) { "Karte zu lang" }
    return Atlas(c, o, r, w, t)
}

/** Ein Radarbild: Zeit und wo es liegt. */
data class Frame(val time: Long, val path: String)
data class Frames(val host: String, val list: List<Frame>)

const val RADAR = "https://api.rainviewer.com/public/weather-maps.json"
fun readFrames(any: Any?): Frames {
    val m = any as? Map<*, *> ?: throw IllegalArgumentException("Keine Liste")
    // Nur vom Dienst selbst laden, egal was in der Antwort steht
    val host = (m["host"] as? String)?.takeIf { Regex("https://([a-z0-9-]+\\.)*rainviewer\\.com").matches(it) } ?: throw IllegalArgumentException("Unbekannte Adresse")
    val list = ((m["radar"] as? Map<*, *>)?.get("past") as? List<*>).orEmpty().mapNotNull { f ->
        val x = f as? Map<*, *>; val t = (x?.get("time") as? Number)?.toLong(); val p = (x?.get("path") as? String)?.takeIf { Regex("/v2/radar/[A-Za-z0-9_]{1,64}").matches(it) }
        if (t == null || p == null) null else Frame(t * 1000, p)
    }.sortedBy { it.time }
    require(list.isNotEmpty()) { "Keine Bilder" }
    return Frames(host, list)
}

/** Ein Kachelbild der Weltkarte. Bei [z] = 0 passt die ganze Welt in eine Kachel. */
data class TileAt(val z: Int, val x: Int, val y: Int)
/** Farben wie beim Dienst, weich gezeichnet, Schnee eigens. Genauer als Stufe 6 ist kein Radar, das spart viele Bilder. */
fun radarUrl(host: String, f: Frame, t: TileAt) = "$host${f.path}/512/${t.z}/${t.x}/${t.y}/2/1_1.png"
fun coverUrl(host: String, t: TileAt) = "$host/v2/coverage/0/512/${t.z}/${t.x}/${t.y}/0/0_0.png"

/** Was man von der Karte sieht: Mitte und Größe der Welt in Pixeln. */
data class Look(val x: Double, val y: Double, val world: Double) {
    fun screenX(mx: Double, w: Float) = ((mx - x) * world + w / 2).toFloat()
    fun screenY(my: Double, h: Float) = ((my - y) * world + h / 2).toFloat()
    /** Verschieben und um den Punkt ([cx], [cy]) vergrößern. */
    fun move(dx: Float, dy: Float, zoom: Float, cx: Float, cy: Float, w: Float, h: Float, least: Double, most: Double): Look {
        val big = (world * zoom).coerceIn(least, most)
        val px = x + (cx - w / 2) / world; val py = y + (cy - h / 2) / world
        return Look((px - (cx + dx - w / 2) / big).coerceIn(0.0, 1.0), (py - (cy + dy - h / 2) / big).coerceIn(0.02, 0.98), big)
    }
    /** Die Kacheln im Bild, die in der Mitte zuerst. */
    fun tiles(w: Float, h: Float): List<TileAt> {
        val z = Math.round(ln(world / 1400) / ln(2.0)).toInt().coerceIn(2, 6); val n = 1 shl z
        fun range(mid: Double, size: Float) = ((mid - size / 2 / world) * n).let { Math.floor(it).toInt().coerceIn(0, n - 1) }..((mid + size / 2 / world) * n).let { Math.floor(it).toInt().coerceIn(0, n - 1) }
        return range(y, h).flatMap { ty -> range(x, w).map { tx -> TileAt(z, tx, ty) } }.sortedBy { t -> Math.hypot((t.x + 0.5) / n - x, (t.y + 0.5) / n - y) }
    }
}
/** Karte der Größe, in der ein paar hundert Kilometer zu sehen sind. [dp] ist die Pixeldichte. */
fun lookAt(p: Place, dp: Float) = Look(mapX(p.lon), mapY(p.lat), 512.0 * 64 * 1.38 * dp)

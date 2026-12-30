package com.xaytag.app.core

data class Settings(
    val start: String = "today", val fahrenheit: Boolean = false, val wind: String = "km/h",
    val storms: Boolean = false, val gusts: Int = 60, val rains: Boolean = false, val quiet: Boolean = true, val quietFrom: Int = 22, val quietTo: Int = 6, /** Leer heißt der erste Ort. */ val warnFor: String = "", /** Wettersymbole in Farbe. */ val accents: Boolean = true,
) { val warns get() = storms || rains }
/** Der erste Ort ist der, mit dem App und Widget beginnen. */
data class Data(val settings: Settings = Settings(), val places: List<Place> = emptyList()) {
    fun place(id: String) = places.firstOrNull { it.id == id } ?: places.firstOrNull()
}
const val MAX_PLACES = 20
val TABS = listOf("today", "days", "radar", "places")
val WINDS = listOf("km/h", "m/s", "mph")
val GUSTS = listOf(50, 60, 70, 80, 90)

fun Data.map() = linkedMapOf<String, Any?>(
    "app" to "NFD Weather", "format" to 1,
    "settings" to settings.run { linkedMapOf("start" to start, "fahrenheit" to fahrenheit, "wind" to wind, "storms" to storms, "gusts" to gusts, "rains" to rains, "quiet" to quiet, "quietFrom" to quietFrom, "quietTo" to quietTo, "warnFor" to warnFor, "accents" to accents) },
    "places" to places.map { linkedMapOf("id" to it.id, "name" to it.name, "region" to it.region, "latitude" to it.lat, "longitude" to it.lon) },
)

private class Part(any: Any?) {
    val m = any as? Map<*, *> ?: emptyMap<Any, Any>()
    fun text(k: String, or: String = "", max: Int = 100) = (m[k] as? String)?.take(max) ?: or
    fun flag(k: String, or: Boolean) = m[k] as? Boolean ?: or
    fun num(k: String) = (m[k] as? Number)?.toDouble()
}

/** Liest auch Dateien, in denen etwas fehlt oder nicht stimmt. Ein kaputter Eintrag kostet nie die anderen. */
fun readData(any: Any?): Data {
    val p = Part(any); val s = Part(p.m["settings"]); val d = Settings()
    val hour = { k: String, or: Int -> s.num(k)?.toInt()?.takeIf { it in 0..23 } ?: or }
    return Data(
        Settings(
            s.text("start").takeIf { it in TABS } ?: d.start, s.flag("fahrenheit", d.fahrenheit), s.text("wind").takeIf { it in WINDS } ?: d.wind, s.flag("storms", d.storms), s.num("gusts")?.toInt()?.takeIf { it in GUSTS } ?: d.gusts,
            s.flag("rains", d.rains), s.flag("quiet", d.quiet), hour("quietFrom", d.quietFrom), hour("quietTo", d.quietTo), s.text("warnFor"), s.flag("accents", d.accents),
        ),
        (p.m["places"] as? List<*>).orEmpty().map(::Part).mapNotNull { x ->
            val lat = x.num("latitude")?.takeIf { it in -90.0..90.0 }; val lon = x.num("longitude")?.takeIf { it in -180.0..180.0 }
            if (lat == null || lon == null || !Regex("here|[a-z0-9]{1,40}").matches(x.text("id"))) null else Place(x.text("id"), x.text("name").ifBlank { "Place" }, x.text("region"), lat, lon)
        }.distinctBy { it.id }.take(MAX_PLACES),
    )
}

/** Aus der Sicherung kommt dazu, was fehlt. Der eigene Standort gehört zum alten Handy und bleibt weg. */
fun Data.merge(b: Data) = copy(places = (places + b.places.filter { n -> !n.here && places.none { it.id == n.id || it.same(n) } }).take(MAX_PLACES))

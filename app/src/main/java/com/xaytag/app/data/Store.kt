package com.xaytag.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.AtomicFile
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.xaytag.app.core.*
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
private val BACKUP = Regex("NFD Weather \\d{4}-\\d\\d-\\d\\d\\.json")
private const val KEEP = 14
private const val MINUTE = 60_000L

/** Orte und Einstellungen in einer kleinen Datei, dazu je Ort die letzte Vorhersage. Nur vom Hauptthread benutzen. */
class Store(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val file = AtomicFile(File(context.filesDir, "weather.json"))
    /** Gehört zu diesem Handy und nicht in die Sicherung. */
    private val state = context.getSharedPreferences("state", Context.MODE_PRIVATE)

    /** In Tests steht die Uhr. */
    var clock: () -> Long = System::currentTimeMillis
    /** Wird nach jeder Änderung an Orten, Einstellungen oder Vorhersage gerufen. */
    var changed: () -> Unit = {}

    var data by mutableStateOf(load()); private set
    val settings get() = data.settings
    var forecasts by mutableStateOf<Map<String, Forecast>>(emptyMap()); private set
    var loading by mutableStateOf(false); private set
    var backupFolder by mutableStateOf(state.getString("backup", null)?.let(Uri::parse)); private set
    var lastBackup by mutableStateOf(state.getLong("lastBackup", 0)); private set
    var backupError by mutableStateOf<String?>(null); private set
    var backingUp by mutableStateOf(false); private set
    /** Ob schon gefragt wurde, ob man gewarnt werden möchte. */
    var asked by mutableStateOf(state.getBoolean("asked", false)); private set

    init { data.places.firstOrNull()?.let { p -> read(p)?.let { forecasts = mapOf(p.id to it) } } }
    /** Der erste Ort ist sofort da, die anderen kurz danach. */
    val ready = scope.launch {
        val rest = data.places.drop(1)
        val found = withContext(disk) { rest.mapNotNull { p -> read(p)?.let { p.id to it } } }
        forecasts = found.toMap() + forecasts
    }

    private fun load(): Data {
        val text = try { String(file.readFully(), Charsets.UTF_8) } catch (_: IOException) { return first() }
        return try { readData(Json.read(text)) } catch (e: Exception) {
            // Lieber neu anfangen als abstürzen, aber die kaputte Datei aufheben.
            Log.e("NFD", "Datei unlesbar", e)
            runCatching { File(context.filesDir, "weather.broken.json").writeText(text) }
            first()
        }
    }
    private fun first() = Locale.getDefault().country.let { c -> Data(Settings(fahrenheit = c == "US", wind = if (c in setOf("US", "GB")) "mph" else "km/h")) }

    fun change(work: (Data) -> Data) {
        val new = work(data)
        if (new == data) return
        val gone = data.places.filter { p -> new.places.none { it.id == p.id && it.same(p) } }
        data = new
        if (gone.isNotEmpty()) { forecasts = forecasts - gone.map { it.id }.toSet(); scope.launch(disk) { gone.forEach { cache(it).delete() } } }
        state.edit { putLong("changed", System.currentTimeMillis()) }
        scope.launch(disk) { save(file, Json.write(new.map())) }
        changed()
    }
    fun set(work: (Settings) -> Settings) = change { it.copy(settings = work(it.settings)) }
    fun answered() { asked = true; state.edit { putBoolean("asked", true) } }

    private fun save(to: AtomicFile, text: String) {
        val out = to.startWrite()
        try { out.write(text.toByteArray()); to.finishWrite(out) } catch (e: IOException) { to.failWrite(out); Log.e("NFD", "Speichern", e) }
    }
    /** Wartet, bis alles auf dem Speicher ist. */
    suspend fun flush() = withContext(disk) {}

    // Vorhersage

    fun now(zone: ZoneId): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(clock()), zone)
    fun age(f: Forecast) = clock() - f.loaded

    private fun cache(p: Place) = AtomicFile(File(context.filesDir, "forecast-${p.id}.json"))
    /** Die erste Zeile sagt, wann und wofür, danach steht die Antwort des Dienstes. */
    private fun head(p: Place, time: Long) = "$time ${rounded(p.lat)} ${rounded(p.lon)}"
    private fun read(p: Place): Forecast? = runCatching {
        val text = String(cache(p).readFully(), Charsets.UTF_8); val line = text.substringBefore('\n'); val time = line.substringBefore(' ').toLong()
        if (line != head(p, time)) null else readForecast(Json.read(text.substringAfter('\n')), time)
    }.getOrNull()

    /** Lädt, was älter als eine halbe Stunde ist. Gibt es ein Problem, kommt es als Text zurück, der letzte Stand bleibt. */
    suspend fun update(force: Boolean = false): String? {
        ready.join()
        val old = data.places.filter { p -> forecasts[p.id].let { it == null || force || age(it) !in 0..30 * MINUTE } }
        if (loading || old.isEmpty()) return null
        loading = true
        try {
            var trouble: Throwable? = null
            coroutineScope {
                old.map { p -> async { runCatching { withContext(Dispatchers.IO) { download(forecastUrl(p.lat, p.lon)) } }.fold({ text -> runCatching { keep(p, text) }.onFailure { trouble = it } }, { trouble = it }) } }.awaitAll()
            }
            return trouble?.let { Log.w("NFD", "Vorhersage: $it"); why(it) }
        } finally { loading = false }
    }

    suspend fun keep(p: Place, text: String, time: Long = clock()) {
        val f = withContext(Dispatchers.Default) { readForecast(Json.read(text), time) }
        // Inzwischen gelöscht oder verschoben?
        if (data.places.none { it.id == p.id && it.same(p) }) return
        forecasts = forecasts + (p.id to f)
        scope.launch(disk) { save(cache(p), head(p, time) + "\n" + text) }
        changed()
    }

    suspend fun search(text: String): Result<List<Place>> = runCatching { withContext(Dispatchers.IO) { readPlaces(Json.read(download(searchUrl(text)))) } }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }

    private class Refused(val code: Int) : IOException("HTTP $code")
    fun why(e: Throwable): String = when {
        e is Refused && e.code == 429 -> "The weather service is busy. Try again later."
        e is Refused -> "The weather service has a problem (${e.code}). Try again later."
        e is SocketTimeoutException -> "The weather service did not answer"
        e is IOException -> "No internet connection"
        else -> "The weather service sent something unreadable"
    }

    private fun download(address: String): String {
        val c = URL(address).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000; c.readTimeout = 15_000
            // Nichts über Handy oder App verraten
            c.setRequestProperty("User-Agent", "NFD"); c.setRequestProperty("Accept-Language", "en")
            if (c.responseCode != 200) throw Refused(c.responseCode)
            return c.inputStream.use { String(it.readNBytes(2_000_000), Charsets.UTF_8) }
        } finally { c.disconnect() }
    }

    // Warnungen

    /** Wovor an diesem Ort schon gewarnt wurde. */
    fun told(place: String): Told {
        if (state.getString("toldPlace", null) != place) return Told()
        fun time(k: String) = state.getString(k, null)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
        val from = time("stormFrom"); val to = time("stormTo")
        return if (from == null || to == null) Told(rainTo = time("rainTo")) else Told(from, to, state.getFloat("gust", 0f).toDouble(), time("rainTo"))
    }
    fun tell(place: String, t: Told) = state.edit { putString("toldPlace", place); putString("stormFrom", t.stormFrom?.toString()); putString("stormTo", t.stormTo?.toString()); putFloat("gust", t.gust.toFloat()); putString("rainTo", t.rainTo?.toString()) }

    // Sicherung

    fun chooseBackup(uri: Uri?) {
        val resolver = context.contentResolver
        backupFolder?.takeIf { it != uri }?.let { runCatching { resolver.releasePersistableUriPermission(it, READ_WRITE) } }
        if (uri != null) runCatching { resolver.takePersistableUriPermission(uri, READ_WRITE) }
        backupFolder = uri; backupError = null; lastBackup = 0
        state.edit { putString("backup", uri?.toString()); remove("lastBackup") }
        if (uri != null) backup(true)
    }

    fun backup(force: Boolean = false) {
        val folder = backupFolder ?: return
        if (backingUp || !force && backupError == null && lastBackup >= state.getLong("changed", 0)) return
        backingUp = true
        val time = System.currentTimeMillis()
        val text = Json.write(data.map())
        scope.launch {
            backupError = withContext(disk) {
                try {
                    val tree = SafTree(context, folder)
                    tree.write(listOf("NFD Weather ${LocalDate.now()}.json"), text.toByteArray())
                    tree.list(emptyList()).filter { !it.dir && BACKUP.matches(it.name) }.map { it.name }.sortedDescending().drop(KEEP).forEach { tree.delete(listOf(it)) }
                    null
                } catch (e: Exception) { e.message ?: "The backup folder can't be written" }
            }
            backingUp = false
            if (backupError == null) { lastBackup = time; state.edit { putLong("lastBackup", time) } }
        }
    }

    /** Fügt hinzu, was fehlt. Auf einem frischen Handy kommen auch die Einstellungen mit. */
    suspend fun restore(uri: Uri): String {
        val text = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { String(it.readNBytes(1_000_000), Charsets.UTF_8) } } ?: throw IOException("This file can't be read")
        val map = runCatching { Json.read(text) as Map<*, *> }.getOrNull()?.takeIf { it["app"] == "NFD Weather" } ?: throw IOException("This is not a backup of NFD Weather")
        val old = data; val from = readData(map)
        change { it.merge(from).copy(settings = if (old.places.isEmpty()) from.settings else it.settings) }
        return if (data == old) "Everything was already here" else "Restored ${plural(data.places.size - old.places.size, "place")}"
    }
}

fun plural(n: Int, one: String, many: String = one + "s") = "$n ${if (n == 1) one else many}"

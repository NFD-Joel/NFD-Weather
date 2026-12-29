package com.xaytag.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xaytag.app.core.*
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Radarbilder der letzten zwei Stunden. Lädt nur, solange jemand das Radar ansieht. Vom Hauptthread benutzen. */
class Radar(private val context: Context, private val clock: () -> Long) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val net = Dispatchers.IO.limitedParallelism(4)
    /** In Tests kommen die Bilder nicht aus dem Internet. */
    var fetch: (String) -> ByteArray = { Net.load(it, 3_000_000) }

    var frames by mutableStateOf<Frames?>(null); private set
    var trouble by mutableStateOf<String?>(null); private set
    var atlas by mutableStateOf<Atlas?>(null); private set
    /** Zählt hoch, sobald ein Bild da ist, damit neu gezeichnet wird. */
    var arrived by mutableIntStateOf(0); private set
    private var checked = 0L

    private val folder = File(context.cacheDir, "radar").apply { mkdirs() }
    private val shown = object : LruCache<String, Bitmap>(96 * 1024) { override fun sizeOf(k: String, b: Bitmap) = b.byteCount / 1024 + 1 }
    private val wanted = HashSet<String>()
    /** Bilder, die es nicht gab. Nicht ständig neu versuchen. */
    private val failed = HashMap<String, Long>()
    private val gate = Mutex(); private val recent = ArrayDeque<Long>()

    suspend fun open() {
        if (atlas == null) atlas = withContext(Dispatchers.Default) { context.assets.open("map.bin").use { readAtlas(it.readBytes()) } }
        refresh(false)
    }

    /** Neue Bilder gibt es alle zehn Minuten. */
    suspend fun refresh(force: Boolean) {
        val now = clock()
        if (!force && frames != null && now - checked in 0..4 * 60_000) return
        runCatching { withContext(net) { readFrames(Json.read(String(fetch(RADAR), Charsets.UTF_8))) } }.fold({ frames = it; checked = now; trouble = null; failed.clear() }, {
            if (it is kotlinx.coroutines.CancellationException) throw it
            Log.w("NFD", "Radar: $it"); trouble = Net.why(it, "radar")
            // Zu alte Bilder lieber weg, sonst hält man den Regen von heute Morgen für jetzt
            frames?.let { f -> if (now - f.list.last().time > 60 * 60_000) frames = null }
        })
        withContext(net) { folder.listFiles().orEmpty().filter { System.currentTimeMillis() - it.lastModified() > 3 * 3_600_000 }.forEach { it.delete() } }
    }

    private fun key(f: Frame?, t: TileAt) = "${f?.path?.substringAfterLast('/') ?: "cover"}-${t.z}-${t.x}-${t.y}"
    /** Das Bild, wenn es da ist. Ohne [f] die Karte der Lücken. */
    fun picture(f: Frame?, t: TileAt): Bitmap? = shown.get(key(f, t))
    fun has(f: Frame, tiles: List<TileAt>) = tiles.all { t -> key(f, t).let { shown.get(it) != null || it in failed } }

    /** Holt, was fehlt. */
    fun want(f: Frame?, tiles: List<TileAt>) {
        val host = frames?.host ?: return
        for (t in tiles) {
            val k = key(f, t)
            if (shown.get(k) != null || k in wanted || failed[k]?.let { clock() - it < 30_000 } == true) continue
            wanted += k
            scope.launch {
                try {
                    val b = withContext(net) {
                        val file = File(folder, k)
                        val bytes = if (file.exists()) file.readBytes() else { turn(); fetch(if (f == null) coverUrl(host, t) else radarUrl(host, f, t)).also { runCatching { file.writeBytes(it) } } }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: run { file.delete(); throw IOException("Kein Bild") }
                    }
                    shown.put(k, b); failed -= k; arrived++
                } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; Log.w("NFD", "Radarbild: $e"); failed[k] = clock(); trouble = Net.why(e, "radar"); arrived++ } finally { wanted -= k }
            }
        }
    }

    /** Der Dienst erlaubt hundert Bilder in der Minute. Etwas darunter bleiben. */
    private suspend fun turn() = gate.withLock {
        val now = System.nanoTime() / 1_000_000
        while (recent.isNotEmpty() && now - recent.first() > 60_000) recent.removeFirst()
        if (recent.size >= 85) { delay(60_000 - (now - recent.first()) + 50); recent.removeFirst() }
        recent.addLast(System.nanoTime() / 1_000_000)
    }

    /** Steht an diesem Ort ein Radar in Reichweite? null, solange das nicht bekannt ist. Schwarz heißt Lücke. */
    fun covers(p: Place): Boolean? {
        val z = 5; val n = 1 shl z; val x = mapX(p.lon) * n; val y = mapY(p.lat) * n
        val t = TileAt(z, x.toInt().coerceIn(0, n - 1), y.toInt().coerceIn(0, n - 1))
        want(null, listOf(t)); val b = picture(null, t) ?: return null
        val px = ((x - t.x) * b.width).toInt(); val py = ((y - t.y) * b.height).toInt()
        // Zwischen zwei Radaren liegt oft eine schwarze Linie, deshalb entscheidet die Umgebung.
        var gap = 0; var all = 0
        for (i in -2..2) for (j in -2..2) { val c = b.getPixel((px + i).coerceIn(0, b.width - 1), (py + j).coerceIn(0, b.height - 1)); all++; if (Color.alpha(c) > 100 && Color.red(c) < 80) gap++ }
        return gap * 2 < all
    }
}

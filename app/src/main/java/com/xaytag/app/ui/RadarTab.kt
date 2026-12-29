package com.xaytag.app.ui

import android.content.Intent
import android.graphics.Canvas as Draw
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.Radar
import com.xaytag.app.data.title
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.delay

/** Zeichnet die Karte: Flüsse, Grenzen, Regen, Orte. Alles aus der App, nur der Regen kommt aus dem Internet. */
private class Painter(c: android.content.Context, private val dp: Float, private val dark: Boolean) {
    private val font = runCatching { c.resources.getFont(R.font.figtree_medium) }.getOrDefault(Typeface.DEFAULT)
    private val bold = runCatching { c.resources.getFont(R.font.figtree_bold) }.getOrDefault(Typeface.DEFAULT_BOLD)
    private fun hue(light: Long, night: Long) = Color(if (dark) night else light).toArgb()
    val land = hue(0xFFFAFAFA, 0xFF1B1C1E)
    private fun line(color: Int, w: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.STROKE; strokeWidth = w * dp; strokeCap = Paint.Cap.ROUND }
    private val river = line(hue(0xFFC3D3E6, 0xFF33485F), 1.6f); private val region = line(hue(0xFFDCDCDF, 0xFF3A3B40), 1f); private val border = line(hue(0xFF94959A, 0xFF7B7D83), 1.5f); private val coast = line(hue(0xFFB2B4B9, 0xFF5E6066), 1.4f)
    private val rain = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = if (dark) 215 else 225 }
    private val gap = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = PorterDuffColorFilter(hue(0xFF85878D, 0xFF9A9CA2), PorterDuff.Mode.SRC_IN); alpha = if (dark) 46 else 60 }
    private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3 * dp; strokeJoin = Paint.Join.ROUND; color = land }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    private val soft = hue(0xFF46484D, 0xFFC9CACD); private val strong = hue(0xFF202124, 0xFFE8E8EA); private val blue = hue(0xFF3D679F, 0xFFA3BFE3)
    private var buffer = FloatArray(4096)

    private fun trails(c: Draw, l: List<Trail>, k: Look, w: Float, h: Float, p: Paint) {
        val x0 = (k.x - w / 2 / k.world).toFloat(); val x1 = (k.x + w / 2 / k.world).toFloat(); val y0 = (k.y - h / 2 / k.world).toFloat(); val y1 = (k.y + h / 2 / k.world).toFloat()
        val near = 1.2f * dp; var n = 0
        for (t in l) {
            if (t.right < x0 || t.left > x1 || t.bottom < y0 || t.top > y1) continue
            val q = t.points; var px = k.screenX(q[0].toDouble(), w); var py = k.screenY(q[1].toDouble(), h)
            for (i in 2 until q.size step 2) {
                val x = k.screenX(q[i].toDouble(), w); val y = k.screenY(q[i + 1].toDouble(), h)
                // Was enger liegt, als man sieht, spart man sich
                if (i < q.size - 2 && kotlin.math.abs(x - px) < near && kotlin.math.abs(y - py) < near) continue
                if (n + 4 > buffer.size) { c.drawLines(buffer, 0, n, p); n = 0 }
                buffer[n++] = px; buffer[n++] = py; buffer[n++] = x; buffer[n++] = y; px = x; py = y
            }
        }
        if (n > 0) c.drawLines(buffer, 0, n, p)
    }

    fun draw(c: Draw, w: Float, h: Float, k: Look, r: Radar, f: Frame?, tiles: List<TileAt>, places: List<Place>, chosen: Place?, below: Float) {
        c.drawColor(land)
        val a = r.atlas; val zoom = k.world / dp / 512
        if (a != null) { trails(c, a.rivers, k, w, h, river); if (zoom > 20) trails(c, a.regions, k, w, h, region) }
        fun spot(t: TileAt) = (1 shl t.z).toDouble().let { n -> RectF(k.screenX(t.x / n, w), k.screenY(t.y / n, h), k.screenX((t.x + 1) / n, w), k.screenY((t.y + 1) / n, h)) }
        for (t in tiles) r.picture(null, t)?.let { c.drawBitmap(it, null, spot(t), gap) }
        if (f != null) for (t in tiles) r.picture(f, t)?.let { c.drawBitmap(it, null, spot(t), rain) }
        if (a != null) { trails(c, a.coast, k, w, h, coast); trails(c, a.borders, k, w, h, border) }
        val taken = ArrayList<RectF>(); val busy = RectF(0f, h - below, w, h)
        fun name(text: String, x: Float, y: Float, own: Boolean, size: Float): Boolean {
            ink.typeface = if (own) bold else font; ink.textSize = size * dp; halo.typeface = ink.typeface; halo.textSize = ink.textSize
            val gapX = (if (own) 12 else 7) * dp; val wide = ink.measureText(text)
            // Rechts kein Platz? Dann links vom Punkt.
            val at = if (x + gapX + wide > w - 6 * dp) x - gapX - wide else x + gapX
            val box = RectF(minOf(x, at) - 6 * dp, y - 11 * dp, maxOf(x, at + wide) + 6 * dp, y + 11 * dp)
            if (!own && (at < 4 * dp || box.top < 24 * dp || taken.any { RectF.intersects(it, box) } || RectF.intersects(box, busy))) return false
            taken += box
            c.drawText(text, at, y + size * dp * 0.35f, halo); ink.color = if (own) strong else soft; c.drawText(text, at, y + size * dp * 0.35f, ink)
            return true
        }
        val own = places.map { Triple(it, k.screenX(mapX(it.lon), w), k.screenY(mapY(it.lat), h)) }.filter { it.second in -20f..w + 20 && it.third in -20f..h + 20 }.sortedByDescending { it.first.id == chosen?.id }
        for ((p, x, y) in own) {
            ink.color = land; c.drawCircle(x, y, 9.5f * dp, ink); ink.color = if (p.id == chosen?.id) blue else soft; c.drawCircle(x, y, (if (p.id == chosen?.id) 7f else 5f) * dp, ink)
            name(if (p.here) "You" else p.name, x, y, true, if (p.id == chosen?.id) 15f else 13.5f)
        }
        // Je weiter weg, desto weniger Orte
        val most = when { zoom < 20 -> 2; zoom < 45 -> 5; zoom < 100 -> 8; else -> 10 }; var left = 26
        if (a != null) for (t in a.towns) {
            if (t.rank > most || left == 0) break
            val x = k.screenX(t.x.toDouble(), w); val y = k.screenY(t.y.toDouble(), h)
            if (x < 8 * dp || x > w - 8 * dp || y < 0 || y > h || own.any { Math.hypot((it.second - x).toDouble(), (it.third - y).toDouble()) < 14 * dp }) continue
            if (name(t.name, x, y, false, 12.5f)) { left--; ink.color = soft; c.drawCircle(x, y, 2f * dp, ink) }
        }
    }
}

@Composable
fun RadarTab(model: WeatherModel) {
    val place = model.place; val radar = model.app.radar; val context = LocalContext.current; val dp = LocalDensity.current.density; val dark = isSystemInDarkTheme()
    if (place == null) return Column(Modifier.fillMaxSize()) { MainHeader(model, "Radar", "No place yet"); Text("Add a place first", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    val painter = remember(dp, dark) { Painter(context, dp, dark) }
    val home = remember(place.id, place.lat, place.lon, dp) { lookAt(place, dp) }
    var look by remember(home) { mutableStateOf(home) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var playing by remember { mutableStateOf(false) }
    var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(again) { radar.open(); if (again > 0) radar.refresh(true); while (true) { delay(60_000); radar.refresh(false) } }
    val list = radar.frames?.list.orEmpty()
    // Ohne Wahl immer das neueste Bild
    var picked by remember { mutableStateOf<Long?>(null) }
    val at = list.indexOfFirst { it.time == picked }.let { if (it < 0) list.lastIndex else it }
    val frame = list.getOrNull(at)
    val tiles = if (size.width == 0) emptyList() else look.tiles(size.width.toFloat(), size.height.toFloat())
    radar.arrived
    LaunchedEffect(frame, tiles) { if (frame != null) { radar.want(frame, tiles); radar.want(null, tiles) } }
    // Beim Film alle Bilder holen, das neueste ist schon da
    LaunchedEffect(playing, tiles, list) { if (playing) list.asReversed().forEach { radar.want(it, tiles) } }
    val now by rememberUpdatedState(Triple(at, list, tiles))
    LaunchedEffect(playing) {
        while (playing) {
            val (i, l, t) = now
            if (l.size < 2) { playing = false; break }
            val next = if (i >= l.lastIndex) 0 else i + 1
            delay(if (i >= l.lastIndex) 1200 else 420)
            // Warten, bis das nächste Bild da ist, aber nie ewig
            var wait = 0; while (!radar.has(l[next], t) && wait++ < 100) delay(100)
            picked = if (next == l.lastIndex) null else l[next].time
        }
    }
    val zone = model.forecast?.zone ?: ZoneId.systemDefault()
    fun time(f: Frame) = clock(context, Instant.ofEpochMilli(f.time).atZone(zone).toLocalTime())
    val covered = if (list.isEmpty()) null else radar.covers(place)
    Column(Modifier.fillMaxSize()) {
        Header("Radar", place.title(model.store) + (frame?.let { ", ${time(it)}" } ?: ""), { model.show(Tab.PLACES) }) {
            IconButton({ look = home }) { Icon(painterResource(R.drawable.here), "Back to ${place.title(model.store)}") }
            IconButton({ model.open(Screen.Settings) }) { Icon(painterResource(R.drawable.settings), "Settings") }
        }
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged { size = it }) {
            var bar by remember { mutableIntStateOf(0) }
            val least = 512.0 * 6 * dp; val most = 512.0 * 420 * dp
            Canvas(
                Modifier.fillMaxSize().semantics { contentDescription = "Rain map" }
                    .pointerInput(home) { detectTransformGestures { c, pan, zoom, _ -> look = look.move(pan.x, pan.y, zoom, c.x, c.y, this.size.width.toFloat(), this.size.height.toFloat(), least, most) } }
                    .pointerInput(home) { detectTapGestures(onDoubleTap = { c -> look = look.move(0f, 0f, 2f, c.x, c.y, this.size.width.toFloat(), this.size.height.toFloat(), least, most) }) },
            ) { radar.arrived; drawIntoCanvas { painter.draw(it.nativeCanvas, this.size.width, this.size.height, look, radar, frame, tiles, model.store.data.places, place, bar.toFloat()) } }
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            Text("Weather data by RainViewer", Modifier.align(Alignment.TopEnd).clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.rainviewer.com/"))) } }.padding(10.dp, 5.dp), color = quiet, fontSize = 11.sp)
            Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 520.dp).padding(12.dp).onSizeChanged { bar = it.height + (18 * dp).toInt() }, Arrangement.spacedBy(8.dp)) {
                if (list.isEmpty()) Card {
                    if (radar.trouble == null) Text("Loading the radar…", Modifier.padding(18.dp), color = quiet)
                    else Row(Modifier.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) { Text(radar.trouble!!, Modifier.weight(1f)); Soft(null, "Try again") { again++ } }
                }
                else {
                    if (covered == false) Card { Line(R.drawable.radar, "No radar here", "No station reaches ${place.title(model.store)}. Grey areas on the map are gaps, it can rain there too. The forecast still works.") }
                    else if (radar.trouble != null && frame != null && !radar.has(frame, tiles)) Card { Text(radar.trouble!!, Modifier.padding(16.dp, 12.dp)) }
                    Card { Player(list, at, playing, { t -> time(t) }, frame?.let { model.store.clock() - list.last().time < 25 * 60_000 } == true, { playing = !playing }) { i -> playing = false; picked = if (i == list.lastIndex) null else list[i].time; radar.want(list[i], tiles) } }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Player(list: List<Frame>, at: Int, playing: Boolean, time: (Frame) -> String, fresh: Boolean, toggle: () -> Unit, pick: (Int) -> Unit) = Column(Modifier.padding(16.dp, 12.dp, 16.dp, 10.dp)) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).clip(RoundedCornerShape(15.dp)).background(colors.primaryContainer).clickable(onClick = toggle).semantics { contentDescription = if (playing) "Pause" else "Play" }, Alignment.Center) { Icon(painterResource(if (playing) R.drawable.pause else R.drawable.play), null, tint = colors.onPrimaryContainer) }
        Text(if (at == list.lastIndex && fresh) "Now" else time(list[at]), Modifier.padding(start = 14.dp).weight(1f), fontSize = 23.sp, fontWeight = FontWeight.Bold, style = DIGITS)
        Text("Light", color = colors.onSurfaceVariant, fontSize = 12.sp)
        Box(Modifier.padding(horizontal = 7.dp).size(84.dp, 7.dp).background(Brush.horizontalGradient(0f to Color(0xFF9FD8EE), 0.25f to Color(0xFF1B8FC4), 0.55f to Color(0xFF005F8F), 0.65f to Color(0xFFFFD21F), 0.82f to Color(0xFFFF8A00), 1f to Color(0xFFD81E1E)), RoundedCornerShape(4.dp)))
        Text("Heavy", color = colors.onSurfaceVariant, fontSize = 12.sp)
    }
    if (list.size > 1) {
        val track = SliderDefaults.colors(thumbColor = colors.primaryContainer, activeTrackColor = colors.primaryContainer, inactiveTrackColor = colors.surfaceVariant, activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent)
        Slider(
            at.toFloat(), { v -> Math.round(v).let { if (it != at) pick(it) } }, Modifier.fillMaxWidth().height(34.dp).semantics { contentDescription = "Time"; stateDescription = time(list[at]) }, valueRange = 0f..list.lastIndex.toFloat(), steps = (list.size - 2).coerceAtLeast(0), colors = track,
            thumb = { Box(Modifier.size(20.dp).background(colors.primaryContainer, RoundedCornerShape(10.dp))) }, track = { s -> SliderDefaults.Track(s, Modifier.height(6.dp), colors = track, drawStopIndicator = null, drawTick = { _, _ -> }, thumbTrackGapSize = 0.dp) },
        )
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { listOf(list.first(), list[list.size / 2], list.last()).forEach { Text(time(it), color = colors.onSurfaceVariant, fontSize = 12.sp, style = DIGITS) } }
    }
}

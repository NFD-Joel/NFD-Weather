package com.xaytag.app.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as Phone
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xaytag.app.LocalAccents
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.title
import java.time.LocalDateTime

val DIGITS = TextStyle(fontFeatureSettings = "tnum")

@Composable
private fun quietText() = MaterialTheme.colorScheme.onSurfaceVariant

@Composable
fun TodayTab(model: WeatherModel) {
    val context = LocalContext.current
    val place = model.place ?: return Welcome(model)
    val f = model.forecast
    if (f == null) {
        Column(Modifier.fillMaxSize()) {
            MainHeader(model, place.title(model.store), if (model.store.loading) "Loading…" else "No forecast yet") { model.show(Tab.PLACES) }
            if (!model.store.loading) Box(Modifier.fillMaxSize().padding(bottom = 90.dp), Alignment.Center) { Soft(R.drawable.refresh, "Load forecast") { model.load(true) } }
        }
        return
    }
    val s = model.store.settings; val now = model.now(f); val h = f.at(now); val today = f.day(now.toLocalDate())
    Column(Modifier.fillMaxSize()) {
        MainHeader(model, place.title(model.store), (if (place.here) "My location, updated " else "Updated ") + updated(context, f, now, model.store.age(f)), { model.show(Tab.PLACES) })
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp, 0.dp, 12.dp, 16.dp), Arrangement.spacedBy(8.dp)) {
            if (h == null) Card { Line(R.drawable.refresh, "This forecast is too old", "Connect to the internet and update it", onClick = { model.load(true) }) }
            else {
                Row(Modifier.fillMaxWidth().padding(10.dp, 0.dp, 10.dp, 4.dp).semantics(true) { contentDescription = "Now ${degrees(h.temp, s.fahrenheit)}, ${skyText(h.code, h.light)}" }, Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column {
                        Text(degrees(h.temp, s.fahrenheit), fontSize = 84.sp, lineHeight = 88.sp, fontWeight = FontWeight.Bold, letterSpacing = (-4).sp)
                        Text("${skyText(h.code, h.light)}, feels like ${degrees(h.feels, s.fahrenheit)}", color = quietText(), style = MaterialTheme.typography.bodyMedium)
                        if (today != null) Text("High ${degrees(today.high, s.fahrenheit)}, low ${degrees(today.low, s.fahrenheit)}", color = quietText(), style = MaterialTheme.typography.bodyMedium)
                    }
                    Icon(painterResource(skyIcon(h.code, h.light)), null, Modifier.size(104.dp), tint = quietText())
                }
                storm(f, now, s.gusts)?.let { WarnCard(it, now, s, context) { model.open(Screen.OneDay(it.from.toLocalDate())) } }
                Ask(model)
                Hours(f.next(now, 25), s, context)
                RainCard(f, now, context)
                Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                    val rest = f.next(now, 24).filter { it.at.toLocalDate() == now.toLocalDate() }
                    val gust = rest.maxByOrNull { it.gust }
                    Fact(R.drawable.wind, "Wind", "${speedOf(h.wind, s.wind)}", "${s.wind} ${compass(h.from)}", gust?.let { "Gusts ${speedOf(it.gust, s.wind)} at ${clock(context, it.at.toLocalTime())}" }.orEmpty(), Modifier.weight(1f).fillMaxHeight())
                    Fact(R.drawable.clear, "UV", "${Math.round(h.uv)}", uvText(h.uv), uvLine(rest, h, context), Modifier.weight(1f).fillMaxHeight())
                }
            }
            val link = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://open-meteo.com/"))) }; Unit }
            Text("Weather data by Open-Meteo.com", Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(14.dp)).clickable(onClick = link).padding(12.dp, 10.dp), color = quietText(), style = MaterialTheme.typography.labelMedium)
        }
    }
}

fun updated(c: Context, f: Forecast, now: LocalDateTime, age: Long): String = now.minusSeconds(age / 1000).let { clock(c, it.toLocalTime()) + if (it.toLocalDate() == now.toLocalDate()) "" else ", ${longDay(it.toLocalDate())}" }

private fun uvLine(rest: List<Hour>, h: Hour, c: Context): String {
    val high = rest.filter { it.uv >= 2.5 }
    return when {
        h.uv >= 2.5 -> rest.firstOrNull { it.uv < 2.5 }?.let { "Below 3 from ${clock(c, it.at.toLocalTime())}" }.orEmpty()
        high.isNotEmpty() -> "Up to ${Math.round(high.maxOf { it.uv })} at ${clock(c, high.maxBy { it.uv }.at.toLocalTime())}"
        else -> "No sun protection needed"
    }
}

/** Nur da, wenn es etwas gibt. Der Strich ist die einzige Farbe. */
@Composable
private fun WarnCard(e: Event, now: LocalDateTime, s: Settings, c: Context, onClick: () -> Unit) = Card {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).height(IntrinsicSize.Min).padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        val orange = LocalAccents.current.line("orange")!!
        Box(Modifier.width(5.dp).fillMaxHeight().padding(vertical = 0.dp)) { Canvas(Modifier.fillMaxSize()) { drawRect(orange) } }
        Icon(painterResource(if (e.kind == Kind.STORM) R.drawable.storm else R.drawable.wind), null, Modifier.padding(start = 14.dp).size(30.dp), tint = orange)
        Column(Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp)) {
            Text(title(e, now) { clock(c, it) }, style = MaterialTheme.typography.titleMedium)
            Text(text(e, now, s.wind) { clock(c, it) }, color = quietText(), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** Fragt einmal, ob gewarnt werden soll. Später geht es in den Einstellungen. */
@Composable
private fun Ask(model: WeatherModel) {
    val allow = rememberNotify(model)
    val context = LocalContext.current
    if (!model.store.asked && !model.store.settings.warns) Card {
        Column(Modifier.padding(16.dp, 14.dp)) {
            Text("Get a message before it storms or rains?", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
                Soft(null, "Yes, warn me", Modifier.weight(1f), true) { model.warn(true); allow() }
                Soft(null, "No", Modifier.weight(1f)) { model.warn(false) }
            }
        }
    }
    else if (model.muted) Card { Line(R.drawable.bell, "Notifications are off", "Warnings can't show up. Tap to allow them.", onClick = { notifySettings(context) }) }
}

/** Fragt ab Android 13 nach der Erlaubnis für Meldungen. */
@Composable
fun rememberNotify(model: WeatherModel): () -> Unit {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.checkMuted() }
    return { if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else model.checkMuted() }
}
fun notifySettings(c: Context) { runCatching { c.startActivity(Intent(Phone.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Phone.EXTRA_APP_PACKAGE, c.packageName)) } }

@Composable
private fun Hours(hours: List<Hour>, s: Settings, c: Context) = Card {
    LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(8.dp, 12.dp)) {
        items(hours, { it.at.toString() }) { h ->
            val name = if (h === hours.first()) "Now" else hourName(c, h.at.toLocalTime())
            Column(
                Modifier.width(52.dp).semantics(true) { contentDescription = "$name, ${degrees(h.temp, s.fahrenheit)}, ${skyText(h.code, h.light)}" }, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(name, color = quietText(), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                Icon(painterResource(skyIcon(h.code, h.light)), null, Modifier.padding(vertical = 7.dp).size(27.dp), tint = quietText())
                Text(degrees(h.temp, s.fahrenheit), style = MaterialTheme.typography.titleMedium)
                if (hours.any { (it.chance ?: 0) >= 10 }) Text(h.chance?.takeIf { it >= 10 }?.let { "$it%" }.orEmpty(), Modifier.padding(top = 3.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Wie viel es wann regnet, in den nächsten zwölf Stunden. */
@Composable
private fun RainCard(f: Forecast, now: LocalDateTime, c: Context) = Card {
    val hours = f.next(now, 12); val sum = hours.sumOf { it.rain }; val colors = MaterialTheme.colorScheme
    val spell = rain(f, now, 12)
    val head = when { sum < 0.1 -> "None in the next 12 hours"; spell == null -> "${mm(sum)}, not likely"; else -> "${mm(sum)}, ${hourName(c, spell.from.toLocalTime())} to ${hourName(c, spell.to.toLocalTime())}" }
    Column(Modifier.padding(16.dp, 13.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.rain), null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
            Text("Rain", Modifier.padding(start = 8.dp).weight(1f), color = colors.onSurfaceVariant, style = MaterialTheme.typography.titleSmall)
            Text(head, style = MaterialTheme.typography.titleSmall)
        }
        if (sum >= 0.1) {
            val measure = rememberTextMeasurer(); val small = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, textAlign = TextAlign.Center)
            // Ein Nieselregen soll nicht aussehen wie ein Wolkenbruch.
            val top = maxOf(4.0, hours.maxOf { it.rain })
            Canvas(Modifier.padding(top = 10.dp).fillMaxWidth().height(92.dp).clearAndSetSemantics { contentDescription = hours.filter { it.rain >= 0.1 }.joinToString("; ") { "${clock(c, it.at.toLocalTime())}: ${mm(it.rain)}" } }) {
                val step = size.width / hours.size; val base = size.height - 20.dp.toPx(); val full = base - 18.dp.toPx(); val w = step - 7.dp.toPx()
                hours.forEachIndexed { i, h ->
                    val x = i * step + (step - w) / 2; val tall = maxOf(3.dp.toPx(), (full * h.rain / top).toFloat())
                    drawRoundRect(if (h.rain >= 0.1) colors.primary else colors.outlineVariant, Offset(x, base - tall), Size(w, tall), CornerRadius(minOf(5.dp.toPx(), tall / 2)))
                    if (h.rain >= 0.5) measure.measure(if (h.rain >= 10) "${Math.round(h.rain)}" else "%.1f".format(java.util.Locale.ENGLISH, h.rain), small.copy(color = colors.primary, fontWeight = FontWeight.SemiBold)).let { drawText(it, topLeft = Offset(x + w / 2 - it.size.width / 2, base - tall - it.size.height - 1.dp.toPx())) }
                    if (hours.size <= 12 && (size.width / hours.size > 26.dp.toPx() || i % 2 == 0)) measure.measure(hourName(c, h.at.toLocalTime()).removeSuffix(" AM").removeSuffix(" PM"), small.copy(color = colors.onSurfaceVariant)).let { drawText(it, topLeft = Offset(x + w / 2 - it.size.width / 2, size.height - it.size.height)) }
                }
            }
        }
    }
}

@Composable
fun Fact(icon: Int, name: String, value: String, unit: String, sub: String, modifier: Modifier) = Card(modifier) {
    Column(Modifier.padding(16.dp, 13.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, Modifier.size(20.dp), tint = quietText()); Text(name, Modifier.padding(start = 8.dp), color = quietText(), style = MaterialTheme.typography.titleSmall)
        }
        Row(Modifier.padding(top = 4.dp)) {
            Text(value, Modifier.alignByBaseline(), fontSize = 27.sp, fontWeight = FontWeight.Bold)
            Text(unit, Modifier.padding(start = 6.dp).alignByBaseline(), color = quietText(), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
        }
        if (sub.isNotEmpty()) Text(sub, color = quietText(), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Welcome(model: WeatherModel) {
    val locate = rememberLocate(model)
    Column(Modifier.fillMaxSize()) {
        MainHeader(model, "Weather", "Which place do you want to see?")
        Column(Modifier.padding(12.dp, 0.dp), Arrangement.spacedBy(8.dp)) {
            Card { Line(R.drawable.search, "Search for a place", "City or village", onClick = { model.open(Screen.Add) }) }
            Card { Line(R.drawable.here, if (model.locating) "Looking for you…" else "Use my location", "Only about where you are, and only while the app is open", onClick = locate) }
        }
    }
}

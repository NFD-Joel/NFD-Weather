package com.xaytag.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.title
import java.time.LocalDate

/** Balken von [from] bis [to], beide zwischen 0 und 1. */
@Composable
private fun Range(from: Float, to: Float, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Layout({ Box(Modifier.background(colors.outline, RoundedCornerShape(3.dp))) }, modifier.height(6.dp).background(colors.surfaceVariant, RoundedCornerShape(3.dp))) { m, c ->
        val w = maxOf(((to - from) * c.maxWidth).toInt(), 6.dp.roundToPx()); val p = m[0].measure(Constraints.fixed(w, c.maxHeight))
        layout(c.maxWidth, c.maxHeight) { p.place((from * c.maxWidth).toInt().coerceAtMost(c.maxWidth - w), 0) }
    }
}

@Composable
fun DaysTab(model: WeatherModel) {
    val place = model.place; val f = model.forecast; val s = model.store.settings
    Column(Modifier.fillMaxSize()) {
        MainHeader(model, "10 days", place?.title(model.store) ?: "No place yet", if (place != null) ({ model.show(Tab.PLACES) }) else null)
        if (f == null) return@Column Text(if (place == null) "Add a place first" else if (model.store.loading) "Loading…" else "No forecast yet", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        val today = model.now(f).toLocalDate(); val days = f.days.filter { it.date >= today }
        if (days.isEmpty()) return@Column Text("This forecast is too old. Connect to the internet and update it.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        val low = days.minOf { it.low }; val span = maxOf(1.0, days.maxOf { it.high } - low)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp, 0.dp, 12.dp, 16.dp)) {
            Card {
                days.forEachIndexed { i, d ->
                    if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.surfaceVariant)
                    Row(
                        Modifier.fillMaxWidth().clickable { model.open(Screen.OneDay(d.date)) }.heightIn(min = 54.dp).padding(16.dp, 8.dp)
                            .semantics(true) { contentDescription = "${longDay(d.date)}, ${sky(d.code).label}, ${degrees(d.low, s.fahrenheit)} to ${degrees(d.high, s.fahrenheit)}" }, verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(shortDay(d.date, today), Modifier.width(56.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        Icon(painterResource(skyIcon(d.code, true)), null, Modifier.size(27.dp))
                        Text(d.chance?.takeIf { it >= 10 }?.let { "$it%" }.orEmpty(), Modifier.width(54.dp).padding(start = 10.dp), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(degrees(d.low, s.fahrenheit), Modifier.width(40.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.titleMedium.merge(DIGITS).copy(fontWeight = FontWeight.Normal), textAlign = TextAlign.End)
                        Range(((d.low - low) / span).toFloat(), ((d.high - low) / span).toFloat(), Modifier.weight(1f).padding(horizontal = 10.dp))
                        Text(degrees(d.high, s.fahrenheit), Modifier.width(40.dp), style = MaterialTheme.typography.titleMedium.merge(DIGITS))
                    }
                }
            }
            Text("Tap a day to see it hour by hour. After a week the forecast is only a rough guide.", Modifier.padding(10.dp, 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
fun DayScreen(model: WeatherModel, date: LocalDate) {
    val context = LocalContext.current; val colors = MaterialTheme.colorScheme
    val f = model.forecast; val d = f?.day(date); val s = model.store.settings
    if (f == null || d == null) { LaunchedEffect(Unit) { model.back() }; return }
    val now = model.now(f)
    // Vom heutigen Tag nur, was noch kommt
    val hours = f.of(date).filter { it.at.plusHours(1) > now }
    val top = maxOf(4.0, hours.maxOfOrNull { it.rain } ?: 0.0)
    Column(Modifier.fillMaxSize()) {
        BackHeader(longDay(date), "${sky(d.code).label}, ${degrees(d.high, s.fahrenheit)} / ${degrees(d.low, s.fahrenheit)}", model::back)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 60.dp)) {
            item {
                val all = f.of(date); val wet = all.filter { it.rain >= 0.2 }; val gust = all.maxByOrNull { it.gust }; val sun = all.maxByOrNull { it.uv }; val hot = all.maxByOrNull { it.feels }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                        Fact(R.drawable.rain, "Rain", mm(d.rain).removeSuffix(" mm"), "mm", listOfNotNull(d.chance?.let { "$it%" }, if (wet.isEmpty()) null else "${hourName(context, wet.first().at.toLocalTime())} to ${hourName(context, wet.last().at.plusHours(1).toLocalTime())}").joinToString(), Modifier.weight(1f).fillMaxHeight())
                        Fact(R.drawable.wind, "Gusts", "${speedOf(d.gust, s.wind)}", s.wind, gust?.let { "Strongest at ${clock(context, it.at.toLocalTime())}" }.orEmpty(), Modifier.weight(1f).fillMaxHeight())
                    }
                    Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                        Fact(R.drawable.clear, "UV", "${Math.round(d.uv)}", uvText(d.uv), sun?.takeIf { it.uv >= 1 }?.let { "Highest at ${clock(context, it.at.toLocalTime())}" }.orEmpty(), Modifier.weight(1f).fillMaxHeight())
                        Fact(R.drawable.heat, "Feels like", hot?.let { degrees(it.feels, s.fahrenheit) } ?: "–", "at most", hot?.let { "At ${clock(context, it.at.toLocalTime())}" }.orEmpty(), Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
            item { SectionTitle("Hour by hour") }
            items(hours, { it.at.toString() }) { h ->
                val first = h === hours.first(); val last = h === hours.last(); val r = 22.dp
                Column(Modifier.fillMaxWidth().background(colors.surfaceContainerLow, RoundedCornerShape(if (first) r else 0.dp, if (first) r else 0.dp, if (last) r else 0.dp, if (last) r else 0.dp))) {
                    if (!first) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.surfaceVariant)
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(16.dp, 6.dp).semantics(true) { contentDescription = "${clock(context, h.at.toLocalTime())}, ${degrees(h.temp, s.fahrenheit)}, ${skyText(h.code, h.light)}, ${mm(h.rain)}" }, verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(hourName(context, h.at.toLocalTime()).let { if (' ' in it) it else clock(context, h.at.toLocalTime()) }, Modifier.width(56.dp), style = MaterialTheme.typography.bodyMedium.merge(DIGITS), maxLines = 1)
                        Icon(painterResource(skyIcon(h.code, h.light)), null, Modifier.size(25.dp))
                        Text(degrees(h.temp, s.fahrenheit), Modifier.width(52.dp).padding(start = 12.dp), style = MaterialTheme.typography.titleMedium.merge(DIGITS), maxLines = 1)
                        Row(Modifier.weight(1f).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (h.rain >= 0.1) {
                                Box(Modifier.size((6 + 58 * h.rain / top).dp, 8.dp).background(colors.primary, RoundedCornerShape(4.dp)))
                                Text(mm(h.rain), Modifier.padding(start = 8.dp), color = colors.primary, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                        Text(speed(h.wind, s.wind), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall.merge(DIGITS), maxLines = 1)
                    }
                }
            }
        }
    }
}

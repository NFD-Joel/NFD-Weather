package com.xaytag.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xaytag.app.R
import com.xaytag.app.core.*
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.delay

@Composable
fun PlacesTab(model: WeatherModel) {
    val colors = MaterialTheme.colorScheme; val context = LocalContext.current; val store = model.store
    val state = rememberLazyListState(); val places = store.data.places; val ids = places.map { it.id }; val home = ZoneId.systemDefault()
    Box(Modifier.fillMaxSize()) {
        Column {
            MainHeader(model, "Places", if (places.isEmpty()) "Nothing here yet" else "The first one is your start place")
            LazyColumn(Modifier.weight(1f).dragSelect(state, ids, model.selected, { at -> state.indexAt(at)?.let(ids::getOrNull) }) { model.selected = it }, state, PaddingValues(12.dp, 0.dp, 12.dp, 92.dp)) {
                itemsIndexed(places, { _, p -> p.id }) { i, p ->
                    val on = p.id in model.selected; val f = store.forecasts[p.id]; val now = f?.let(model::now); val h = now?.let { f.at(it) }
                    Row(
                        Modifier.padding(bottom = 8.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(rowColor(on))
                            .selectable({ if (model.selected.isNotEmpty()) model.selected = if (on) model.selected - p.id else model.selected + p.id else model.choose(p) }) { model.selected += p.id }.semantics { selected = on }.padding(16.dp, 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(if (p.here) R.drawable.here else R.drawable.pin), null, tint = colors.onSurfaceVariant)
                        Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            // Die Uhrzeit nur, wo sie eine andere ist
                            val at = Instant.ofEpochMilli(store.clock())
                            val other = f != null && f.zone.rules.getOffset(at) != home.rules.getOffset(at)
                            val sub = listOfNotNull(if (p.here) whereabouts(p, places) else if (i == 0) "Start place" else p.region.ifEmpty { null }, now?.takeIf { other }?.let { clock(context, it.toLocalTime()) })
                            Text(sub.joinToString(), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (h != null) {
                            Icon(painterResource(skyIcon(h.code, h.light)), skyText(h.code, h.light), Modifier.size(30.dp), tint = colors.onSurfaceVariant)
                            Text(degrees(h.temp, store.settings.fahrenheit), Modifier.padding(start = 12.dp), fontSize = 25.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        if (model.selected.isEmpty()) Plus("Add place", Modifier.align(Alignment.BottomEnd)) { model.open(Screen.Add) }
    }
}

@Composable
fun AddScreen(model: WeatherModel) {
    val colors = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<List<Place>?>(null) }
    var trouble by remember { mutableStateOf<String?>(null) }
    var again by remember { mutableIntStateOf(0) }
    LaunchedEffect(query.trim(), again) {
        trouble = null
        if (query.trim().length < 2) { found = null; return@LaunchedEffect }
        // Erst suchen, wenn kurz nicht getippt wurde
        delay(400)
        model.store.search(query).fold({ found = it }, { found = null; trouble = model.store.why(it) })
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val locate = rememberLocate(model)
    Column(Modifier.fillMaxSize().imePadding()) {
        BackHeader("Add place", null, model::back)
        Card(Modifier.padding(12.dp, 0.dp, 12.dp, 10.dp)) {
            TextField(
                query, { query = it }, Modifier.fillMaxWidth().focusRequester(focus), placeholder = { Text("City or village") }, singleLine = true, textStyle = MaterialTheme.typography.titleMedium,
                colors = Color.Transparent.let { TextFieldDefaults.colors(focusedContainerColor = it, unfocusedContainerColor = it, focusedIndicatorColor = it, unfocusedIndicatorColor = it) },
            )
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 90.dp)) {
            if (query.isBlank() && model.store.data.places.none { it.here }) item { Card { Line(R.drawable.here, if (model.locating) "Looking for you…" else "Use my location", "Only about where you are, and only while the app is open", onClick = locate) } }
            items(found.orEmpty(), { it.id }) { p ->
                Column(Modifier.padding(bottom = 6.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainerLow).clickable { model.add(p) }.padding(16.dp, 12.dp)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium)
                    if (p.region.isNotEmpty()) Text(p.region, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (found?.isEmpty() == true) item { Text("Nothing found. Try a larger place nearby.", Modifier.padding(8.dp), color = colors.onSurfaceVariant) }
            trouble?.let { t -> item { Column(Modifier.padding(8.dp)) { Text(t, color = colors.onSurfaceVariant); Spacer(Modifier.height(10.dp)); Soft(R.drawable.refresh, "Try again") { again++ } } } }
        }
    }
}

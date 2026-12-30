package com.xaytag.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.xaytag.app.BuildConfig
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.plural
import java.time.LocalTime

private enum class Pref { START, GUSTS, FOR, FROM, TO, TEMP, WIND }

private fun ago(time: Long): String {
    val m = ((System.currentTimeMillis() - time) / 60_000).toInt()
    return when { m < 1 -> "just now"; m < 60 -> "${plural(m, "minute")} ago"; m < 1440 -> "${plural(m / 60, "hour")} ago"; else -> "${plural(m / 1440, "day")} ago" }
}

@Composable
private fun Toggle(icon: Int?, title: String, sub: String?, on: Boolean, change: (Boolean) -> Unit) = Line(icon, title, sub, Modifier.toggleable(on, role = Role.Switch, onValueChange = change)) { Switch(on, null, Modifier.padding(start = 12.dp)) }

@Composable
fun SettingsScreen(model: WeatherModel) {
    val store = model.store; val s = store.settings; val context = LocalContext.current
    var pick by remember { mutableStateOf<Pref?>(null) }
    var stop by remember { mutableStateOf(false) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) store.chooseBackup(it) }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) model.restore(it) }
    val allow = rememberNotify(model); val locate = rememberLocate(model)
    fun open(launch: () -> Unit) { runCatching(launch).onFailure { model.message = Message("Android's file picker is not available") } }
    fun hour(h: Int) = clock(context, LocalTime.of(h, 0))
    Column(Modifier.fillMaxSize()) {
        BackHeader("Settings", null, model::back)
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(12.dp, 0.dp, 12.dp, 80.dp)) {
            item { SectionTitle("Appearance") }
            item {
                Card {
                    Line(R.drawable.clear, "Start view", Tab.entries.firstOrNull { it.id == s.start }?.label, onClick = { pick = Pref.START })
                    Toggle(null, "Color accents", "Yellow sun, blue rain. Turn off to keep the icons grey.", s.accents) { on -> store.set { it.copy(accents = on) } }
                    val icon = rememberAppIcon("com.xaytag.app.MainActivity", "com.xaytag.app.Icon")
                    var now by remember { mutableStateOf(icon.current) }
                    IconPicker("App icon", R.drawable.ic_fg, icon, now) { now = it }
                }
            }
            item { SectionTitle("Units") }
            item {
                Card {
                    Line(R.drawable.heat, "Temperature", if (s.fahrenheit) "Fahrenheit" else "Celsius", onClick = { pick = Pref.TEMP })
                    Line(R.drawable.wind, "Wind", s.wind, onClick = { pick = Pref.WIND })
                }
            }
            item { SectionTitle("Warnings") }
            item {
                Card {
                    if (model.muted) Line(R.drawable.bell, "Notifications are off", "Warnings can't show up. Tap to allow them.", onClick = { notifySettings(context) })
                    Toggle(R.drawable.storm, "Thunderstorms and gusts", "Up to 12 hours ahead", s.storms) { on -> store.set { it.copy(storms = on) }; store.answered(); if (on) allow() }
                    if (s.storms) Line(null, "Strong gusts start at", speed(s.gusts.toDouble(), s.wind), onClick = { pick = Pref.GUSTS })
                    Toggle(R.drawable.rain, "Rain soon", "About 45 minutes before", s.rains) { on -> store.set { it.copy(rains = on) }; store.answered(); if (on) allow() }
                    if (s.warns) {
                        Toggle(R.drawable.night, "Quiet at night", "Only storms that come within 3 hours", s.quiet) { on -> store.set { it.copy(quiet = on) } }
                        if (s.quiet) { Line(null, "From", hour(s.quietFrom), onClick = { pick = Pref.FROM }); Line(null, "Until", hour(s.quietTo), onClick = { pick = Pref.TO }) }
                        if (store.data.places.size > 1) Line(R.drawable.pin, "Warn me for", if (s.warnFor.isEmpty()) "Start place" else store.data.place(s.warnFor)?.name, onClick = { pick = Pref.FOR })
                    }
                    Text("Calculated from the forecast. A storm can also come without a message, so follow official warnings too.", Modifier.padding(16.dp, 4.dp, 16.dp, 14.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
            item { SectionTitle("Location") }
            item {
                val on = store.data.places.any { it.here }
                Card { Toggle(R.drawable.here, "Use my location", if (model.locating) "Looking for you…" else "Adds “My location” to your places. Only looked up while the app is open, and sent rounded to about 1 km.", on) { if (it) locate() else model.remove(setOf(HERE)) } }
            }
            item { SectionTitle("Quick settings tiles") }
            item { TileList { model.message = Message(it) } }
            item { SectionTitle("Backup") }
            item {
                Card {
                    val status = when {
                        store.backupFolder == null -> "Off. Your places are only on this phone."
                        store.backupError != null -> "Problem: ${store.backupError}"
                        store.backingUp -> "Saving…"
                        else -> "${store.backupFolder!!.lastPathSegment?.substringAfter(':').orEmpty().ifEmpty { "Chosen folder" }}. " + if (store.lastBackup > 0) "Last backup ${ago(store.lastBackup)}" else "Not saved yet"
                    }
                    Line(R.drawable.copy, if (store.backupFolder == null) "Choose backup folder" else "Backup folder", status, onClick = { open { folder.launch(null) } })
                    if (store.backupFolder != null) {
                        Line(null, "Back up now", "Also happens every time you leave the app after a change", onClick = { store.backup(true) })
                        Line(null, "Turn off backup", onClick = { stop = true })
                    }
                    Line(R.drawable.restore, "Restore", "Adds what is missing. Nothing here gets lost.", onClick = { open { file.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) } })
                }
            }
            item { SectionTitle("About") }
            item {
                Card {
                    Line(null, "Weather data by Open-Meteo.com", "Free, without an account. Licence CC BY 4.0", onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://open-meteo.com/"))) } })
                    Line(null, "Radar by RainViewer", "Map: Natural Earth, built into the app", onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.rainviewer.com/"))) } })
                    Line(null, "NFD Weather ${BuildConfig.VERSION_NAME}", "No Google services. Only the places you look at go to Open-Meteo, and the map area to RainViewer when you open the radar. Nothing else leaves the phone.")
                }
            }
        }
    }
    val done = { pick = null }
    when (pick) {
        Pref.START -> Choice("Start view", Tab.entries.map { it.id to it.label }, s.start, done) { v -> store.set { it.copy(start = v) } }
        Pref.GUSTS -> Choice("Strong gusts start at", GUSTS.map { it to speed(it.toDouble(), s.wind) }, s.gusts, done) { v -> store.set { it.copy(gusts = v) } }
        Pref.FOR -> Choice("Warn me for", listOf("" to "Start place") + store.data.places.map { it.id to it.name }, s.warnFor, done) { v -> store.set { it.copy(warnFor = v) } }
        Pref.FROM -> Choice("Quiet from", (0..23).map { it to hour(it) }, s.quietFrom, done) { v -> store.set { it.copy(quietFrom = v) } }
        Pref.TO -> Choice("Quiet until", (0..23).map { it to hour(it) }, s.quietTo, done) { v -> store.set { it.copy(quietTo = v) } }
        Pref.TEMP -> Choice("Temperature", listOf(false to "Celsius", true to "Fahrenheit"), s.fahrenheit, done) { v -> store.set { it.copy(fahrenheit = v) } }
        Pref.WIND -> Choice("Wind", WINDS.map { it to it }, s.wind, done) { v -> store.set { it.copy(wind = v) } }
        null -> {}
    }
    if (stop) ConfirmDialog("Turn off backup?", "The files already in the folder stay there.", "Turn off", onDismiss = { stop = false }) { store.chooseBackup(null) }
}

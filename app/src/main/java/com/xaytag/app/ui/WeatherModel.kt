package com.xaytag.app.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.xaytag.app.App
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.data.Background
import com.xaytag.app.data.Locate
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.launch

class Message(val text: String, val action: String = "Undo", val undo: (() -> Unit)? = null)

enum class Tab(val id: String, val label: String, val icon: Int) { TODAY("today", "Today", R.drawable.clear), DAYS("days", "10 days", R.drawable.days), RADAR("radar", "Radar", R.drawable.radar), PLACES("places", "Places", R.drawable.pin) }

sealed interface Screen {
    data class OneDay(val date: LocalDate) : Screen
    data object Add : Screen
    data object Settings : Screen
}

class WeatherModel(application: Application) : AndroidViewModel(application) {
    val app = application as App
    val store = app.store
    var tab by mutableStateOf(Tab.entries.firstOrNull { it.id == store.settings.start } ?: Tab.TODAY); private set
    var screen by mutableStateOf<Screen?>(null); private set
    var message by mutableStateOf<Message?>(null)
    var selected by mutableStateOf<Set<String>>(emptySet())
    /** Der gezeigte Ort. Ohne Wahl der erste. */
    private var chosen by mutableStateOf("")
    val place get() = store.data.place(chosen)
    val forecast get() = place?.let { store.forecasts[it.id] }
    var locating by mutableStateOf(false); private set
    /** Warnungen sind an, aber Android zeigt keine Meldungen. */
    var muted by mutableStateOf(false); private set
    /** Rückt jede Minute vor, solange jemand hinsieht. */
    var tick by mutableLongStateOf(store.clock()); private set
    fun beat() { tick = store.clock() }
    fun now(f: Forecast): LocalDateTime = tick.let { store.now(f.zone) }

    fun show(t: Tab) { tab = t; selected = emptySet() }
    fun open(s: Screen) { screen = s; selected = emptySet() }
    fun back() { if (screen != null) screen = null else if (selected.isNotEmpty()) selected = emptySet() else show(Tab.TODAY) }
    fun jump(id: String?) { screen = null; chosen = id.orEmpty(); show(Tab.TODAY) }

    fun wake() { beat(); checkMuted(); load(false); if (store.data.places.any { it.here }) locate(false) }
    fun checkMuted() { muted = store.settings.warns && Background.mute(app) }

    fun load(force: Boolean) { viewModelScope.launch {
        val e = store.update(force)
        beat()
        if (e != null) message = Message(forecast?.let { "$e. Showing the forecast from ${clock(app, store.now(it.zone).minusSeconds(store.age(it) / 1000).toLocalTime())}." } ?: e, "Try again") { load(true) }
        else if (force) message = Message("Up to date")
    } }

    // Orte

    private fun undoable(text: String, work: () -> Unit) {
        val before = store.data.places
        work(); selected = emptySet()
        message = Message(text) { store.change { it.copy(places = before) }; load(false) }
    }
    fun add(p: Place) {
        val there = store.data.places.firstOrNull { it.id == p.id || it.same(p) }
        if (there == null && store.data.places.size >= MAX_PLACES) { message = Message("There is room for $MAX_PLACES places"); return }
        if (there == null) store.change { it.copy(places = it.places + p) }
        jump((there ?: p).id); load(false)
    }
    fun choose(p: Place) { chosen = p.id; show(Tab.TODAY) }
    fun remove(ids: Set<String>) = undoable(if (ids.size == 1) "Place removed" else "${ids.size} places removed") { store.change { d -> d.copy(places = d.places.filter { it.id !in ids }) } }
    fun toTop(ids: Set<String>) = undoable(if (ids.size == 1) "Now your start place" else "Moved to the top") { store.change { d -> d.copy(places = d.places.filter { it.id in ids } + d.places.filter { it.id !in ids }) }; chosen = "" }

    /** Sucht den ungefähren Standort. [tell] ist an, wenn der Nutzer darum gebeten hat. */
    fun locate(tell: Boolean) {
        if (locating) return
        if (!Locate.allowed(app)) { if (tell) message = Message("Location is not allowed. You can still search for a place."); return }
        if (!Locate.on(app)) { if (tell) message = Message("Location is switched off on this phone. Switch it on, or search for a place."); return }
        locating = true
        viewModelScope.launch {
            val l = try { Locate.find(app) } finally { locating = false }
            if (l == null) { if (tell) message = Message("Your location was not found. It works best outside or at a window."); return@launch }
            val p = Place(HERE, "My location", "", rounded(l.latitude), rounded(l.longitude))
            val old = store.data.places.firstOrNull { it.here }
            // Zwischendurch gelöscht: dann nicht wieder hinzufügen
            if (!tell && old == null) return@launch
            if (old == null) store.change { it.copy(places = it.places + p) }
            // Erst ab ein paar Kilometern lohnt eine neue Vorhersage
            else if (distance(old, p) > 3) store.change { d -> d.copy(places = d.places.map { if (it.here) p else it }) }
            if (tell) jump(HERE)
            load(false)
        }
    }

    fun warn(on: Boolean) { store.answered(); if (on) store.set { it.copy(storms = true, rains = true) } }
    fun restore(uri: Uri) { viewModelScope.launch { val before = store.data; message = runCatching { store.restore(uri) }.fold({ Message(it) { store.change { before } } }, { Message(it.message ?: "This file can't be read") }); load(false) } }
}

package com.xaytag.app.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xaytag.app.R
import com.xaytag.app.data.Locate
import kotlinx.coroutines.delay

@Composable
fun Root(model: WeatherModel) {
    val snack = remember { SnackbarHostState() }
    val message = model.message
    LaunchedEffect(message) {
        if (message == null) return@LaunchedEffect
        val result = snack.showSnackbar(message.text, message.action.takeIf { message.undo != null }, duration = if (message.text.length > 50) SnackbarDuration.Long else SnackbarDuration.Short)
        if (result == SnackbarResult.ActionPerformed) message.undo?.invoke()
        if (model.message === message) model.message = null
    }
    LaunchedEffect(Unit) { while (true) { delay(60_000); model.beat() } }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            when (val s = model.screen) {
                is Screen.OneDay -> DayScreen(model, s.date)
                Screen.Add -> AddScreen(model)
                Screen.Settings -> SettingsScreen(model)
                null -> Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) { when (model.tab) { Tab.TODAY -> TodayTab(model); Tab.DAYS -> DaysTab(model); Tab.PLACES -> PlacesTab(model) } }
                    // Beide Leisten sind gleich hoch, damit beim Auswählen nichts verrutscht.
                    if (model.selected.isEmpty()) Actions { Tab.entries.forEach { t -> Action(t.icon, t.label, if (t == model.tab) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, t == model.tab) { model.show(t) } } }
                    else Actions {
                        val ids = model.selected
                        Action(R.drawable.close, "${ids.size} selected", MaterialTheme.colorScheme.primary) { model.selected = emptySet() }
                        Action(R.drawable.top, if (ids.size == 1) "Start place" else "To top") { model.toTop(ids) }
                        Action(R.drawable.trash, "Remove", MaterialTheme.colorScheme.error) { model.remove(ids) }
                    }
                }
            }
        }
        BackHandler(model.screen != null || model.selected.isNotEmpty() || model.tab != Tab.TODAY, model::back)
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().imePadding().padding(bottom = 76.dp))
    }
}

/** Fragt nach dem ungefähren Standort und sucht ihn dann. */
@Composable
fun rememberLocate(model: WeatherModel): () -> Unit {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.locate(true) }
    return { if (Locate.allowed(model.app)) model.locate(true) else ask.launch(Locate.PERMISSION) }
}

@Composable
fun MainHeader(model: WeatherModel, title: String, sub: String, onTitle: (() -> Unit)? = null) = Header(title, sub, onTitle) {
    if (model.store.loading) Box(Modifier.size(48.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp).semantics { contentDescription = "Loading" }, strokeWidth = 2.dp) }
    else if (model.place != null) IconButton({ model.load(true) }) { Icon(painterResource(R.drawable.refresh), "Update") }
    IconButton({ model.open(Screen.Settings) }) { Icon(painterResource(R.drawable.settings), "Settings") }
}

@Composable
fun Plus(name: String, modifier: Modifier, onClick: () -> Unit) = Box(
    modifier.padding(16.dp).size(60.dp).clip(RoundedCornerShape(21.dp)).background(MaterialTheme.colorScheme.primaryContainer).clickable(onClick = onClick).semantics { contentDescription = name }, Alignment.Center,
) { Icon(painterResource(R.drawable.plus), null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }

/** Fläche einer Zeile, gewählt mit etwas Blau. */
@Composable
fun rowColor(on: Boolean) = MaterialTheme.colorScheme.run { if (on) primary.copy(alpha = 0.18f).compositeOver(surfaceContainerLow) else surfaceContainerLow }

/** Knopf in einer Karte, grau, aktiv blau. */
@Composable
fun Soft(icon: Int?, name: String, modifier: Modifier = Modifier, active: Boolean = false, onClick: () -> Unit) = Row(
    modifier.heightIn(min = 46.dp).clip(RoundedCornerShape(14.dp)).background(if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant).clickable(onClick = onClick).padding(14.dp, 8.dp), Arrangement.Center, Alignment.CenterVertically,
) {
    val c = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    if (icon != null) Icon(painterResource(icon), null, Modifier.size(20.dp), tint = c)
    Text(name, Modifier.padding(start = if (icon != null) 8.dp else 0.dp), color = c, style = MaterialTheme.typography.labelLarge, maxLines = 1)
}

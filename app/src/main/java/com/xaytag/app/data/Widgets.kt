package com.xaytag.app.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import com.xaytag.app.App
import com.xaytag.app.AppActivity
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.ui.clock
import com.xaytag.app.ui.hourName
import com.xaytag.app.ui.skyColor
import com.xaytag.app.ui.skyIcon
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Jetzt und die nächsten Stunden. */
open class WeatherWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.later(context.applicationContext as App)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = Widgets.draw(context.applicationContext as App)
    override fun onEnabled(context: Context) = Background.schedule(context.applicationContext as App)
    override fun onDisabled(context: Context) = Background.schedule(context.applicationContext as App)
}
/** Nur Jetzt und der Tag. */
class SmallWidget : WeatherWidget()

object Widgets {
    private var waiting: Job? = null
    private val kinds = listOf(WeatherWidget::class.java, SmallWidget::class.java)
    private fun ids(app: App): List<Int> = AppWidgetManager.getInstance(app).let { m -> kinds.flatMap { m.getAppWidgetIds(ComponentName(app, it)).toList() } }
    fun any(app: App) = ids(app).isNotEmpty()

    /** Nach Änderungen. Kurz warten, damit viele auf einmal nur einmal zeichnen. */
    fun later(app: App) {
        waiting?.cancel()
        waiting = CoroutineScope(Dispatchers.Main).launch { delay(300); draw(app) }
    }

    fun draw(app: App) {
        val manager = AppWidgetManager.getInstance(app)
        val ids = ids(app)
        if (ids.isEmpty()) return
        ids.forEach { id -> runCatching { manager.updateAppWidget(id, sized(manager, id) { view(app, it) }) }.onFailure { android.util.Log.e("NFD", "Widget", it) } }
        // Zur nächsten vollen Stunde weiterrücken. Schläft das Handy, erst beim Aufwachen.
        val hour = 3_600_000L
        app.getSystemService(AlarmManager::class.java).set(
            AlarmManager.RTC, System.currentTimeMillis().let { it - it % hour + hour + 2000 },
            PendingIntent.getBroadcast(app, 1, Intent(app, WakeReceiver::class.java).setAction("hour"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
    }

    private fun sized(manager: AppWidgetManager, id: Int, make: (SizeF) -> RemoteViews): RemoteViews {
        val o = manager.getAppWidgetOptions(id)
        fun n(key: String) = o.getInt(key).toFloat()
        val tall = SizeF(n(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), n(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)).takeIf { it.width > 0 && it.height > 0 } ?: SizeF(340f, 210f)
        if (Build.VERSION.SDK_INT < 31) return make(tall)
        @Suppress("DEPRECATION") val sizes = o.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES).orEmpty().filter { it.width > 0 && it.height > 0 }.distinct().take(4)
        return if (sizes.isEmpty()) make(tall) else RemoteViews(sizes.associateWith(make))
    }

    private fun RemoteViews.sky(app: App, h: Hour, color: Boolean) {
        setImageViewResource(R.id.icon, if (color) skyColor(h.code, h.light) else skyIcon(h.code, h.light))
        // Durchsichtig heißt: Farben des Bildes lassen. Muss dastehen, sonst bleibt nach dem Umschalten das Grau.
        if (color) setInt(R.id.icon, "setColorFilter", 0)
        else if (Build.VERSION.SDK_INT >= 31) setColor(R.id.icon, "setColorFilter", R.color.widget_muted) else setInt(R.id.icon, "setColorFilter", app.getColor(R.color.widget_muted))
    }

    fun view(app: App, size: SizeF): RemoteViews {
        val store = app.store; val s = store.settings
        val place = store.data.places.firstOrNull(); val f = place?.let { store.forecasts[it.id] }
        val now = f?.let { store.now(it.zone) }; val h = now?.let { f.at(it) }
        val open = PendingIntent.getActivity(app, 0, Intent(app, AppActivity::class.java).setAction(AppActivity.OPEN).putExtra("place", place?.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        if (h == null) return RemoteViews(app.packageName, R.layout.widget_empty).apply {
            setTextViewText(R.id.name, if (place == null) "Open to add a place" else "No current forecast. Open to load it.")
            setOnClickPendingIntent(android.R.id.background, open)
        }
        val today = f.day(now.toLocalDate())
        val wide = size.width >= 230 && size.height >= 162
        val v = RemoteViews(app.packageName, if (wide) R.layout.widget_wide else R.layout.widget_small)
        v.setTextViewText(R.id.temp, degrees(h.temp, s.fahrenheit))
        v.sky(app, h, s.accents); v.setContentDescription(R.id.icon, skyText(h.code, h.light))
        val range = today?.let { "${degrees(it.high, s.fahrenheit)} / ${degrees(it.low, s.fahrenheit)}" }.orEmpty()
        val event = storm(f, now, s.gusts) ?: rain(f, now, 12)
        val old = store.age(f) > 3 * 3_600_000L
        val line = if (old) "From ${clock(app, store.now(f.zone).minusSeconds(store.age(f) / 1000).toLocalTime())}" else event?.let { title(it, now) { t -> clock(app, t) } } ?: "${skyText(h.code, h.light)}, $range"
        if (wide) {
            v.setTextViewText(R.id.place, place.title(store)); v.setTextViewText(R.id.line, line)
            v.removeAllViews(R.id.hours)
            val n = ((size.width - 24) / 58).toInt().coerceIn(3, 7)
            f.next(now, n + 1).drop(1).forEach { x ->
                val c = RemoteViews(app.packageName, R.layout.widget_hour)
                c.setTextViewText(R.id.time, hourName(app, x.at.toLocalTime())); c.sky(app, x, s.accents); c.setTextViewText(R.id.temp, degrees(x.temp, s.fahrenheit))
                c.setTextViewText(R.id.chance, x.chance?.takeIf { it >= 10 }?.let { "$it%" } ?: "")
                if (size.height < 185) c.setViewVisibility(R.id.chance, View.GONE)
                // Viel Platz wird genutzt
                if (size.height >= 210) {
                    c.setTextViewTextSize(R.id.time, TypedValue.COMPLEX_UNIT_SP, 14f); c.setTextViewTextSize(R.id.temp, TypedValue.COMPLEX_UNIT_SP, 18f); c.setTextViewTextSize(R.id.chance, TypedValue.COMPLEX_UNIT_SP, 13f)
                    if (Build.VERSION.SDK_INT >= 31) { c.setViewLayoutWidth(R.id.icon, 32f, TypedValue.COMPLEX_UNIT_DIP); c.setViewLayoutHeight(R.id.icon, 32f, TypedValue.COMPLEX_UNIT_DIP) }
                }
                v.addView(R.id.hours, c)
            }
        } else {
            val short = if (old) line else event?.let { brief(it, now) { t -> clock(app, t) } } ?: range
            v.setTextViewText(R.id.line, if (size.width >= 230) "${place.title(store)}. $line" else short)
            if (size.height < 78) v.setViewVisibility(R.id.line, View.GONE)
            if (size.width < 140) v.setTextViewTextSize(R.id.temp, TypedValue.COMPLEX_UNIT_SP, 28f)
        }
        v.setOnClickPendingIntent(android.R.id.background, open)
        return v
    }
}

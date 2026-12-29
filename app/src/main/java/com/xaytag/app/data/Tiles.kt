package com.xaytag.app.data

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.xaytag.app.App
import com.xaytag.app.AppActivity
import com.xaytag.app.R
import com.xaytag.app.core.degrees
import com.xaytag.app.ui.skyIcon

/** Eine Kachel in Androids Schnelleinstellungen. Sie öffnet nur die App an der richtigen Stelle, ist das Handy gesperrt, erst nach dem Entsperren. */
abstract class AppTile(private val action: String) : TileService() {
    override fun onStartListening() { qsTile?.apply { state = Tile.STATE_INACTIVE; dress(this); updateTile() } }
    open fun dress(t: Tile) {}
    @Suppress("DEPRECATION") @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() = unlockAndRun {
        val i = Intent(this, AppActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE)) else startActivityAndCollapse(i)
    }
}
/** Zeigt auch gleich das Wetter, aus der letzten Vorhersage. */
class WeatherTile : AppTile(AppActivity.OPEN) {
    override fun dress(t: Tile) {
        val store = (applicationContext as App).store
        val p = store.data.places.firstOrNull(); val f = p?.let { store.forecasts[it.id] }; val h = f?.at(store.now(f.zone))
        t.subtitle = if (h == null) "" else "${degrees(h.temp, store.settings.fahrenheit)}, ${p.title(store)}"
        t.icon = Icon.createWithResource(this, if (h == null) R.drawable.partly else skyIcon(h.code, h.light))
    }
}

/** Für die Einstellungen. Namen und Icons stehen genauso im Manifest. */
class TileInfo(val type: Class<out AppTile>, val name: String, val text: String, val icon: Int)
val TILES = listOf(TileInfo(WeatherTile::class.java, "Weather", "Shows the temperature and opens the app", R.drawable.partly))

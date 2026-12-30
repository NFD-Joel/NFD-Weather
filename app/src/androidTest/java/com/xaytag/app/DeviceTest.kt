package com.xaytag.app

import android.app.NotificationManager
import android.app.job.JobScheduler
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Point
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.xaytag.app.Sample.Wet
import com.xaytag.app.core.*
import com.xaytag.app.data.*
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import org.junit.runner.RunWith

/** Bedient die App wie ein Nutzer. Bilder landen auf dem Zweig "shots", bei Fehlern als FAIL-*.png. Alle Orte und Werte sind erfunden. */
@RunWith(AndroidJUnit4::class)
class DeviceTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val context: Context = inst.targetContext
    private val app = context.applicationContext as App
    private val store = app.store
    private val device = UiDevice.getInstance(inst)
    private val shots = File(context.filesDir, "shots").apply { mkdirs() }
    private val notes = context.getSystemService(NotificationManager::class.java)
    private val home = ZoneId.systemDefault()
    private val lisbon = Place("g1", "Lisbon", "Portugal", 38.72, -9.13); private val porto = Place("g2", "Porto", "Portugal", 41.15, -8.61); private val tokyo = Place("g3", "Tokyo", "Japan", 35.69, 139.69)

    @get:Rule val onFailure = object : TestWatcher() {
        override fun failed(e: Throwable?, d: Description) { device.takeScreenshot(File(shots, "FAIL-${d.methodName}.png")) }
    }

    private fun <T> main(work: suspend () -> T): T = runBlocking { withContext(Dispatchers.Main) { work() } }
    private fun time(h: Int, m: Int = 20, day: Long = 0) { val t = LocalDate.now().plusDays(day).atTime(h, m).atZone(home).toInstant().toEpochMilli(); store.clock = { t } }
    private suspend fun fill(p: Place, zone: ZoneId = home, wet: List<Wet> = Sample.STORMY, warm: Double = 0.0) = store.keep(p, Sample.json(store.now(zone).withSecond(0).withNano(0), wet, warm, zone.id))

    @Before fun setUp() {
        device.wakeUp(); device.executeShellCommand("wm dismiss-keyguard"); device.executeShellCommand("cmd uimode night no"); device.setOrientationNatural(); notes.cancelAll()
        device.executeShellCommand("settings put system time_12_24 24")
        time(15)
        main {
            store.change { Data() }; store.answered(); store.tell("x", Told())
            store.change { Data(Settings(wind = "km/h"), listOf(lisbon, porto, tokyo)) }
            fill(lisbon); fill(porto, wet = listOf(Wet(0, 20, 0.6, 61)), warm = -6.0); fill(tokyo, ZoneId.of("Asia/Tokyo"), emptyList(), -14.0)
        }
    }
    @After fun tidy() { store.clock = System::currentTimeMillis; device.executeShellCommand("cmd uimode night no"); device.executeShellCommand("cmd connectivity airplane-mode disable"); device.setOrientationNatural(); device.unfreezeRotation() }

    private fun launch(wait: String = "Settings") {
        context.startActivity(Intent(context, AppActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        obj(wait); device.waitForIdle()
    }
    private fun shot(name: String) { device.waitForIdle(1500); Thread.sleep(700); device.takeScreenshot(File(shots, "$name.png")) }
    private fun find(t: String): UiObject2? = inst.uiAutomation.clearCache().let { device.findObject(By.desc(t).pkg(context.packageName)) ?: device.findObject(By.text(t).pkg(context.packageName)) }
    private fun obj(t: String): UiObject2 { repeat(50) { find(t)?.let { return it }; Thread.sleep(200) }; device.takeScreenshot(File(shots, "FAIL-at-${t.filter { it.isLetterOrDigit() }}.png")); throw AssertionError("'$t' nicht gefunden") }
    private fun tap(vararg t: String) = t.forEach { x -> var ok = false; repeat(4) { if (!ok) try { obj(x).click(); device.waitForIdle(1500); ok = true } catch (_: StaleObjectException) {} } }
    private fun gone(t: String) { repeat(40) { if (find(t) == null) return; Thread.sleep(200) }; throw AssertionError("'$t' noch da") }
    private fun reach(t: String) { repeat(12) { if (find(t) != null) return; device.findObject(By.scrollable(true).pkg(context.packageName)).scroll(Direction.DOWN, 0.6f); device.waitForIdle() }; obj(t) }
    private fun field(): UiObject2 { repeat(40) { device.findObject(By.clazz("android.widget.EditText").pkg(context.packageName))?.let { return it }; Thread.sleep(200) }; throw AssertionError("Textfeld") }
    private fun titles() = notes.activeNotifications.map { it.notification.extras.getString("android.title") }

    @Test fun today() {
        launch(); obj("Updated 15:20"); obj("Thunderstorm around 18:00"); obj("Gusts up to 78 km/h, 9.2 mm of rain"); obj("17 mm, 18 to 21"); shot("01-today")
        assertNotNull(device.findObject(By.descStartsWith("Now 3")))
        device.executeShellCommand("cmd uimode night yes"); Thread.sleep(1500); obj("Thunderstorm around 18:00"); shot("02-today-dark"); device.executeShellCommand("cmd uimode night no"); Thread.sleep(1500)
        tap("Thunderstorm around 18:00"); obj("Hour by hour"); shot("03-today-hours"); device.pressBack()
        device.setOrientationLeft(); obj("Today"); shot("04-landscape"); device.setOrientationNatural(); Thread.sleep(1000)
        // Bei Sonne steht keine Warnung da
        main { store.keep(lisbon, Sample.json(store.now(home), emptyList(), 2.0, home.id)) }; gone("Thunderstorm around 18:00"); obj("None in the next 12 hours"); shot("05-dry")
    }

    @Test fun days() {
        launch(); tap("10 days"); obj("Today"); shot("10-days")
        val d = LocalDate.now().plusDays(1).format(java.time.format.DateTimeFormatter.ofPattern("EEEE, MMM d", java.util.Locale.ENGLISH))
        device.findObject(By.descStartsWith(d)).click(); obj(d); obj("Strongest at 16:00"); obj("90%, 12 to 19"); shot("11-day"); device.findObject(By.scrollable(true)).fling(Direction.DOWN); shot("12-day-end")
        device.pressBack(); obj("10 days"); device.executeShellCommand("cmd uimode night yes"); Thread.sleep(1500); obj("Today"); shot("13-days-dark"); device.executeShellCommand("cmd uimode night no"); Thread.sleep(1000)
        device.pressBack(); obj("Updated 15:20")
    }

    /** Erfundenes Radar: ein Regengebiet, das nach Osten zieht, und eine Lücke um Tokio. */
    private fun fakeRadar() {
        val end = store.clock() / 600_000 * 600; val g = 5
        app.radar.fetch = { u ->
            if (u == RADAR) """{"host":"https://tilecache.rainviewer.com","radar":{"past":[${(0..12).joinToString(",") { """{"time":${end - (12 - it) * 600},"path":"/v2/radar/t${end % 100000}x$it"}""" }}]}}""".toByteArray()
            else {
                val p = u.substringAfter("/v2/").split("/"); val cover = p[0] == "coverage"; val z = p[3].toInt(); val n = 1 shl z; val b = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888); val c = Canvas(b); val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
                fun x(lon: Double) = ((mapX(lon) * n - p[4].toInt()) * 512).toFloat()
                fun y(lat: Double) = ((mapY(lat) * n - p[5].toInt()) * 512).toFloat()
                val s = n * 512f / 360
                if (cover) { paint.color = Color.BLACK; c.drawRect(x(120.0), y(60.0), x(160.0), y(10.0), paint) }
                else { val i = p[1].substringAfter('x').toInt(); for ((r, col) in listOf(1.6f to 0xFF8FD0EA, 1.2f to 0xFF1B8FC4, 0.7f to 0xFF005F8F, 0.25f to 0xFFFFD21F)) { paint.color = col.toInt(); c.drawOval(x(-11.5 + i * 0.2) - r * s, y(38.9) - r * s * 0.6f, x(-11.5 + i * 0.2) + r * s, y(38.9) + r * s * 0.6f, paint) } }
                java.io.ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            }
        }
        main { app.radar.refresh(true) }
    }

    @Test fun radar() {
        fakeRadar(); val list = app.radar.frames!!.list; assertEquals(13, list.size)
        launch(); tap("Radar"); obj("Now"); obj("Lisbon, 15:20"); Thread.sleep(2500); shot("80-radar"); assertEquals(true, main { app.radar.covers(lisbon) })
        tap("Play"); obj("Pause"); repeat(100) { if (find("Now") != null) Thread.sleep(100) }; shot("81-playing"); tap("Pause"); obj("Play")
        val s = obj("Time").visibleBounds; device.click(s.left + s.width() / 2, s.centerY()); obj("14:20"); obj("Lisbon, 14:20"); shot("82-past")
        // Schieben, zoomen und zurück
        val m = obj("Rain map"); m.pinchClose(0.6f); Thread.sleep(1500); shot("83-far"); m.pinchOpen(0.7f); m.swipe(Direction.LEFT, 0.5f); Thread.sleep(1000); shot("84-moved"); tap("Back to Lisbon")
        device.swipe(s.centerX(), s.centerY(), s.right - 12, s.centerY(), 30); obj("Now"); device.executeShellCommand("cmd uimode night yes"); Thread.sleep(2500); obj("Now"); shot("85-dark"); device.executeShellCommand("cmd uimode night no"); Thread.sleep(1500)
        // Wo kein Radar steht, sagt sie es
        tap("Places", "Tokyo", "Radar"); obj("No radar here"); shot("86-gap")
        device.setOrientationLeft(); Thread.sleep(1500); obj("Radar"); shot("87-landscape"); device.setOrientationNatural()
    }

    /** Lädt wirklich vom Radardienst. */
    @Test fun realRadar() {
        store.clock = System::currentTimeMillis; app.radar.fetch = { Net.load(it, 3_000_000) }
        main { app.radar.refresh(true) }; assertNull(app.radar.trouble); val f = app.radar.frames!!; assertTrue("${f.list.size}", f.list.size >= 6); assertTrue(System.currentTimeMillis() - f.list.last().time < 40 * 60_000)
        launch(); tap("Radar"); obj("Rain map").pinchClose(0.7f); repeat(60) { if (app.radar.arrived < 4) Thread.sleep(250) }; Thread.sleep(3000); shot("88-real"); assertNull(app.radar.trouble)
        val atSea = Place("g9", "Atlantic", "", 30.0, -45.0); var a: Boolean? = null; var b: Boolean? = null
        repeat(60) { if (a == null || b == null) { main { a = app.radar.covers(lisbon); b = app.radar.covers(atSea) }; Thread.sleep(250) } }; assertEquals(true, a); assertEquals(false, b)
        android.util.Log.e("NFD", "Radar ${f.list.size} Bilder, letztes vor ${(System.currentTimeMillis() - f.list.last().time) / 60_000} min")
        // Ohne Internet bleibt das letzte Bild, ganz ohne Bilder steht da, warum
        app.radar.fetch = { throw java.io.IOException("offline") }; main { app.radar.refresh(true) }; assertNotNull(app.radar.frames); assertEquals("No internet connection", app.radar.trouble)
        store.clock = { System.currentTimeMillis() + 2 * 3_600_000 }; main { app.radar.refresh(true) }; obj("Try again"); shot("89-offline")
    }

    @Test fun places() {
        launch(); tap("Places"); obj("Start place"); obj("Tokyo"); shot("20-places")
        tap("Porto"); obj("0.6 mm, 20 to 21"); obj("Porto"); shot("21-porto")
        tap("Places"); val a = obj("Lisbon").visibleCenter; val b = obj("Porto").visibleCenter
        // Halten und ziehen wählt beide
        device.swipe(arrayOf(a, a, Point(a.x, (a.y + b.y) / 2), b, b), 60); obj("2 selected"); shot("22-selected")
        tap("Remove"); gone("Porto"); assertEquals(listOf("g3"), store.data.places.map { it.id }); tap("Undo"); obj("Porto"); assertEquals(3, store.data.places.size)
        obj("Tokyo").longClick(); tap("To top"); obj("Now your start place"); assertEquals(listOf("g3", "g1", "g2"), store.data.places.map { it.id })
    }

    /** Sucht und lädt wirklich aus dem Internet. */
    @Test fun realWeather() {
        store.clock = System::currentTimeMillis
        main { store.change { Data(Settings(wind = "km/h")) } }
        launch("Search for a place"); shot("30-welcome"); tap("Search for a place"); field().text = "Reykjav"; obj("Reykjavik"); shot("31-search")
        field().text = "xqzwv"; obj("Nothing found. Try a larger place nearby."); field().text = "Reykjavik"; Thread.sleep(2500); device.wait(Until.findObject(By.text("Reykjavik").clazz("android.widget.TextView")), 10_000).click()
        obj("10 days"); device.wait(Until.hasObject(By.descStartsWith("Now ")), 20_000); shot("32-real")
        val p = store.data.places.single(); val f = store.forecasts[p.id]!!
        assertEquals("Atlantic/Reykjavik", f.zone.id); assertEquals(10, f.days.size); assertTrue("${f.hours.size}", f.hours.size >= 230); assertNotNull(f.now); assertTrue(f.now!!.temp in -40.0..30.0); assertTrue(f.hours.count { it.chance != null } > 150)
        android.util.Log.e("NFD", "Jetzt ${f.now}, Tage ${f.days.take(2)}")
        tap("Update"); obj("Up to date")
        device.executeShellCommand("cmd connectivity airplane-mode enable"); Thread.sleep(2500)
        tap("Update"); assertNotNull(device.wait(Until.findObject(By.textStartsWith("No internet connection. Showing the forecast from")), 40_000)); shot("33-offline"); assertEquals(f.zone, store.forecasts[p.id]!!.zone)
    }

    @Test fun warnings() {
        device.executeShellCommand("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        launch(); tap("Settings"); reach("Thunderstorms and gusts"); tap("Thunderstorms and gusts"); reach("Rain soon"); tap("Rain soon"); shot("40-settings"); assertTrue(store.settings.storms && store.settings.rains)
        main { store.settings }; repeat(20) { if (titles().isEmpty()) Thread.sleep(200) }
        assertEquals(listOf("Thunderstorm around 18:00"), titles()); device.pressHome(); device.openNotification(); Thread.sleep(1500); device.takeScreenshot(File(shots, "41-storm.png"))
        device.wait(Until.findObject(By.text("Thunderstorm around 18:00")), 8000).click(); obj("Updated 15:20"); notes.cancelAll()
        // Dasselbe Gewitter meldet sich nicht noch einmal
        time(16); main { fill(lisbon); Background.check(app) }; assertEquals(emptyList<String>(), titles())
        // Regen: erst 45 Minuten vorher
        time(9); main { store.tell("x", Told()); store.keep(lisbon, Sample.json(store.now(home), listOf(Wet(0, 11, 2.0), Wet(0, 12, 6.0)), 0.0, home.id)) }; assertEquals(emptyList<String>(), titles())
        assertTrue(device.executeShellCommand("dumpsys alarm").contains("${context.packageName}/com.xaytag.app.data.WakeReceiver"))
        time(10, 16); main { Background.check(app) }; repeat(20) { if (titles().isEmpty()) Thread.sleep(200) }; assertEquals(listOf("Rain around 11:00"), titles()); assertEquals("Lisbon. Until about 13:00, 8.0 mm in total", notes.activeNotifications.single().notification.extras.getString("android.text"))
        notes.cancelAll(); main { Background.check(app) }; assertEquals(emptyList<String>(), titles())
        // Die stündliche Abfrage läuft nur, wenn sie gebraucht wird
        val jobs = context.getSystemService(JobScheduler::class.java); assertNotNull(jobs.getPendingJob(1)); main { store.set { it.copy(storms = false, rains = false) } }; assertNull(jobs.getPendingJob(1))
    }

    @Test fun backgroundJob() {
        store.clock = System::currentTimeMillis
        main { store.set { it.copy(storms = true) } }; val before = store.forecasts[lisbon.id]!!
        main { store.keep(lisbon, Sample.json(store.now(home).withSecond(0).withNano(0), zone = home.id), System.currentTimeMillis() - 3 * 3_600_000) }
        device.executeShellCommand("cmd jobscheduler run -f ${context.packageName} 1")
        repeat(100) { if (store.forecasts[lisbon.id]!!.zone.id != "Europe/Lisbon") Thread.sleep(200) }
        assertEquals("Europe/Lisbon", store.forecasts[lisbon.id]!!.zone.id); assertNotSame(before, store.forecasts[lisbon.id])
    }

    @Test fun plainIcons() {
        launch(); tap("Settings", "Color accents"); assertFalse(store.settings.accents); device.pressBack(); obj("Updated 15:20"); shot("53-plain")
    }

    /** Alle Wettersymbole nebeneinander. */
    @Test fun allIcons() {
        val codes = listOf(0, 1, 3, 45, 51, 63, 73, 95); val t = store.now(home).withMinute(0)
        val json = Sample.json(store.now(home), codes.mapIndexed { i, c -> Wet(0, 15 + i, 1.0, c) })
        main { store.keep(lisbon, json, store.clock()) }; assertEquals(15, t.hour); launch(); shot("54-icons"); device.findObject(By.scrollable(true).pkg(context.packageName)); device.swipe(900, 1150, 200, 1150, 40); shot("55-icons-more")
    }

    @Test fun settings() {
        launch(); tap("Settings"); shot("50-settings"); tap("Temperature", "Fahrenheit"); assertTrue(store.settings.fahrenheit); tap("Wind", "m/s"); obj("m/s"); device.pressBack(); obj("Gusts up to 22 m/s, 9.2 mm of rain"); shot("51-fahrenheit")
        tap("Settings"); reach("Choose backup folder"); shot("52-settings-end")
        main { store.set { it.copy(fahrenheit = false, wind = "km/h", start = "days") } }; launch(); obj("Tap a day to see it hour by hour. After a week the forecast is only a rough guide.")
    }

    @Test fun myLocation() {
        device.executeShellCommand("pm grant ${context.packageName} android.permission.ACCESS_COARSE_LOCATION"); device.executeShellCommand("appops set ${context.packageName} android:mock_location allow"); device.executeShellCommand("cmd location set-location-enabled true")
        val m = context.getSystemService(LocationManager::class.java)
        runCatching { m.removeTestProvider("gps") }
        m.addTestProvider("gps", false, false, false, false, false, false, false, ProviderProperties.POWER_USAGE_LOW, ProviderProperties.ACCURACY_FINE); m.setTestProviderEnabled("gps", true)
        var on = true
        val feed = Thread { while (on) { runCatching { m.setTestProviderLocation("gps", Location("gps").apply { latitude = 38.80; longitude = -9.20; accuracy = 5f; time = System.currentTimeMillis(); elapsedRealtimeNanos = android.os.SystemClock.elapsedRealtimeNanos() }) }; Thread.sleep(700) } }.apply { start() }
        try {
            launch(); tap("Places", "Add place"); obj("Use my location"); shot("60-add"); tap("Use my location")
            repeat(150) { if (store.data.places.none { it.here }) Thread.sleep(300) }
            val p = store.data.places.single { it.here }; assertEquals(38.8, p.lat, 0.06); assertEquals("Near Lisbon", p.title(store)); obj("Near Lisbon"); shot("61-here")
            tap("Settings"); reach("Use my location"); tap("Use my location"); assertTrue(store.data.places.none { it.here })
        } finally { on = false; feed.join(); runCatching { m.removeTestProvider("gps") } }
    }

    @Test fun asksOnce() {
        context.getSharedPreferences("state", 0).edit().putBoolean("asked", false).commit()
        val fresh = main { Store(app) }; assertFalse(fresh.asked); main { fresh.flush() }; main { store.answered() }; assertTrue(store.asked)
    }

    @Test fun keepsEverything() {
        main { store.flush() }
        val again = main { Store(app).also { it.ready.join() } }
        assertEquals(store.data, again.data); assertEquals(store.forecasts, again.forecasts); assertEquals(3, again.forecasts.size)
    }

    @Test fun widget() {
        val density = context.resources.displayMetrics.density
        for (mode in listOf("light", "dark")) {
            val c = context.createConfigurationContext(Configuration(context.resources.configuration).apply { uiMode = if (mode == "dark") Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO })
            for ((w, h) in listOf(374 to 225, 374 to 170, 374 to 100, 180 to 225, 180 to 100, 120 to 60)) {
                val bmp = main {
                    val v = Widgets.view(app, SizeF(w.toFloat(), h.toFloat())).apply(c, FrameLayout(c))
                    val pw = (w * density).toInt(); val ph = (h * density).toInt()
                    v.measure(View.MeasureSpec.makeMeasureSpec(pw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.EXACTLY)); v.layout(0, 0, pw, ph)
                    Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888).also { b -> Canvas(b).apply { drawColor(Color.rgb(120, 135, 150)); v.draw(this) } }
                }
                File(shots, "70-widget-$mode-${w}x$h.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }
}

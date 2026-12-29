package com.xaytag.app.data

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import com.xaytag.app.App
import com.xaytag.app.AppActivity
import com.xaytag.app.R
import com.xaytag.app.core.*
import com.xaytag.app.ui.clock
import java.time.LocalTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Holt etwa stündlich die Vorhersage, aber nur, wenn Warnungen an sind oder ein Widget liegt. Android bündelt das, um Akku zu sparen. */
class WeatherJob : JobService() {
    private var work: Job? = null
    override fun onStartJob(p: JobParameters): Boolean {
        val app = applicationContext as App
        work = CoroutineScope(Dispatchers.Main).launch { app.store.update(); app.store.flush(); Background.check(app); Widgets.draw(app); jobFinished(p, false) }
        return true
    }
    override fun onStopJob(p: JobParameters): Boolean { work?.cancel(); return true }
}

/** Kommt der Regen näher, wird aus der gespeicherten Vorhersage gewarnt. Dafür braucht es kein Internet. */
class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as App; val done = goAsync()
        CoroutineScope(Dispatchers.Main).launch {
            try { app.store.ready.join(); Background.check(app); Widgets.draw(app); Background.schedule(app) } finally { done.finish() }
        }
    }
}

object Background {
    private const val JOB = 1
    private const val STORM = 1
    private const val RAIN = 2

    fun schedule(app: App) {
        val jobs = app.getSystemService(JobScheduler::class.java)
        val want = app.store.data.places.isNotEmpty() && (app.store.settings.warns || Widgets.any(app))
        if (!want) return jobs.cancel(JOB)
        if (jobs.getPendingJob(JOB) != null) return
        jobs.schedule(JobInfo.Builder(JOB, ComponentName(app, WeatherJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(60 * 60_000L, 20 * 60_000L).setPersisted(true).build())
    }

    fun channels(c: Context) = c.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(
        NotificationChannel("storm", "Thunderstorms and gusts", NotificationManager.IMPORTANCE_HIGH), NotificationChannel("rain", "Rain soon", NotificationManager.IMPORTANCE_DEFAULT),
    ))
    /** Dürfen Meldungen erscheinen? */
    fun mute(c: Context): Boolean = c.getSystemService(NotificationManager::class.java).run { !areNotificationsEnabled() }

    fun check(app: App) {
        val store = app.store; val s = store.settings
        val alarm = PendingIntent.getBroadcast(app, 0, Intent(app, WakeReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val alarms = app.getSystemService(AlarmManager::class.java)
        val place = store.data.place(s.warnFor); val f = place?.let { store.forecasts[it.id] }
        if (place == null || f == null || !s.warns) return alarms.cancel(alarm)
        val now = store.now(f.zone)
        val p = plan(f, now, s, store.told(place.id), quiet(s, store.now(java.time.ZoneId.systemDefault()).toLocalTime()))
        store.tell(place.id, p.told)
        p.now.forEach { e ->
            val rain = e.kind == Kind.RAIN
            val time = { t: LocalTime -> clock(app, t) }
            val open = PendingIntent.getActivity(app, 0, Intent(app, AppActivity::class.java).setAction(AppActivity.OPEN).putExtra("place", place.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val body = "${place.title(store)}. ${text(e, now, s.wind, time)}"
            val n = Notification.Builder(app, if (rain) "rain" else "storm").setSmallIcon(if (rain) R.drawable.rain else if (e.kind == Kind.STORM) R.drawable.storm else R.drawable.wind).setColor(app.getColor(R.color.icon_blue))
                .setContentTitle(title(e, now, time)).setContentText(body).setStyle(Notification.BigTextStyle().bigText(body)).setContentIntent(open).setAutoCancel(true).setCategory(Notification.CATEGORY_REMINDER)
                // Ist es vorbei, verschwindet die Meldung von selbst.
                .setTimeoutAfter(maxOf(60_000L, e.to.atZone(f.zone).toInstant().toEpochMilli() - store.clock())).build()
            runCatching { app.getSystemService(NotificationManager::class.java).notify(if (rain) RAIN else STORM, n) }.onFailure { Log.w("NFD", "Meldung", it) }
        }
        val again = p.again
        if (again == null) alarms.cancel(alarm) else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, again.atZone(f.zone).toInstant().toEpochMilli() + 1000, alarm)
    }
}

/** Name eines Ortes. Beim eigenen Standort steht dabei, wo das ungefähr ist. */
fun Place.title(store: Store) = if (here) whereabouts(this, store.data.places) else name

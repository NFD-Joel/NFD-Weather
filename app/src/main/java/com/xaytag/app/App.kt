package com.xaytag.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.xaytag.app.data.Background
import com.xaytag.app.data.Radar
import com.xaytag.app.data.Store
import com.xaytag.app.data.Widgets

class App : Application(), Application.ActivityLifecycleCallbacks {
    lateinit var store: Store private set
    val radar by lazy { Radar(this) { store.clock() } }
    private var visible = 0

    override fun onCreate() {
        super.onCreate()
        Background.channels(this)
        store = Store(this)
        store.changed = { Widgets.later(this); Background.schedule(this); Background.check(this) }
        registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) { visible++ }
    override fun onActivityStopped(activity: Activity) {
        visible--
        if (visible <= 0 && !activity.isChangingConfigurations) store.backup()
    }

    override fun onActivityCreated(activity: Activity, state: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, out: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}

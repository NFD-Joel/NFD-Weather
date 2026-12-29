package com.xaytag.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.xaytag.app.ui.Root
import com.xaytag.app.ui.WeatherModel

/** Im Manifest starten die Icons über activity-alias. Der erste heißt .MainActivity und darf nie umbenannt werden. */
class AppActivity : ComponentActivity() {
    private val model: WeatherModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Sonst legt Android einen weißen Streifen hinter die drei Knöpfe.
        window.isNavigationBarContrastEnforced = false
        if (savedInstanceState == null) follow(intent)
        setContent { AppTheme { Root(model) } }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); follow(intent) }

    /** Von Widget, Meldung oder Kachel. */
    private fun follow(i: Intent) {
        if (i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0 && i.action == OPEN) model.jump(i.getStringExtra("place"))
    }

    override fun onStart() { super.onStart(); model.wake() }

    companion object { const val OPEN = "com.xaytag.app.OPEN" }
}

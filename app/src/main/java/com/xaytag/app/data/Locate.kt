package com.xaytag.app.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import kotlin.coroutines.resume
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Der ungefähre Standort, nur wenn man die App benutzt. Ohne Google, direkt von Android. */
object Locate {
    const val PERMISSION = Manifest.permission.ACCESS_COARSE_LOCATION
    fun allowed(c: Context) = c.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
    fun on(c: Context) = c.getSystemService(LocationManager::class.java).isLocationEnabled

    @SuppressLint("MissingPermission")
    suspend fun find(c: Context): Location? {
        val m = c.getSystemService(LocationManager::class.java)
        val from = m.getProviders(true).filter { it != LocationManager.PASSIVE_PROVIDER }
        val last = from.mapNotNull { p -> runCatching { m.getLastKnownLocation(p) }.getOrNull() }.maxByOrNull { it.time }
        if (last != null && System.currentTimeMillis() - last.time < 10 * 60_000) return last
        val fresh = withTimeoutOrNull(40_000) {
            coroutineScope {
                // Wer zuerst antwortet. Ein "nichts" zählt erst, wenn alle so weit sind.
                val open = from.map { p -> async { one(c, m, p) } }.toMutableList()
                var got: Location? = null
                while (open.isNotEmpty() && got == null) { val (d, l) = select { open.forEach { d -> d.onAwait { d to it } } }; open -= d; got = l }
                open.forEach { it.cancel() }
                got
            }
        }
        return fresh ?: last?.takeIf { System.currentTimeMillis() - it.time < 24 * 3_600_000 }
    }

    @SuppressLint("MissingPermission")
    private suspend fun one(c: Context, m: LocationManager, provider: String): Location? = suspendCancellableCoroutine { k ->
        val stop = CancellationSignal()
        k.invokeOnCancellation { stop.cancel() }
        try { m.getCurrentLocation(provider, stop, c.mainExecutor) { if (k.isActive) k.resume(it) } } catch (_: Exception) { if (k.isActive) k.resume(null) }
    }
}

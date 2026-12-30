package com.xaytag.app.ui

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import com.xaytag.app.R
import com.xaytag.app.core.Sky
import com.xaytag.app.core.sky
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val H24 = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)
private val H12 = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
private val HOUR12 = DateTimeFormatter.ofPattern("h a", Locale.ENGLISH)
private val SHORT = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH)
private val LONG = DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.ENGLISH)
private val NEAR = DateTimeFormatter.ofPattern("EEEE", Locale.ENGLISH)
private val FAR = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH)

/** Wie im Handy eingestellt, 24 oder 12 Stunden. */
fun clock(c: Context, t: LocalTime): String = t.format(if (DateFormat.is24HourFormat(c)) H24 else H12)

fun dayName(d: LocalDate, today: LocalDate): String = when (ChronoUnit.DAYS.between(today, d)) {
    0L -> "Today"; 1L -> "Tomorrow"; in 2L..6L -> d.format(NEAR); else -> d.format(FAR)
}

/** Volle Stunde, so kurz es geht: "16" oder "4 PM". */
fun hourName(c: Context, t: LocalTime): String = if (DateFormat.is24HourFormat(c)) t.hour.toString() else t.format(HOUR12)
fun shortDay(d: LocalDate, today: LocalDate): String = if (d == today) "Today" else d.format(SHORT)
fun longDay(d: LocalDate): String = d.format(LONG)

fun skyIcon(code: Int, light: Boolean): Int = when (sky(code)) {
    Sky.CLEAR -> if (light) R.drawable.clear else R.drawable.night
    Sky.PARTLY -> if (light) R.drawable.partly else R.drawable.partly_night
    Sky.CLOUDY -> R.drawable.cloud; Sky.FOG -> R.drawable.fog; Sky.DRIZZLE -> R.drawable.drizzle; Sky.RAIN -> R.drawable.rain; Sky.SNOW -> R.drawable.snow; Sky.STORM -> R.drawable.storm
}
/** Dieselben in Farbe: Sonne gelb, Regen blau. */
fun skyColor(code: Int, light: Boolean): Int = when (sky(code)) {
    Sky.CLEAR -> if (light) R.drawable.clear_color else R.drawable.night_color
    Sky.PARTLY -> if (light) R.drawable.partly_color else R.drawable.partly_night_color
    Sky.CLOUDY -> R.drawable.cloud_color; Sky.FOG -> R.drawable.fog_color; Sky.DRIZZLE -> R.drawable.drizzle_color; Sky.RAIN -> R.drawable.rain_color; Sky.SNOW -> R.drawable.snow_color; Sky.STORM -> R.drawable.storm_color
}

/** Wettersymbol, in Farbe oder schlicht. */
@Composable
fun SkyIcon(code: Int, light: Boolean, color: Boolean, modifier: Modifier, name: String? = null) =
    if (color) Icon(painterResource(skyColor(code, light)), name, modifier, tint = Color.Unspecified) else Icon(painterResource(skyIcon(code, light)), name, modifier, tint = MaterialTheme.colorScheme.onSurfaceVariant)

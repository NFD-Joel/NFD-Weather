package com.xaytag.app.data

import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

object Net {
    class Refused(val code: Int) : IOException("HTTP $code")

    fun load(address: String, max: Int): ByteArray {
        val c = URL(address).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000; c.readTimeout = 15_000
            // Nichts über Handy oder App verraten
            c.setRequestProperty("User-Agent", "NFD"); c.setRequestProperty("Accept-Language", "en")
            if (c.responseCode != 200) throw Refused(c.responseCode)
            return c.inputStream.use { it.readNBytes(max) }
        } finally { c.disconnect() }
    }

    fun why(e: Throwable, who: String): String = when {
        e is Refused && e.code == 429 -> "The $who service is busy. Try again later."
        e is Refused -> "The $who service has a problem (${e.code}). Try again later."
        e is SocketTimeoutException -> "The $who service did not answer"
        e is IOException -> "No internet connection"
        else -> "The $who service sent something unreadable"
    }
}

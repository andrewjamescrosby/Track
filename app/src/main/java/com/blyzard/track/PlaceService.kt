package com.blyzard.track

import android.content.Context
import android.os.SystemClock
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.roundToLong

/**
 * Looks up what is at a stop, over the network, remembering each answer so a place is
 * asked about once. Call from a background thread only.
 */
class PlaceService(ctx: Context) {
    private val db = TrackDb.get(ctx)
    private var lastRequestAt = 0L

    /** The places at (lat, lon), likeliest first; empty if nothing is there; null if the lookup failed. */
    fun lookup(lat: Double, lon: Double): List<Place>? {
        val key = cacheKey(lat, lon)
        db.cachedPlaces(key)?.let { return Places.fromJson(it) }
        val found = try {
            val near = Places.parseOverpass(overpass(Places.overpassQuery(lat, lon)), lat, lon)
            near.ifEmpty { listOfNotNull(Places.parseNominatim(request(NOMINATIM + Places.nominatimPath(lat, lon), null), lat, lon)) }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            return null
        } catch (e: Exception) {
            return null
        }
        db.cachePlaces(key, Places.toJson(found))
        return found
    }

    /** The main Overpass server is often busy, so a second one is tried before giving up. */
    private fun overpass(query: String): String {
        val form = "data=" + URLEncoder.encode(query, "UTF-8")
        var failure: Exception? = null
        for (server in OVERPASS) {
            try {
                return request(server, form)
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                failure = e
            }
        }
        throw failure ?: IOException("No Overpass server")
    }

    private fun request(url: String, form: String?): String {
        // Both services ask for no more than one request a second.
        val wait = lastRequestAt + 1100 - SystemClock.elapsedRealtime()
        if (wait > 0) Thread.sleep(wait)
        lastRequestAt = SystemClock.elapsedRealtime()

        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 25_000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (form != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                conn.outputStream.use { it.write(form.toByteArray()) }
            }
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private val OVERPASS = listOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter",
        )
        private const val NOMINATIM = "https://nominatim.openstreetmap.org"
        private const val USER_AGENT = "Track Android app (com.blyzard.track)"

        /** About 50 m squares, so stops at the same place share one answer. */
        fun cacheKey(lat: Double, lon: Double): String =
            "${(lat * 2000).roundToLong()},${(lon * 2000).roundToLong()}"
    }
}

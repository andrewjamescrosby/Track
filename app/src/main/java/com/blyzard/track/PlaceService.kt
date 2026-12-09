package com.blyzard.track

import android.content.Context
import android.os.SystemClock
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.net.UnknownHostException
import kotlin.math.roundToLong

/** What a lookup found: the places, likeliest first, or why it couldn't find out. */
class LookupResult(val places: List<Place>?, val problem: String?)

/**
 * Looks up what is at a stop, over the network, remembering each answer so a place is
 * asked about once. Call from a background thread only.
 */
class PlaceService(ctx: Context) {
    private val db = TrackDb.get(ctx)
    private var lastRequestAt = 0L

    private class HttpStatus(val code: Int, host: String) : IOException("HTTP $code from $host")

    fun lookup(lat: Double, lon: Double): LookupResult {
        val key = cacheKey(lat, lon)
        db.cachedPlaces(key)?.let { return LookupResult(Places.fromJson(it), null) }
        val problems = ArrayList<String>()
        try {
            // Named places first.
            var near: List<Place>? = null
            for (server in OVERPASS) {
                try {
                    near = Places.parseOverpass(request(server, form(Places.overpassQuery(lat, lon))), lat, lon)
                    break
                } catch (e: InterruptedException) {
                    throw e
                } catch (e: Exception) {
                    problems.add(describe(e, server))
                }
            }
            if (near == null) {
                // The place search is down: Photon searches the same map data.
                try {
                    near = Places.parsePhoton(request(PHOTON + Places.photonPath(lat, lon), null), lat, lon)
                } catch (e: InterruptedException) {
                    throw e
                } catch (e: Exception) {
                    problems.add(describe(e, PHOTON))
                }
            }
            if (!near.isNullOrEmpty()) {
                db.cachePlaces(key, Places.toJson(near))
                return LookupResult(near, null)
            }
            // Nothing named there, or the place search failed: an address is still worth having.
            val address = try {
                Places.parseNominatim(request(NOMINATIM + Places.nominatimPath(lat, lon), null), lat, lon)
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                problems.add(describe(e, NOMINATIM))
                return LookupResult(null, problems.joinToString("; "))
            }
            val found = listOfNotNull(address)
            // Only keep the answer if the place search worked too; otherwise ask again next time.
            if (near != null) db.cachePlaces(key, Places.toJson(found))
            return LookupResult(found, null)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            return LookupResult(null, "stopped")
        }
    }

    /** Asks each server about one place and says how each answered. For the live check in the tests. */
    internal fun checkServers(lat: Double, lon: Double): List<String> {
        val out = ArrayList<String>()
        for (server in OVERPASS) {
            out.add(
                try {
                    "OK $server: ${Places.parseOverpass(request(server, form(Places.overpassQuery(lat, lon))), lat, lon).map { it.name }}"
                } catch (e: Exception) {
                    "FAILED ${describe(e, server)}"
                }
            )
        }
        out.add(
            try {
                "OK $PHOTON: ${Places.parsePhoton(request(PHOTON + Places.photonPath(lat, lon), null), lat, lon).map { it.name }}"
            } catch (e: Exception) {
                "FAILED ${describe(e, PHOTON)}"
            }
        )
        out.add(
            try {
                "OK $NOMINATIM: ${Places.parseNominatim(request(NOMINATIM + Places.nominatimPath(lat, lon), null), lat, lon)?.name}"
            } catch (e: Exception) {
                "FAILED ${describe(e, NOMINATIM)}"
            }
        )
        return out
    }

    private fun form(query: String) = "data=" + URLEncoder.encode(query, "UTF-8")

    /** One request, tried again once after a pause if the server says it is busy. */
    private fun request(url: String, form: String?): String {
        try {
            return requestOnce(url, form)
        } catch (e: HttpStatus) {
            if (e.code != 429 && e.code < 500) throw e
            Thread.sleep(BUSY_RETRY_MS)
            return requestOnce(url, form)
        }
    }

    private fun requestOnce(url: String, form: String?): String {
        // Both services ask for no more than one request a second.
        val wait = lastRequestAt + 1100 - SystemClock.elapsedRealtime()
        if (wait > 0) Thread.sleep(wait)
        lastRequestAt = SystemClock.elapsedRealtime()

        val conn = URL(url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 30_000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.setRequestProperty("Accept", "application/json")
            if (form != null) {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                conn.outputStream.use { it.write(form.toByteArray()) }
            }
            val code = conn.responseCode
            if (code !in 200..299) throw HttpStatus(code, URL(url).host)
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private val OVERPASS = listOf(
            "https://overpass-api.de/api/interpreter",
        )
        private const val PHOTON = "https://photon.komoot.io"
        private const val NOMINATIM = "https://nominatim.openstreetmap.org"
        private const val USER_AGENT = "Track Android app (com.blyzard.track)"
        private const val BUSY_RETRY_MS = 3_000L

        /** About 50 m squares, so stops at the same place share one answer. */
        fun cacheKey(lat: Double, lon: Double): String =
            "${(lat * 2000).roundToLong()},${(lon * 2000).roundToLong()}"

        /** A failure in words someone can pass on: which server, and what went wrong. */
        fun describe(e: Exception, server: String): String {
            val host = try { URL(server).host } catch (x: Exception) { server }
            return when (e) {
                is HttpStatus -> e.message ?: "HTTP error from $host"
                is SocketTimeoutException -> "$host didn't answer in time"
                is UnknownHostException -> "couldn't reach $host (no connection?)"
                else -> "$host: ${e.javaClass.simpleName}${e.message?.let { " ($it)" } ?: ""}"
            }
        }
    }
}

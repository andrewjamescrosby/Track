package com.blyzard.track

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Format {
    fun duration(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return String.format(Locale.ROOT, "%02d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
    }

    /** Miles rather than kilometres. Set from [Settings] when the app starts and when it changes. */
    @Volatile
    var miles = false

    fun distance(metres: Double): String {
        if (miles) {
            val mi = metres / 1609.344
            return if (mi < 0.1) String.format(Locale.ROOT, "%.0f yd", metres / 0.9144)
            else String.format(Locale.ROOT, "%.2f mi", mi)
        }
        return if (metres < 1000) String.format(Locale.ROOT, "%.0f m", metres)
        else String.format(Locale.ROOT, "%.2f km", metres / 1000)
    }

    /** km/h or mph, following the same setting as distances. One decimal place below 10. */
    fun speed(metresPerSecond: Double): String {
        val v = if (miles) metresPerSecond * 3600 / 1609.344 else metresPerSecond * 3.6
        val unit = if (miles) "mph" else "km/h"
        return if (v < 9.95) String.format(Locale.ROOT, "%.1f %s", v, unit)
        else String.format(Locale.ROOT, "%.0f %s", v, unit)
    }

    private val COMPASS = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    /** "NE 45°": the nearest of eight compass points, then the bearing in degrees. */
    fun direction(degrees: Double): String {
        val d = ((Math.round(degrees) % 360 + 360) % 360).toInt()
        return "${COMPASS[((d + 22) / 45) % 8]} $d°"
    }

    /** "24 km/h · NE 45°", leaving out what isn't known, and the direction when standing still. Null if neither. */
    fun motion(metresPerSecond: Double?, degrees: Double?): String? {
        val parts = ArrayList<String>()
        if (metresPerSecond != null) parts.add(speed(metresPerSecond))
        if (degrees != null && (metresPerSecond == null || metresPerSecond >= 0.5)) parts.add(direction(degrees))
        return if (parts.isEmpty()) null else parts.joinToString(" · ")
    }

    fun points(n: Int): String = if (n == 1) "1 point" else "$n points"

    fun interval(seconds: Int): String = when {
        seconds == 1 -> "1 second"
        seconds < 60 -> "$seconds seconds"
        seconds == 60 -> "1 minute"
        seconds % 60 == 0 -> "${seconds / 60} minutes"
        else -> "$seconds seconds"
    }

    /** "38 min", or "1 h 05 min". */
    fun minutes(ms: Long): String {
        val m = ((ms + 30_000) / 60_000).coerceAtLeast(0)
        return if (m < 60) "$m min" else String.format(Locale.ROOT, "%d h %02d min", m / 60, m % 60)
    }

    fun clock(ms: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

    fun dateTime(ms: Long): String =
        SimpleDateFormat("d MMM yyyy HH:mm", Locale.getDefault()).format(Date(ms))

    fun summary(points: Int, distanceM: Double, durationMs: Long): String =
        "${duration(durationMs)} · ${distance(distanceM)} · ${points(points)}"
}

package com.blyzard.track

/** Where the playback marker is: position, the clock time it was recorded, and distance so far. */
data class PlayPosition(
    val lat: Double,
    val lon: Double,
    val clock: Long,
    val distanceM: Double,
    /** The last recorded point passed. */
    val index: Int,
    /** Metres per second: the GPS's reading, or worked out from the leg if it gave none. */
    val speedMps: Double? = null,
    /** Direction of travel, degrees clockwise from north. Null when standing still. */
    val bearing: Double? = null,
)

/**
 * Replays a track in its recorded time. Pauses are skipped, so a long café stop with the
 * recording paused doesn't leave the marker sitting still; a stop recorded without pausing
 * plays at its real length, speeded up like everything else.
 */
class Playback(private val points: List<TrackPoint>) {
    /** Playback time at which each point is reached. */
    private val at = LongArray(points.size)

    /** Distance along the track at each point. */
    private val dist = DoubleArray(points.size)

    val durationMs: Long

    init {
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            val sameStretch = a.segment == b.segment
            at[i] = at[i - 1] + if (sameStretch) (b.time - a.time).coerceAtLeast(0) else 0
            dist[i] = dist[i - 1] + if (sameStretch) TrackMath.haversine(a.lat, a.lon, b.lat, b.lon) else 0.0
        }
        durationMs = if (points.isEmpty()) 0 else at.last()
    }

    fun positionAt(t: Long): PlayPosition? {
        if (points.isEmpty()) return null
        val tt = t.coerceIn(0, durationMs)
        // The last point reached by tt. Where several share a time (across a pause), the latest.
        var lo = 0
        var hi = points.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (at[mid] <= tt) lo = mid else hi = mid - 1
        }
        val a = points[lo]
        if (lo == points.size - 1) {
            val v = a.speed?.toDouble()
            return PlayPosition(a.lat, a.lon, a.time, dist[lo], lo, v, a.bearing?.toDouble()?.takeIf { moving(v) })
        }
        val b = points[lo + 1]
        val span = at[lo + 1] - at[lo]
        val f = if (span > 0) (tt - at[lo]).toDouble() / span else 0.0
        val legM = dist[lo + 1] - dist[lo]
        val legS = (b.time - a.time) / 1000.0
        val v = when {
            a.speed != null && b.speed != null -> a.speed + (b.speed - a.speed) * f
            span > 0 && legS > 0 -> legM / legS
            else -> a.speed?.toDouble()
        }
        // The way the marker is going along the line; the GPS's reading if the leg is too short to tell.
        val heading = if (span > 0 && legM >= MIN_LEG_FOR_BEARING_M) {
            TrackMath.bearing(a.lat, a.lon, b.lat, b.lon)
        } else {
            a.bearing?.toDouble()
        }
        return PlayPosition(
            lat = a.lat + (b.lat - a.lat) * f,
            lon = a.lon + (b.lon - a.lon) * f,
            clock = a.time + ((b.time - a.time) * f).toLong(),
            distanceM = dist[lo] + (dist[lo + 1] - dist[lo]) * f,
            index = lo,
            speedMps = v,
            bearing = heading?.takeIf { moving(v) },
        )
    }

    /** Below walking pace a direction is mostly GPS wander. Unknown speed: trust the direction. */
    private fun moving(v: Double?) = v == null || v >= STILL_MPS

    companion object {
        private const val STILL_MPS = 0.5
        private const val MIN_LEG_FOR_BEARING_M = 5.0

        val SPEEDS = intArrayOf(1, 5, 10, 30, 60, 120, 300, 600)

        /** The slowest speed that plays the whole track in a minute or less. */
        fun defaultSpeed(durationMs: Long): Int =
            SPEEDS.firstOrNull { durationMs / it <= 60_000 } ?: SPEEDS.last()
    }
}

package com.blyzard.track

/** Where the playback marker is: position, the clock time it was recorded, and distance so far. */
data class PlayPosition(
    val lat: Double,
    val lon: Double,
    val clock: Long,
    val distanceM: Double,
    /** The last recorded point passed. */
    val index: Int,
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
        if (lo == points.size - 1) return PlayPosition(a.lat, a.lon, a.time, dist[lo], lo)
        val b = points[lo + 1]
        val span = at[lo + 1] - at[lo]
        val f = if (span > 0) (tt - at[lo]).toDouble() / span else 0.0
        return PlayPosition(
            lat = a.lat + (b.lat - a.lat) * f,
            lon = a.lon + (b.lon - a.lon) * f,
            clock = a.time + ((b.time - a.time) * f).toLong(),
            distanceM = dist[lo] + (dist[lo + 1] - dist[lo]) * f,
            index = lo,
        )
    }

    companion object {
        val SPEEDS = intArrayOf(1, 5, 10, 30, 60, 120, 300, 600)

        /** The slowest speed that plays the whole track in a minute or less. */
        fun defaultSpeed(durationMs: Long): Int =
            SPEEDS.firstOrNull { durationMs / it <= 60_000 } ?: SPEEDS.last()
    }
}

package com.blyzard.track

import kotlin.math.max

enum class Mode(val label: String) { WALK("Walk"), CYCLE("Cycle"), DRIVE("Drive") }

/** A track cut into the places you stopped and the journeys between them. */
sealed class Segment {
    abstract val start: Long
    abstract val end: Long

    /** First and last index into the track's points. */
    abstract val first: Int
    abstract val last: Int

    val durationMs: Long get() = end - start

    data class Stop(
        val number: Int,
        val lat: Double,
        val lon: Double,
        override val start: Long,
        override val end: Long,
        override val first: Int,
        override val last: Int,
    ) : Segment()

    data class Journey(
        val distanceM: Double,
        val mode: Mode,
        override val start: Long,
        override val end: Long,
        override val first: Int,
        override val last: Int,
    ) : Segment()
}

object Timeline {
    /** You count as stopped while you stay within this distance of where you arrived. */
    const val STOP_RADIUS_M = 75.0

    /** ...for at least this long. */
    const val MIN_STOP_MS = 5 * 60_000L

    /** Fixes worse than this are ignored when finding stops; indoors GPS can wander hundreds of metres. */
    private const val MAX_ACCURACY_M = 100f

    /** A longer silence than this means GPS was lost, usually because you went indoors. */
    private const val GAP_MS = 2 * 60_000L

    /** Two stops at the same place with less than this between them are one stop. */
    private const val MERGE_MS = 3 * 60_000L

    private const val WALKING_MPS = 1.4

    private class Stay(var a: Int, var b: Int, var leave: Long)

    fun build(
        points: List<TrackPoint>,
        radiusM: Double = STOP_RADIUS_M,
        minStopMs: Long = MIN_STOP_MS,
    ): List<Segment> {
        val idx = points.indices.filter { (points[it].accuracy ?: 0f) <= MAX_ACCURACY_M }
        if (idx.size < 2) return emptyList()
        val p = idx.map { points[it] }

        // Find each run of fixes that stays within the radius of its first fix for long enough.
        val stays = ArrayList<Stay>()
        var i = 0
        while (i < p.size) {
            var j = i + 1
            while (j < p.size && dist(p[i], p[j]) <= radiusM) j++
            // The run includes the last few fixes of arriving and the first of leaving,
            // anywhere within the radius. Trim those that are well away from where you stood.
            var a = i
            var b = j - 1
            val c = centroid(p, Stay(a, b, 0))
            while (a < b && dist(p[a], c) > radiusM / 2) a++
            while (b > a && dist(p[b], c) > radiusM / 2) b--
            var leave = p[b].time
            if (b == j - 1 && j < p.size && p[j].time - p[b].time > GAP_MS) {
                // GPS went quiet here. Assume you stayed until just long enough before
                // the next fix to have walked to it.
                val walk = (dist(p[b], p[j]) / WALKING_MPS * 1000).toLong()
                leave = max(leave, p[j].time - walk)
            }
            if (leave - p[a].time >= minStopMs) {
                stays.add(Stay(a, b, leave))
                i = j
            } else {
                i++
            }
        }

        // A short wander away and back is not a new stop.
        val merged = ArrayList<Stay>()
        for (s in stays) {
            val prev = merged.lastOrNull()
            if (prev != null && p[s.a].time - prev.leave < MERGE_MS &&
                dist(centroid(p, prev), centroid(p, s)) <= radiusM
            ) {
                prev.b = s.b
                prev.leave = s.leave
            } else {
                merged.add(s)
            }
        }

        val out = ArrayList<Segment>()
        var from = 0
        var fromTime = p[0].time
        for ((n, s) in merged.withIndex()) {
            journey(p, idx, from, s.a, fromTime, p[s.a].time, radiusM)?.let { out.add(it) }
            val c = centroid(p, s)
            out.add(Segment.Stop(n + 1, c.lat, c.lon, p[s.a].time, s.leave, idx[s.a], idx[s.b]))
            from = s.b
            fromTime = s.leave
        }
        journey(p, idx, from, p.size - 1, fromTime, p.last().time, radiusM)?.let { out.add(it) }
        return out
    }

    private fun journey(
        p: List<TrackPoint>, idx: List<Int>, from: Int, to: Int,
        start: Long, end: Long, radiusM: Double,
    ): Segment.Journey? {
        if (to <= from) return null
        val legs = p.subList(from, to + 1)
        val distance = TrackMath.distance(legs)
        if (distance < radiusM) return null // drift at the start or end, not a journey
        return Segment.Journey(distance, mode(legs, distance, end - start), start, end, idx[from], idx[to])
    }

    /** Judged on the faster legs, so traffic lights and junctions don't make a drive look like a walk. */
    fun mode(legs: List<TrackPoint>, distanceM: Double, durationMs: Long): Mode {
        val speeds = ArrayList<Double>()
        for (k in 1 until legs.size) {
            val dt = legs[k].time - legs[k - 1].time
            if (dt in 1..GAP_MS) speeds.add(dist(legs[k - 1], legs[k]) / (dt / 1000.0))
        }
        val mps = if (speeds.isEmpty()) {
            if (durationMs > 0) distanceM / (durationMs / 1000.0) else 0.0
        } else {
            speeds.sort()
            speeds[((speeds.size - 1) * 0.85).toInt()]
        }
        val kmh = mps * 3.6
        return when {
            kmh < 8 -> Mode.WALK
            kmh < 25 -> Mode.CYCLE
            else -> Mode.DRIVE
        }
    }

    private class LatLon(val lat: Double, val lon: Double)

    private fun centroid(p: List<TrackPoint>, s: Stay): LatLon {
        var lat = 0.0
        var lon = 0.0
        for (k in s.a..s.b) {
            lat += p[k].lat
            lon += p[k].lon
        }
        val n = s.b - s.a + 1
        return LatLon(lat / n, lon / n)
    }

    private fun dist(a: TrackPoint, b: TrackPoint) = TrackMath.haversine(a.lat, a.lon, b.lat, b.lon)
    private fun dist(a: LatLon, b: LatLon) = TrackMath.haversine(a.lat, a.lon, b.lat, b.lon)
    private fun dist(a: TrackPoint, b: LatLon) = TrackMath.haversine(a.lat, a.lon, b.lat, b.lon)
}

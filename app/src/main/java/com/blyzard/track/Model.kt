package com.blyzard.track

/** One recorded position. Plain Kotlin, so it can be tested without a device. */
data class TrackPoint(
    val lat: Double,
    val lon: Double,
    val altitude: Double?,
    val accuracy: Float?,
    val speed: Float?,
    /** Milliseconds since the epoch, UTC. */
    val time: Long,
)

data class Track(
    val id: Long,
    val name: String,
    val startedAt: Long,
    val endedAt: Long?,
    val saved: Boolean,
    val distanceM: Double,
    val intervalSec: Int,
    val pointCount: Int,
)

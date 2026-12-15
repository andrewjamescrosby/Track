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
    /** Goes up by one each time a paused recording resumes. The line is not drawn across a pause. */
    val segment: Int = 0,
    /** Direction of travel in degrees clockwise from north, as the GPS reported it. Null if it didn't. */
    val bearing: Float? = null,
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
    val pausedMs: Long = 0,
) {
    /** How long it was recording, leaving out pauses. */
    fun activeMs(): Long = ((endedAt ?: startedAt) - startedAt - pausedMs).coerceAtLeast(0)
}

package com.blyzard.track

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackTest {
    private fun pt(lat: Double, time: Long, segment: Int = 0) =
        TrackPoint(lat, -2.0, null, null, null, time, segment)

    private val track = listOf(
        pt(52.000, 0),
        pt(52.001, 60_000),
        pt(52.002, 120_000),
        // Paused here for an hour and moved on; the second stretch starts 0.010 degrees north.
        pt(52.012, 3_720_000, segment = 1),
        pt(52.013, 3_780_000, segment = 1),
    )

    @Test
    fun thePauseIsSkipped() {
        val p = Playback(track)
        assertEquals(180_000L, p.durationMs)
    }

    @Test
    fun halfwayAlongALegIsHalfwayBetweenItsPoints() {
        val pos = Playback(track).positionAt(30_000)!!
        assertEquals(52.0005, pos.lat, 1e-9)
        assertEquals(30_000L, pos.clock)
        assertEquals(TrackMath.haversine(52.0, -2.0, 52.001, -2.0) / 2, pos.distanceM, 1e-6)
        assertEquals(0, pos.index)
    }

    @Test
    fun afterThePauseItJumpsToTheNextStretchWithoutAddingDistance() {
        val pos = Playback(track).positionAt(120_000)!!
        assertEquals(52.012, pos.lat, 1e-9)
        assertEquals(3_720_000L, pos.clock)
        val twoLegs = TrackMath.haversine(52.0, -2.0, 52.002, -2.0)
        assertEquals(twoLegs, pos.distanceM, 1.0)
    }

    @Test
    fun timesOutsideTheTrackAreHeldToItsEnds() {
        val p = Playback(track)
        assertEquals(52.000, p.positionAt(-5_000)!!.lat, 1e-9)
        assertEquals(52.013, p.positionAt(999_999_999)!!.lat, 1e-9)
        assertEquals(TrackMath.distance(track), p.positionAt(p.durationMs)!!.distanceM, 1e-6)
    }

    @Test
    fun anEmptyTrackHasNoPosition() {
        assertNull(Playback(emptyList()).positionAt(0))
    }

    @Test
    fun theDefaultSpeedPlaysATrackInAMinuteOrLess() {
        assertEquals(1, Playback.defaultSpeed(45_000))          // under a minute: real time
        assertEquals(30, Playback.defaultSpeed(14 * 60_000))    // 14 min → 28 s
        assertEquals(60, Playback.defaultSpeed(60 * 60_000))    // an hour → 1 min
        assertEquals(600, Playback.defaultSpeed(20 * 3600_000)) // longer than the fastest allows
    }

    @Test
    fun speedAndDirectionComeFromTheLegWhenTheGpsGaveNone() {
        // 0.001 degrees of latitude (111 m) in a minute, heading north.
        val pos = Playback(track).positionAt(30_000)!!
        assertEquals(111.195 / 60, pos.speedMps!!, 0.01)
        assertEquals(0.0, pos.bearing!!, 0.01)
    }

    @Test
    fun recordedSpeedIsUsedAndBlendedAlongTheLeg() {
        val pts = listOf(
            TrackPoint(52.000, -2.0, null, null, 2f, 0, bearing = 10f),
            TrackPoint(52.001, -2.0, null, null, 4f, 60_000, bearing = 20f),
        )
        val pos = Playback(pts).positionAt(30_000)!!
        assertEquals(3.0, pos.speedMps!!, 1e-6)
        // The marker goes north along the line, whatever the GPS said at each end.
        assertEquals(0.0, pos.bearing!!, 0.01)
        val end = Playback(pts).positionAt(60_000)!!
        assertEquals(4.0, end.speedMps!!, 1e-6)
        assertEquals(20.0, end.bearing!!, 1e-6)
    }

    @Test
    fun noDirectionWhileStandingStill() {
        val pts = listOf(
            TrackPoint(52.0, -2.0, null, null, 0.1f, 0, bearing = 123f),
            TrackPoint(52.0, -2.0, null, null, 0.1f, 60_000, bearing = 200f),
        )
        val pos = Playback(pts).positionAt(30_000)!!
        assertEquals(0.1, pos.speedMps!!, 1e-6)
        assertNull(pos.bearing)
    }
}

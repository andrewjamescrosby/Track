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
}

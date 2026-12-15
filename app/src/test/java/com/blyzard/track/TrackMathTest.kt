package com.blyzard.track

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackMathTest {
    private fun pt(lat: Double, lon: Double) = TrackPoint(lat, lon, null, null, null, 0)

    @Test
    fun oneDegreeOfLatitudeIsAbout111Km() {
        assertEquals(111_195.0, TrackMath.haversine(0.0, 0.0, 1.0, 0.0), 50.0)
    }

    @Test
    fun londonToParisIsAbout344Km() {
        val d = TrackMath.haversine(51.5074, -0.1278, 48.8566, 2.3522)
        assertEquals(343_500.0, d, 1_500.0)
    }

    @Test
    fun aTrackIsTheSumOfItsLegs() {
        val track = listOf(pt(52.0, -2.0), pt(52.001, -2.0), pt(52.001, -2.001))
        val legs = TrackMath.haversine(52.0, -2.0, 52.001, -2.0) +
            TrackMath.haversine(52.001, -2.0, 52.001, -2.001)
        assertEquals(legs, TrackMath.distance(track), 1e-6)
        // A direct line from first to last would be shorter, so this fails if legs are skipped.
        assert(TrackMath.distance(track) > TrackMath.haversine(52.0, -2.0, 52.001, -2.001) + 10)
    }

    @Test
    fun theGapAcrossAPauseIsNotCounted() {
        val before = TrackPoint(52.0, -2.0, null, null, null, 0, segment = 0)
        val after = TrackPoint(52.01, -2.0, null, null, null, 0, segment = 1)
        val further = TrackPoint(52.011, -2.0, null, null, null, 0, segment = 1)
        assertEquals(
            TrackMath.haversine(52.01, -2.0, 52.011, -2.0),
            TrackMath.distance(listOf(before, after, further)),
            1e-6,
        )
    }

    @Test
    fun noPointsOrOnePointHasNoLength() {
        assertEquals(0.0, TrackMath.distance(emptyList()), 0.0)
        assertEquals(0.0, TrackMath.distance(listOf(pt(52.0, -2.0))), 0.0)
    }

    @Test
    fun bearingsPointTheRightWay() {
        assertEquals(0.0, TrackMath.bearing(52.0, -2.0, 52.1, -2.0), 0.01)
        assertEquals(180.0, TrackMath.bearing(52.1, -2.0, 52.0, -2.0), 0.01)
        assertEquals(90.0, TrackMath.bearing(0.0, 0.0, 0.0, 1.0), 0.01)
        assertEquals(270.0, TrackMath.bearing(0.0, 1.0, 0.0, 0.0), 0.01)
    }
}

package com.blyzard.track

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineTest {
    private val t0 = 1_796_000_000_000L
    private val min = 60_000L

    /** Builds a track fix by fix: each call adds fixes `every` ms apart, moving by (dLat, dLon) degrees each time. */
    private class Builder(var lat: Double, var lon: Double, var time: Long) {
        val points = ArrayList<TrackPoint>()

        fun fix(acc: Float = 5f) {
            points.add(TrackPoint(lat, lon, null, acc, null, time))
        }

        fun move(fixes: Int, every: Long, dLat: Double, dLon: Double = 0.0) {
            repeat(fixes) {
                time += every
                lat += dLat
                lon += dLon
                fix()
            }
        }

        /** Standing still, with GPS wobbling a few metres either way. */
        fun stay(fixes: Int, every: Long) {
            val baseLat = lat
            repeat(fixes) { k ->
                time += every
                lat = baseLat + if (k % 2 == 0) 0.00004 else -0.00004
                fix()
            }
            lat = baseLat
        }
    }

    // 0.0003 degrees of latitude every 30 s is about 1.1 m/s: a walk.
    private val walkStep = 0.0003

    @Test
    fun aWalkWithATenMinuteStopIsWalkStopWalk() {
        val b = Builder(52.0, -2.0, t0).apply { fix() }
        b.move(20, 30_000, walkStep)
        val arrive = b.time
        b.stay(20, 30_000)
        val leave = b.time
        b.move(20, 30_000, walkStep)

        val segs = Timeline.build(b.points)
        assertEquals(listOf("Journey", "Stop", "Journey"), segs.map { it::class.simpleName })
        val stop = segs[1] as Segment.Stop
        assertEquals(1, stop.number)
        assertEquals(arrive.toDouble(), stop.start.toDouble(), 30_000.0)
        assertEquals(leave.toDouble(), stop.end.toDouble(), 30_000.0)
        assertEquals(b.points[20].lat, stop.lat, 0.0002)
        assertEquals(Mode.WALK, (segs[0] as Segment.Journey).mode)
        assertEquals(Mode.WALK, (segs[2] as Segment.Journey).mode)
    }

    @Test
    fun aTwoMinutePauseIsNotAStop() {
        val b = Builder(52.0, -2.0, t0).apply { fix() }
        b.move(20, 30_000, walkStep)
        b.stay(4, 30_000)
        b.move(20, 30_000, walkStep)
        val segs = Timeline.build(b.points)
        assertEquals(1, segs.size)
        assertTrue(segs[0] is Segment.Journey)
    }

    @Test
    fun goingIndoorsAndLosingGpsStillCountsAsAStop() {
        val b = Builder(52.0, -2.0, t0).apply { fix() }
        b.move(20, 30_000, walkStep)
        val arrive = b.time
        // No fixes for 40 minutes, then the next one is 150 m on.
        b.time += 40 * min
        b.lat += 0.00135
        b.fix()
        b.move(20, 30_000, walkStep)

        val segs = Timeline.build(b.points)
        assertEquals(listOf("Journey", "Stop", "Journey"), segs.map { it::class.simpleName })
        val stop = segs[1] as Segment.Stop
        // 40 minutes, less the couple of minutes it takes to walk 150 m.
        assertEquals((40 * min - 107_000).toDouble(), (stop.end - arrive).toDouble(), 5_000.0)
    }

    @Test
    fun aStopAtTheEndOfTheTrackCounts() {
        val b = Builder(52.0, -2.0, t0).apply { fix() }
        b.move(20, 30_000, walkStep)
        b.stay(12, 30_000)
        val segs = Timeline.build(b.points)
        assertEquals(listOf("Journey", "Stop"), segs.map { it::class.simpleName })
    }

    @Test
    fun speedTellsWalkingCyclingAndDrivingApart() {
        fun modeAt(stepDeg: Double): Mode {
            val b = Builder(52.0, -2.0, t0).apply { fix() }
            b.move(20, 30_000, stepDeg)
            return (Timeline.build(b.points).single() as Segment.Journey).mode
        }
        assertEquals(Mode.WALK, modeAt(0.0003))   // 4 km/h
        assertEquals(Mode.CYCLE, modeAt(0.0013))  // 17 km/h
        assertEquals(Mode.DRIVE, modeAt(0.004))   // 53 km/h
    }

    @Test
    fun aWildIndoorFixDoesNotSplitAStop() {
        val b = Builder(52.0, -2.0, t0).apply { fix() }
        b.move(20, 30_000, walkStep)
        b.stay(10, 30_000)
        // One fix 400 m out, reported with poor accuracy, as GPS does indoors.
        val keep = b.lat
        b.time += 30_000
        b.lat += 0.0036
        b.fix(acc = 350f)
        b.lat = keep
        b.stay(10, 30_000)
        b.move(20, 30_000, walkStep)

        val segs = Timeline.build(b.points)
        assertEquals(1, segs.count { it is Segment.Stop })
    }

    @Test
    fun twoStopsAreNumberedInOrder() {
        val b = Builder(52.0, -2.0, t0).apply { fix() }
        b.move(10, 30_000, walkStep)
        b.stay(12, 30_000)
        b.move(10, 30_000, walkStep)
        b.stay(12, 30_000)
        val stops = Timeline.build(b.points).filterIsInstance<Segment.Stop>()
        assertEquals(listOf(1, 2), stops.map { it.number })
        assertTrue(stops[1].start > stops[0].end)
    }

    @Test
    fun tooFewPointsGiveNothing() {
        assertEquals(0, Timeline.build(emptyList()).size)
        assertEquals(0, Timeline.build(listOf(TrackPoint(52.0, -2.0, null, null, null, t0))).size)
    }
}

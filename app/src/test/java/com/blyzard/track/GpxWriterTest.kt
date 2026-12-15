package com.blyzard.track

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

class GpxWriterTest {
    private val points = listOf(
        TrackPoint(51.5055432, -0.1653210, 91.25, 4f, 1.2f, 1_796_000_000_000),
        TrackPoint(51.5060000, -0.1660000, null, null, null, 1_796_000_005_000),
    )

    private fun parse(xml: String) = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(ByteArrayInputStream(xml.toByteArray())).documentElement

    @Test
    fun writesEveryPointWithPositionAndTime() {
        val root = parse(GpxWriter.write("Morning walk", points))
        assertEquals("gpx", root.tagName)
        val pts = root.getElementsByTagName("trkpt")
        assertEquals(2, pts.length)
        val first = pts.item(0) as Element
        assertEquals("51.5055432", first.getAttribute("lat"))
        assertEquals("-0.1653210", first.getAttribute("lon"))
        assertEquals("91.3", first.getElementsByTagName("ele").item(0).textContent)
        assertEquals("2026-11-30T00:53:20Z", first.getElementsByTagName("time").item(0).textContent)
        val second = pts.item(1) as Element
        assertEquals(0, second.getElementsByTagName("ele").length)
    }

    @Test
    fun eachStretchBetweenPausesIsItsOwnSegment() {
        val pts = listOf(
            TrackPoint(52.0, -2.0, null, null, null, 1_796_000_000_000, segment = 0),
            TrackPoint(52.1, -2.0, null, null, null, 1_796_000_001_000, segment = 0),
            TrackPoint(52.2, -2.0, null, null, null, 1_796_000_900_000, segment = 1),
        )
        val segs = parse(GpxWriter.write("Paused", pts)).getElementsByTagName("trkseg")
        assertEquals(2, segs.length)
        assertEquals(2, (segs.item(0) as Element).getElementsByTagName("trkpt").length)
        assertEquals(1, (segs.item(1) as Element).getElementsByTagName("trkpt").length)
    }

    @Test
    fun aNameWithSpecialCharactersStillParses() {
        val name = "Tom & Jerry's <loop> \"A\""
        val root = parse(GpxWriter.write(name, points))
        assertEquals(name, root.getElementsByTagName("name").item(0).textContent)
        assertTrue(GpxWriter.write(name, points).contains("&amp;"))
    }

    @Test
    fun speedAndDirectionGoInExtensions() {
        val pts = listOf(
            TrackPoint(52.0, -2.0, null, null, 11.11f, 1_796_000_000_000, bearing = 87.5f),
            TrackPoint(52.1, -2.0, null, null, null, 1_796_000_001_000),
        )
        val trkpts = parse(GpxWriter.write("Drive", pts)).getElementsByTagName("trkpt")
        val first = trkpts.item(0) as Element
        assertEquals("11.11", first.getElementsByTagName("speed").item(0).textContent)
        assertEquals("87.5", first.getElementsByTagName("course").item(0).textContent)
        assertEquals(0, (trkpts.item(1) as Element).getElementsByTagName("extensions").length)
    }
}

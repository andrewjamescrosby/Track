package com.blyzard.track

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FormatTest {
    @After
    fun backToKm() {
        Format.miles = false
    }

    @Test
    fun kilometres() {
        Format.miles = false
        assertEquals("445 m", Format.distance(445.0))
        assertEquals("1.56 km", Format.distance(1556.0))
    }

    @Test
    fun miles() {
        Format.miles = true
        assertEquals("0.28 mi", Format.distance(445.0))
        assertEquals("1.00 mi", Format.distance(1609.344))
        assertEquals("26.22 mi", Format.distance(42_195.0)) // a marathon
        // Under a tenth of a mile, yards read better than "0.03 mi".
        assertEquals("55 yd", Format.distance(50.0))
    }

    @Test
    fun speedFollowsTheUnits() {
        Format.miles = false
        assertEquals("40 km/h", Format.speed(11.11))
        assertEquals("4.7 km/h", Format.speed(1.3)) // walking: one decimal place
        Format.miles = true
        assertEquals("25 mph", Format.speed(11.176)) // 25 mph exactly
        assertEquals("2.9 mph", Format.speed(1.3))
    }

    @Test
    fun directionIsACompassPointAndDegrees() {
        assertEquals("N 0°", Format.direction(0.0))
        assertEquals("NE 45°", Format.direction(45.0))
        assertEquals("S 180°", Format.direction(180.4))
        assertEquals("NW 300°", Format.direction(300.0))
        // Rounds to 360, which is north again.
        assertEquals("N 0°", Format.direction(359.7))
        assertEquals("W 270°", Format.direction(-90.0))
    }

    @Test
    fun noDirectionWhenStandingStill() {
        Format.miles = false
        assertEquals("0.4 km/h", Format.motion(0.1, 90.0))
        assertEquals("18 km/h · E 90°", Format.motion(5.0, 90.0))
        assertEquals("E 90°", Format.motion(null, 90.0))
        assertNull(Format.motion(null, null))
    }
}

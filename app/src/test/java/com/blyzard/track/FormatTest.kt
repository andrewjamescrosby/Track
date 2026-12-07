package com.blyzard.track

import org.junit.After
import org.junit.Assert.assertEquals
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
}

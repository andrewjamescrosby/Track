package com.blyzard.track

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacesTest {
    private val lat = 52.9700
    private val lon = -2.6900

    // Offsets in degrees: 0.0001 of latitude is about 11 m.
    private val overpass = """
        {"elements":[
          {"type":"way","id":1,"center":{"lat":${lat + 0.00009},"lon":$lon},
           "tags":{"building":"yes","name":"Unit 4"}},
          {"type":"node","id":2,"lat":${lat + 0.00045},"lon":$lon,
           "tags":{"amenity":"cafe","name":"Costa"}},
          {"type":"way","id":3,"center":{"lat":${lat + 0.00027},"lon":$lon},
           "tags":{"shop":"supermarket","building":"retail","name":"Sainsbury's"}},
          {"type":"node","id":4,"lat":${lat + 0.00018},"lon":$lon,
           "tags":{"shop":"supermarket","name":"Sainsbury's"}},
          {"type":"node","id":5,"lat":$lat,"lon":$lon,
           "tags":{"amenity":"fast_food"}}
        ]}
    """.trimIndent()

    @Test
    fun businessesComeBeforeBuildingsThenNearestFirst() {
        val places = Places.parseOverpass(overpass, lat, lon)
        assertEquals(listOf("Sainsbury's", "Costa", "Unit 4"), places.map { it.name })
        assertEquals("Supermarket", places[0].kind)
        assertEquals("Cafe", places[1].kind)
        assertEquals("Building", places[2].kind)
        // The supermarket's outline is kept over the point for the same shop.
        assertEquals(30.0, places[0].distanceM, 2.0)
    }

    @Test
    fun aVenueBeatsTheShopInsideIt() {
        // Real answer for Trafalgar Square, cut down: the gallery is drawn as an area, its gift shop as a point.
        val json = """{"elements":[
          {"type":"node","id":1,"lat":${lat + 0.00026},"lon":$lon,"tags":{"shop":"gift","name":"National Gallery Shop"}},
          {"type":"way","id":2,"center":{"lat":${lat + 0.00028},"lon":$lon},"tags":{"tourism":"gallery","building":"yes","name":"National Gallery"}}
        ]}"""
        assertEquals(listOf("National Gallery", "National Gallery Shop"), Places.parseOverpass(json, lat, lon).map { it.name })
    }

    @Test
    fun nothingNearbyIsAnEmptyList() {
        assertEquals(0, Places.parseOverpass("""{"elements":[]}""", lat, lon).size)
    }

    @Test
    fun aHouseIsNamedByItsAddress() {
        val json = """{"lat":"$lat","lon":"$lon","type":"house","name":"",
            "address":{"house_number":"12","road":"Salisbury Road","town":"Whitchurch"}}"""
        val place = Places.parseNominatim(json, lat, lon)!!
        assertEquals("12 Salisbury Road", place.name)
        assertEquals("House", place.kind)
    }

    @Test
    fun aRoadIsCalledAStreet() {
        val json = """{"lat":"$lat","lon":"$lon","category":"highway","type":"secondary","name":"Rosemary Lane","address":{"road":"Rosemary Lane"}}"""
        val place = Places.parseNominatim(json, lat, lon)!!
        assertEquals("Rosemary Lane", place.name)
        assertEquals("Street", place.kind)
    }

    @Test
    fun aNamedPlaceKeepsItsName() {
        val json = """{"lat":"$lat","lon":"$lon","type":"park","name":"Jubilee Park","address":{"road":"Park Road"}}"""
        assertEquals("Jubilee Park", Places.parseNominatim(json, lat, lon)!!.name)
    }

    @Test
    fun anErrorFromNominatimIsNoPlace() {
        assertNull(Places.parseNominatim("""{"error":"Unable to geocode"}""", lat, lon))
    }

    @Test
    fun theCacheRoundTrips() {
        val places = Places.parseOverpass(overpass, lat, lon)
        assertEquals(places, Places.fromJson(Places.toJson(places)))
    }

    @Test
    fun theQueryAsksForNamedPlacesAroundTheStop() {
        val q = Places.overpassQuery(lat, lon)
        assertTrue(q, q.contains("around:60,52.970000,-2.690000"))
        assertTrue(q, q.contains("[name]"))
        assertTrue(q, q.contains("shop|amenity"))
    }

    @Test
    fun tagsReadAsWords() {
        assertEquals("Fast food", Places.humanize("fast_food"))
        assertEquals("Place of worship", Places.humanize("place_of_worship"))
    }
}

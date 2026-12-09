package com.blyzard.track

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Something on the map near a stop. */
data class Place(val name: String, val kind: String, val distanceM: Double)

/**
 * Asking OpenStreetMap what is at a stop, and reading the answers.
 * Overpass lists the named places within reach, Photon does the same when Overpass is down,
 * and Nominatim gives an address when there are none.
 */
object Places {
    const val RADIUS_M = 60

    /** The tags that say what a place is, most telling first. */
    private val KINDS = listOf(
        "shop", "amenity", "leisure", "tourism", "railway", "public_transport", "healthcare",
        "office", "craft", "sport", "historic", "club", "building",
    )

    fun overpassQuery(lat: Double, lon: Double): String =
        "[out:json][timeout:20];" +
            "nwr(around:$RADIUS_M,${coord(lat)},${coord(lon)})[name][~\"^(${KINDS.joinToString("|")})$\"~\".\"];" +
            "out center tags 40;"

    fun nominatimPath(lat: Double, lon: Double): String =
        "/reverse?format=jsonv2&zoom=18&addressdetails=1&lat=${coord(lat)}&lon=${coord(lon)}"

    /** Named places near (lat, lon), likeliest first: venues, then points inside them, then plain buildings; nearest first within each. */
    fun parseOverpass(json: String, lat: Double, lon: Double): List<Place> {
        val elements = JSONObject(json).optJSONArray("elements") ?: return emptyList()
        class Found(val place: Place, val rank: Int)
        val found = ArrayList<Found>()
        for (k in 0 until elements.length()) {
            val el = elements.getJSONObject(k)
            val tags = el.optJSONObject("tags") ?: continue
            val name = tags.optString("name", "").trim()
            if (name.isEmpty()) continue
            val key = KINDS.firstOrNull { tags.optString(it, "").isNotEmpty() } ?: continue
            val centre = el.optJSONObject("center")
            val plat = centre?.optDouble("lat") ?: el.optDouble("lat")
            val plon = centre?.optDouble("lon") ?: el.optDouble("lon")
            if (plat.isNaN() || plon.isNaN()) continue
            val value = tags.optString(key)
            val kind = if (value == "yes") humanize(key) else humanize(value)
            val d = TrackMath.haversine(lat, lon, plat, plon)
            // A venue drawn as an area (a supermarket, a gallery, a park) is the likelier answer
            // than a point inside it (its cafe, its gift shop). Plain buildings come last.
            val rank = when {
                key == "building" -> 2
                el.optString("type") != "node" -> 0
                else -> 1
            }
            found.add(Found(Place(name, kind, d), rank))
        }
        return found
            .sortedWith(compareBy<Found>({ it.rank }, { it.place.distanceM }))
            .distinctBy { it.place.name.lowercase(Locale.ROOT) } // a shop is often both a point and its building
            .map { it.place }
            .take(5)
    }

    fun photonPath(lat: Double, lon: Double): String =
        "/reverse?lat=${coord(lat)}&lon=${coord(lon)}&radius=${RADIUS_M / 1000.0}&limit=15"

    /**
     * Named places from Photon, the search service built on OpenStreetMap, ranked the same way
     * as [parseOverpass]. Postcodes, streets and towns are left out: they are not places you stop at.
     */
    fun parsePhoton(json: String, lat: Double, lon: Double): List<Place> {
        val features = JSONObject(json).optJSONArray("features") ?: return emptyList()
        class Found(val place: Place, val rank: Int)
        val found = ArrayList<Found>()
        for (k in 0 until features.length()) {
            val f = features.getJSONObject(k)
            val p = f.optJSONObject("properties") ?: continue
            val name = p.optString("name", "").trim()
            val key = p.optString("osm_key", "")
            if (name.isEmpty() || key !in KINDS) continue
            val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            val plon = c.optDouble(0)
            val plat = c.optDouble(1)
            if (plat.isNaN() || plon.isNaN()) continue
            val value = p.optString("osm_value", "")
            val kind = if (value.isEmpty() || value == "yes") humanize(key) else humanize(value)
            val rank = when {
                key == "building" -> 2
                p.optString("osm_type") != "N" -> 0
                else -> 1
            }
            found.add(Found(Place(name, kind, TrackMath.haversine(lat, lon, plat, plon)), rank))
        }
        return found
            .filter { it.place.distanceM <= RADIUS_M * 1.5 }
            .sortedWith(compareBy<Found>({ it.rank }, { it.place.distanceM }))
            .distinctBy { it.place.name.lowercase(Locale.ROOT) }
            .map { it.place }
            .take(5)
    }

    /** The address at (lat, lon), for a stop with nothing named nearby, such as a house. */
    fun parseNominatim(json: String, lat: Double, lon: Double): Place? {
        val o = JSONObject(json)
        if (o.has("error")) return null
        val addr = o.optJSONObject("address") ?: JSONObject()
        fun a(key: String) = addr.optString(key, "").trim()
        val street = listOf(a("house_number"), a("road")).filter { it.isNotEmpty() }.joinToString(" ")
        val name = o.optString("name", "").trim()
            .ifEmpty { street }
            .ifEmpty { listOf("suburb", "village", "town", "city").map { a(it) }.firstOrNull { it.isNotEmpty() } ?: "" }
        if (name.isEmpty()) return null
        val plat = o.optString("lat").toDoubleOrNull() ?: lat
        val plon = o.optString("lon").toDoubleOrNull() ?: lon
        val type = o.optString("type", "")
        val kind = when {
            o.optString("category") == "highway" -> "Street"
            type.isEmpty() || type == "yes" -> "Address"
            else -> humanize(type)
        }
        return Place(name, kind, TrackMath.haversine(lat, lon, plat, plon))
    }

    fun toJson(places: List<Place>): String {
        val arr = JSONArray()
        for (pl in places) {
            arr.put(JSONObject().put("name", pl.name).put("kind", pl.kind).put("d", pl.distanceM))
        }
        return arr.toString()
    }

    fun fromJson(json: String): List<Place> {
        val arr = JSONArray(json)
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Place(o.getString("name"), o.getString("kind"), o.getDouble("d"))
        }
    }

    /** "fast_food" → "Fast food". */
    fun humanize(tag: String): String =
        tag.replace('_', ' ').trim().replaceFirstChar { it.titlecase(Locale.ROOT) }

    private fun coord(v: Double) = String.format(Locale.ROOT, "%.6f", v)
}

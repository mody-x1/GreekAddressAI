package gr.addressai

import gr.addressai.engine.Candidate
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.hypot

/** Turns an Overpass answer into candidates, naming the neighbourhoods around each building. */
object Osm {
    fun candidates(answer: JSONObject): List<Candidate> {
        val elements = answer.getJSONArray("elements")
        val all = (0 until elements.length()).map { elements.getJSONObject(it) }
        fun point(o: JSONObject): Pair<Double, Double> {
            val c = o.optJSONObject("center") ?: o
            return c.getDouble("lat") to c.getDouble("lon")
        }
        val places = all.filter { it.getJSONObject("tags").has("place") }
            .map { it.getJSONObject("tags").optString("name") to point(it) }
        return all.filter { it.getJSONObject("tags").has("addr:housenumber") }.map { o ->
            val tags = o.getJSONObject("tags")
            fun tag(name: String) = tags.optString(name).ifBlank { null }
            val (lat, lon) = point(o)
            val near = places.filter { (_, p) ->
                hypot((p.first - lat) * 111_000, (p.second - lon) * 111_000 * cos(Math.toRadians(lat))) < 1200
            }.map { it.first }
            val street = tags.optString("addr:street")
            val number = tags.optString("addr:housenumber")
            Candidate("$street $number, ${tag("addr:city").orEmpty()} (OpenStreetMap)", lat, lon, street, number,
                tag("addr:postcode"), listOfNotNull(tag("addr:city"), tag("addr:suburb")) + near, fromOsm = true)
        }
    }
}

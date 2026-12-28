package gr.addressai

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import gr.addressai.engine.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Free geocoding: Android's Geocoder by default, or the user's own Nominatim server. */
class Geo(private val context: Context) {
    private val cache = mutableMapOf<String, List<Candidate>>()
    private var lastRequest = 0L

    suspend fun search(p: ParsedAddress, server: String): MatchResult {
        if (p.street == null) return MatchResult(Verdict.NOT_FOUND, emptyList())
        val variants = mutableListOf(p)
        if (Warning.AMBIGUOUS_K in p.warnings)
            variants += p.copy(street = p.street.replace(Regex("(^| )Κ\\. ?"), "$1").trim())
        // first look for the exact house number in OpenStreetMap
        if (p.number != null && server.isBlank()) {
            val mapped = try { Matcher.match(p, overpass(p.number)) } catch (e: IOException) { null }
                catch (e: org.json.JSONException) { null }
            if (mapped != null && mapped.verdict == Verdict.EXACT) return mapped
        }
        var queries = variants.map { it.query() }
        var found = queries.flatMap { lookup(it, server) }
        var result = Matcher.match(p, found)
        if (result.verdict == Verdict.NOT_FOUND) {
            // retry without the number: can only ever give an approximate result
            queries = variants.map { it.copy(number = null).query() }
            found = queries.flatMap { lookup(it, server) }
            result = Matcher.match(p, found)
        }
        return result
    }

    /**
     * Overpass API (OpenStreetMap). One small request per scan, triggered by the user. Only the
     * house number is sent; street and area are compared on the phone. Covers Attica.
     */
    internal suspend fun overpass(number: String): List<Candidate> = withContext(Dispatchers.IO) {
        cache.getOrPut("osm|$number") {
            val safe = number.filter { it.isLetterOrDigit() }
            val box = "(37.80,23.40,38.20,24.00)"
            val query = "[out:json][timeout:20];(nwr[\"addr:housenumber\"=\"$safe\"][\"addr:street\"]$box;" +
                "node[\"place\"~\"^(city|town|suburb|quarter|neighbourhood)$\"]$box;);out center tags;"
            val connection = URL("https://overpass-api.de/api/interpreter").openConnection() as HttpURLConnection
            connection.setRequestProperty("User-Agent", "GreekAddressAI/${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})")
            connection.connectTimeout = 10_000
            connection.readTimeout = 25_000
            connection.doOutput = true
            try {
                connection.outputStream.use { it.write(("data=" + URLEncoder.encode(query, "UTF-8")).toByteArray()) }
                if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
                Osm.candidates(JSONObject(connection.inputStream.bufferedReader().readText()))
            } finally {
                connection.disconnect()
            }
        }
    }

    private suspend fun lookup(query: String, server: String): List<Candidate> = withContext(Dispatchers.IO) {
        cache.getOrPut("$server|$query") {
            if (server.isBlank()) android(query) else nominatim(query, server)
        }
    }

    private suspend fun android(query: String): List<Candidate> {
        if (!Geocoder.isPresent()) throw IOException("No geocoder on this phone")
        val geocoder = Geocoder(context, Locale("el", "GR"))
        val list: List<Address> = if (Build.VERSION.SDK_INT >= 33) {
            withTimeout(15_000) {
                suspendCancellableCoroutine { c ->
                    geocoder.getFromLocationName(query, 5, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) { if (c.isActive) c.resume(addresses) }
                        override fun onError(errorMessage: String?) {
                            if (c.isActive) c.resumeWithException(IOException(errorMessage))
                        }
                    })
                }
            }
        } else {
            @Suppress("DEPRECATION")
            geocoder.getFromLocationName(query, 5).orEmpty()
        }
        return list.filter { it.countryCode == "GR" && it.hasLatitude() && it.hasLongitude() }.map {
            Candidate(it.getAddressLine(0).orEmpty(), it.latitude, it.longitude, it.thoroughfare,
                it.subThoroughfare, it.postalCode, listOfNotNull(it.locality, it.subLocality))
        }
    }

    private suspend fun nominatim(query: String, server: String): List<Candidate> {
        delay((lastRequest + 1100 - System.currentTimeMillis()).coerceAtLeast(0))
        lastRequest = System.currentTimeMillis()
        val url = URL(server.trimEnd('/') + "/search?format=jsonv2&addressdetails=1&limit=5&countrycodes=gr" +
            "&accept-language=el&q=" + URLEncoder.encode(query, "UTF-8"))
        val connection = url.openConnection() as HttpURLConnection
        connection.setRequestProperty("User-Agent", "GreekAddressAI/${BuildConfig.VERSION_NAME} (${BuildConfig.APPLICATION_ID})")
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        try {
            if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
            val json = JSONArray(connection.inputStream.bufferedReader().readText())
            return (0 until json.length()).map { i ->
                val o = json.getJSONObject(i)
                val a = o.getJSONObject("address")
                fun field(name: String) = a.optString(name).ifBlank { null }
                Candidate(o.getString("display_name"), o.getDouble("lat"), o.getDouble("lon"),
                    field("road") ?: field("pedestrian") ?: field("square"), field("house_number"), field("postcode"),
                    listOfNotNull(field("city"), field("town"), field("village"), field("suburb"),
                        field("municipality"), field("neighbourhood")), fromOsm = true)
            }
        } finally {
            connection.disconnect()
        }
    }
}

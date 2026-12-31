package com.example.speedometer

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

data class GeoPoint(val lat: Double, val lon: Double)

data class PlaceResult(val name: String, val lat: Double, val lon: Double)

class PlannedRoute(
    val points: List<GeoPoint>,
    val xy: IntArray,
    val distanceM: Double,
    val durationS: Double,
    val summary: String
)

/**
 * Lightweight zero-dependency geocoding (Nominatim / OSM) and alternative routing (OSRM).
 * Uses public no-key endpoints with an identifying User-Agent and executes off the main thread.
 */
object Routing {
    private const val USER_AGENT = "Speedometer/1.0 (Android)"
    private const val TIMEOUT_MS = 12_000
    private val io = Executors.newSingleThreadExecutor()
    private val main by lazy { Handler(Looper.getMainLooper()) }

    fun profileFor(vehicle: Vehicle): String = when (vehicle) {
        Vehicle.BICYCLE -> "cycling"
        Vehicle.CAR, Vehicle.MOTORBIKE -> "driving"
    }

    fun searchPlaces(query: String, done: (Result<List<PlaceResult>>) -> Unit) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            done(Result.success(emptyList()))
            return
        }
        io.execute {
            val result = runCatching {
                val encoded = URLEncoder.encode(trimmed, "UTF-8")
                val url = "https://nominatim.openstreetmap.org/search?format=json&limit=5&q=$encoded"
                val json = JSONArray(httpGet(url))
                List(json.length()) { i ->
                    val o = json.getJSONObject(i)
                    PlaceResult(
                        name = o.optString("display_name", trimmed),
                        lat = o.getString("lat").toDouble(),
                        lon = o.getString("lon").toDouble()
                    )
                }
            }
            main.post { done(result) }
        }
    }

    fun fetchRoutes(
        from: GeoPoint,
        to: GeoPoint,
        vehicle: Vehicle,
        done: (Result<List<PlannedRoute>>) -> Unit
    ) {
        io.execute {
            val result = runCatching {
                val profile = profileFor(vehicle)
                val url = "https://router.project-osrm.org/route/v1/$profile/" +
                    "${from.lon},${from.lat};${to.lon},${to.lat}" +
                    "?alternatives=true&overview=full&geometries=polyline6&steps=false"
                val root = JSONObject(httpGet(url))
                if (root.optString("code") != "Ok") {
                    throw IOException(root.optString("message", "No route found"))
                }
                val routes = root.getJSONArray("routes")
                List(routes.length()) { i ->
                    val r = routes.getJSONObject(i)
                    val pts = decodePolyline6(r.getString("geometry"))
                    val xy = IntArray(pts.size * 2)
                    for (j in pts.indices) {
                        xy[2 * j] = mercatorX(pts[j].lon)
                        xy[2 * j + 1] = mercatorY(pts[j].lat)
                    }
                    val legs = r.optJSONArray("legs")
                    val summary = if (legs != null && legs.length() > 0) {
                        legs.getJSONObject(0).optString("summary", "")
                    } else ""
                    PlannedRoute(
                        points = pts,
                        xy = xy,
                        distanceM = r.optDouble("distance", 0.0),
                        durationS = r.optDouble("duration", 0.0),
                        summary = summary
                    )
                }
            }
            main.post { done(result) }
        }
    }

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = TIMEOUT_MS
        conn.readTimeout = TIMEOUT_MS
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.setRequestProperty("Accept", "application/json")
        return conn.inputStream.bufferedReader().use { it.readText() }
    }
}

/** Decodes a Google/OSRM polyline string with 1e-6 degree precision. */
fun decodePolyline6(encoded: String): List<GeoPoint> {
    if (encoded.isEmpty()) return emptyList()
    val result = ArrayList<GeoPoint>()
    var index = 0
    val len = encoded.length
    var lat = 0
    var lon = 0

    while (index < len) {
        var b: Int
        var shift = 0
        var delta = 0
        do {
            b = encoded[index++].code - 63
            delta = delta or ((b and 0x1f) shl shift)
            shift += 5
        } while (b >= 0x20 && index < len)
        lat += if ((delta and 1) != 0) (delta shr 1).inv() else delta shr 1

        if (index >= len) break
        shift = 0
        delta = 0
        do {
            b = encoded[index++].code - 63
            delta = delta or ((b and 0x1f) shl shift)
            shift += 5
        } while (b >= 0x20 && index < len)
        lon += if ((delta and 1) != 0) (delta shr 1).inv() else delta shr 1

        result.add(GeoPoint(lat / 1e6, lon / 1e6))
    }
    return result
}

package com.example.speedometer

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Every trip and odometer in one ZIP file: an index in JSON, then each route as stored.
 * Routes are handled one at a time, so memory use does not grow with the number of trips.
 */
object TripBackup {
    private const val FORMAT = "speedometer-trips"
    private const val VERSION = 1
    private const val INDEX = "trips.json"
    private const val ROUTES = "routes/"
    private const val MAX_INDEX = 16 shl 20 // bytes; room for some 40,000 trips
    private const val MAX_ROUTE = 1 shl 20
    private const val MAX_AMOUNT = 1e10 // in any unit used here; 10 million km, for one
    const val MAX_NAME = 60 // characters

    fun write(trips: List<Trip>, odometers: Map<Vehicle, Double>, out: OutputStream, route: (Long) -> ByteArray?) {
        val zip = ZipOutputStream(out)
        zip.putNextEntry(ZipEntry(INDEX))
        val index =
            JSONObject()
                .put("format", FORMAT)
                .put("version", VERSION)
                .put("odometers", JSONObject().apply { for ((vehicle, metres) in odometers) put(vehicle.name, metres) })
                .put("trips", JSONArray().apply { for (trip in trips) put(encode(trip)) })
                .toString().toByteArray()
        if (index.size > MAX_INDEX) throw IOException("Too many trips") // it could not be restored
        zip.write(index)
        for (trip in trips) {
            val bytes = route(trip.start) ?: throw IOException("No route for ${trip.start}")
            zip.putNextEntry(ZipEntry("$ROUTES${trip.start}"))
            zip.write(bytes)
        }
        zip.finish()
    }

    private fun encode(t: Trip) = JSONObject()
        .put("start", t.start)
        .put("duration", t.duration)
        .put("distance", t.distance)
        .put("maxSpeed", t.maxSpeed.toDouble())
        .put("vehicle", t.vehicle.name)
        .put("climb", t.climb?.toDouble()) // null leaves it out
        .put("name", t.name)
        .put("highDetail", t.stats.highDetail)
        .put("mountMode", t.stats.mountMode.name)
        .put("brakeMs", t.stats.brakeMs)
        .put("accelMs", t.stats.accelMs)
        .put("brakeCount", t.stats.brakeCount)
        .put("longestBrake", t.stats.longestBrakeDist)
        .put("maxAccelG", t.stats.maxAccelG.toDouble())
        .put("maxBrakeG", t.stats.maxBrakeG.toDouble())
        .put("maxLatG", t.stats.maxLatG.toDouble())

    private fun decode(o: JSONObject) = Trip(
        start = o.getLong("start"),
        duration = o.getLong("duration").also { require(it >= 0) },
        distance = o.amount("distance"),
        maxSpeed = o.amount("maxSpeed").toFloat(),
        vehicle = Vehicle.valueOf(o.getString("vehicle")),
        stats = TripStats(
            highDetail = o.getBoolean("highDetail"),
            mountMode = MountMode.valueOf(o.getString("mountMode")),
            brakeMs = o.getLong("brakeMs"),
            accelMs = o.getLong("accelMs"),
            brakeCount = o.getInt("brakeCount"),
            longestBrakeDist = o.amount("longestBrake"),
            maxAccelG = o.amount("maxAccelG").toFloat(),
            maxBrakeG = o.amount("maxBrakeG").toFloat(),
            maxLatG = o.amount("maxLatG").toFloat()
        ),
        climb = if (o.has("climb")) o.amount("climb").toFloat() else null,
        name = if (o.isNull("name")) null else o.getString("name").take(MAX_NAME)
    )

    private fun JSONObject.amount(key: String) = getDouble(key).also { require(it in 0.0..MAX_AMOUNT) } // nor NaN

    /** Reads a backup. Throws an [IOException] as soon as something in it is not as [write] left it. */
    class Reader(input: InputStream) {
        private val zip = ZipInputStream(input)

        /** By start time. */
        val trips: Map<Long, Trip>
        val odometers: Map<Vehicle, Double>

        init {
            if (nextName() != INDEX) throw IOException("Not a backup")
            val index = checked { JSONObject(String(readEntry(MAX_INDEX))) }
            if (index.optString("format") != FORMAT || index.optInt("version") != VERSION) throw IOException("Unknown format")
            trips = checked {
                val list = index.getJSONArray("trips")
                List(list.length()) { decode(list.getJSONObject(it)) }.associateBy { it.start }
            }
            odometers = checked {
                val all = index.getJSONObject("odometers")
                Vehicle.entries.filter { all.has(it.name) }.associateWith { all.amount(it.name) }
            }
        }

        /** Goes through the routes once, each with its trip. What came before a failure must be undone. */
        fun forEachRoute(action: (Trip, ByteArray) -> Unit) {
            val missing = trips.keys.toMutableSet()
            while (missing.isNotEmpty()) {
                val name = nextName() ?: throw IOException("${missing.size} routes missing")
                val start = name.removePrefix(ROUTES).toLongOrNull()
                if (start == null || !missing.remove(start)) throw IOException("Unexpected entry")
                val bytes = readEntry(MAX_ROUTE)
                if (!Route.isRoute(bytes)) throw IOException("Damaged route")
                action(trips.getValue(start), bytes)
            }
        }

        private fun nextName(): String? = try {
            zip.nextEntry?.name
        } catch (e: IllegalArgumentException) { // a name that is not text
            throw IOException(e)
        }

        private fun readEntry(limit: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = zip.read(buffer)
                if (n < 0) return out.toByteArray()
                out.write(buffer, 0, n)
                if (out.size() > limit) throw IOException("Entry too large")
            }
        }

        private inline fun <T> checked(read: () -> T): T = try {
            read()
        } catch (e: JSONException) {
            throw IOException(e)
        } catch (e: IllegalArgumentException) { // a name or number out of range
            throw IOException(e)
        } catch (e: VirtualMachineError) { // made to be too deep or too big to take in
            throw IOException(e)
        }
    }
}

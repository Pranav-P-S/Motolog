package com.example.speedometer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

private const val START = 1_700_000_000_000L // 2023-11-14T22:13:20Z

private fun sampleRoute() = Route().apply {
    add(mercatorX(76.2673), mercatorY(9.9312), 0f, 0, distanceM = 0.0, clockMs = 0, height = 12.5f)
    add(mercatorX(76.2683), mercatorY(9.9322), 10f, 15_000, 0.12f, -0.05f, 156.0, clockMs = 75_000)
}

class TripExportTest {
    private fun export(format: TripExport, route: Route, name: String = "Ride") =
        StringBuilder().also { format.write(START, route, name, it) }.toString()

    @Test
    fun `gpx holds places, heights and real times`() {
        val xml = export(TripExport.GPX, sampleRoute(), "Fish & <chips>\u0007")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
        assertEquals("Fish & <chips> ", doc.getElementsByTagName("name").item(0).textContent)
        val points = doc.getElementsByTagName("trkpt")
        assertEquals(2, points.length)
        val second = points.item(1) as Element
        assertEquals(9.9322, second.getAttribute("lat").toDouble(), 1e-6)
        assertEquals(76.2683, second.getAttribute("lon").toDouble(), 1e-6)
        assertEquals("2023-11-14T22:14:35Z", second.getElementsByTagName("time").item(0).textContent)
        assertEquals("12.5", (points.item(0) as Element).getElementsByTagName("ele").item(0).textContent)
        assertEquals(0, second.getElementsByTagName("ele").length) // unknown there, so left out
    }

    @Test
    fun `csv uses points whatever the language`() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            val lines = export(TripExport.CSV, sampleRoute()).trim().lines()
            assertEquals(3, lines.size)
            assertEquals(lines[0].split(',').size, lines[2].split(',').size)
            assertTrue(lines[2], lines[2].startsWith("2023-11-14T22:14:35Z,9.932"))
            assertTrue(lines[2], lines[2].endsWith(",,156.0,36.0,0.120,-0.050"))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `every csv cell is a number or a time, so no spreadsheet runs it`() {
        val route = Route().apply {
            repeat(50) { add(mercatorX(-70.5 - it), mercatorY(-33.4), it * 1f, it * 1000L, -0.4f, 0.3f, it * 9.0, height = -2.5f) }
        }
        val before = Locale.getDefault()
        try {
            for (language in listOf("ar-EG", "fa-IR", "hi-IN-u-nu-deva", "de-DE")) {
                Locale.setDefault(Locale.forLanguageTag(language))
                val cells = export(TripExport.CSV, route, "=HYPERLINK(\"x\")").trim().lines().drop(1).flatMap { it.split(',') }
                assertEquals(400, cells.size)
                for (cell in cells) assertTrue(cell, cell.matches(Regex("-?[0-9]+(\\.[0-9]+)?|[0-9T:.-]+Z")))
                assertTrue(export(TripExport.GPX, route).contains("lat=\"-33."))
            }
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `any name makes sound gpx`() {
        val xml = export(TripExport.GPX, sampleRoute(), "a]]>\uFFFE\uFFFF\u0000\n\"' \uD83D\uDEB2")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream())
        assertEquals("a]]>    \"' \uD83D\uDEB2", doc.getElementsByTagName("name").item(0).textContent)
    }

    @Test
    fun `a low data trip has only its places`() {
        val low = Route.fromBytes(sampleRoute().toLowDataBytes())
        assertFalse("<time>" in export(TripExport.GPX, low).substringAfter("<trkseg>"))
        assertTrue(export(TripExport.CSV, low).lines()[1].matches(Regex(",[\\d.]+,[\\d.]+,,,,,")))
    }
}

class RouteFormatTest {
    @Test
    fun `heights and clock survive a round trip`() {
        val copy = Route.fromBytes(sampleRoute().toBytes())
        assertEquals(12.5f, copy.height(0))
        assertNull(copy.height(1))
        assertEquals(75_000L, copy.clockMs(1))
        assertEquals(15_000L, copy.elapsedMs(1))
    }

    @Test
    fun `a route saved by version 1_2 still opens, and saves as it was`() {
        val old = ByteBuffer.allocate(12 + 22).putInt(0x4D4C5432).putInt(1).putInt(1)
            .putInt(5).putInt(6).putShort(1234).putShort(100).putShort(-100).putInt(7000).putFloat(42f).array()
        val route = Route.fromBytes(old)
        assertEquals(1, route.size)
        assertEquals(12.34f, route.speed(0), 0.001f)
        assertEquals(7000L, route.clockMs(0))
        assertNull(route.height(0))
        assertArrayEquals(old, route.toBytes())
    }

    @Test
    fun `a false point count is not trusted`() {
        val bytes = ByteBuffer.allocate(40).putInt(0x4D4C5432).putInt(2).putInt(Int.MAX_VALUE).array()
        assertFalse(Route.fromBytes(bytes).hasTelemetry)
    }

    @Test
    fun `only whole routes of a known format pass`() {
        val full = sampleRoute().toBytes()
        for (good in listOf(full, sampleRoute().toLowDataBytes(), ByteArray(0))) assertTrue(Route.isRoute(good))
        val newer = full.clone().also { it[7] = 3 }
        for (bad in listOf(full.copyOf(full.size - 1), full + 0, newer, ByteArray(7))) assertFalse(Route.isRoute(bad))
    }

    @Test
    fun `mercator can be undone`() {
        for (lat in listOf(-60.0, -33.9, 0.0, 9.9312, 71.2)) assertEquals(lat, latitude(mercatorY(lat)), 1e-6)
        for (lon in listOf(-179.0, 0.0, 76.2673)) assertEquals(lon, longitude(mercatorX(lon)), 1e-6)
    }
}

class TripBackupTest {
    private val trips = listOf(
        Trip(START, 60_000, 900.0, 20f, Vehicle.MOTORBIKE, TripStats(brakeMs = 5, maxLatG = 0.5f), climb = 31.5f, name = "Home"),
        Trip(START + 1, 1000, 15.0, 2f, Vehicle.BICYCLE)
    )
    private val routes = mapOf(START to sampleRoute().toBytes(), START + 1 to sampleRoute().toLowDataBytes())

    private fun backup() = ByteArrayOutputStream().also {
        TripBackup.write(trips, mapOf(Vehicle.CAR to 5.0, Vehicle.MOTORBIKE to 12_345_678.9), it, routes::get)
    }.toByteArray()

    private fun zip(name: String, text: String) = zip(name to text.toByteArray())

    private fun zip(vararg entries: Pair<String, ByteArray>) = ByteArrayOutputStream().also {
        ZipOutputStream(it).apply {
            for ((name, bytes) in entries) {
                putNextEntry(ZipEntry(name))
                write(bytes)
            }
            finish()
        }
    }.toByteArray()

    private fun index() = ZipInputStream(backup().inputStream()).run {
        nextEntry
        readBytes()
    }

    private fun readAll(bytes: ByteArray) = read(bytes).forEachRoute { _, _ -> }

    private fun read(bytes: ByteArray) = TripBackup.Reader(ByteArrayInputStream(bytes))

    @Test
    fun `everything comes back`() {
        val reader = read(backup())
        assertEquals(mapOf(Vehicle.CAR to 5.0, Vehicle.MOTORBIKE to 12_345_678.9), reader.odometers)
        val got = mutableMapOf<Long, ByteArray>()
        reader.forEachRoute { trip, bytes -> got[trip.start] = bytes }
        assertEquals(routes.keys, got.keys)
        for ((start, bytes) in routes) assertArrayEquals(bytes, got[start])

        val home = reader.trips.getValue(START)
        assertEquals("Home", home.name)
        assertEquals(31.5f, home.climb)
        assertEquals(900.0, home.distance, 0.0)
        assertEquals(60_000, home.duration)
        assertEquals(20f, home.maxSpeed)
        assertEquals(Vehicle.MOTORBIKE, home.vehicle)
        assertEquals(trips[0].stats, home.stats)
        val ride = reader.trips.getValue(START + 1)
        assertNull(ride.name)
        assertNull(ride.climb)
    }

    @Test
    fun `other files are refused`() {
        val index = """{"format":"speedometer-trips","version":1,"odometers":{},"trips":[%s]}"""
        for (bytes in listOf(
            ByteArray(0), "hello".toByteArray(), zip("other.txt", "x"), zip("trips.json", "not json"),
            zip("trips.json", "{}"), zip("trips.json", index.replace(":1,", ":2,").format("")),
            zip("trips.json", index.format("""{"start":1}""")), zip("trips.json", index.replace("{}", """{"CAR":-1}""").format(""))
        )) assertThrows(IOException::class.java) { read(bytes) }
        assertTrue(read(zip("trips.json", index.format(""))).trips.isEmpty())
    }

    @Test
    fun `a cut off file is noticed wherever it ends`() {
        val bytes = backup()
        // The list of contents at the end repeats what came before, so losing some of that loses nothing.
        val end = String(bytes, Charsets.ISO_8859_1).indexOf("PK\u0001\u0002")
        for (size in 0..<end - 16) assertThrows("$size", IOException::class.java) { readAll(bytes.copyOf(size)) }
    }

    @Test
    fun `a changed byte never gets through as a different trip`() {
        val bytes = backup()
        for (i in bytes.indices) {
            val got = mutableMapOf<Long, ByteArray>()
            try {
                read(bytes.clone().also { it[i] = (it[i] + 1).toByte() }).forEachRoute { trip, route -> got[trip.start] = route }
            } catch (e: IOException) {
                continue
            }
            assertEquals(routes.keys, got.keys)
            for ((start, route) in routes) assertArrayEquals(route, got[start])
        }
    }

    @Test
    fun `missing, repeated, foreign and oversized routes are refused`() {
        val first = "routes/$START" to routes.getValue(START)
        val second = "routes/${START + 1}" to routes.getValue(START + 1)
        readAll(zip("trips.json" to index(), first, second))
        for (entries in listOf(
            listOf(first), listOf(first, first, second), listOf(first, "routes/5" to second.second), listOf("../evil" to second.second, first, second),
            listOf(first, second.first to ByteArray(13)), listOf(first, second.first to ByteArray(3 shl 20))
        )) assertThrows(IOException::class.java) { readAll(zip("trips.json" to index(), *entries.toTypedArray())) }
    }

    @Test
    fun `a hostile index fails safely`() {
        fun index(trips: String) = zip("trips.json", """{"format":"speedometer-trips","version":1,"odometers":{},"trips":$trips}""")
        assertThrows(IOException::class.java) { read(index("[".repeat(1_000_000))) }
        assertThrows(IOException::class.java) { read(index("[]" + " ".repeat(17 shl 20))) }
        val good = String(index()).substringAfter("\"trips\":").substringBeforeLast("]") + "]"
        for ((from, to) in listOf("900" to "1e300", "900" to "-1", "MOTORBIKE" to "ROCKET", "60000" to "-5")) {
            assertTrue(from in good)
            assertThrows("$from $to", IOException::class.java) { read(index(good.replaceFirst(from, to))) }
        }
        assertEquals(60, read(index(good.replace("Home", "x".repeat(100_000)))).trips.getValue(START).name!!.length)
    }

    @Test
    fun `a backup without one of its routes is not written`() {
        assertThrows(IOException::class.java) { TripBackup.write(trips, emptyMap(), ByteArrayOutputStream()) { null } }
    }
}

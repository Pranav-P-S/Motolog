package com.example.speedometer

import java.time.Instant
import java.util.Locale

/** Writes trips in formats other apps read. Always metric and in UTC, whatever the display units. */
enum class TripExport(val extension: String, val mime: String) {
    /** For Strava, Google Earth, OsmAnd and the like. */
    GPX("gpx", "application/gpx+xml") {
        override fun write(start: Long, route: Route, name: String, out: Appendable) {
            out.append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
            out.append("""<gpx version="1.1" creator="Speedometer" xmlns="http://www.topografix.com/GPX/1/1">""").append('\n')
            out.append("<metadata><time>${Instant.ofEpochMilli(start)}</time></metadata>\n")
            out.append("<trk><name>${escape(name)}</name><trkseg>\n")
            for (i in 0 until route.size) {
                out.append("""<trkpt lat="${degrees(latitude(route.y(i)))}" lon="${degrees(longitude(route.x(i)))}">""")
                route.height(i)?.let { out.append("<ele>${decimal(it.toDouble(), 1)}</ele>") }
                if (route.hasTelemetry) out.append("<time>${Instant.ofEpochMilli(start + route.clockMs(i))}</time>")
                out.append("</trkpt>\n")
            }
            out.append("</trkseg></trk>\n</gpx>\n")
        }
    },

    /** For spreadsheets. */
    CSV("csv", "text/csv") {
        override fun write(start: Long, route: Route, name: String, out: Appendable) {
            out.append("time,latitude,longitude,altitude_m,distance_m,speed_kmh,acceleration_g,cornering_g\r\n")
            for (i in 0 until route.size) {
                val detail = route.hasTelemetry
                val cells = listOf(
                    if (detail) Instant.ofEpochMilli(start + route.clockMs(i)).toString() else "",
                    degrees(latitude(route.y(i))),
                    degrees(longitude(route.x(i))),
                    route.height(i)?.let { decimal(it.toDouble(), 1) } ?: "",
                    if (detail) decimal(route.distanceM(i), 1) else "",
                    if (detail) decimal(route.speed(i) * 3.6, 1) else "",
                    if (detail) decimal(route.longG(i).toDouble(), 3) else "",
                    if (detail) decimal(route.latG(i).toDouble(), 3) else ""
                )
                cells.joinTo(out, ",").append("\r\n")
            }
        }
    };

    /** [start] is when the trip began, in epoch ms. */
    abstract fun write(start: Long, route: Route, name: String, out: Appendable)
}

// Files need a decimal point even where the phone's language writes a comma.
private fun decimal(value: Double, places: Int) = String.format(Locale.ROOT, "%.${places}f", value)

private fun degrees(value: Double) = decimal(value, 7)

private fun escape(text: String) = buildString {
    for (c in text) when {
        c == '&' -> append("&amp;")
        c == '<' -> append("&lt;")
        c == '>' -> append("&gt;")
        c < ' ' || c == '\uFFFE' || c == '\uFFFF' -> append(' ') // not allowed in XML
        else -> append(c)
    }
}

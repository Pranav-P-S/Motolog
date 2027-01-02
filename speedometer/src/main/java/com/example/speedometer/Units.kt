package com.example.speedometer

import java.text.DecimalFormat

/** Stored by ordinal: append, never reorder. The maxima are the gauge's defaults. */
enum class Vehicle(
    val label: Int, val icon: Int, private val maxKmh: Int, private val maxOther: Int,
    /** End of the engine speed scale; 0 without an engine. */
    val maxRpm: Int,
    /** Engine speeds worth recording when calibrating, idle first. */
    val calibrationRpms: List<Int>
) {
    CAR(R.string.car, R.drawable.ic_car, 240, 150, 7000, listOf(800, 2000, 3500)),
    MOTORBIKE(R.string.motorbike, R.drawable.ic_motorbike, 180, 120, 11_000, listOf(1400, 3000, 5000)),
    BICYCLE(R.string.bicycle, R.drawable.ic_bicycle, 60, 40, 0, emptyList());

    fun defaultGaugeMax(unit: SpeedUnit) = if (unit == SpeedUnit.KMH) maxKmh else maxOther
}

/** Everything is stored in SI units and converted only for display. Stored by ordinal. */
enum class SpeedUnit(
    val speed: String, val distance: String, val perMs: Float, private val metres: Double,
    val height: String, private val perMetre: Double
) {
    KMH("km/h", "km", 3.6f, 1000.0, "m", 1.0),
    MPH("mph", "mi", 2.236936f, 1609.344, "ft", 3.28084),
    KNOTS("kn", "nmi", 1.943844f, 1852.0, "ft", 3.28084);

    fun height(m: Double) = m * perMetre

    fun distance(m: Double) = m / metres

    /** Rounded down like a real odometer. The nudge keeps [toMetres] of a mile count from landing one short. */
    fun wholeDistance(m: Double) = (distance(m) + 1e-6).toInt()

    fun toMetres(distance: Int) = distance * metres
}

fun averageSpeed(metres: Double, millis: Long) = if (millis > 0) metres * 1000 / millis else 0.0

fun speedText(ms: Double, unit: SpeedUnit) = Math.round(ms * unit.perMs).toString()

private val twoDecimals = DecimalFormat("0.##") // main thread only

fun formatDistance(metres: Double, unit: SpeedUnit): String = twoDecimals.format(unit.distance(metres))

fun formatHeight(metres: Double, unit: SpeedUnit) = "${Math.round(unit.height(metres))} ${unit.height}"

/** One of eight compass points and the exact heading, such as "NE 47°". */
fun formatHeading(degrees: Float): String {
    val whole = Math.floorMod(Math.round(degrees), 360)
    return "${POINTS[(whole + 22) / 45 % 8]} $whole°"
}

/** The shorter way round from one direction to another, in degrees: negative is to the left. */
fun turn(from: Float, to: Float) = ((to - from) % 360 + 540) % 360 - 180

private val POINTS = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

fun formatDuration(millis: Long): String {
    val s = millis / 1000
    return "%02d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
}

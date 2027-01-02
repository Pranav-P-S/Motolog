package com.example.speedometer

import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * Polyline of Web-Mercator points ([WORLD] units), ready to draw without further trigonometry.
 * Optionally stores per-point telemetry (speed, cumulative elapsed ms, longitudinal G, lateral G)
 * for high-detail heatmap rendering and interactive scrubbing, and the clock and height for exports.
 * Memory is bounded: when full, every second point is dropped and [spacing] doubles.
 */
class Route private constructor(
    xy: IntArray,
    size: Int,
    private var speeds: FloatArray? = null,
    private var timesMs: IntArray? = null,
    private var longGs: FloatArray? = null,
    private var latGs: FloatArray? = null,
    private var cumDistM: FloatArray? = null,
    private var clocksMs: IntArray? = null,
    private var heights: FloatArray? = null
) {
    constructor(withTelemetry: Boolean = true) : this(
        xy = IntArray(128),
        size = 0,
        speeds = if (withTelemetry) FloatArray(64) else null,
        timesMs = if (withTelemetry) IntArray(64) else null,
        longGs = if (withTelemetry) FloatArray(64) else null,
        latGs = if (withTelemetry) FloatArray(64) else null,
        cumDistM = if (withTelemetry) FloatArray(64) else null,
        clocksMs = if (withTelemetry) IntArray(64) else null,
        heights = if (withTelemetry) FloatArray(64) else null
    )

    var size = size
        private set

    /** The points as x, y, x, y and so on. Only the first [size] pairs count. */
    var xy = xy
        private set

    /** True when per-point speed/time/G-force telemetry is present. */
    val hasTelemetry get() = speeds != null

    /** Metres to leave between points. */
    var spacing = 5.0
        private set

    fun x(i: Int) = xy[2 * i]
    fun y(i: Int) = xy[2 * i + 1]
    fun speed(i: Int): Float = speeds?.get(i) ?: 0f
    fun elapsedMs(i: Int): Long = timesMs?.get(i)?.toLong() ?: 0L
    fun longG(i: Int): Float = longGs?.get(i) ?: 0f
    fun latG(i: Int): Float = latGs?.get(i) ?: 0f
    fun distanceM(i: Int): Double = cumDistM?.get(i)?.toDouble() ?: 0.0

    /** Real time since the trip began, stops and pauses included. Older trips only know [elapsedMs]. */
    fun clockMs(i: Int): Long = clocksMs?.get(i)?.toLong() ?: elapsedMs(i)

    /** Metres above sea level, or null where it was not known. */
    fun height(i: Int): Float? = heights?.get(i)?.takeUnless { it.isNaN() }

    fun add(
        x: Int,
        y: Int,
        speed: Float = 0f,
        elapsedMs: Long = 0L,
        longG: Float = 0f,
        latG: Float = 0f,
        distanceM: Double = 0.0,
        clockMs: Long = elapsedMs,
        height: Float? = null
    ) {
        if (size == MAX_POINTS) thin()
        if (2 * size == xy.size) {
            xy = xy.copyOf(2 * xy.size)
            speeds = speeds?.copyOf(2 * speeds!!.size)
            timesMs = timesMs?.copyOf(2 * timesMs!!.size)
            longGs = longGs?.copyOf(2 * longGs!!.size)
            latGs = latGs?.copyOf(2 * latGs!!.size)
            cumDistM = cumDistM?.copyOf(2 * cumDistM!!.size)
            clocksMs = clocksMs?.copyOf(2 * clocksMs!!.size)
            heights = heights?.copyOf(2 * heights!!.size)
        }
        xy[2 * size] = x
        xy[2 * size + 1] = y
        speeds?.set(size, speed)
        timesMs?.set(size, elapsedMs.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
        longGs?.set(size, longG)
        latGs?.set(size, latG)
        cumDistM?.set(size, distanceM.toFloat())
        clocksMs?.set(size, clockMs.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
        heights?.set(size, height ?: Float.NaN)
        size++
    }

    private fun thin() {
        size /= 2
        for (i in 1 until size) {
            xy[2 * i] = xy[4 * i]
            xy[2 * i + 1] = xy[4 * i + 1]
            speeds?.let { it[i] = it[2 * i] }
            timesMs?.let { it[i] = it[2 * i] }
            longGs?.let { it[i] = it[2 * i] }
            latGs?.let { it[i] = it[2 * i] }
            cumDistM?.let { it[i] = it[2 * i] }
            clocksMs?.let { it[i] = it[2 * i] }
            heights?.let { it[i] = it[2 * i] }
        }
        spacing *= 2
    }

    /** Serializes the full route (including telemetry when present). */
    fun toBytes(): ByteArray {
        val sp = speeds ?: return toLowDataBytes()
        val tm = timesMs!!
        val lg = longGs!!
        val lt = latGs!!
        val cd = cumDistM!!
        // Header: magic (4) + version (4) + size (4) = 12 bytes
        // Per point: x (4) + y (4) + speedCmS (2) + longGmG (2) + latGmG (2) + elapsedMs (4) + distM (4) = 22 bytes,
        // and since version 2: clockMs (4) + height in half metres (2) = 28 bytes
        val clocks = clocksMs
        val high = heights
        val full = clocks != null && high != null
        val buf = ByteBuffer.allocate(12 + (if (full) 28 else 22) * size)
        buf.putInt(MAGIC_TELEMETRY)
        buf.putInt(if (full) 2 else 1)
        buf.putInt(size)
        for (i in 0 until size) {
            buf.putInt(xy[2 * i])
            buf.putInt(xy[2 * i + 1])
            buf.putShort((sp[i] * 100f).roundToInt().coerceIn(0, 65535).toShort())
            buf.putShort((lg[i] * 1000f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
            buf.putShort((lt[i] * 1000f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort())
            buf.putInt(tm[i])
            buf.putFloat(cd[i])
            if (full) {
                buf.putInt(clocks!![i])
                val h = high!![i]
                buf.putShort(if (h.isNaN()) NO_HEIGHT else (h * 2).roundToInt().coerceIn(-32767, 32767).toShort())
            }
        }
        return buf.array()
    }

    /** Serializes only (x, y) coordinates — the classic compact low-data format. */
    fun toLowDataBytes(): ByteArray =
        ByteArray(8 * size).also { ByteBuffer.wrap(it).asIntBuffer().put(xy, 0, 2 * size) }

    companion object {
        const val MAX_POINTS = 1 shl 14 // 128 KB classic, ~460 KB high detail
        private const val MAGIC_TELEMETRY = 0x4D4C5432 // "MLT2"
        private const val NO_HEIGHT = Short.MIN_VALUE

        /** Whether [bytes] are a whole route in a format this version knows. */
        fun isRoute(bytes: ByteArray): Boolean {
            val head = ByteBuffer.wrap(bytes)
            if (bytes.size < 12 || head.int != MAGIC_TELEMETRY) return bytes.size % 8 == 0
            val point = when (head.int) {
                1 -> 22L
                2 -> 28L
                else -> return false
            }
            return 12 + point * head.int == bytes.size.toLong()
        }

        fun fromBytes(bytes: ByteArray): Route {
            if (bytes.size >= 12) {
                val buf = ByteBuffer.wrap(bytes)
                val magic = buf.int
                val version = buf.int
                if (magic == MAGIC_TELEMETRY && version in 1..2) {
                    val count = buf.int
                    val full = version == 2
                    if (count >= 0 && 12 + (if (full) 28L else 22L) * count <= bytes.size) {
                        val xy = IntArray(count * 2)
                        val sp = FloatArray(count)
                        val lg = FloatArray(count)
                        val lt = FloatArray(count)
                        val tm = IntArray(count)
                        val cd = FloatArray(count)
                        val clocks = if (full) IntArray(count) else null
                        val high = if (full) FloatArray(count) else null
                        for (i in 0 until count) {
                            xy[2 * i] = buf.int
                            xy[2 * i + 1] = buf.int
                            sp[i] = (buf.short.toInt() and 0xFFFF) / 100f
                            lg[i] = buf.short / 1000f
                            lt[i] = buf.short / 1000f
                            tm[i] = buf.int
                            cd[i] = buf.float
                            clocks?.set(i, buf.int)
                            high?.set(i, buf.short.let { if (it == NO_HEIGHT) Float.NaN else it / 2f })
                        }
                        return Route(xy, count, sp, tm, lg, lt, cd, clocks, high)
                    }
                }
            }
            // Classic 8-byte (x, y) format
            val xy = IntArray(bytes.size / 8 * 2)
            ByteBuffer.wrap(bytes).asIntBuffer().get(xy)
            return Route(xy, xy.size / 2)
        }
    }
}

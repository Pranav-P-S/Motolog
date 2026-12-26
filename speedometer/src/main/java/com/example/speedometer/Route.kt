package com.example.speedometer

import java.nio.ByteBuffer

/**
 * Polyline of Web-Mercator points ([WORLD] units), ready to draw without further trigonometry.
 * Memory is bounded: when full, every second point is dropped and [spacing] doubles.
 */
class Route private constructor(private var xy: IntArray, size: Int) {
    constructor() : this(IntArray(128), 0)

    var size = size
        private set

    /** Metres to leave between points. */
    var spacing = 5.0
        private set

    fun x(i: Int) = xy[2 * i]
    fun y(i: Int) = xy[2 * i + 1]

    fun add(x: Int, y: Int) {
        if (size == MAX_POINTS) thin()
        if (2 * size == xy.size) xy = xy.copyOf(2 * xy.size)
        xy[2 * size] = x
        xy[2 * size + 1] = y
        size++
    }

    private fun thin() {
        size /= 2
        for (i in 1 until size) {
            xy[2 * i] = xy[4 * i]
            xy[2 * i + 1] = xy[4 * i + 1]
        }
        spacing *= 2
    }

    fun toBytes(): ByteArray =
        ByteArray(8 * size).also { ByteBuffer.wrap(it).asIntBuffer().put(xy, 0, 2 * size) }

    companion object {
        const val MAX_POINTS = 1 shl 14 // 128 KB

        fun fromBytes(bytes: ByteArray): Route {
            val xy = IntArray(bytes.size / 8 * 2)
            ByteBuffer.wrap(bytes).asIntBuffer().get(xy)
            return Route(xy, xy.size / 2)
        }
    }
}

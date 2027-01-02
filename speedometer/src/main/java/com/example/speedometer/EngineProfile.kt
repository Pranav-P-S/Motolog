package com.example.speedometer

import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Harmonics are counted in multiples of one engine cycle (two crank turns), which suits any engine. */
const val ORDERS = 96

/** Cycles per second of a four-stroke at this speed. A two-stroke simply shows only even orders. */
fun cycleHz(rpm: Float) = rpm / 120

private fun audible(hz: Float) =
    (hz / EngineSpectrum.HZ_PER_BIN).roundToInt() in EngineSpectrum.FIRST_BIN until EngineSpectrum.BINS - 1

/** Prominence at a frequency, forgiving half a bin either way; NaN outside the analysed band. */
private fun FloatArray.at(hz: Float): Float {
    if (!audible(hz)) return Float.NaN
    val k = hz / EngineSpectrum.HZ_PER_BIN
    val i = k.roundToInt()
    return if (k > i) maxOf(this[i], this[i + 1]) else maxOf(this[i], this[i - 1])
}

/** How the engine sounds at one known speed: the prominence of each order, NaN where it could not be heard. */
class EngineSample(val rpm: Float, val orders: FloatArray)

sealed interface Calibration {
    class Heard(val sample: EngineSample) : Calibration
    object TooFaint : Calibration
    object Unsteady : Calibration
}

/** Learns one [EngineSample] from sound recorded while the rider holds a speed read off the dashboard. */
fun calibrate(sound: FloatArray, statedRpm: Float): Calibration {
    val spectrum = EngineSpectrum()
    val blocks = (0..sound.size - EngineSpectrum.SIZE step EngineSpectrum.SIZE / 4).map { spectrum.analyse(sound, it) }
    if (blocks.isEmpty()) return Calibration.TooFaint
    val mean = FloatArray(EngineSpectrum.BINS) { k -> blocks.sumOf { it[k].toDouble() }.toFloat() / blocks.size }

    // Dashboards are a few percent off and hands are not steady, so find the exact speed nearby.
    val rpm = candidates(statedRpm).maxBy { fit(mean, it) }
    if (fit(mean, rpm) < MIN_FIT || harmonics(mean, rpm) < MIN_HARMONICS) return Calibration.TooFaint
    val perBlock = blocks.map { block -> candidates(rpm).maxBy { fit(block, it) } }.sorted()
    val spread = perBlock[perBlock.size * 4 / 5] - perBlock[perBlock.size / 5]
    if (spread > MAX_SPREAD * rpm) return Calibration.Unsteady
    return Calibration.Heard(EngineSample(rpm, FloatArray(ORDERS) { mean.at((it + 1) * cycleHz(rpm)) }))
}

private fun candidates(rpm: Float) = (-30..30).map { rpm * (1 + it * 0.002f) }

/**
 * How clearly the sound repeats at this engine speed. Cylinders that fire evenly leave only every second, third or
 * eighth order, so each spacing is tried alone: together, the unused orders would let a wrong speed score by chance.
 */
internal fun fit(spectrum: FloatArray, rpm: Float): Float = SPACINGS.maxOf { spacing ->
    var sum = 0f
    var n = 0
    for (order in spacing..ORDERS step spacing) {
        val on = spectrum.at(order * cycleHz(rpm))
        val beside = spectrum.at((order + 0.5f * spacing) * cycleHz(rpm))
        if (on.isNaN() || beside.isNaN()) continue
        sum += on - beside
        n++
    }
    if (n < 3) 0f else sum / sqrt(n.toFloat())
}

/** How many orders stand out at this engine speed. An engine has several; a horn, whistle or hum has one or two. */
private fun harmonics(spectrum: FloatArray, rpm: Float): Int = SPACINGS.maxOf { spacing ->
    (spacing..ORDERS step spacing).count { order ->
        spectrum.at(order * cycleHz(rpm)) - spectrum.at((order + 0.5f * spacing) * cycleHz(rpm)) > CLEAR
    }
}

private val SPACINGS = intArrayOf(1, 2, 3, 4, 5, 6, 8)
private const val MIN_FIT = 0.6f
private const val MIN_HARMONICS = 3
private const val CLEAR = 1f // e times the power of the gap beside it
private const val MAX_SPREAD = 0.05f

/** What to listen for at every engine speed, pieced together from the calibrated ones. */
class EngineProfile(samples: List<EngineSample>) {
    val samples = samples.sortedBy { it.rpm }

    private val average = FloatArray(ORDERS) { o -> mean(this.samples.map { it.orders[o] }) }.also { all ->
        // Orders never heard, such as high ones at high speed only, repeat the pattern of those that were.
        for (o in all.indices) if (all[o].isNaN()) {
            all[o] = mean(all.indices.filter { it % 4 == o % 4 && it < o }.map { all[it] }).takeUnless { it.isNaN() } ?: 0f
        }
    }

    /** Expected prominence of each order at [rpm]. */
    fun orders(rpm: Float): FloatArray {
        val above = samples.indexOfFirst { it.rpm >= rpm }.let { if (it < 0) samples.lastIndex else it }
        val below = if (samples[above].rpm > rpm && above > 0) above - 1 else above
        val a = samples[below]
        val b = samples[above]
        val part = if (a === b) 0f else ln(rpm / a.rpm) / ln(b.rpm / a.rpm)
        return FloatArray(ORDERS) {
            val near = when {
                a.orders[it].isNaN() -> b.orders[it]
                b.orders[it].isNaN() -> a.orders[it]
                else -> a.orders[it] + part * (b.orders[it] - a.orders[it])
            }
            if (near.isNaN()) average[it] else (near + average[it]) / 2
        }
    }

    /**
     * Whether the recordings can be of one engine. Its firing order is the same at every speed, so if the loud
     * orders differ, one of the speeds was mistyped.
     */
    val consistent get() = samples.all { a -> samples.all { b -> similarity(a, b) >= MIN_SIMILARITY } }

    fun encode() = samples.joinToString(";", prefix = "1;") { s ->
        "${s.rpm}:" + s.orders.joinToString("") {
            "%02x".format(if (it.isNaN()) 255 else (it / EngineSpectrum.CEILING * 254).roundToInt().coerceIn(0, 254))
        }
    }

    companion object {
        /** Null if [text] is not a profile this version understands. */
        fun decode(text: String): EngineProfile? = try {
            val parts = text.split(';')
            require(parts[0] == "1" && parts.size > 1)
            EngineProfile(parts.drop(1).map { part ->
                val (rpm, hex) = part.split(':')
                require(hex.length == 2 * ORDERS)
                EngineSample(rpm.toFloat(), FloatArray(ORDERS) {
                    val v = hex.substring(2 * it, 2 * it + 2).toInt(16)
                    if (v == 255) Float.NaN else v * EngineSpectrum.CEILING / 254
                })
            })
        } catch (e: RuntimeException) { // malformed in any way
            null
        }

        internal fun similarity(a: EngineSample, b: EngineSample): Float {
            var both = 0f
            var ofA = 0f
            var ofB = 0f
            for (o in 0 until ORDERS) {
                val x = a.orders[o]
                val y = b.orders[o]
                if (x.isNaN() || y.isNaN()) continue
                both += x * y
                ofA += x * x
                ofB += y * y
            }
            return both / sqrt(ofA * ofB).coerceAtLeast(1e-6f)
        }

        private const val MIN_SIMILARITY = 0.45f

        private fun mean(values: List<Float>): Float = values.filterNot { it.isNaN() }.let {
            if (it.isEmpty()) Float.NaN else it.sum() / it.size
        }
    }
}

/**
 * Follows the engine speed from block to block. Every speed on a fine scale is scored by how well the sound
 * matches the profile there, and a jump costs more the further it goes, so one noisy moment cannot carry it off.
 */
class RpmTracker(val profile: EngineProfile) {
    private val templates = Array(STEPS) { i ->
        val rpm = rpmAt(i)
        val w = profile.orders(rpm)
        var norm = 0f
        for (o in w.indices) {
            if (!audible((o + 1) * cycleHz(rpm))) w[o] = 0f
            norm += w[o] * w[o]
        }
        val length = sqrt(norm)
        if (length > 0) for (o in w.indices) w[o] /= length
        w
    }
    private val belief = FloatArray(STEPS)
    private val scores = FloatArray(STEPS)
    private var following = false

    /** How well the best speed explains the last block, 0 to about 1. */
    var match = 0f
        private set

    /** Takes one spectrum and returns the engine speed, or null when the engine cannot be made out. */
    fun add(spectrum: FloatArray): Float? {
        score(spectrum)
        for (i in 1 until STEPS) belief[i] = maxOf(belief[i], belief[i - 1] - JUMP)
        for (i in STEPS - 2 downTo 0) belief[i] = maxOf(belief[i], belief[i + 1] - JUMP)
        var best = 0
        for (i in 0 until STEPS) {
            belief[i] = FADE * belief[i] + scores[i]
            if (belief[i] > belief[best]) best = i
        }
        val top = belief[best]
        for (i in 0 until STEPS) belief[i] -= top
        // The belief lags a little; the block itself knows the exact speed.
        val near = (maxOf(0, best - NEAR)..minOf(STEPS - 1, best + NEAR)).maxBy { scores[it] }
        match += 0.4f * (scores[near] - match)
        // Hard acceleration smears the harmonics, so less is asked of a speed already being followed.
        following = match >= if (following) KEEP_MATCH else MIN_MATCH
        return if (following) rpmAt(near) else null
    }

    /** The best speed for one spectrum on its own. */
    fun single(spectrum: FloatArray): Float {
        score(spectrum)
        return rpmAt(scores.indices.maxBy { scores[it] })
    }

    /** Cosine similarity between the sound and the profile at each speed. Penalises unexplained harmonics too. */
    private fun score(spectrum: FloatArray) {
        var energy = 0f
        for (v in spectrum) energy += v * v
        val length = sqrt(energy / PEAK_WIDTH).coerceAtLeast(1e-3f)
        for (i in 0 until STEPS) {
            val w = templates[i]
            val step = cycleHz(rpmAt(i))
            var sum = 0f
            for (o in w.indices) if (w[o] > 0) {
                // Noise fills the gaps between harmonics as readily as the harmonics, and so cancels out. So do the
                // harmonics of an engine at half the speed.
                val beside = spectrum.at((o + 1.5f) * step)
                sum += w[o] * (spectrum.at((o + 1) * step) - if (beside.isNaN()) 0f else beside)
            }
            scores[i] = sum / length
        }
    }

    companion object {
        const val MIN_RPM = 600f
        const val MAX_RPM = 16_000f
        private const val RATIO = 1.003f
        private val STEPS = (ln(MAX_RPM / MIN_RPM) / ln(RATIO)).toInt()
        private val SCALE = FloatArray(STEPS + 1).also {
            var rpm = MIN_RPM
            for (i in it.indices) {
                it[i] = rpm
                rpm *= RATIO
            }
        }
        private const val JUMP = 0.004f // per step of 0.3 %
        private const val FADE = 0.8f
        private const val NEAR = 6 // steps
        private const val PEAK_WIDTH = 2.5f // bins one harmonic fills
        private const val MIN_MATCH = 0.5f // wind alone reaches 0.48
        private const val KEEP_MATCH = 0.44f

        private fun rpmAt(i: Int) = SCALE[i]
    }
}

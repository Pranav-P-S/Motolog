package com.example.speedometer

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sin

/** Engine sound is analysed at this rate: an integer fraction of 44.1 kHz, which every phone records. */
const val DECIMATION = 5
const val MIC_RATE = 44_100
const val SOUND_RATE = MIC_RATE / DECIMATION

/** Low-passes and thins the microphone's samples to [SOUND_RATE]. Keeps its state between blocks. */
class Decimator {
    private val taps = FloatArray(TAPS).also { h ->
        val middle = (TAPS - 1) / 2.0
        for (i in h.indices) {
            val t = i - middle
            val sinc = if (t == 0.0) 2 * CUTOFF else sin(2 * PI * CUTOFF * t) / (PI * t)
            h[i] = (sinc * (0.54 - 0.46 * cos(2 * PI * i / (TAPS - 1)))).toFloat()
        }
        val sum = h.sum()
        for (i in h.indices) h[i] /= sum
    }
    private val recent = FloatArray(TAPS)
    private var at = 0
    private var phase = 0

    /** Writes the thinned samples to [out] and returns how many. */
    fun run(input: ShortArray, count: Int, out: FloatArray): Int {
        var n = 0
        for (i in 0 until count) {
            recent[at] = input[i] / 32768f
            at = (at + 1) % TAPS
            if (++phase == DECIMATION) {
                phase = 0
                var sum = 0f
                var j = at
                for (tap in taps) {
                    sum += tap * recent[j]
                    if (++j == TAPS) j = 0
                }
                out[n++] = sum
            }
        }
        return n
    }

    private companion object {
        const val TAPS = 61
        const val CUTOFF = 0.07 // of the microphone rate: about 3.1 kHz, far above what is analysed
    }
}

/**
 * Turns a block of sound into how far each frequency stands out from its surroundings.
 * Wind, tyres and traffic are broad, so they set the surroundings and vanish; engine harmonics are narrow and stay.
 */
class EngineSpectrum {
    private val window = FloatArray(SIZE) { (0.5 - 0.5 * cos(2 * PI * it / SIZE)).toFloat() }
    private val cosines = FloatArray(SIZE / 2) { cos(2 * PI * it / SIZE).toFloat() }
    private val sines = FloatArray(SIZE / 2) { -sin(2 * PI * it / SIZE).toFloat() }
    private val re = FloatArray(SIZE)
    private val im = FloatArray(SIZE)
    private val power = FloatArray(BINS + REACH)
    private val floors = FloatArray(BINS / FLOOR_STEP + 2)
    private val sorted = FloatArray(2 * REACH + 1)

    /** Loudness of the last block, 0 to 1. */
    var loudness = 0f
        private set

    /** Prominence per bin, 0 (background) to [CEILING], of [SIZE] samples of [sound] from [from]. */
    fun analyse(sound: FloatArray, from: Int, out: FloatArray = FloatArray(BINS)): FloatArray {
        var energy = 0f
        for (i in 0 until SIZE) {
            val s = sound[from + i]
            energy += s * s
            re[i] = s * window[i]
            im[i] = 0f
        }
        loudness = kotlin.math.sqrt(energy / SIZE)
        transform()
        for (k in power.indices) power[k] = re[k] * re[k] + im[k] * im[k] + 1e-12f
        for (i in floors.indices) floors[i] = ln(floorAround((i * FLOOR_STEP).coerceAtMost(power.size - 1)))
        for (k in out.indices) {
            val i = k / FLOOR_STEP
            val part = (k % FLOOR_STEP) / FLOOR_STEP.toFloat()
            val floor = floors[i] + part * (floors[i + 1] - floors[i])
            out[k] = if (k < FIRST_BIN) 0f else (ln(power[k]) - floor - MARGIN).coerceIn(0f, CEILING)
        }
        return out
    }

    /** A low percentile of the neighbourhood: peaks, however many, do not raise it. */
    private fun floorAround(k: Int): Float {
        val from = maxOf(FIRST_BIN, k - REACH)
        val to = minOf(power.size, maxOf(k, FIRST_BIN) + REACH)
        System.arraycopy(power, from, sorted, 0, to - from)
        sorted.sort(0, to - from)
        return sorted[(to - from) * 2 / 5]
    }

    /** In-place radix-2 Fourier transform. */
    private fun transform() {
        var j = 0
        for (i in 1 until SIZE) {
            var bit = SIZE shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val r = re[i]; re[i] = re[j]; re[j] = r
                val m = im[i]; im[i] = im[j]; im[j] = m
            }
        }
        var half = 1
        while (half < SIZE) {
            val stride = SIZE / (2 * half)
            for (start in 0 until SIZE step 2 * half) for (k in 0 until half) {
                val c = cosines[k * stride]
                val s = sines[k * stride]
                val a = start + k
                val b = a + half
                val r = re[b] * c - im[b] * s
                val m = re[b] * s + im[b] * c
                re[b] = re[a] - r
                im[b] = im[a] - m
                re[a] += r
                im[a] += m
            }
            half *= 2
        }
    }

    companion object {
        const val SIZE = 4096 // 0.46 s
        const val HZ_PER_BIN = SOUND_RATE.toFloat() / SIZE
        const val BINS = 560 // up to 1.2 kHz
        const val CEILING = 4f
        const val FIRST_BIN = 12 // 26 Hz; phone microphones hear nothing below
        private const val REACH = 40 // bins either side that count as surroundings
        private const val FLOOR_STEP = 8
        private const val MARGIN = 1.2f // noise alone rarely exceeds its surroundings by this much (natural log)
    }
}

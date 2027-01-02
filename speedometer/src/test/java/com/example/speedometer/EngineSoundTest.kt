package com.example.speedometer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** Cylinders as the crank angles (0 to 1 of a cycle) at which they fire. */
private enum class Engine(vararg val firing: Double) {
    SINGLE(0.0),
    TWIN_270(0.0, 0.375),
    V_TWIN(0.0, 0.5625),
    PARALLEL_TWIN(0.0, 0.5),
    TRIPLE(0.0, 1 / 3.0, 2 / 3.0),
    FOUR(0.0, 0.25, 0.5, 0.75)
}

/**
 * Exhaust pulses through two pipe resonances and a phone microphone that is deaf below 90 Hz, plus wind.
 * A stand-in for real recordings: it proves the method, not the accuracy on the road.
 */
private class Synth(private val engine: Engine, seed: Long) {
    private val random = Random(seed)
    private val strength = engine.firing.map { 1 + 0.15 * random.nextGaussian() }

    /** [wind] is the noise's level relative to the engine's. */
    fun play(seconds: Double, wind: Double, rpm: (Double) -> Double): FloatArray {
        val n = (seconds * SOUND_RATE).toInt()
        val sound = DoubleArray(n)
        var phase = random.nextDouble()
        val pipes = listOf(Pipe(190.0, 0.985), Pipe(620.0, 0.97))
        var pulse = 0.0
        for (i in 0 until n) {
            val before = phase
            phase += rpm(i / SOUND_RATE.toDouble()) / 120 / SOUND_RATE
            for ((c, at) in engine.firing.withIndex()) {
                if (Math.floor(phase - at) > Math.floor(before - at)) pulse += strength[c] * (1 + 0.08 * random.nextGaussian())
            }
            pulse *= exp(-1 / (0.0015 * SOUND_RATE))
            val gas = pulse * (1 + 0.3 * random.nextGaussian())
            sound[i] = gas + pipes.sumOf { it.run(gas) }
        }
        highPass(sound)
        val noise = DoubleArray(n)
        var brown = 0.0
        for (i in 0 until n) {
            brown = 0.97 * brown + random.nextGaussian()
            noise[i] = brown + random.nextGaussian()
        }
        highPass(noise)
        val a = 0.1 / level(sound)
        val b = 0.1 * wind / level(noise)
        return FloatArray(n) { (a * sound[it] + b * noise[it]).toFloat() }
    }

    private fun level(x: DoubleArray) = sqrt(x.sumOf { it * it } / x.size)

    private fun highPass(x: DoubleArray) {
        val k = exp(-2 * PI * 90 / SOUND_RATE)
        var low = 0.0
        for (i in x.indices) {
            low = k * low + (1 - k) * x[i]
            x[i] -= low
        }
    }

    private class Pipe(hz: Double, private val q: Double) {
        private val c = 2 * q * cos(2 * PI * hz / SOUND_RATE)
        private var a = 0.0
        private var b = 0.0
        fun run(x: Double): Double {
            val y = (1 - q) * 4 * x + c * a - q * q * b
            b = a
            a = y
            return y
        }
    }
}

class EngineSoundTest {
    private fun profile(engine: Engine, vararg rpms: Int) = EngineProfile(rpms.mapIndexed { i, rpm ->
        // The rider reads the dial 3 % wrong, and the hand wavers.
        val heard = calibrate(
            Synth(engine, i.toLong()).play(6.0, 0.3) { rpm * (1 + 0.006 * sin(2 * it)) }, rpm * 1.03f
        )
        assertTrue("$engine at $rpm: $heard", heard is Calibration.Heard)
        (heard as Calibration.Heard).sample.also { assertEquals(rpm.toFloat(), it.rpm, 0.012f * rpm) }
    })

    private fun follow(profile: EngineProfile, sound: FloatArray): List<Pair<Double, Float?>> {
        val spectrum = EngineSpectrum()
        val tracker = RpmTracker(profile)
        return (0..sound.size - EngineSpectrum.SIZE step HOP).map {
            (it + EngineSpectrum.SIZE / 2.0) / SOUND_RATE to tracker.add(spectrum.analyse(sound, it))
        }
    }

    private class Result(val shown: Double, val right: Double)

    /** Share of the time a speed is shown, and share of those within 5 %. */
    private fun judge(readings: List<Pair<Double, Float?>>, rpm: (Double) -> Double): Result {
        val settled = readings.filter { it.first > 1.5 }
        val shown = settled.filter { it.second != null }
        val right = shown.count { abs(it.second!! / rpm(it.first) - 1) < 0.05 }
        return Result(shown.size.toDouble() / settled.size, if (shown.isEmpty()) 1.0 else right.toDouble() / shown.size)
    }

    @Test
    fun `reads steady speeds it was never taught, for every engine layout`() {
        for (engine in Engine.entries) {
            val profile = profile(engine, 1400, 3000, 5000)
            for (rpm in listOf(1900, 2500, 4000, 6000, 8000)) {
                val sound = Synth(engine, 50).play(5.0, 1.0) { rpm.toDouble() }
                val r = judge(follow(profile, sound)) { rpm.toDouble() }
                println("$engine $rpm shown=%.2f right=%.2f".format(r.shown, r.right))
                assertTrue("$engine at $rpm shown ${r.shown}", r.shown > 0.8)
                assertTrue("$engine at $rpm right ${r.right}", r.right > 0.95)
            }
        }
    }

    @Test
    fun `follows the engine through the gears`() {
        // Three gears: pull from 2500 to 7000 in 3 s, then drop back on each change.
        val gears = { t: Double -> if (t % 3.3 < 3) 2500 + 1500 * (t % 3.3) else 7000 - 15000 * (t % 3.3 - 3) }
        for (engine in Engine.entries) {
            val sound = Synth(engine, 77).play(9.9, 0.7, gears)
            val r = judge(follow(profile(engine, 1400, 3000, 5000), sound), gears)
            println("$engine gears shown=%.2f right=%.2f".format(r.shown, r.right))
            assertTrue("$engine shown ${r.shown}", r.shown > 0.6)
            assertTrue("$engine right ${r.right}", r.right > 0.85)
        }
    }

    @Test
    fun `shows nothing for wind or silence`() {
        for (engine in Engine.entries) {
            val profile = profile(engine, 1400, 3000, 5000)
            val wind = Synth(engine, 3).play(20.0, 300.0) { 3000.0 }
            val r = follow(profile, wind).count { it.second != null }
            println("$engine wind shown=$r")
            assertTrue("$engine: $r readings from wind", r <= 2)
            assertTrue(follow(profile, FloatArray(5 * SOUND_RATE)).all { it.second == null })
        }
    }

    @Test
    fun `refuses to calibrate on wind or a wandering throttle`() {
        assertTrue(calibrate(Synth(Engine.SINGLE, 1).play(6.0, 100.0) { 3000.0 }, 3000f) is Calibration.TooFaint)
        val wandering = calibrate(Synth(Engine.SINGLE, 1).play(6.0, 0.2) { 3000 + 400 * sin(1.5 * it) }, 3000f)
        assertTrue("$wandering", wandering !is Calibration.Heard)
    }

    @Test
    fun `refuses to calibrate on a single tone`() {
        val random = Random(5)
        for (hz in listOf(150.0, 300.0, 440.0, 456.0, 1000.0, 1900.0)) for (noise in listOf(0.0, 0.01)) {
            val tone = FloatArray(6 * SOUND_RATE) {
                (0.1 * sin(2 * PI * hz * it / SOUND_RATE) + noise * random.nextGaussian()).toFloat()
            }
            for (rpm in listOf(800f, 2000f, 5000f)) {
                assertTrue("$hz Hz, noise $noise at $rpm rpm", calibrate(tone, rpm) !is Calibration.Heard)
            }
        }
    }

    @Test
    fun `listens to sound in pieces of any size`() {
        val synth = Synth(Engine.SINGLE, 3)
        val sample = calibrate(synth.play(6.0, 0.0) { 3000.0 }, 3000f) as Calibration.Heard
        var readings = 0
        var last: Float? = null
        val listener = EngineListener(EngineProfile(listOf(sample.sample))) {
            readings++
            last = it
        }
        val sound = synth.play(4.0, 0.0) { 3000.0 }
        val sizes = intArrayOf(1, 441, 442, 4095, 4096, 5000)
        var at = 0
        var piece = 0
        while (at < sound.size) {
            val n = minOf(sizes[piece++ % sizes.size], sound.size - at)
            listener.hear(sound.copyOfRange(at, at + n), n)
            at += n
        }
        assertEquals((sound.size - EngineSpectrum.SIZE) / (EngineSpectrum.SIZE / 4) + 1, readings)
        assertEquals(3000f, last!!, 90f)
    }

    @Test
    fun `notices a mistyped speed`() {
        for (engine in listOf(Engine.SINGLE, Engine.PARALLEL_TWIN, Engine.TRIPLE, Engine.FOUR)) {
            val good = profile(engine, 1400, 3000, 5000)
            assertTrue("$engine", good.consistent)
            val typo = calibrate(Synth(engine, 9).play(6.0, 0.3) { 3000.0 }, 2000f)
            val added = EngineProfile(good.samples + (typo as? Calibration.Heard ?: continue).sample)
            assertTrue("$engine with 3000 typed as 2000", !added.consistent)
        }
    }

    @Test
    fun `a profile survives storage`() {
        val profile = profile(Engine.TRIPLE, 1400, 5000)
        val copy = EngineProfile.decode(profile.encode())!!
        assertEquals(2, copy.samples.size)
        assertEquals(profile.samples[1].rpm, copy.samples[1].rpm, 0f)
        for (o in 0 until ORDERS) assertEquals(profile.samples[0].orders[o], copy.samples[0].orders[o], 0.01f)
        assertNull(EngineProfile.decode(""))
        assertNull(EngineProfile.decode("1;abc"))
        assertNull(EngineProfile.decode("2;3000:00"))
    }

    @Test
    fun `decimation keeps the engine and removes what would fold onto it`() {
        fun level(hz: Double): Double {
            val input = ShortArray(MIC_RATE) { (10_000 * sin(2 * PI * hz * it / MIC_RATE)).toInt().toShort() }
            val out = FloatArray(SOUND_RATE)
            val n = Decimator().run(input, input.size, out)
            assertEquals(SOUND_RATE, n)
            return sqrt(out.drop(100).sumOf { (it * it).toDouble() } / (n - 100)) * sqrt(2.0) * 32768 / 10_000
        }
        assertEquals(1.0, level(500.0), 0.02)
        assertTrue(level(SOUND_RATE - 500.0) < 0.02)
        assertNotNull(level(1200.0))
    }

    private companion object {
        const val HOP = 1024
    }
}

package com.example.speedometer

import android.Manifest.permission.RECORD_AUDIO
import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

/** Learns what the current vehicle's engine sounds like, from a few recordings at speeds read off its dashboard. */
class CalibrationActivity : Activity() {
    private val prefs = App.tracker.prefs
    private val main = Handler(Looper.getMainLooper())
    private val mic by lazy { EngineMic(this, ::hear) }
    private val sound = FloatArray(SECONDS * SOUND_RATE)
    private var filled = 0 // microphone thread only, while recording
    private var rpm = 0f
    private var recording = false
    private lateinit var input: EditText
    private lateinit var record: TextView
    private lateinit var progress: ProgressBar
    private lateinit var status: TextView

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        setContentView(R.layout.activity_calibration)
        edgeToEdge(findViewById(R.id.root)) { left, top, right, bottom ->
            findViewById<View>(R.id.root).setPadding(left, top, right, bottom)
        }
        input = findViewById(R.id.rpm_input)
        record = findViewById(R.id.record)
        progress = findViewById(R.id.progress)
        status = findViewById(R.id.status)
        findViewById<View>(R.id.back).setOnClickListener { finish() }
        findViewById<View>(R.id.done).setOnClickListener { finish() }
        record.setOnClickListener { if (recording) cancel() else start() }
        showSamples()
        suggest()
    }

    override fun onStop() {
        super.onStop()
        cancel()
    }

    private fun start() {
        val typed = input.text.toString().toFloatOrNull() ?: 0f
        if (typed < RpmTracker.MIN_RPM || typed > RpmTracker.MAX_RPM) {
            status.text = getString(R.string.rpm_range, rpmText(RpmTracker.MIN_RPM), rpmText(RpmTracker.MAX_RPM))
            return
        }
        if (!mic.allowed) {
            requestPermissions(arrayOf(RECORD_AUDIO), 0)
            return
        }
        rpm = typed
        filled = 0
        if (!mic.start()) {
            status.setText(R.string.microphone_busy)
            return
        }
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(input.windowToken, 0)
        show(recording = true)
        status.text = getString(R.string.hold_steady, rpmText(rpm))
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        if (permissions.isEmpty()) return
        if (mic.allowed) start() else status.setText(R.string.need_microphone)
    }

    private fun cancel() {
        if (!recording) return
        mic.stop()
        main.removeCallbacksAndMessages(null)
        show(recording = false)
        status.text = ""
    }

    private fun hear(new: FloatArray, count: Int) {
        val n = minOf(count, sound.size - filled)
        if (n <= 0) return
        System.arraycopy(new, 0, sound, filled, n)
        filled += n
        val percent = 100 * filled / sound.size
        if (filled < sound.size) {
            main.post { progress.progress = percent }
            return
        }
        mic.stop()
        val result = calibrate(sound, rpm) // still on the microphone's thread: it takes a moment
        main.post { finish(result) }
    }

    private fun finish(result: Calibration) {
        if (!recording) return
        show(recording = false)
        when (result) {
            is Calibration.Heard -> add(result.sample)
            Calibration.TooFaint -> status.setText(R.string.too_faint)
            Calibration.Unsteady -> status.setText(R.string.unsteady)
        }
    }

    private fun add(sample: EngineSample) {
        // A speed recorded again replaces the earlier attempt.
        val others = prefs.engine?.samples.orEmpty().filter { abs(it.rpm / sample.rpm - 1) > SAME_SPEED }
        val profile = EngineProfile(others + sample)
        if (!profile.consistent) {
            status.text = getString(R.string.inconsistent, rpmText(sample.rpm))
            return
        }
        prefs.engine = profile
        status.text = getString(R.string.learnt, rpmText(sample.rpm))
        showSamples()
        suggest()
    }

    private fun remove(sample: EngineSample) {
        val rest = prefs.engine?.samples.orEmpty().filter { it.rpm != sample.rpm }
        prefs.engine = if (rest.isEmpty()) null else EngineProfile(rest)
        status.text = ""
        showSamples()
        suggest()
    }

    private fun show(recording: Boolean) {
        this.recording = recording
        progress.progress = 0
        progress.visible = recording
        input.isEnabled = !recording
        record.setText(if (recording) R.string.cancel else R.string.record)
        record.keepScreenOn = recording
    }

    private fun showSamples() {
        val list = findViewById<ViewGroup>(R.id.samples)
        list.removeAllViews()
        for (sample in prefs.engine?.samples.orEmpty()) {
            val row = layoutInflater.inflate(R.layout.item_sample, list, false)
            row.findViewById<TextView>(R.id.sample_rpm).text = getString(R.string.sample_rpm, rpmText(sample.rpm))
            row.findViewById<View>(R.id.sample_remove).run {
                contentDescription = getString(R.string.remove_sample, rpmText(sample.rpm))
                setOnClickListener { remove(sample) }
            }
            list.addView(row)
        }
        findViewById<View>(R.id.samples_empty).visible = list.childCount == 0
    }

    /** Offers the next useful speed: idle first, then ever further up. */
    private fun suggest() {
        val known = prefs.engine?.samples.orEmpty()
        val next = App.tracker.vehicle.calibrationRpms.firstOrNull { want -> known.none { abs(it.rpm / want - 1) < 0.25f } }
        input.setText(next?.toString() ?: "")
        findViewById<TextView>(R.id.step).text =
            if (next == null) getString(R.string.calibration_enough) else getString(R.string.calibration_step, rpmText(next.toFloat()))
    }

    private companion object {
        const val SECONDS = 6
        const val SAME_SPEED = 0.08f
    }
}

fun rpmText(rpm: Float): String = "%,d".format((rpm / 10).roundToInt() * 10)

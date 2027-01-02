package com.example.speedometer

import android.Manifest.permission.RECORD_AUDIO
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Switches for features that are not yet proven on the road. All are off until turned on here. */
class ExperimentalActivity : Activity() {
    private val tracker = App.tracker
    private val prefs = tracker.prefs
    private lateinit var reckoning: Switch
    private lateinit var sound: Switch

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        setContentView(R.layout.activity_experimental)
        edgeToEdge(findViewById(R.id.root)) { left, top, right, bottom ->
            findViewById<View>(R.id.root).setPadding(left, top, right, bottom)
        }
        findViewById<View>(R.id.back).setOnClickListener { finish() }
        reckoning = findViewById(R.id.reckoning)
        sound = findViewById(R.id.sound)
        reckoning.setOnClickListener { tracker.setReckoning(reckoning.isChecked) }
        sound.setOnClickListener { if (sound.isChecked) turnSoundOn() else prefs.soundRpm = false }
        findViewById<View>(R.id.calibrate).setOnClickListener { openCalibration() }
    }

    override fun onResume() {
        super.onResume()
        val sensors = tracker.canReckon
        reckoning.isEnabled = sensors
        reckoning.isChecked = prefs.reckoning && sensors
        findViewById<View>(R.id.no_sensors).visible = !sensors

        val engine = tracker.vehicle.maxRpm > 0
        sound.isEnabled = engine
        sound.isChecked = prefs.soundRpm && engine && microphoneAllowed
        findViewById<View>(R.id.calibrate).visible = engine
        val vehicle = getString(tracker.vehicle.label)
        val samples = prefs.engine?.samples
        findViewById<TextView>(R.id.calibration_status).text = when {
            !engine -> getString(R.string.no_engine, vehicle)
            samples == null -> getString(R.string.not_calibrated, vehicle)
            else -> getString(R.string.calibrated, vehicle, samples.joinToString { rpmText(it.rpm) })
        }
    }

    private val microphoneAllowed get() = checkSelfPermission(RECORD_AUDIO) == PERMISSION_GRANTED

    private fun turnSoundOn() {
        if (!microphoneAllowed) {
            sound.isChecked = false
            requestPermissions(arrayOf(RECORD_AUDIO), 0)
            return
        }
        sound.isChecked = true
        prefs.soundRpm = true
        if (prefs.engine == null) openCalibration()
    }

    private fun openCalibration() = startActivity(Intent(this, CalibrationActivity::class.java))

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        if (permissions.isEmpty()) return // interrupted, not answered
        if (microphoneAllowed) turnSoundOn() else {
            Toast.makeText(this, R.string.need_microphone, Toast.LENGTH_LONG).show()
            if (!shouldShowRequestPermissionRationale(RECORD_AUDIO)) startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            )
        }
    }
}

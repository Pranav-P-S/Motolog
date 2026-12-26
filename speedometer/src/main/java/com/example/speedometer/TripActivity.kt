package com.example.speedometer

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import java.text.DateFormat

/** One finished trip on a full map. */
class TripActivity : Activity() {
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        setContentView(R.layout.activity_trip)
        val map = findViewById<MapView>(R.id.map)
        val panel = findViewById<View>(R.id.panel)
        val padding = panel.paddingBottom
        val side = panel.paddingLeft
        edgeToEdge(findViewById(R.id.root)) { left, top, right, bottom ->
            findViewById<View>(R.id.safe).setPadding(left, top, right, 0)
            panel.setPadding(side + left, padding, side + right, padding + bottom)
        }
        findViewById<View>(R.id.back).setOnClickListener { finish() }

        val tracker = App.tracker
        val prefs = tracker.prefs
        val unit = prefs.unit
        val start = intent.getLongExtra("start", 0)
        findViewById<TextView>(R.id.date).run {
            text = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(start)
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                Vehicle.entries[intent.getIntExtra("vehicle", 0)].icon, 0, 0, 0
            )
        }
        val metres = intent.getDoubleExtra("distance", 0.0)
        val millis = intent.getLongExtra("duration", 0)
        val max = intent.getFloatExtra("max", 0f).toDouble()
        tile(R.id.distance, "${formatDistance(metres, unit)} ${unit.distance}", R.string.distance)
        tile(R.id.duration, formatDuration(millis), R.string.duration)
        tile(R.id.avg_speed, "${speedText(averageSpeed(metres, millis), unit)} ${unit.speed}", R.string.avg_speed)
        tile(R.id.max_speed, "${speedText(max, unit)} ${unit.speed}", R.string.max_speed)

        map.interactive = true
        map.follow = false
        map.dark = prefs.darkMap
        showBars(darkIcons = !prefs.darkMap)
        tracker.route(start, map::showTrip)
    }

    private fun tile(id: Int, value: String, label: Int) = findViewById<TextView>(id).tile(value, "", label, 1.4f)

    companion object {
        fun intent(context: Context, trip: Trip): Intent = Intent(context, TripActivity::class.java)
            .putExtra("start", trip.start)
            .putExtra("vehicle", trip.vehicle.ordinal)
            .putExtra("distance", trip.distance)
            .putExtra("duration", trip.duration)
            .putExtra("max", trip.maxSpeed)
    }
}

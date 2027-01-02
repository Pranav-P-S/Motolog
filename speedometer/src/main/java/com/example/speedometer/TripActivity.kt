package com.example.speedometer

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import kotlin.math.abs

/** One finished trip on a full map, with optional high-detail heatmap, scrubbing and telemetry stats. */
class TripActivity : Activity() {
    private lateinit var map: MapView
    private lateinit var scrubber: SeekBar
    private lateinit var scrubReadout: TextView
    private lateinit var scrubToggle: ImageView
    private lateinit var variantBtn: TextView

    private var start = 0L
    private var name: String? = null
    private var maxSpeed = 0f
    private var durationMs = 0L
    private var highDetailStored = false
    private var viewHighDetail = false
    private var mountMode = MountMode.MOUNT
    private var brakeMs = 0L
    private var accelMs = 0L
    private var brakeCount = 0
    private var longestBrakeDist = 0.0
    private var maxAccelG = 0f
    private var maxBrakeG = 0f
    private var maxLatG = 0f
    private var route: Route? = null
    private var updatingScrubber = false

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        setContentView(R.layout.activity_trip)
        map = findViewById(R.id.map)
        scrubber = findViewById(R.id.scrubber)
        scrubReadout = findViewById(R.id.scrub_readout)
        scrubToggle = findViewById(R.id.scrub_toggle)
        variantBtn = findViewById(R.id.variant_btn)

        val panel = findViewById<View>(R.id.panel)
        val padding = panel.paddingBottom
        val side = panel.paddingLeft
        val beside: View? = findViewById(R.id.side) // landscape only
        val besideWidth = beside?.layoutParams?.width ?: 0
        edgeToEdge(findViewById(R.id.root)) { left, top, right, bottom ->
            if (beside == null) {
                findViewById<View>(R.id.safe).setPadding(left, top, right, 0)
                panel.setPadding(side + left, padding, side + right, padding + bottom)
            } else {
                findViewById<View>(R.id.safe).setPadding(left, top, 0, 0)
                beside.layoutParams.width = besideWidth + right
                panel.setPadding(side, padding + top, side + right, padding + bottom)
            }
        }
        findViewById<View>(R.id.back).setOnClickListener { finish() }
        findViewById<View>(R.id.more).setOnClickListener(::showMenu)

        val tracker = App.tracker
        val prefs = tracker.prefs
        val unit = prefs.unit
        start = intent.getLongExtra("start", 0)
        name = if (saved != null) saved.getString("name") else intent.getStringExtra("name")
        showName()
        findViewById<TextView>(R.id.date).run {
            text = dateText()
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                Vehicle.entries[intent.getIntExtra("vehicle", 0)].icon, 0, 0, 0
            )
        }
        val metres = intent.getDoubleExtra("distance", 0.0)
        durationMs = intent.getLongExtra("duration", 0)
        maxSpeed = intent.getFloatExtra("max", 0f)
        highDetailStored = intent.getBooleanExtra("high_detail", false)
        viewHighDetail = highDetailStored
        mountMode = MountMode.entries[intent.getIntExtra("mount_mode", 0).coerceIn(0, MountMode.entries.lastIndex)]
        brakeMs = intent.getLongExtra("brake_ms", 0L)
        accelMs = intent.getLongExtra("accel_ms", 0L)
        brakeCount = intent.getIntExtra("brake_count", 0)
        longestBrakeDist = intent.getDoubleExtra("longest_brake_m", 0.0)
        maxAccelG = intent.getFloatExtra("max_accel_g", 0f)
        maxBrakeG = intent.getFloatExtra("max_brake_g", 0f)
        maxLatG = intent.getFloatExtra("max_lat_g", 0f)

        tile(R.id.distance, "${formatDistance(metres, unit)} ${unit.distance}", R.string.distance)
        tile(R.id.duration, formatDuration(durationMs), R.string.duration)
        if (intent.hasExtra("climb")) {
            tile(R.id.climb, formatHeight(intent.getFloatExtra("climb", 0f).toDouble(), unit), R.string.climb)
            findViewById<View>(R.id.climb).visible = true
        }
        tile(R.id.avg_speed, "${speedText(averageSpeed(metres, durationMs), unit)} ${unit.speed}", R.string.avg_speed)
        tile(R.id.max_speed, "${speedText(maxSpeed.toDouble(), unit)} ${unit.speed}", R.string.max_speed)
        findViewById<TextView>(R.id.heatmap_max).text = "${speedText(maxSpeed.toDouble(), unit)} ${unit.speed}"

        populateTelemetryTiles()

        scrubToggle.setOnClickListener {
            map.scrubEnabled = !map.scrubEnabled
            tintScrubToggle()
        }
        variantBtn.setOnClickListener(::showVariantMenu)

        map.interactive = true
        map.follow = false
        map.dark = prefs.darkMap
        map.heatmapMaxSpeed = maxSpeed
        map.onScrub = { idx ->
            updatingScrubber = true
            scrubber.progress = idx
            updatingScrubber = false
            showPoint(idx)
        }
        scrubber.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (updatingScrubber) return
                map.scrubIndex = progress
                showPoint(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
        })

        showBars(darkIcons = !prefs.darkMap)
        applyDetailMode()
        tracker.route(start) { loaded ->
            route = loaded
            map.showTrip(loaded)
            val hasTelemetry = loaded?.hasTelemetry == true
            if (hasTelemetry) {
                scrubber.max = (loaded!!.size - 1).coerceAtLeast(0)
            }
            if (!hasTelemetry) {
                highDetailStored = false
                viewHighDetail = false
            }
            applyDetailMode()
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("name", name)
    }

    private fun dateText() = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(start)

    private fun showName() = findViewById<TextView>(R.id.name).run {
        text = name
        visible = name != null
    }

    private fun showMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        fun item(title: Int, action: () -> Unit) = popup.menu.add(title).setOnMenuItemClickListener {
            action()
            true
        }
        item(R.string.rename, ::rename)
        item(R.string.share_gpx) { share(TripExport.GPX) }
        item(R.string.share_csv) { share(TripExport.CSV) }
        popup.show()
    }

    private fun rename() = askText(R.string.rename, R.string.name_hint, name ?: "", R.string.save, maxLength = TripBackup.MAX_NAME) {
        name = it.ifEmpty { null }
        App.tracker.rename(start, name)
        showName()
    }

    private fun share(format: TripExport) = App.tracker.export(start, format, name ?: dateText()) { file ->
        when {
            isFinishing || isDestroyed -> Unit
            file == null -> Toast.makeText(this, R.string.export_failed, Toast.LENGTH_LONG).show()
            else -> startActivity(Intent.createChooser(ExportProvider.shareIntent(this, file, format.mime), null))
        }
    }

    private fun populateTelemetryTiles() {
        val stats = TripStats(
            highDetail = highDetailStored,
            mountMode = mountMode,
            brakeMs = brakeMs,
            accelMs = accelMs,
            brakeCount = brakeCount,
            longestBrakeDist = longestBrakeDist,
            maxAccelG = maxAccelG,
            maxBrakeG = maxBrakeG,
            maxLatG = maxLatG
        )
        tile(R.id.brake_pct, "${stats.brakePercent(durationMs)}% ($brakeCount)", R.string.braking)
        tile(R.id.accel_pct, "${stats.accelPercent(durationMs)}%", R.string.accelerating)
        tile(R.id.longest_brake, "${"%.0f".format(longestBrakeDist)} m", R.string.longest_brake)
        tile(R.id.max_accel_g, "${"%.2f".format(maxAccelG)} g", R.string.max_accel_g)
        tile(R.id.max_brake_g, "-${"%.2f".format(maxBrakeG)} g", R.string.max_brake_g)
        tile(R.id.max_lat_g, "${"%.2f".format(maxLatG)} g", R.string.max_lat_g)
    }

    private fun applyDetailMode() {
        val hasHd = highDetailStored && route?.hasTelemetry != false
        val showHd = hasHd && viewHighDetail
        map.heatmap = showHd
        if (!showHd) {
            map.scrubEnabled = false
            map.scrubIndex = -1
        }
        tintScrubToggle()
        scrubToggle.visible = showHd
        findViewById<View>(R.id.detail_controls).visible = showHd
        findViewById<View>(R.id.telemetry_stats).visible = showHd
        findViewById<TextView>(R.id.mount_badge).run {
            visible = showHd
            text = getString(mountMode.label)
        }
        variantBtn.run {
            text = getString(if (showHd) R.string.high_detail else R.string.low_data)
            setTextColor(if (showHd) getColor(R.color.accent) else getColor(R.color.muted))
        }
    }

    private fun tintScrubToggle() {
        val color = if (map.scrubEnabled) getColor(R.color.accent) else Color.WHITE
        scrubToggle.imageTintList = ColorStateList.valueOf(color)
    }

    private fun showPoint(index: Int) {
        val r = route ?: return
        if (!r.hasTelemetry || index !in 0 until r.size) return
        val unit = App.tracker.prefs.unit
        val speed = speedText(r.speed(index).toDouble(), unit)
        val dist = formatDistance(r.distanceM(index), unit)
        val t = formatDuration(r.elapsedMs(index))
        val lg = r.longG(index)
        val latG = r.latG(index)
        val state = when {
            lg <= -mountMode.brakeThresholdG -> "${getString(R.string.braking)} ${"%.2f".format(lg)}g"
            lg >= mountMode.accelThresholdG -> "${getString(R.string.accelerating)} +${"%.2f".format(lg)}g"
            else -> getString(R.string.cruising)
        }
        val latPart = if (abs(latG) >= 0.05f) "  ·  Lat ${"%.2f".format(abs(latG))}g" else ""
        scrubReadout.text = "$speed ${unit.speed}  ·  $t  ·  $dist ${unit.distance}  ·  $state$latPart"
        scrubReadout.setTextColor(
            when {
                lg <= -mountMode.brakeThresholdG -> 0xFFFF6B6B.toInt()
                lg >= mountMode.accelThresholdG -> getColor(R.color.accent)
                else -> Color.WHITE
            }
        )
    }

    private fun showVariantMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        if (highDetailStored) {
            popup.menu.add(getString(if (viewHighDetail) R.string.view_low_only else R.string.view_high))
                .setOnMenuItemClickListener {
                    viewHighDetail = !viewHighDetail
                    applyDetailMode()
                    true
                }
            popup.menu.add(getString(R.string.variant_convert_title)).setOnMenuItemClickListener {
                confirmConvertToLowData()
                true
            }
        } else {
            popup.menu.add(getString(R.string.detail_low_label)).isEnabled = false
        }
        popup.show()
    }

    private fun confirmConvertToLowData() {
        AlertDialog.Builder(this)
            .setTitle(R.string.variant_convert_title)
            .setMessage(R.string.variant_convert_msg)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.variant_convert_action) { _, _ ->
                App.tracker.convertToLowData(start) {
                    highDetailStored = false
                    viewHighDetail = false
                    brakeMs = 0L
                    accelMs = 0L
                    brakeCount = 0
                    longestBrakeDist = 0.0
                    maxAccelG = 0f
                    maxBrakeG = 0f
                    maxLatG = 0f
                    route?.let {
                        val compact = Route.fromBytes(it.toLowDataBytes())
                        route = compact
                        map.showTrip(compact)
                    }
                    applyDetailMode()
                    Toast.makeText(this, R.string.variant_converted, Toast.LENGTH_SHORT).show()
                }
            }
            .show()
    }

    private fun tile(id: Int, value: String, label: Int) = findViewById<TextView>(id).tile(value, "", label, 1.3f)

    companion object {
        fun intent(context: Context, trip: Trip): Intent = Intent(context, TripActivity::class.java)
            .putExtra("start", trip.start)
            .putExtra("vehicle", trip.vehicle.ordinal)
            .putExtra("distance", trip.distance)
            .putExtra("duration", trip.duration)
            .putExtra("max", trip.maxSpeed)
            .putExtra("high_detail", trip.stats.highDetail)
            .putExtra("mount_mode", trip.stats.mountMode.ordinal)
            .putExtra("brake_ms", trip.stats.brakeMs)
            .putExtra("accel_ms", trip.stats.accelMs)
            .putExtra("brake_count", trip.stats.brakeCount)
            .putExtra("longest_brake_m", trip.stats.longestBrakeDist)
            .putExtra("max_accel_g", trip.stats.maxAccelG)
            .putExtra("max_brake_g", trip.stats.maxBrakeG)
            .putExtra("max_lat_g", trip.stats.maxLatG)
            .putExtra("name", trip.name)
            .apply { trip.climb?.let { putExtra("climb", it) } }
    }
}

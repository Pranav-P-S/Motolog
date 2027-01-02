package com.example.speedometer

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.RECORD_AUDIO
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build.VERSION.SDK_INT
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

private const val GAUGE = 0
private const val DIGITAL = 1
private const val MAP = 2

private const val ASKED_MICROPHONE = 1

class MainActivity : Activity() {
    private val tracker = App.tracker
    private val prefs = tracker.prefs
    private val ticker = Handler(Looper.getMainLooper())
    private var map: MapView? = null
    private var mirrored = false
    private var startWhenAllowed = false
    private var plannedRoutes: List<PlannedRoute> = emptyList()
    private var selectedRouteIndex = 0
    private var destinationName: String = ""

    // Looked up once: these are touched every second.
    private lateinit var gauge: GaugeView
    private lateinit var digital: SegmentView
    private lateinit var odometer: SegmentView
    private lateinit var gps: TextView
    private lateinit var mapSpeed: TextView
    private lateinit var lat: TextView
    private lateinit var lon: TextView
    private lateinit var timer: TextView
    private lateinit var travel: TextView
    private lateinit var distance: TextView
    private lateinit var avgSpeed: TextView
    private lateinit var maxSpeed: TextView
    private lateinit var rpm: RpmView

    private lateinit var tachometer: Tachometer
    private var engineRpm: Float? = null

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        setContentView(R.layout.activity_main)
        gauge = findViewById(R.id.gauge)
        digital = findViewById(R.id.digital_speed)
        odometer = findViewById(R.id.odometer)
        gps = findViewById(R.id.gps)
        mapSpeed = findViewById(R.id.map_speed)
        lat = findViewById(R.id.lat)
        lon = findViewById(R.id.lon)
        timer = findViewById(R.id.timer)
        travel = findViewById(R.id.travel)
        distance = findViewById(R.id.distance)
        avgSpeed = findViewById(R.id.avg_speed)
        maxSpeed = findViewById(R.id.max_speed)
        rpm = findViewById(R.id.rpm)
        tachometer = Tachometer(this) {
            engineRpm = it
            showRpm()
        }

        val tabs = findViewById<ViewGroup>(R.id.tabs)
        val side: View? = findViewById(R.id.side) // landscape only
        val sideWidth = side?.layoutParams?.width ?: 0
        val overlap = resources.getDimensionPixelSize(R.dimen.panel_overlap) // the panel covers this much of the display
        val tabsHeight = resources.getDimensionPixelSize(R.dimen.tabs_height)
        edgeToEdge(findViewById(R.id.root)) { screenLeft, top, screenRight, bottom ->
            val left = if (mirrored) screenRight else screenLeft
            val right = if (mirrored) screenLeft else screenRight
            findViewById<View>(R.id.safe).setPadding(left, top, 0, if (side == null) overlap else maxOf(bottom, overlap))
            if (side != null) {
                side.layoutParams.width = sideWidth + right
                side.setPadding(0, top, right, 0)
            }
            tabs.layoutParams.height = tabsHeight + bottom
            tabs.setPadding(0, tabs.paddingTop, 0, tabs.paddingTop + bottom)
        }

        for (i in GAUGE..MAP) tabs.getChildAt(i).setOnClickListener { showTab(i) }
        click(R.id.menu, ::showMenu)
        click(R.id.mount_mode) { toggleMountMode() }
        click(R.id.history) { startActivity(Intent(this, HistoryActivity::class.java)) }
        click(R.id.vehicle, ::pickVehicle)
        click(R.id.mirror) { mirror(!mirrored) }
        click(R.id.rotate) {
            requestedOrientation = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        gauge.setOnLongClickListener {
            askGaugeMax()
            true
        }
        click(R.id.start) { start() }
        click(R.id.pause) {
            if (tracker.state == State.RECORDING) tracker.pause() else tracker.resume()
            refresh()
        }
        click(R.id.stop) {
            tracker.stop()
            refresh()
        }
        click(R.id.route_search) { promptDestination() }
        click(R.id.route_clear) { clearPlannedRoutes() }
        click(R.id.map_style) {
            prefs.darkMap = !prefs.darkMap
            showTab(MAP)
        }
        click(R.id.recenter) { map?.follow = true }
        click(R.id.rpm) {
            if (prefs.engine == null) startActivity(Intent(this, CalibrationActivity::class.java))
            else if (!canListen) requestPermissions(arrayOf(RECORD_AUDIO), ASKED_MICROPHONE)
        }

        showVehicle()
        showMountMode()
        mirror(saved?.getBoolean("mirrored") ?: false)
        showTab(prefs.tab)
        if (saved == null && !tracker.hasPermission) askPermission()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean("mirrored", mirrored)
    }

    override fun onStart() {
        super.onStart()
        tracker.watcher = ::refresh
        listen()
        tick()
    }

    override fun onStop() {
        super.onStop()
        tachometer.stop()
        ticker.removeCallbacksAndMessages(null)
        if (!isChangingConfigurations) tracker.watcher = null // else the new instance takes over with GPS running
    }

    /** Keeps the clock running and notices a lost signal, in step with whole recorded seconds. */
    private fun tick() {
        refresh()
        ticker.postDelayed(::tick, if (tracker.state == State.RECORDING) 1000 - tracker.elapsed % 1000 else 1000)
    }

    /** Starts or stops the microphone to suit the settings, the vehicle and the open tab. */
    private fun listen() {
        tachometer.stop()
        engineRpm = null
        val wanted = prefs.soundRpm && tracker.vehicle.maxRpm > 0 && prefs.tab != MAP
        rpm.visible = wanted
        if (!wanted) return
        val engine = prefs.engine
        showRpm(
            when {
                engine == null -> R.string.tap_to_calibrate
                !canListen -> R.string.need_microphone
                tachometer.start(engine) -> R.string.listening
                else -> R.string.microphone_busy
            }
        )
    }

    private val canListen get() = checkSelfPermission(RECORD_AUDIO) == PERMISSION_GRANTED

    private fun showRpm(state: Int = R.string.listening) =
        rpm.set(engineRpm, tracker.vehicle.maxRpm.toFloat(), if (engineRpm == null) getString(state) else "")

    private fun refresh() {
        val unit = prefs.unit
        val estimate = tracker.estimate
        val speed = (estimate?.speed ?: tracker.speed) * unit.perMs
        val over = tracker.speeding && estimate == null && speed > 0
        val meter = tracker.meter
        val speedUnit = if (estimate == null) unit.speed else getString(R.string.estimated_unit, unit.speed)

        when (prefs.tab) {
            GAUGE -> gauge.set(
                speed, prefs.gaugeMax, speedUnit, over,
                limit = prefs.speedLimit * unit.perMs, peak = meter.maxSpeed * unit.perMs
            )
            DIGITAL -> {
                digital.set(speed.roundToInt(), over = over)
                digital.contentDescription = "${speed.roundToInt()} $speedUnit"
                findViewById<TextView>(R.id.digital_unit).show(speedUnit)
            }
            MAP -> refreshMap(speed, over, estimate)
        }
        val status = when {
            !tracker.gpsEnabled -> R.string.gps_off
            tracker.hasFix -> R.string.gps_ok
            else -> R.string.gps_no
        }
        gps.show(
            if (estimate != null) getString(R.string.gps_estimating)
            else if (tracker.autoPaused) getString(R.string.auto_paused)
            else getString(R.string.gps_status, getString(status), tracker.satellitesUsed, tracker.satellitesVisible)
        )
        gps.setTextColor(getColor(if (estimate != null || tracker.autoPaused) R.color.experimental else R.color.muted))

        odometer.set(odometerValue(), minDigits = 6)
        odometer.contentDescription = "${odometerValue()} ${unit.distance}"
        findViewById<TextView>(R.id.odometer_unit).show(unit.distance)
        travel.show(
            listOfNotNull(tracker.heading?.let(::formatHeading), tracker.height?.let { formatHeight(it, unit) }).joinToString("  ·  ")
        )
        timer.show(formatDuration(tracker.elapsed))
        timer.setTextColor(getColor(if (tracker.autoPaused) R.color.experimental else R.color.white))
        distance.tile(formatDistance(tracker.distance, unit), unit.distance, R.string.distance)
        avgSpeed.tile(speedText(averageSpeed(tracker.distance, tracker.elapsed), unit), unit.speed, R.string.avg_speed)
        maxSpeed.tile(speedText(meter.maxSpeed.toDouble(), unit), unit.speed, R.string.max_speed)

        val state = tracker.state
        findViewById<View>(R.id.start).visible = state == State.IDLE
        findViewById<View>(R.id.running).visible = state != State.IDLE
        findViewById<TextView>(R.id.pause).show(getString(if (state == State.PAUSED) R.string.resume else R.string.pause))
        findViewById<View>(R.id.unseen).visible = prefs.unseenTrip
        timer.keepScreenOn = prefs.alwaysOn || state == State.RECORDING
    }

    private fun refreshMap(speed: Float, over: Boolean, estimate: Estimate?) {
        mapSpeed.show(if (estimate == null) speed.roundToInt().toString() else "~${speed.roundToInt()}")
        mapSpeed.setTextColor(if (over) getColor(R.color.alert) else Color.WHITE)
        val fix = tracker.location
        val at = estimate?.at ?: fix?.let { GeoPoint(it.latitude, it.longitude) }
        lat.tile(at?.let { "%.3f".format(it.lat) } ?: "–", "", R.string.lat, 1.3f, Color.BLACK)
        lon.tile(at?.let { "%.3f".format(it.lon) } ?: "–", "", R.string.lon, 1.3f, Color.BLACK)
        map?.run {
            setLiveRoute(tracker.meter.route)
            live = tracker.state == State.RECORDING
            // A standing receiver reports random headings, so keep the last good one.
            val bearing = estimate?.bearing ?: fix?.bearing?.takeIf { fix.hasBearing() && speed > 0 }
            if (at != null) setPosition(at.lat, at.lon, bearing, estimated = estimate != null)
        }
    }

    private fun showTab(tab: Int) {
        val reopened = prefs.tab != tab
        prefs.tab = tab
        val tabs = findViewById<ViewGroup>(R.id.tabs)
        for (i in GAUGE..MAP) tabs.getChildAt(i).isSelected = i == tab
        val isMap = tab == MAP
        gauge.visible = tab == GAUGE
        findViewById<View>(R.id.digital).visible = tab == DIGITAL
        findViewById<View>(R.id.map_controls).visible = isMap
        findViewById<View>(R.id.title).visible = !isMap
        for (id in intArrayOf(R.id.menu, R.id.mount_mode, R.id.history)) {
            findViewById<View>(id).setBackgroundResource(if (isMap) R.drawable.bg_overlay else R.drawable.bg_round)
        }

        // The map exists only while its tab is open.
        val holder = findViewById<FrameLayout>(R.id.map_holder)
        if (!isMap) {
            holder.removeAllViews()
            map = null
        } else {
            val view = map ?: MapView(this).also {
                map = it
                it.interactive = true
                it.onFollowChanged = ::tintRecenter
                holder.addView(it)
            }
            view.dark = prefs.darkMap
            if (plannedRoutes.isNotEmpty()) {
                view.setPlannedRoutes(plannedRoutes, selectedRouteIndex, fit = false)
            }
            renderRouteBar()
            tintRecenter()
        }
        showBars(darkIcons = isMap && !prefs.darkMap)
        if (reopened) listen()
        refresh()
        if (reopened) fadeIn(findViewById(intArrayOf(R.id.gauge, R.id.digital, R.id.map_holder)[tab]))
    }

    private fun fadeIn(view: View) {
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(150).withLayer()
    }

    private fun tintRecenter() {
        val color = if (map?.follow == true) 0xFF1A73E8.toInt() else Color.GRAY
        findViewById<ImageView>(R.id.recenter).imageTintList = ColorStateList.valueOf(color)
    }

    /** Flips everything left to right, to be read as a reflection in the windscreen. */
    private fun mirror(on: Boolean) {
        mirrored = on
        findViewById<View>(R.id.root).run {
            scaleX = if (on) -1f else 1f
            requestApplyInsets() // the sides have swapped
        }
    }

    // --- Starting ---

    private fun start() {
        when {
            !tracker.hasPermission -> {
                startWhenAllowed = true
                askPermission()
            }
            !tracker.gpsEnabled -> {
                toast(R.string.need_gps)
                startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            else -> {
                tracker.start()
                refresh()
            }
        }
    }

    private fun askPermission() =
        requestPermissions(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION, POST_NOTIFICATIONS), 0)

    override fun onRequestPermissionsResult(code: Int, permissions: Array<String>, results: IntArray) {
        if (permissions.isEmpty()) return // interrupted, not answered
        if (code == ASKED_MICROPHONE) return listen()
        val start = startWhenAllowed
        startWhenAllowed = false
        if (tracker.hasPermission) {
            tracker.updateGps()
            if (start) start()
        } else if (start) {
            toast(R.string.need_permission)
            // Refused for good: Android will not ask again, so open the place where it can be changed.
            if (!shouldShowRequestPermissionRationale(ACCESS_FINE_LOCATION)) startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
            )
        }
    }

    // --- Menus ---

    private fun showMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        val unit = prefs.unit
        fun item(title: String, action: () -> Unit) = popup.menu.add(title).setOnMenuItemClickListener {
            action()
            refresh()
            true
        }

        val units = popup.menu.addSubMenu(R.string.speed_unit)
        for (u in SpeedUnit.entries) units.add(1, 0, 0, u.speed).setChecked(u == unit).setOnMenuItemClickListener {
            prefs.unit = u
            refresh()
            true
        }
        units.setGroupCheckable(1, true, true)
        item(getString(R.string.gauge_max, prefs.gaugeMax, unit.speed), ::askGaugeMax)
        val limit = if (prefs.speedLimit > 0) "${limitText()} ${unit.speed}" else getString(R.string.off)
        item(getString(R.string.speed_limit, limit), ::askSpeedLimit)
        item(getString(R.string.set_odometer), ::askOdometer).isEnabled = tracker.state == State.IDLE
        item(getString(R.string.always_on)) { prefs.alwaysOn = !prefs.alwaysOn }
            .setCheckable(true).isChecked = prefs.alwaysOn
        item(getString(R.string.auto_pause)) { tracker.setAutoPause(!prefs.autoPause) }
            .setCheckable(true).isChecked = prefs.autoPause
        item(getString(R.string.experimental_features)) { startActivity(Intent(this, ExperimentalActivity::class.java)) }
        popup.show()
    }

    private fun odometerValue() = prefs.unit.wholeDistance(tracker.odometer)

    private fun limitText() = speedText(prefs.speedLimit.toDouble(), prefs.unit)

    private fun askGaugeMax() {
        val unit = prefs.unit
        val range = GaugeScale.RANGE
        askNumber(
            getString(R.string.gauge_max_title, range.first, range.last, unit.speed), prefs.gaugeMax.toString(),
            getString(R.string.automatic, tracker.vehicle.defaultGaugeMax(unit))
        ) { prefs.gaugeMax = it }
    }

    private fun askSpeedLimit() = askNumber(
        getString(R.string.speed_limit_title, prefs.unit.speed), if (prefs.speedLimit > 0) limitText() else "",
        getString(R.string.off)
    ) { prefs.speedLimit = it / prefs.unit.perMs }

    private fun askOdometer() = askNumber(
        getString(R.string.odometer_title, getString(tracker.vehicle.label), prefs.unit.distance), odometerValue().toString(), "0"
    ) { tracker.setOdometer(prefs.unit.toMetres(it)) }

    /** Asks for a whole number of up to six digits. [hint] says what leaving it empty means, which is 0. */
    private fun askNumber(title: String, value: String, hint: String, done: (Int) -> Unit) {
        val input = EditText(this)
        input.inputType = InputType.TYPE_CLASS_NUMBER
        input.filters = arrayOf(InputFilter.LengthFilter(6))
        input.hint = hint
        input.setText(value)
        input.selectAll()
        val margin = (20 * resources.displayMetrics.density).toInt()
        val frame = FrameLayout(this)
        frame.setPadding(margin, 0, margin, 0)
        frame.addView(input)
        val dialog = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(frame)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val answer = input.text.toString()
                // What is shown is rounded, so confirming it unchanged must not overwrite the exact value.
                if (answer != value) done(answer.toIntOrNull() ?: 0)
                refresh()
            }
            .create()
        dialog.window?.setSoftInputMode(SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        input.requestFocus()
    }

    private fun pickVehicle(anchor: View) {
        if (tracker.state != State.IDLE) return // the running trip belongs to one vehicle
        val popup = PopupMenu(this, anchor)
        if (SDK_INT >= 29) popup.setForceShowIcon(true)
        for (v in Vehicle.entries) popup.menu.add(0, v.ordinal, 0, v.label).setIcon(v.icon)
        popup.setOnMenuItemClickListener {
            tracker.choose(Vehicle.entries[it.itemId])
            showVehicle()
            listen()
            refresh()
            true
        }
        popup.show()
    }

    private fun showVehicle() {
        findViewById<ImageView>(R.id.vehicle_icon).setImageResource(tracker.vehicle.icon)
        findViewById<View>(R.id.vehicle).contentDescription = getString(tracker.vehicle.label)
    }

    private fun toggleMountMode() {
        val next = if (tracker.mountMode == MountMode.MOUNT) MountMode.POCKET else MountMode.MOUNT
        tracker.setMountMode(next)
        showMountMode()
        toast(if (next == MountMode.MOUNT) R.string.mount_switched_rigid else R.string.mount_switched_pocket)
    }

    private fun showMountMode() {
        val mode = tracker.mountMode
        findViewById<ImageView>(R.id.mount_mode).run {
            setImageResource(mode.icon)
            contentDescription = getString(mode.label)
        }
    }

    private fun click(id: Int, action: (View) -> Unit) = findViewById<View>(id).setOnClickListener(action)

    private fun toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    // --- Destination search & alternative routes (Nominatim + OSRM) ---

    private fun promptDestination() {
        val from = tracker.location?.let { GeoPoint(it.latitude, it.longitude) }
        if (from == null) {
            toast(R.string.route_need_gps)
            return
        }
        askText(R.string.route_search_title, R.string.route_search_hint, "", R.string.route_search_action, maxLength = 200) {
            if (it.isNotEmpty()) searchPlaces(from, it)
        }
    }

    private fun searchPlaces(from: GeoPoint, query: String) {
        toast(R.string.route_searching)
        Routing.searchPlaces(query) { result ->
            result.onFailure { toast(R.string.route_error) }.onSuccess { places ->
                if (places.isEmpty()) {
                    toast(R.string.route_none_found)
                } else {
                    val labels = places.map { it.name }.toTypedArray()
                    AlertDialog.Builder(this)
                        .setTitle(R.string.route_pick_place)
                        .setItems(labels) { _, which ->
                            val place = places[which]
                            fetchAlternativeRoutes(from, place)
                        }
                        .setNegativeButton(R.string.cancel, null)
                        .show()
                }
            }
        }
    }

    private fun fetchAlternativeRoutes(from: GeoPoint, place: PlaceResult) {
        toast(R.string.route_loading)
        Routing.fetchRoutes(from, GeoPoint(place.lat, place.lon), tracker.vehicle) { result ->
            result.onFailure { toast(R.string.route_error) }.onSuccess { routes ->
                if (routes.isEmpty()) {
                    toast(R.string.route_error)
                    return@onSuccess
                }
                plannedRoutes = routes
                selectedRouteIndex = 0
                destinationName = place.name.substringBefore(',').trim().ifEmpty { place.name }
                map?.setPlannedRoutes(plannedRoutes, selectedRouteIndex, fit = true)
                renderRouteBar()
            }
        }
    }

    private fun clearPlannedRoutes() {
        plannedRoutes = emptyList()
        selectedRouteIndex = 0
        destinationName = ""
        map?.clearPlannedRoutes()
        renderRouteBar()
    }

    private fun renderRouteBar() {
        val bar = findViewById<View>(R.id.route_bar)
        val hasRoutes = plannedRoutes.isNotEmpty()
        bar.visible = hasRoutes
        if (!hasRoutes) return
        findViewById<TextView>(R.id.route_dest).text = destinationName
        val container = findViewById<ViewGroup>(R.id.route_options)
        container.removeAllViews()
        val unit = prefs.unit
        val padH = (10 * resources.displayMetrics.density).toInt()
        val padV = (4 * resources.displayMetrics.density).toInt()
        val marginEnd = (8 * resources.displayMetrics.density).toInt()
        plannedRoutes.forEachIndexed { idx, r ->
            val mins = (r.durationS / 60.0).roundToInt().coerceAtLeast(1)
            val dist = "${formatDistance(r.distanceM, unit)} ${unit.distance}"
            val chip = TextView(this).apply {
                text = "${getString(R.string.route_option, idx + 1)} · $dist · ${mins}m"
                textSize = 12f
                setPadding(padH, padV, padH, padV)
                setTextColor(if (idx == selectedRouteIndex) getColor(R.color.accent) else Color.WHITE)
                setBackgroundResource(R.drawable.bg_round)
                layoutParams = ViewGroup.MarginLayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMarginEnd(marginEnd) }
                setOnClickListener {
                    selectedRouteIndex = idx
                    map?.setPlannedRoutes(plannedRoutes, selectedRouteIndex, fit = false)
                    renderRouteBar()
                }
            }
            container.addView(chip)
        }
    }
}

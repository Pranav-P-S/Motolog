package com.example.speedometer

import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.database.sqlite.SQLiteException
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationManager.GPS_PROVIDER
import android.location.OnNmeaMessageListener
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build.VERSION.SDK_INT
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock.elapsedRealtime
import android.os.SystemClock.elapsedRealtimeNanos
import android.util.Log
import android.widget.Toast
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executors

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        tracker = Tracker(this)
        Tiles.cacheDir = cacheDir
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) Tiles.clear()
    }

    companion object {
        lateinit var tracker: Tracker
            private set
    }
}

enum class State { IDLE, RECORDING, PAUSED }

/** A position and speed worked out without GPS. */
class Estimate(val at: GeoPoint, val speed: Float, val bearing: Float)

/**
 * Owns the GPS, the running trip and access to storage. Main thread only; storage runs on [io].
 * GPS is on only while a screen is watching or a trip is recording.
 */
class Tracker(private val app: Application) : LocationListener {
    private val gps = app.getSystemService(LocationManager::class.java)
    private val motion = MotionCollector(app) { hasFix }
    val prefs = Preferences(app)
    private val db = Db(app)
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** Called on every fix. Set while a screen is visible, null otherwise. */
    var watcher: (() -> Unit)? = null
        set(value) {
            field = value
            updateGps()
        }

    val vehicle get() = prefs.vehicle

    fun choose(vehicle: Vehicle) {
        prefs.vehicle = vehicle
        loadOdometer()
    }

    val mountMode get() = prefs.mountMode

    fun setMountMode(mode: MountMode) {
        prefs.mountMode = mode
        meter.mountMode = mode
        motion.fusion.reckoner.limit = mode.reckonSeconds
    }

    // --- GPS ---

    var location: Location? = null
        private set
    var satellitesUsed = 0
        private set
    var satellitesVisible = 0
        private set
    private var fixAt = -FIX_TIMEOUT
    private var listening = false

    val hasFix get() = elapsedRealtime() - fixAt < FIX_TIMEOUT

    /** Current speed in m/s. Falls to 0 when the signal is lost rather than freezing on the last value. */
    val speed: Float
        get() = location?.takeIf { hasFix && it.speed >= MIN_SPEED }?.speed ?: 0f
    var speeding = false
        private set

    /** Direction of travel in degrees, or null while standing: a receiver at rest reports random ones. */
    val heading: Float? get() = location?.takeIf { hasFix && it.speed >= MIN_SPEED && it.hasBearing() }?.bearing

    /** Metres above sea level, or null while unknown. */
    val height: Double? get() = location?.takeIf { hasFix }?.let(::heightOf)

    /** From the height GPS measures up to sea level. The two differ by up to 100 m, depending on the place. */
    private var seaLevel: Double? = null
    private val nmeaListener = OnNmeaMessageListener { message, _ ->
        heardAt = elapsedRealtime()
        seaLevelIn(message)?.let { seaLevel = it }
    }
    private val needsNmea = SDK_INT < 35 // newer versions work out the height above sea level themselves

    private fun heightOf(fix: Location): Double? = when {
        SDK_INT >= 34 && fix.hasMslAltitude() -> fix.mslAltitudeMeters
        fix.hasAltitude() -> seaLevel?.let { fix.altitude - it }
        else -> null
    }

    // --- Without GPS (experimental) ---

    private var goodFix: Location? = null // the last one precise enough to measure from
    private val awake = app.getSystemService(PowerManager::class.java)
        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "speedometer:reckoning")

    val canReckon get() = motion.canReckon

    /** The sensors now know which way the vehicle faces, however the phone lies. */
    val aligned get() = state == State.RECORDING && motion.fusion.aligner.aligned

    fun setReckoning(on: Boolean) {
        prefs.reckoning = on
        keepAwake()
    }

    /** Sensors stop with the processor, so a gap in GPS with the screen off would go unmeasured. */
    @SuppressLint("WakelockTimeout") // released when the recording pauses or ends
    private fun keepAwake() {
        val want = state == State.RECORDING && prefs.reckoning && canReckon
        if (want && !awake.isHeld) awake.acquire() else if (!want && awake.isHeld) awake.release()
    }

    /** Estimated travel since the last good fix, or null while GPS is fine or nothing can be estimated. */
    private val gap: DeadReckoner?
        get() {
            if (!prefs.reckoning || state != State.RECORDING) return null
            val fix = goodFix ?: return null
            val reckoner = motion.fusion.reckoner
            return reckoner.takeIf {
                it.ready && motion.fusion.aligner.aligned && it.startNanos == fix.elapsedRealtimeNanos &&
                    elapsedRealtimeNanos() - fix.elapsedRealtimeNanos > GAP
            }
        }

    /** Where the sensors say we are, for as long as they can be believed. */
    val estimate: Estimate?
        get() {
            val g = gap?.takeUnless { it.expired } ?: return null
            val at = offset(goodFix!!.latitude, goodFix!!.longitude, g.east, g.north)
            return Estimate(at, g.speed.toFloat(), Math.toDegrees(g.course).toFloat())
        }

    /** Metres of this trip, with any estimated part that GPS has yet to confirm. */
    val distance get() = meter.distance + (gap?.distance ?: 0.0)

    val hasPermission get() = app.checkSelfPermission(ACCESS_FINE_LOCATION) == PERMISSION_GRANTED
    val gpsEnabled get() = gps.isProviderEnabled(GPS_PROVIDER)

    private val satelliteCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            heardAt = elapsedRealtime()
            satellitesVisible = status.satelliteCount
            satellitesUsed = (0 until status.satelliteCount).count(status::usedInFix)
        }

        override fun onStopped() {
            satellitesVisible = 0
            satellitesUsed = 0
        }
    }

    /** Also call after the location permission is granted. */
    @SuppressLint("MissingPermission") // hasPermission is checked
    fun updateGps() {
        val want = (watcher != null || state == State.RECORDING) && hasPermission && GPS_PROVIDER in gps.allProviders
        main.removeCallbacks(hangUp)
        if (want == listening) return
        if (want) {
            listening = true
            // Somewhere to centre the map until the first fix arrives.
            if (location == null) location = gps.allProviders.mapNotNull(gps::getLastKnownLocation).maxByOrNull { it.time }
            gps.requestLocationUpdates(GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
            gps.registerGnssStatusCallback(satelliteCallback, main)
            if (needsNmea) gps.addNmeaListener(nmeaListener, main)
        } else {
            giveUpAt = elapsedRealtime() + MAX_WAIT
            hangUp.run()
        }
    }

    private var heardAt = 0L // when GPS last reported anything
    private var giveUpAt = 0L

    /**
     * Turns GPS off. Since Android 13 the phone's location service can lock up, and this app with it, if that
     * happens just as the receiver reports. It does so once a second, so this waits for the lull in between.
     */
    private val hangUp = object : Runnable {
        override fun run() {
            val silence = elapsedRealtime() - heardAt
            if (silence !in LULL && silence < SILENT && elapsedRealtime() < giveUpAt) {
                main.postDelayed(this, 50)
                return
            }
            listening = false
            // In this order: the same can happen when the status callback goes while GPS is shutting down.
            gps.unregisterGnssStatusCallback(satelliteCallback)
            if (needsNmea) gps.removeNmeaListener(nmeaListener)
            gps.removeUpdates(this@Tracker)
            satelliteCallback.onStopped()
            fixAt = -FIX_TIMEOUT
        }
    }

    override fun onLocationChanged(fix: Location) {
        heardAt = elapsedRealtime()
        if (watcher == null && state != State.RECORDING) return // GPS is about to be turned off
        location = fix
        fixAt = elapsedRealtime()
        if (state == State.RECORDING && fix.accuracy <= MAX_ACCURACY) {
            val fixedAt = fix.elapsedRealtimeNanos / 1_000_000
            if (prefs.autoPause && fix.hasSpeed()) autoPause.onFix(fix.speed, fixedAt)?.let(::holdClock)
            val course = if (fix.hasBearing() && fix.speed >= MIN_SPEED) Math.toRadians(fix.bearing.toDouble()) else null
            // Past its time limit an estimate no longer helps to join the two fixes.
            val bridge = gap?.takeUnless { it.expired }?.gap
            val accel = motion.fusion.onFix(MotionFix(fix.elapsedRealtimeNanos, fix.speed, course))
            goodFix = fix
            meter.add(
                lat = fix.latitude,
                lon = fix.longitude,
                speed = fix.speed,
                accuracy = fix.accuracy,
                nanos = fix.elapsedRealtimeNanos,
                bearingRad = (accel?.course ?: course)?.toFloat(),
                worldAxEast = accel?.east,
                worldAyNorth = accel?.north,
                gap = bridge,
                clockMs = fixedAt - startedElapsed,
                altitude = if (fix.hasAltitude()) fix.altitude else null,
                height = heightOf(fix)?.toFloat()
            )
            if (elapsedRealtime() - savedAt >= CHECKPOINT) save()
        }
        checkSpeedLimit()
        watcher?.invoke()
    }

    // Android 10 and older call these without providing defaults.
    override fun onProviderEnabled(provider: String) = Unit
    override fun onProviderDisabled(provider: String) = Unit

    @Deprecated("Required before Android 10")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    private fun checkSpeedLimit() {
        val was = speeding
        val limit = prefs.speedLimit
        // Once over, require a small drop before re-arming so hovering at the limit does not beep repeatedly.
        speeding = limit > 0 && speed > if (was) limit - 0.8f else limit
        if (speeding && !was) try {
            val tone = ToneGenerator(AudioManager.STREAM_MUSIC, ToneGenerator.MAX_VOLUME)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 500)
            main.postDelayed(tone::release, 1000)
        } catch (e: RuntimeException) { // no audio track free
            Log.w(TAG, "Speed alert not played", e)
        }
    }

    // --- Trip ---

    var state = State.IDLE
        private set
    var meter = TripMeter(prefs.mountMode)
        private set
    private var startedAt = 0L
    private var startedElapsed = 0L // the same moment on the clock that GPS fixes use
    private var banked = 0L // recorded time before the last pause
    private var resumedAt = 0L
    private var savedAt = 0L
    private var savedOdometer = 0.0

    /** Recorded time in ms, pauses excluded. */
    val elapsed get() = banked + if (state == State.RECORDING && !autoPause.paused) elapsedRealtime() - resumedAt else 0

    private var autoPause = AutoPause()

    /** Recording, but with the clock stopped until the vehicle moves. */
    val autoPaused get() = state == State.RECORDING && autoPause.paused

    fun setAutoPause(on: Boolean) {
        prefs.autoPause = on
        if (!on && autoPaused) {
            autoPause = AutoPause()
            resumedAt = elapsedRealtime()
            TrackService.update(app)
        }
    }

    /** Stops or restarts the trip's clock, as of a moment just past. */
    private fun holdClock(at: Long) {
        if (autoPause.paused) banked += (at - resumedAt).coerceAtLeast(0) else resumedAt = maxOf(at, resumedAt)
        TrackService.update(app)
    }

    /** Lifetime metres of the current vehicle, including the running trip. */
    val odometer get() = savedOdometer + distance

    init {
        motion.fusion.reckoner.limit = mountMode.reckonSeconds
        loadOdometer()
    }

    /** Requires the location permission and a visible activity. */
    fun start() {
        if (state != State.IDLE) return
        startedAt = System.currentTimeMillis()
        startedElapsed = elapsedRealtime()
        savedAt = startedElapsed
        resume()
    }

    fun resume() {
        if (state == State.RECORDING) return
        resumedAt = elapsedRealtime()
        autoPause = AutoPause()
        enter(State.RECORDING)
    }

    fun pause() {
        if (state != State.RECORDING) return
        bank()
        enter(State.PAUSED)
        save()
    }

    /** Ends the trip and tells the user whether it was kept. */
    fun stop() {
        if (state == State.IDLE) return
        bank()
        if (meter.distance < MIN_TRIP) {
            toast(R.string.trip_too_short)
        } else {
            save {
                prefs.unseenTrip = true
                toast(R.string.trip_saved)
                reloadIfIdle() // also takes in trips restored while this one ran
            }
            savedOdometer += meter.distance
        }
        meter = TripMeter(prefs.mountMode)
        banked = 0
        enter(State.IDLE)
    }

    private fun bank() {
        banked = elapsed
        resumedAt = elapsedRealtime()
        meter.pause(gap?.gap)
        goodFix = null
    }

    private fun enter(new: State) {
        state = new
        if (new == State.RECORDING) motion.start() else motion.stop()
        keepAwake()
        updateGps()
        // The service reads the state and shows, updates or removes itself. Stopping it directly could
        // race its startup, which Android punishes with a crash.
        app.startForegroundService(Intent(app, TrackService::class.java))
    }

    /** Checkpoints the trip, so a killed process or flat battery costs seconds, not the whole ride. */
    private fun save(done: () -> Unit = {}) {
        savedAt = elapsedRealtime()
        if (meter.distance < MIN_TRIP) return
        val trip = Trip(startedAt, elapsed, meter.distance, meter.maxSpeed, vehicle, meter.stats(), meter.climb)
        val route = meter.route.toBytes()
        query({ db.save(trip, route) }, ::reloadIfIdle) { done() }
    }

    private fun toast(text: Int) = Toast.makeText(app, text, Toast.LENGTH_SHORT).show()

    // --- Storage. Results arrive on the main thread. ---

    /** A failure, such as a full disk, is reported but must not end a recording. */
    private fun <T> query(work: () -> T, failed: () -> Unit = {}, done: (T) -> Unit) = io.execute {
        try {
            val result = work()
            main.post { done(result) }
        } catch (e: SQLiteException) {
            Log.e(TAG, "Storage error", e)
            main.post {
                toast(R.string.storage_error)
                failed()
            }
        }
    }

    /** After a failed write, shows what is really stored. Mid-trip, that would count the trip twice. */
    private fun reloadIfIdle() {
        if (state == State.IDLE) loadOdometer()
    }

    private fun loadOdometer() {
        val v = vehicle
        query({ db.odometer(v) }) {
            if (v == vehicle) savedOdometer = it
            watcher?.invoke()
        }
    }

    /** Matches the current vehicle's real odometer. Not while a trip is running. */
    fun setOdometer(metres: Double) {
        if (state != State.IDLE) return
        val v = vehicle
        savedOdometer = metres
        query({ db.setOdometer(v, metres) }, ::reloadIfIdle) {}
    }

    /** Finished trips, newest first. The running trip is left out: deleting it would corrupt the odometer. */
    fun trips(done: (List<Trip>) -> Unit) {
        val running = if (state == State.IDLE) 0 else startedAt
        query({ db.trips().filter { it.start != running } }, done = done)
    }

    /** Passes on null if there is no such trip, or if it is no longer [wanted] when its turn comes. */
    fun route(start: Long, wanted: () -> Boolean = { true }, done: (Route?) -> Unit) =
        query({ if (wanted()) db.route(start) else null }, done = done)

    fun convertToLowData(start: Long, done: () -> Unit) = query({ db.convertToLowData(start) }) { done() }

    fun delete(starts: Set<Long>, done: () -> Unit) = query({ db.delete(starts) }) { done() }

    fun rename(start: Long, name: String?) = query({ db.rename(start, name) }) {}

    /** Writes a trip to a file that other apps can be given, or passes null if that fails. */
    fun export(start: Long, format: TripExport, name: String, done: (File?) -> Unit) = query({
        val stamp = SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.ROOT).format(start)
        val route = db.route(start)
        try {
            if (route == null) null else ExportProvider.newFile(app, "trip-$stamp.${format.extension}").also { file ->
                file.bufferedWriter().use { format.write(start, route, name, it) }
            }
        } catch (e: IOException) {
            Log.e(TAG, "Export failed", e)
            null
        }
    }, done = done)

    /** Saves every trip and odometer to a file the user picked, and passes on whether that worked. Not mid-trip. */
    fun backUp(to: Uri, done: (Boolean) -> Unit) {
        if (state != State.IDLE) return done(false)
        query({
            storing {
                val out = app.contentResolver.openOutputStream(to, "wt") ?: throw IOException("No stream")
                out.buffered().use { TripBackup.write(db.trips(), Vehicle.entries.associateWith(db::odometer), it, db::routeBytes) }
            } != null
        }, done = done)
    }

    /** Adds the trips from a backup and passes on how many were new, or null if it is not one. Not mid-trip. */
    fun restore(from: Uri, done: (Int?) -> Unit) {
        if (state != State.IDLE) return done(null)
        query({
            storing {
                val input = app.contentResolver.openInputStream(from) ?: throw IOException("No stream")
                input.buffered().use { db.restore(TripBackup.Reader(it)) }
            }
        }) {
            reloadIfIdle()
            done(it)
        }
    }

    /** Null if the file cannot be read or written. Other apps' providers can fail in any way; storage errors pass. */
    private fun <T> storing(work: () -> T): T? = try {
        work()
    } catch (e: SQLiteException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "File error", e)
        null
    }

    private companion object {
        const val TAG = "Tracker"
        const val FIX_TIMEOUT = 4000L // ms
        val LULL = 200L..500L // ms after a report
        const val SILENT = 1500L // ms; no reports are coming
        const val MAX_WAIT = 4000L // ms
        const val GAP = 2_500_000_000L // ns without a good fix before estimating
        const val CHECKPOINT = 30_000L // ms
        const val MIN_TRIP = 10.0 // metres
    }
}

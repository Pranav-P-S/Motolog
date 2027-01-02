package com.example.speedometer

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** A recorded trip. [start] (epoch ms) doubles as its id. Durations in ms, distances in m, speeds in m/s. */
class Trip(
    val start: Long,
    val duration: Long,
    val distance: Double,
    val maxSpeed: Float,
    val vehicle: Vehicle,
    val stats: TripStats = TripStats(highDetail = false),
    /** Metres climbed, or null if unknown. */
    val climb: Float? = null,
    val name: String? = null
) {
    val avgSpeed get() = averageSpeed(distance, duration)
}

/** Not for the main thread: go through [Tracker]. */
class Db(context: Context) : SQLiteOpenHelper(context, "trips.db", null, 3) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE trips(
               start INTEGER PRIMARY KEY,
               duration INTEGER NOT NULL,
               distance REAL NOT NULL,
               max_speed REAL NOT NULL,
               vehicle INTEGER NOT NULL,
               route BLOB NOT NULL,
               high_detail INTEGER NOT NULL DEFAULT 0,
               mount_mode INTEGER NOT NULL DEFAULT 0,
               brake_ms INTEGER NOT NULL DEFAULT 0,
               accel_ms INTEGER NOT NULL DEFAULT 0,
               brake_count INTEGER NOT NULL DEFAULT 0,
               longest_brake_m REAL NOT NULL DEFAULT 0,
               max_accel_g REAL NOT NULL DEFAULT 0,
               max_brake_g REAL NOT NULL DEFAULT 0,
               max_lat_g REAL NOT NULL DEFAULT 0,
               climb REAL,
               name TEXT)"""
        )
        // Kept by triggers so it is always in step with trips, yet deleting a trip does not roll it back.
        db.execSQL("CREATE TABLE odometer(vehicle INTEGER PRIMARY KEY, metres REAL NOT NULL)")
        db.execSQL(
            """CREATE TRIGGER trip_added AFTER INSERT ON trips BEGIN
               UPDATE odometer SET metres = metres + NEW.distance WHERE vehicle = NEW.vehicle; END"""
        )
        db.execSQL(
            """CREATE TRIGGER trip_grew AFTER UPDATE OF distance ON trips BEGIN
               UPDATE odometer SET metres = metres + NEW.distance - OLD.distance WHERE vehicle = NEW.vehicle; END"""
        )
    }

    /** Every start, so that a vehicle added in an update gets its row. */
    override fun onOpen(db: SQLiteDatabase) {
        for (v in Vehicle.entries) db.execSQL("INSERT OR IGNORE INTO odometer VALUES(${v.ordinal}, 0)")
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        if (old < 2) {
            db.execSQL("ALTER TABLE trips ADD COLUMN high_detail INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE trips ADD COLUMN mount_mode INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE trips ADD COLUMN brake_ms INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE trips ADD COLUMN accel_ms INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE trips ADD COLUMN brake_count INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE trips ADD COLUMN longest_brake_m REAL NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE trips ADD COLUMN max_accel_g REAL NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE trips ADD COLUMN max_brake_g REAL NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE trips ADD COLUMN max_lat_g REAL NOT NULL DEFAULT 0")
        }
        if (old < 3) {
            db.execSQL("ALTER TABLE trips ADD COLUMN climb REAL")
            db.execSQL("ALTER TABLE trips ADD COLUMN name TEXT")
        }
    }

    /**
     * Updates the trip's earlier checkpoint, or inserts its first. (SQLite before Android 11 has no upsert.)
     * Leaves the name alone.
     */
    fun save(t: Trip, route: ByteArray) {
        val values = values(t, route)
        val db = writableDatabase
        if (db.update("trips", values, "start = ${t.start}", null) == 0) db.insertOrThrow("trips", null, values)
    }

    private fun values(t: Trip, route: ByteArray): ContentValues {
        val s = t.stats
        val values = ContentValues()
        values.put("start", t.start)
        values.put("duration", t.duration)
        values.put("distance", t.distance)
        values.put("max_speed", t.maxSpeed)
        values.put("vehicle", t.vehicle.ordinal)
        values.put("route", route)
        values.put("high_detail", if (s.highDetail) 1 else 0)
        values.put("mount_mode", s.mountMode.ordinal)
        values.put("brake_ms", s.brakeMs)
        values.put("accel_ms", s.accelMs)
        values.put("brake_count", s.brakeCount)
        values.put("longest_brake_m", s.longestBrakeDist)
        values.put("max_accel_g", s.maxAccelG)
        values.put("max_brake_g", s.maxBrakeG)
        values.put("max_lat_g", s.maxLatG)
        values.put("climb", t.climb)
        return values
    }

    fun rename(start: Long, name: String?) =
        writableDatabase.execSQL("UPDATE trips SET name = ? WHERE start = ?", arrayOf(name, start))

    /**
     * Adds the trips that are not here yet and returns how many. Each odometer ends at the backup's reading plus
     * what only this phone has recorded, and never goes down.
     */
    fun restore(backup: TripBackup.Reader): Int {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val here = trips()
            val known = here.mapTo(HashSet()) { it.start }
            val before = Vehicle.entries.map(::odometer)
            var added = 0
            backup.forEachRoute { trip, route ->
                if (!known.add(trip.start)) return@forEachRoute
                db.insertOrThrow("trips", null, values(trip, route).apply { put("name", trip.name) })
                added++
            }
            for (v in Vehicle.entries) {
                val extra = here.filter { it.vehicle == v && it.start !in backup.trips }.sumOf { it.distance }
                setOdometer(v, maxOf(before[v.ordinal], (backup.odometers[v] ?: 0.0) + extra))
            }
            db.setTransactionSuccessful()
            return added
        } finally {
            db.endTransaction()
        }
    }

    fun trips(): List<Trip> = readableDatabase.rawQuery(
        """SELECT start, duration, distance, max_speed, vehicle,
           high_detail, mount_mode, brake_ms, accel_ms, brake_count,
           longest_brake_m, max_accel_g, max_brake_g, max_lat_g, climb, name
           FROM trips ORDER BY start DESC""", null
    ).use { c ->
        List(c.count) {
            c.moveToPosition(it)
            val mountIdx = c.getInt(6).coerceIn(0, MountMode.entries.lastIndex)
            val stats = TripStats(
                highDetail = c.getInt(5) != 0,
                mountMode = MountMode.entries[mountIdx],
                brakeMs = c.getLong(7),
                accelMs = c.getLong(8),
                brakeCount = c.getInt(9),
                longestBrakeDist = c.getDouble(10),
                maxAccelG = c.getFloat(11),
                maxBrakeG = c.getFloat(12),
                maxLatG = c.getFloat(13)
            )
            Trip(
                c.getLong(0), c.getLong(1), c.getDouble(2), c.getFloat(3), Vehicle.entries[c.getInt(4)], stats,
                climb = if (c.isNull(14)) null else c.getFloat(14), name = c.getString(15)
            )
        }
    }

    fun route(start: Long): Route? = routeBytes(start)?.let(Route::fromBytes)

    fun routeBytes(start: Long): ByteArray? =
        readableDatabase.rawQuery("SELECT route FROM trips WHERE start = $start", null).use {
            if (it.moveToFirst()) it.getBlob(0) else null
        }

    /** Strips per-point telemetry and motion stats down to the compact low-data variant. */
    fun convertToLowData(start: Long) {
        val current = route(start) ?: return
        val compact = current.toLowDataBytes()
        val values = ContentValues().apply {
            put("route", compact)
            put("high_detail", 0)
            put("brake_ms", 0L)
            put("accel_ms", 0L)
            put("brake_count", 0)
            put("longest_brake_m", 0.0)
            put("max_accel_g", 0f)
            put("max_brake_g", 0f)
            put("max_lat_g", 0f)
        }
        writableDatabase.update("trips", values, "start = $start", null)
    }

    fun delete(starts: Collection<Long>) =
        writableDatabase.execSQL("DELETE FROM trips WHERE start IN (${starts.joinToString()})")

    fun setOdometer(v: Vehicle, metres: Double) =
        writableDatabase.execSQL("UPDATE odometer SET metres = ? WHERE vehicle = ?", arrayOf(metres, v.ordinal))

    fun odometer(v: Vehicle): Double =
        readableDatabase.rawQuery("SELECT metres FROM odometer WHERE vehicle = ${v.ordinal}", null).use {
            if (it.moveToFirst()) it.getDouble(0) else 0.0
        }
}

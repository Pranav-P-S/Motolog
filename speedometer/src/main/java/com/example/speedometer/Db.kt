package com.example.speedometer

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/** A recorded trip. [start] (epoch ms) doubles as its id. Durations in ms, distances in m, speeds in m/s. */
class Trip(val start: Long, val duration: Long, val distance: Double, val maxSpeed: Float, val vehicle: Vehicle) {
    val avgSpeed get() = averageSpeed(distance, duration)
}

/** Not for the main thread: go through [Tracker]. */
class Db(context: Context) : SQLiteOpenHelper(context, "trips.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE trips(start INTEGER PRIMARY KEY, duration INTEGER NOT NULL, distance REAL NOT NULL,
               max_speed REAL NOT NULL, vehicle INTEGER NOT NULL, route BLOB NOT NULL)"""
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

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit

    /** Updates the trip's earlier checkpoint, or inserts its first. (SQLite before Android 11 has no upsert.) */
    fun save(t: Trip, route: ByteArray) {
        val values = ContentValues()
        values.put("start", t.start)
        values.put("duration", t.duration)
        values.put("distance", t.distance)
        values.put("max_speed", t.maxSpeed)
        values.put("vehicle", t.vehicle.ordinal)
        values.put("route", route)
        val db = writableDatabase
        if (db.update("trips", values, "start = ${t.start}", null) == 0) db.insertOrThrow("trips", null, values)
    }

    fun trips(): List<Trip> = readableDatabase.rawQuery(
        "SELECT start, duration, distance, max_speed, vehicle FROM trips ORDER BY start DESC", null
    ).use { c ->
        List(c.count) {
            c.moveToPosition(it)
            Trip(c.getLong(0), c.getLong(1), c.getDouble(2), c.getFloat(3), Vehicle.entries[c.getInt(4)])
        }
    }

    fun route(start: Long): Route? =
        readableDatabase.rawQuery("SELECT route FROM trips WHERE start = $start", null).use {
            if (it.moveToFirst()) Route.fromBytes(it.getBlob(0)) else null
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

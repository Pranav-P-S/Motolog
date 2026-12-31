package com.example.speedometer

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import java.text.DateFormat

class HistoryActivity : Activity() {
    private val tracker = App.tracker
    private val prefs = tracker.prefs
    private val dates = DateFormat.getDateInstance(DateFormat.MEDIUM)
    private var trips = emptyList<Trip>()

    /** Chosen trips, or null when not selecting. */
    private var selected: MutableSet<Long>? = null

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        setContentView(R.layout.activity_history)
        val list = findViewById<ListView>(R.id.list)
        edgeToEdge(findViewById(R.id.root)) { left, top, right, bottom ->
            findViewById<View>(R.id.root).setPadding(left, top, right, 0)
            list.setPadding(list.paddingLeft, 0, list.paddingRight, list.paddingLeft + bottom)
        }
        findViewById<View>(R.id.back).setOnClickListener { finish() }
        findViewById<View>(R.id.select).setOnClickListener { select() }
        saved?.getLongArray("selected")?.let { selected = it.toMutableSet() }
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, id ->
            val chosen = selected
            if (chosen == null) {
                startActivity(TripActivity.intent(this, trips[position]))
            } else {
                if (!chosen.remove(id)) chosen.add(id)
                update()
            }
        }
        prefs.unseenTrip = false
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        selected?.let { out.putLongArray("selected", it.toLongArray()) }
    }

    @Deprecated("The replacement needs Android 13")
    override fun onBackPressed() {
        if (selected == null) return super.onBackPressed()
        selected = null
        update()
    }

    private fun load() = tracker.trips {
        trips = it
        update()
        findViewById<View>(R.id.empty).visible = it.isEmpty()
    }

    private fun update() {
        adapter.notifyDataSetChanged()
        val chosen = selected
        findViewById<TextView>(R.id.select).run {
            visible = trips.isNotEmpty()
            text = when {
                chosen == null -> getString(R.string.select)
                chosen.isEmpty() -> getString(R.string.cancel)
                else -> getString(R.string.delete_count, chosen.size)
            }
        }
    }

    /** The one button: starts selecting, cancels an empty selection, or deletes. */
    private fun select() {
        val chosen = selected
        if (chosen.isNullOrEmpty()) {
            selected = if (chosen == null) mutableSetOf() else null
            update()
            return
        }
        AlertDialog.Builder(this)
            .setMessage(resources.getQuantityString(R.plurals.delete_confirm, chosen.size, chosen.size))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete) { _, _ ->
                selected = null
                update()
                tracker.delete(chosen, ::load)
            }
            .show()
    }

    private class Row(view: View) {
        val date: TextView = view.findViewById(R.id.date)
        val icon: ImageView = view.findViewById(R.id.vehicle_icon)
        val distance: TextView = view.findViewById(R.id.distance)
        val mark: ImageView = view.findViewById(R.id.mark)
        val duration: TextView = view.findViewById(R.id.duration)
        val speed: TextView = view.findViewById(R.id.avg_speed)
        val badge: TextView = view.findViewById(R.id.detail_badge)
        val map: MapView = view.findViewById(R.id.map)
        var trip = 0L

        init {
            view.findViewById<View>(R.id.card).clipToOutline = true // rounds the map's corners too
        }
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = trips.size
        override fun getItem(position: Int) = trips[position]
        override fun getItemId(position: Int) = trips[position].start
        override fun hasStableIds() = true

        override fun getView(position: Int, old: View?, parent: ViewGroup): View {
            val view = old ?: layoutInflater.inflate(R.layout.item_trip, parent, false).also { it.tag = Row(it) }
            val row = view.tag as Row
            val trip = trips[position]
            val unit = prefs.unit
            val date = dates.format(trip.start)
            row.date.text = date
            row.date.visible = position == 0 || date != dates.format(trips[position - 1].start)
            row.icon.setImageResource(trip.vehicle.icon)
            row.distance.text = "${formatDistance(trip.distance, unit)} ${unit.distance}"
            row.duration.text = formatDuration(trip.duration)
            row.speed.text = "${speedText(trip.avgSpeed, unit)} ${unit.speed}"
            row.badge.text = getString(if (trip.stats.highDetail) R.string.high_detail else R.string.low_data)
            row.badge.setTextColor(getColor(if (trip.stats.highDetail) R.color.accent else R.color.muted))
            val chosen = selected?.contains(trip.start)
            row.mark.contentDescription = if (chosen == true) getString(R.string.selected) else null
            row.mark.setImageResource(
                when (chosen) {
                    null -> R.drawable.ic_chevron
                    true -> R.drawable.ic_checked
                    false -> R.drawable.ic_unchecked
                }
            )
            if (row.trip != trip.start) {
                row.trip = trip.start
                row.map.dark = prefs.darkMap
                row.map.showTrip(null)
                tracker.route(trip.start) { if (row.trip == trip.start) row.map.showTrip(it) }
            }
            return view
        }
    }
}

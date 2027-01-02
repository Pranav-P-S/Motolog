package com.example.speedometer

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class HistoryActivity : Activity() {
    private val tracker = App.tracker
    private val prefs = tracker.prefs
    private val dates = DateFormat.getDateInstance(DateFormat.MEDIUM)
    private var trips = emptyList<Trip>()
    private lateinit var totals: View

    /** Recently shown routes, by trip, so that scrolling back does not blank their maps. Limited by points. */
    private val routes = object : LruCache<Long, Route>(50_000) {
        override fun sizeOf(key: Long, value: Route) = value.size + 1
    }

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
        findViewById<View>(R.id.more).setOnClickListener(::showMenu)
        saved?.getLongArray("selected")?.let { selected = it.toMutableSet() }
        totals = layoutInflater.inflate(R.layout.totals, list, false)
        list.addHeaderView(totals, null, false)
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, id ->
            val chosen = selected
            val trip = list.getItemAtPosition(position) as Trip
            if (chosen == null) {
                startActivity(TripActivity.intent(this, trip))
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
        showTotals()
        val chosen = selected
        findViewById<View>(R.id.more).visible = chosen == null
        findViewById<TextView>(R.id.select).run {
            visible = trips.isNotEmpty()
            text = when {
                chosen == null -> getString(R.string.select)
                chosen.isEmpty() -> getString(R.string.cancel)
                else -> getString(R.string.delete_count, chosen.size)
            }
        }
    }

    private fun showTotals() {
        val unit = prefs.unit
        val labels = intArrayOf(R.string.this_week, R.string.this_month, R.string.this_year)
        intArrayOf(R.id.week, R.id.month, R.id.year).zip(TripTotals.of(trips, Calendar.getInstance())).forEachIndexed { i, (id, total) ->
            val view = totals.findViewById<TextView>(id)
            view.visible = trips.isNotEmpty()
            view.tile(
                "${formatDistance(total.metres, unit)} ${unit.distance}",
                resources.getQuantityString(R.plurals.trip_count, total.count, total.count), labels[i], 1.3f
            )
        }
    }

    // --- Backup ---

    private fun showMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        val idle = tracker.state == State.IDLE // the running trip is not complete, and its odometer still moves
        popup.menu.add(R.string.back_up).setEnabled(idle && trips.isNotEmpty()).setOnMenuItemClickListener {
            val day = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(System.currentTimeMillis())
            pickFile(
                BACK_UP, Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip")
                    .putExtra(Intent.EXTRA_TITLE, "speedometer-trips-$day.zip")
            )
            true
        }
        popup.menu.add(R.string.restore).setEnabled(idle).setOnMenuItemClickListener {
            pickFile(RESTORE, Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")) // some file apps do not know ZIP's type
            true
        }
        if (!idle) popup.menu.add(R.string.backup_mid_trip).isEnabled = false
        popup.show()
    }

    private fun pickFile(request: Int, intent: Intent) = try {
        startActivityForResult(intent.addCategory(Intent.CATEGORY_OPENABLE), request)
    } catch (e: ActivityNotFoundException) {
        toast(getString(R.string.no_file_app))
    }

    @Deprecated("The replacement needs a library")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val file = data?.data
        if (result != RESULT_OK || file == null) return
        if (request == BACK_UP) tracker.backUp(file) {
            toast(getString(if (it) R.string.backed_up else R.string.backup_failed))
        } else tracker.restore(file) { added ->
            toast(
                when (added) {
                    null -> getString(R.string.not_a_backup)
                    0 -> getString(R.string.nothing_to_restore)
                    else -> resources.getQuantityString(R.plurals.restored, added, added)
                }
            )
            load()
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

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
        val name: TextView = view.findViewById(R.id.name)
        val icon: ImageView = view.findViewById(R.id.vehicle_icon)
        val distance: TextView = view.findViewById(R.id.distance)
        val mark: ImageView = view.findViewById(R.id.mark)
        val duration: TextView = view.findViewById(R.id.duration)
        val speed: TextView = view.findViewById(R.id.avg_speed)
        val badge: TextView = view.findViewById(R.id.detail_badge)
        val map: MapView = view.findViewById(R.id.map)
        @Volatile
        var trip = 0L // read on the storage thread too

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
            row.name.text = trip.name
            row.name.visible = trip.name != null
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
                val known = routes[trip.start]
                row.map.showTrip(known)
                if (known == null) tracker.route(trip.start, wanted = { row.trip == trip.start }) {
                    if (it != null) routes.put(trip.start, it)
                    if (row.trip == trip.start) row.map.showTrip(it)
                }
            }
            return view
        }
    }

    private companion object {
        const val BACK_UP = 1
        const val RESTORE = 2
    }
}

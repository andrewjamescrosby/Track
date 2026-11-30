package com.blyzard.track

import android.content.Intent
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * One saved track on the OpenStreetMap map, with a timeline underneath:
 * the places you stopped, what is there, and the journeys between them.
 */
class TrackViewActivity : AppCompatActivity() {

    private lateinit var db: TrackDb
    private lateinit var map: MapView
    private lateinit var timeline: LinearLayout
    private var trackId = -1L
    private var points: List<TrackPoint> = emptyList()
    private var segments: List<Segment> = emptyList()
    private val stopRows = HashMap<Int, StopRow>()
    private val stopMarkers = HashMap<Int, Marker>()
    private var lookups: ExecutorService? = null

    private class StopRow(val title: TextView, val detail: TextView, val others: TextView, val baseDetail: String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_track_view)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        db = TrackDb.get(this)
        trackId = intent.getLongExtra(EXTRA_TRACK_ID, -1)
        val track = db.track(trackId)
        if (track == null) {
            finish()
            return
        }
        points = db.points(trackId)
        segments = Timeline.build(points)
        title = track.name

        findViewById<TextView>(R.id.stats).text =
            Format.dateTime(track.startedAt) + "\n" +
            Format.summary(points.size, track.distanceM, track.activeMs()) +
            "\nRecorded every " + Format.interval(track.intervalSec) +
            (if (track.pausedMs >= 60_000) " · paused for " + Format.minutes(track.pausedMs) else "")

        map = findViewById(R.id.map)
        timeline = findViewById(R.id.timeline)
        MapSetup.configure(map)
        drawTrack()
        showTimeline()
        lookUpPlacesIfAllowed()
    }

    private fun stops() = segments.filterIsInstance<Segment.Stop>()

    // ---- map ----

    private fun drawTrack() {
        val geo = points.map { GeoPoint(it.lat, it.lon) }
        if (geo.isEmpty()) return

        // One line per stretch between pauses.
        for (stretch in points.indices.groupBy { points[it].segment }.values) {
            val line = MapSetup.trackLine(this, map)
            line.setPoints(stretch.map { geo[it] })
            map.overlays.add(line)
        }
        map.overlays.add(PointDots(this).also { it.points = geo })

        map.overlays.add(marker(geo.first(), getString(R.string.start_marker)))
        if (geo.size > 1) map.overlays.add(marker(geo.last(), getString(R.string.end_marker)))

        for (s in stops()) {
            val m = Marker(map)
            m.position = GeoPoint(s.lat, s.lon)
            m.title = getString(R.string.stop_n, s.number)
            m.icon = BitmapDrawable(resources, StopBadge.bitmap(this, s.number))
            m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            map.overlays.add(m)
            stopMarkers[s.number] = m
        }

        val box = BoundingBox.fromGeoPoints(geo)
        val tiny = box.latitudeSpan < 0.0002 && box.longitudeSpanWithDateLine < 0.0002
        if (tiny) {
            map.controller.setZoom(17.0)
            map.controller.setCenter(geo.first())
        } else {
            // The map has no size until it is laid out, so fit the track once it has one.
            map.addOnFirstLayoutListener { _, _, _, _, _ -> map.zoomToBoundingBox(box, false, padding()) }
        }
    }

    private fun padding() = (48 * resources.displayMetrics.density).toInt()

    private fun marker(at: GeoPoint, label: String): Marker {
        val m = Marker(map)
        m.position = at
        m.title = label
        m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        return m
    }

    /** Shows one stop or journey on the map when its row is tapped. */
    private fun focus(seg: Segment) {
        when (seg) {
            is Segment.Stop -> {
                map.controller.animateTo(GeoPoint(seg.lat, seg.lon), 18.0, 600L)
                stopMarkers[seg.number]?.showInfoWindow()
            }
            is Segment.Journey -> {
                val geo = points.subList(seg.first, seg.last + 1).map { GeoPoint(it.lat, it.lon) }
                if (geo.size > 1) map.zoomToBoundingBox(BoundingBox.fromGeoPoints(geo), true, padding())
            }
        }
    }

    // ---- timeline ----

    private fun showTimeline() {
        if (segments.none { it is Segment.Stop }) {
            val none = layoutInflater.inflate(R.layout.row_journey, timeline, false) as TextView
            none.text = getString(R.string.no_stops)
            none.isClickable = false
            none.setPadding(0, none.paddingTop, 0, none.paddingBottom)
            timeline.addView(none)
        }
        for (seg in segments) {
            when (seg) {
                is Segment.Stop -> addStopRow(seg)
                is Segment.Journey -> addJourneyRow(seg)
            }
        }
    }

    private fun addStopRow(s: Segment.Stop) {
        val row = layoutInflater.inflate(R.layout.row_stop, timeline, false)
        row.findViewById<TextView>(R.id.badge).text = s.number.toString()
        val title = row.findViewById<TextView>(R.id.title)
        val detail = row.findViewById<TextView>(R.id.detail)
        val others = row.findViewById<TextView>(R.id.others)
        title.text = getString(R.string.stop_n, s.number)
        val base = "${Format.clock(s.start)}–${Format.clock(s.end)} · ${Format.minutes(s.durationMs)}"
        detail.text = base
        row.setOnClickListener { focus(s) }
        timeline.addView(row)
        stopRows[s.number] = StopRow(title, detail, others, base)
    }

    private fun addJourneyRow(j: Segment.Journey) {
        val row = layoutInflater.inflate(R.layout.row_journey, timeline, false) as TextView
        row.text = "${j.mode.label} · ${Format.minutes(j.durationMs)} · ${Format.distance(j.distanceM)}"
        row.setOnClickListener { focus(j) }
        timeline.addView(row)
    }

    // ---- naming stops ----

    private fun lookUpPlacesIfAllowed() {
        if (stops().isEmpty()) return
        when (Settings.placeLookup(this)) {
            Settings.LOOKUP_YES -> startLookups()
            Settings.LOOKUP_ASK -> MaterialAlertDialogBuilder(this)
                .setTitle(R.string.name_stops_q)
                .setMessage(R.string.name_stops_explain)
                .setPositiveButton(R.string.look_up) { _, _ ->
                    Settings.setPlaceLookup(this, Settings.LOOKUP_YES)
                    invalidateOptionsMenu()
                    startLookups()
                }
                .setNegativeButton(R.string.not_now) { _, _ ->
                    Settings.setPlaceLookup(this, Settings.LOOKUP_NO)
                    invalidateOptionsMenu()
                }
                .show()
        }
    }

    private fun startLookups() {
        if (lookups != null) return
        val stops = stops()
        for (s in stops) stopRows[s.number]?.title?.setText(R.string.looking_up)
        val service = PlaceService(applicationContext)
        val executor = Executors.newSingleThreadExecutor()
        lookups = executor
        executor.execute {
            for (s in stops) {
                if (Thread.currentThread().isInterrupted) return@execute
                val found = service.lookup(s.lat, s.lon)
                runOnUiThread { showPlace(s.number, found) }
            }
        }
    }

    private fun showPlace(number: Int, found: List<Place>?) {
        if (isFinishing || isDestroyed) return
        val row = stopRows[number] ?: return
        when {
            found == null -> {
                row.title.text = getString(R.string.stop_n, number)
                row.others.setText(R.string.lookup_failed)
                row.others.visibility = View.VISIBLE
            }
            found.isEmpty() -> {
                row.title.text = getString(R.string.stop_n, number)
                row.others.setText(R.string.nothing_named)
                row.others.visibility = View.VISIBLE
            }
            else -> {
                val best = found[0]
                row.title.text = best.name
                row.detail.text = "${row.baseDetail} · ${best.kind}"
                val rest = found.drop(1).take(2)
                if (rest.isNotEmpty()) {
                    row.others.text = "or " + rest.joinToString(", ") { it.name }
                    row.others.visibility = View.VISIBLE
                } else {
                    row.others.visibility = View.GONE
                }
                stopMarkers[number]?.title = best.name
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::map.isInitialized) map.onResume()
    }

    override fun onPause() {
        if (::map.isInitialized) map.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        lookups?.shutdownNow()
        lookups = null
        super.onDestroy()
    }

    // ---- menu ----

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.track_view, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.name_stops)?.let {
            it.isVisible = stops().isNotEmpty()
            it.isChecked = Settings.placeLookup(this) == Settings.LOOKUP_YES
        }
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.name_stops -> { toggleLookups(); true }
        R.id.rename -> { rename(); true }
        R.id.export_gpx -> { exportGpx(); true }
        R.id.delete -> { delete(); true }
        else -> super.onOptionsItemSelected(item)
    }

    private fun toggleLookups() {
        if (Settings.placeLookup(this) == Settings.LOOKUP_YES) {
            Settings.setPlaceLookup(this, Settings.LOOKUP_NO)
        } else {
            Settings.setPlaceLookup(this, Settings.LOOKUP_YES)
            startLookups()
        }
        invalidateOptionsMenu()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun rename() {
        val view = layoutInflater.inflate(R.layout.dialog_name, null)
        val name = view.findViewById<EditText>(R.id.trackName)
        name.setText(title)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.rename)
            .setView(view)
            .setPositiveButton(R.string.save) { _, _ ->
                val chosen = name.text.toString().trim()
                if (chosen.isNotEmpty()) {
                    db.rename(trackId, chosen)
                    title = chosen
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun delete() {
        MaterialAlertDialogBuilder(this)
            .setMessage(R.string.delete_track_q)
            .setPositiveButton(R.string.delete) { _, _ ->
                db.deleteTrack(trackId)
                finish()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun exportGpx() {
        val name = title.toString()
        val dir = File(cacheDir, "gpx").apply { mkdirs() }
        val safe = name.replace(Regex("[^A-Za-z0-9 _-]"), "_").trim().ifEmpty { "track" }
        val file = File(dir, "$safe.gpx")
        file.writeText(GpxWriter.write(name, points))
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/gpx+xml")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, getString(R.string.export_gpx)))
    }

    companion object {
        const val EXTRA_TRACK_ID = "track_id"
    }
}

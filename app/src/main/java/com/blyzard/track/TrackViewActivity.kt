package com.blyzard.track

import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.File

/** One saved track drawn on the OpenStreetMap map, with its figures underneath. */
class TrackViewActivity : AppCompatActivity() {

    private lateinit var db: TrackDb
    private lateinit var map: MapView
    private var trackId = -1L
    private var points: List<TrackPoint> = emptyList()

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
        title = track.name

        findViewById<TextView>(R.id.stats).text =
            Format.dateTime(track.startedAt) + "\n" +
            Format.summary(points.size, track.distanceM, (track.endedAt ?: track.startedAt) - track.startedAt) +
            "\nRecorded every " + Format.interval(track.intervalSec)

        map = findViewById(R.id.map)
        MapSetup.configure(map)
        drawTrack()
    }

    private fun drawTrack() {
        val geo = points.map { GeoPoint(it.lat, it.lon) }
        if (geo.isEmpty()) return

        val line = MapSetup.trackLine(this, map)
        line.setPoints(geo)
        map.overlays.add(line)

        map.overlays.add(marker(geo.first(), getString(R.string.start_marker)))
        if (geo.size > 1) map.overlays.add(marker(geo.last(), getString(R.string.end_marker)))

        val box = BoundingBox.fromGeoPoints(geo)
        val tiny = box.latitudeSpan < 0.0002 && box.longitudeSpan < 0.0002
        if (tiny) {
            map.controller.setZoom(17.0)
            map.controller.setCenter(geo.first())
        } else {
            // The map has no size until it is laid out, so fit the track once it has one.
            val padding = (48 * resources.displayMetrics.density).toInt()
            map.addOnFirstLayoutListener { _, _, _, _, _ ->
                map.zoomToBoundingBox(box, false, padding)
            }
        }
    }

    private fun marker(at: GeoPoint, label: String): Marker {
        val m = Marker(map)
        m.position = at
        m.title = label
        m.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        return m
    }

    override fun onResume() {
        super.onResume()
        if (::map.isInitialized) map.onResume()
    }

    override fun onPause() {
        if (::map.isInitialized) map.onPause()
        super.onPause()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.track_view, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.rename -> { rename(); true }
        R.id.export_gpx -> { exportGpx(); true }
        R.id.delete -> { delete(); true }
        else -> super.onOptionsItemSelected(item)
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

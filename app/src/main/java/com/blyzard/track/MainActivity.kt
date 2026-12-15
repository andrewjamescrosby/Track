package com.blyzard.track

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings as SystemSettings
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.mylocation.MyLocationNewOverlay

/** The main screen: a live map, the recording interval, and Start / Stop. */
class MainActivity : AppCompatActivity() {

    private lateinit var db: TrackDb
    private lateinit var map: MapView
    private lateinit var myLocation: MyLocationNewOverlay
    /** One line per stretch between pauses. */
    private val liveLines = ArrayList<Polyline>()
    private var drawnSegment = Int.MIN_VALUE
    private lateinit var tail: Polyline
    private lateinit var dots: PointDots
    private val livePoints = ArrayList<GeoPoint>()
    private lateinit var startStop: MaterialButton
    private lateinit var pauseResume: MaterialButton
    private lateinit var intervalButton: MaterialButton
    private lateinit var statsCard: View
    private lateinit var stats: TextView

    private var drawnTrackId = -1L
    private var drawnCount = 0
    private var saveDialog: AlertDialog? = null
    private var startAfterPermission = false

    private val ticker = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            updateStats()
            ticker.postDelayed(this, 1000)
        }
    }

    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (hasFineLocation()) {
                showMyLocation()
                if (startAfterPermission) startRecording()
            } else if (startAfterPermission) {
                Toast.makeText(this, R.string.need_location, Toast.LENGTH_LONG).show()
            }
            startAfterPermission = false
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        db = TrackDb.get(this)
        // The version on screen, so you can tell which build is installed.
        supportActionBar?.subtitle = "Version " + packageManager.getPackageInfo(packageName, 0).versionName

        map = findViewById(R.id.map)
        startStop = findViewById(R.id.startStop)
        pauseResume = findViewById(R.id.pauseResume)
        intervalButton = findViewById(R.id.interval)
        statsCard = findViewById(R.id.statsCard)
        stats = findViewById(R.id.stats)

        MapSetup.configure(map)
        map.controller.setZoom(6.0)
        map.controller.setCenter(GeoPoint(54.5, -3.0))

        tail = MapSetup.tailLine(this, map)
        map.overlays.add(tail)
        dots = PointDots(this)
        map.overlays.add(dots)

        myLocation = MyLocationNewOverlay(GpsMyLocationProvider(this), map)
        myLocation.setDirectionArrow(LocationIcons.dot(this), LocationIcons.heading(this))
        LocationIcons.centre(this).let { myLocation.setPersonHotspot(it, it) }
        map.overlays.add(myLocation)
        myLocation.runOnFirstFix {
            runOnUiThread {
                val fix = myLocation.myLocation ?: return@runOnUiThread
                if (map.zoomLevelDouble < 12) map.controller.setZoom(16.0)
                map.controller.setCenter(fix)
            }
        }

        startStop.setOnClickListener {
            if (Recorder.state.value != null) stopRecording() else requestStart()
        }
        pauseResume.setOnClickListener {
            val s = Recorder.state.value ?: return@setOnClickListener
            val action = if (s.paused) TrackingService.ACTION_RESUME else TrackingService.ACTION_PAUSE
            startService(Intent(this, TrackingService::class.java).setAction(action))
        }
        intervalButton.setOnClickListener { chooseInterval() }
        findViewById<View>(R.id.tracks).setOnClickListener {
            startActivity(Intent(this, TracksActivity::class.java))
        }
        findViewById<View>(R.id.locate).setOnClickListener {
            if (hasFineLocation()) {
                myLocation.enableFollowLocation()
                myLocation.myLocation?.let {
                    if (map.zoomLevelDouble < 12) map.controller.setZoom(16.0)
                    map.controller.animateTo(it)
                }
            } else {
                permissionRequest.launch(locationPermissions())
            }
        }

        showInterval()
        Recorder.state.observe(this) { render(it) }
    }

    override fun onResume() {
        super.onResume()
        map.onResume()
        showMyLocation()
        if (Recorder.state.value != null) ticker.post(tick)
    }

    override fun onPause() {
        ticker.removeCallbacks(tick)
        myLocation.disableMyLocation()
        map.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        saveDialog?.dismiss()
        saveDialog = null
        super.onDestroy()
    }

    // ---- recording ----

    private fun requestStart() {
        val wanted = ArrayList<String>()
        if (!hasFineLocation()) wanted.addAll(locationPermissions())
        if (Build.VERSION.SDK_INT >= 33 && !Settings.askedForNotifications(this) &&
            !isGranted(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            // Asked once. Recording works without it, but the notification is how you see it is running.
            wanted.add(Manifest.permission.POST_NOTIFICATIONS)
            Settings.setAskedForNotifications(this)
        }
        if (wanted.isNotEmpty()) {
            startAfterPermission = true
            permissionRequest.launch(wanted.toTypedArray())
            return
        }
        startRecording()
    }

    private fun startRecording() {
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val gpsOn = try {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
        } catch (e: RuntimeException) {
            false
        }
        if (!gpsOn) {
            MaterialAlertDialogBuilder(this)
                .setMessage(R.string.gps_off)
                .setPositiveButton(R.string.open_settings) { _, _ ->
                    startActivity(Intent(SystemSettings.ACTION_LOCATION_SOURCE_SETTINGS))
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }
        ContextCompat.startForegroundService(
            this, Intent(this, TrackingService::class.java).setAction(TrackingService.ACTION_START)
        )
        myLocation.enableFollowLocation()
    }

    private fun stopRecording() {
        startService(Intent(this, TrackingService::class.java).setAction(TrackingService.ACTION_STOP))
    }

    private fun render(s: RecState?) {
        if (s == null) {
            startStop.setText(R.string.start)
            startStop.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(this, R.color.brand))
            intervalButton.isEnabled = true
            pauseResume.visibility = View.GONE
            statsCard.visibility = View.GONE
            ticker.removeCallbacks(tick)
            if (drawnTrackId != -1L) {
                clearLines()
                tail.setPoints(emptyList())
                dots.points = emptyList()
                drawnTrackId = -1L
                drawnCount = 0
                map.invalidate()
            }
            offerToSaveUnsavedTrack()
            return
        }

        startStop.setText(R.string.stop)
        startStop.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, R.color.stop))
        intervalButton.isEnabled = false
        pauseResume.visibility = View.VISIBLE
        pauseResume.setText(if (s.paused) R.string.resume else R.string.pause)
        statsCard.visibility = View.VISIBLE

        val last = s.last
        when {
            drawnTrackId == s.trackId && drawnCount == s.pointCount -> {}
            drawnTrackId == s.trackId && s.pointCount == drawnCount + 1 && last != null -> addLivePoint(last)
            else -> {
                clearLines()
                db.points(s.trackId).forEach { addLivePoint(it) }
            }
        }
        dots.points = livePoints.toList()
        drawnTrackId = s.trackId
        drawnCount = s.pointCount
        map.invalidate()

        updateStats()
        ticker.removeCallbacks(tick)
        ticker.postDelayed(tick, 1000)
    }

    private fun addLivePoint(p: TrackPoint) {
        if (liveLines.isEmpty() || p.segment != drawnSegment) {
            // A new line after each pause, under the dots and the location marker.
            val line = MapSetup.trackLine(this, map)
            map.overlays.add(map.overlays.indexOf(dots), line)
            liveLines.add(line)
            drawnSegment = p.segment
        }
        val g = GeoPoint(p.lat, p.lon)
        liveLines.last().addPoint(g)
        livePoints.add(g)
    }

    private fun clearLines() {
        for (line in liveLines) map.overlays.remove(line)
        liveLines.clear()
        livePoints.clear()
        drawnSegment = Int.MIN_VALUE
    }

    private fun updateStats() {
        val s = Recorder.state.value ?: return
        updateTail(s)
        val active = s.activeMs(System.currentTimeMillis())
        val body = if (s.pointCount == 0) {
            "${Format.duration(active)} · ${getString(R.string.waiting_for_fix)}"
        } else {
            Format.summary(s.pointCount, s.distanceM, active)
        }
        val head = if (s.paused) "${getString(R.string.paused)} · $body" else body
        // Speed and direction at the last recorded point; not while paused, when they'd be stale.
        val motion = s.last?.takeIf { !s.paused }?.let { Format.motion(it.speed?.toDouble(), it.bearing?.toDouble()) }
        stats.text = if (motion != null) "$head\n$motion" else head
    }

    /** The line only grows when a point is recorded; the dashed tail shows the way to where you are now. */
    private fun updateTail(s: RecState) {
        val last = s.last
        val here = myLocation.myLocation
        if (last == null || here == null || s.paused) {
            if (tail.actualPoints.isNotEmpty()) tail.setPoints(emptyList())
        } else {
            tail.setPoints(listOf(GeoPoint(last.lat, last.lon), GeoPoint(here.latitude, here.longitude)))
        }
        map.invalidate()
    }

    // ---- saving ----

    /**
     * After Stop, and also after the app was killed mid-recording, there is a track
     * that has points but no name. Ask what to do with it.
     */
    private fun offerToSaveUnsavedTrack() {
        if (saveDialog?.isShowing == true) return
        val track = db.unsavedTrack() ?: return
        val points = db.points(track.id)
        if (points.isEmpty()) {
            db.deleteTrack(track.id)
            return
        }
        val endedAt = track.endedAt ?: points.last().time

        val view = layoutInflater.inflate(R.layout.dialog_name, null)
        val name = view.findViewById<EditText>(R.id.trackName)
        name.setText(Format.dateTime(track.startedAt))
        view.findViewById<TextView>(R.id.summary).text =
            Format.summary(points.size, TrackMath.distance(points), (endedAt - track.startedAt - track.pausedMs).coerceAtLeast(0))

        saveDialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.save_track)
            .setView(view)
            .setCancelable(false)
            .setPositiveButton(R.string.save) { _, _ ->
                val chosen = name.text.toString().trim().ifEmpty { Format.dateTime(track.startedAt) }
                db.saveTrack(track.id, chosen)
                Toast.makeText(this, R.string.track_saved, Toast.LENGTH_SHORT).show()
                saveDialog = null
                offerToSaveUnsavedTrack()
            }
            .setNeutralButton(R.string.discard) { _, _ ->
                saveDialog = null
                confirmDiscard(track.id)
            }
            .show()
    }

    private fun confirmDiscard(trackId: Long) {
        saveDialog = MaterialAlertDialogBuilder(this)
            .setMessage(R.string.discard_track_q)
            .setCancelable(false)
            .setPositiveButton(R.string.discard) { _, _ ->
                db.deleteTrack(trackId)
                saveDialog = null
                offerToSaveUnsavedTrack()
            }
            .setNegativeButton(R.string.cancel) { _, _ ->
                saveDialog = null
                offerToSaveUnsavedTrack()
            }
            .show()
    }

    // ---- units ----

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.units -> { chooseUnits(); true }
        else -> super.onOptionsItemSelected(item)
    }

    private fun chooseUnits() {
        val labels = arrayOf(getString(R.string.kilometres), getString(R.string.miles))
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.units)
            .setSingleChoiceItems(labels, if (Settings.miles(this)) 1 else 0) { dialog, which ->
                Settings.setMiles(this, which == 1)
                updateStats()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // ---- interval ----

    private fun showInterval() {
        intervalButton.text =
            "${getString(R.string.record_every)} ${Format.interval(Settings.intervalSec(this))}"
    }

    private fun chooseInterval() {
        val choices = Settings.INTERVAL_CHOICES
        val labels = choices.map { Format.interval(it) }.toTypedArray()
        val current = choices.indexOf(Settings.intervalSec(this))
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.record_every)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                Settings.setIntervalSec(this, choices[which])
                showInterval()
                dialog.dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // ---- permissions ----

    private fun locationPermissions() = arrayOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    )

    private fun isGranted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun hasFineLocation() = isGranted(Manifest.permission.ACCESS_FINE_LOCATION)

    private fun showMyLocation() {
        if (hasFineLocation()) myLocation.enableMyLocation()
    }
}

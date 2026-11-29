package com.blyzard.track

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.MutableLiveData

/** What the recorder is doing right now. Null on [Recorder.state] means nothing is being recorded. */
data class RecState(
    val trackId: Long,
    val startedAt: Long,
    val intervalSec: Int,
    val pointCount: Int,
    val distanceM: Double,
    val last: TrackPoint?,
)

object Recorder {
    val state = MutableLiveData<RecState?>(null)
}

/**
 * Records positions while the app is in the background or the screen is off.
 * It runs as a foreground service, which is why a notification stays up while recording.
 */
class TrackingService : Service(), LocationListener {

    private lateinit var db: TrackDb
    private lateinit var locationManager: LocationManager
    private var wakeLock: PowerManager.WakeLock? = null
    private var intervalMs = 5000L
    private var lastRecordedAt = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        db = TrackDb.get(this)
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> start()
            ACTION_STOP -> stop()
            else -> if (Recorder.state.value == null) stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun start() {
        if (Recorder.state.value != null) return

        // Must be called promptly after startForegroundService, whatever happens next.
        createChannel()
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        try {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, buildNotification(null),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } catch (e: RuntimeException) {
            // Android refuses a location service without location permission.
            stopSelf()
            return
        }
        if (!granted) {
            shutDown()
            return
        }

        val intervalSec = Settings.intervalSec(this)
        intervalMs = intervalSec * 1000L
        lastRecordedAt = 0L
        try {
            locationManager.requestLocationUpdates(
                LocationManager.GPS_PROVIDER, intervalMs, 0f, this, Looper.getMainLooper()
            )
        } catch (e: RuntimeException) {
            // No GPS on this device, or permission withdrawn in the meantime.
            Toast.makeText(this, R.string.gps_off, Toast.LENGTH_LONG).show()
            shutDown()
            return
        }

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "track:recording").apply {
            setReferenceCounted(false)
            acquire()
        }

        val startedAt = System.currentTimeMillis()
        val trackId = db.createTrack(startedAt, intervalSec)
        Recorder.state.value = RecState(trackId, startedAt, intervalSec, 0, 0.0, null)
    }

    private fun stop() {
        val s = Recorder.state.value
        if (s != null) {
            if (s.pointCount == 0) {
                db.deleteTrack(s.trackId)
                Toast.makeText(this, R.string.nothing_recorded, Toast.LENGTH_LONG).show()
            } else {
                db.setEnded(s.trackId, System.currentTimeMillis())
            }
        }
        shutDown()
    }

    private fun shutDown() {
        locationManager.removeUpdates(this)
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        if (Recorder.state.value != null) Recorder.state.value = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        locationManager.removeUpdates(this)
        wakeLock?.let { if (it.isHeld) it.release() }
        if (Recorder.state.value != null) Recorder.state.value = null
        super.onDestroy()
    }

    override fun onLocationChanged(location: Location) {
        val s = Recorder.state.value ?: return

        // Some phones deliver fixes faster than asked for. Hold to the chosen interval.
        val now = SystemClock.elapsedRealtime()
        if (lastRecordedAt != 0L && now - lastRecordedAt < intervalMs * 3 / 4) return
        lastRecordedAt = now

        val p = TrackPoint(
            lat = location.latitude,
            lon = location.longitude,
            altitude = if (location.hasAltitude()) location.altitude else null,
            accuracy = if (location.hasAccuracy()) location.accuracy else null,
            speed = if (location.hasSpeed()) location.speed else null,
            time = System.currentTimeMillis(),
        )
        db.addPoint(s.trackId, p)

        val leg = s.last?.let { TrackMath.haversine(it.lat, it.lon, p.lat, p.lon) } ?: 0.0
        val next = s.copy(pointCount = s.pointCount + 1, distanceM = s.distanceM + leg, last = p)
        Recorder.state.value = next

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(next))
    }

    // These three have no default implementation before Android 11, so they must be here.
    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    override fun onProviderEnabled(provider: String) {}

    override fun onProviderDisabled(provider: String) {}

    private fun createChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID, getString(R.string.channel_recording), NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(s: RecState?): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, TrackingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = if (s == null || s.pointCount == 0) getString(R.string.waiting_for_fix)
        else "${Format.distance(s.distanceM)} · ${Format.points(s.pointCount)}"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_track)
            .setContentTitle(getString(R.string.recording))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .addAction(0, getString(R.string.stop), stop)
            .apply { if (s != null) setWhen(s.startedAt).setUsesChronometer(true) }
            .build()
    }

    companion object {
        const val ACTION_START = "com.blyzard.track.START"
        const val ACTION_STOP = "com.blyzard.track.STOP"
        private const val CHANNEL_ID = "recording"
        private const val NOTIFICATION_ID = 1
    }
}

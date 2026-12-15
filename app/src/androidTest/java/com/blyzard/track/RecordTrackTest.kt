package com.blyzard.track

import android.Manifest
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.CoreMatchers.startsWith
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The whole journey on a real Android system: Start, positions arrive, Stop, name it, Save,
 * then open the saved track. Positions are fed in through Android's mock GPS, so the app's
 * own recording service does the work exactly as it would on a walk.
 */
@RunWith(AndroidJUnit4::class)
class RecordTrackTest {

    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        *buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()
    )

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instrumentation.targetContext
    private val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val gps = LocationManager.GPS_PROVIDER

    private fun shell(cmd: String) {
        val fd = instrumentation.uiAutomation.executeShellCommand(cmd)
        ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
    }

    private fun waitFor(what: String, timeoutMs: Long = 15_000, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            if (condition()) return
            Thread.sleep(100)
        }
        throw AssertionError("Timed out waiting for: $what")
    }

    private fun onMain(block: () -> Unit) = instrumentation.runOnMainSync(block)

    private fun recState(): RecState? {
        var s: RecState? = null
        onMain { s = Recorder.state.value }
        return s
    }

    private fun pushFix(lat: Double, lon: Double) {
        val loc = Location(gps).apply {
            latitude = lat
            longitude = lon
            altitude = 80.0
            accuracy = 3f
            // Heading north at 40 km/h.
            speed = 11.11f
            bearing = 0f
            time = System.currentTimeMillis()
            elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
        }
        lm.setTestProviderLocation(gps, loc)
    }

    @Before
    fun setUp() {
        shell("appops set ${ctx.packageName} android:mock_location allow")
        try {
            lm.removeTestProvider(gps)
        } catch (e: Exception) {
            // Not there yet.
        }
        @Suppress("DEPRECATION")
        lm.addTestProvider(gps, false, false, false, false, true, true, true, 1, 1)
        lm.setTestProviderEnabled(gps, true)
        Settings.setIntervalSec(ctx, 1)
        Settings.setMiles(ctx, false)
        TrackDb.get(ctx).deleteAll()
        shell("mkdir -p $SCREENS")
        // A freshly booted emulator sometimes shows a system dialog over the app.
        shell("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS")
    }

    @After
    fun tearDown() {
        ctx.startService(Intent(ctx, TrackingService::class.java).setAction(TrackingService.ACTION_STOP))
        try {
            lm.removeTestProvider(gps)
        } catch (e: Exception) {
            // Already gone.
        }
    }

    @Test
    fun recordsSavesAndShowsATrack() {
        try {
            journey()
        } catch (e: Throwable) {
            // Keep a picture of the screen as it was when the test failed.
            shell("screencap -p $SCREENS/failure.png")
            throw e
        }
    }

    private fun journey() {
        val db = TrackDb.get(ctx)
        val fixes = 5
        var trackId = -1L

        ActivityScenario.launch(MainActivity::class.java).use {
            onView(withId(R.id.startStop)).check(matches(withText(R.string.start)))
            onView(withId(R.id.startStop)).perform(click())
            waitFor("recording to start") { recState() != null }
            trackId = recState()!!.trackId
            onView(withId(R.id.startStop)).check(matches(withText(R.string.stop)))

            // Five fixes, each 0.001 degrees of latitude (about 111 m) north of the last.
            for (i in 0 until fixes) {
                pushFix(51.5050 + i * 0.001, -0.1650)
                waitFor("fix ${i + 1} to be recorded") { recState()?.pointCount == i + 1 }
                Thread.sleep(1100)
            }
            onView(withId(R.id.stats)).check(matches(withText(containsString("5 points"))))
            onView(withId(R.id.stats)).check(matches(withText(containsString("40 km/h · N 0°"))))
            shell("screencap -p $SCREENS/1-recording.png")

            // Paused: GPS is off and nothing is recorded.
            onView(withId(R.id.pauseResume)).check(matches(withText(R.string.pause))).perform(click())
            waitFor("recording to pause") { recState()?.paused == true }
            onView(withId(R.id.stats)).check(matches(withText(startsWith("Paused"))))
            pushFix(51.5140, -0.1650)
            Thread.sleep(1500)
            assertEquals("a fix was recorded while paused", fixes, recState()?.pointCount)
            shell("screencap -p $SCREENS/1b-paused.png")
            onView(withId(R.id.pauseResume)).check(matches(withText(R.string.resume))).perform(click())
            waitFor("recording to resume") { recState()?.paused == false }

            // The first fix after resuming starts a new segment, 1.1 km on from where it paused.
            pushFix(51.5190, -0.1650)
            waitFor("fix 6 to be recorded") { recState()?.pointCount == fixes + 1 }
            pushFix(51.5240, -0.1650)
            Thread.sleep(500)
            assertEquals("a fix inside the interval was recorded", fixes + 1, recState()?.pointCount)

            onView(withId(R.id.startStop)).perform(click())
            waitFor("recording to stop") { recState() == null }
            assertNotNull("the stopped track should be waiting to be saved", db.unsavedTrack())
            assertEquals(0, db.savedTracks().size)

            waitFor("the save dialog") {
                try {
                    onView(withId(R.id.trackName)).perform(replaceText("Test walk"), closeSoftKeyboard())
                    true
                } catch (e: Throwable) {
                    false
                }
            }
            onView(withText(R.string.save)).perform(click())
            waitFor("the track to be saved") { db.savedTracks().size == 1 }
        }

        val saved = db.savedTracks().single()
        assertEquals(trackId, saved.id)
        assertEquals("Test walk", saved.name)
        assertEquals(fixes + 1, saved.pointCount)
        assertNull(db.unsavedTrack())
        // Four legs of 0.001 degrees. The 0.010 degrees across the pause are not counted.
        assertEquals(0.004 * 111_195, saved.distanceM, 5.0)
        assertTrue("paused time was not kept", saved.pausedMs >= 1000)
        val points = db.points(saved.id)
        assertEquals(listOf(0, 0, 0, 0, 0, 1), points.map { it.segment })
        assertEquals(51.5050, points.first().lat, 1e-6)
        assertEquals(51.5190, points.last().lat, 1e-6)
        assertTrue(points.zipWithNext().all { (a, b) -> b.time > a.time })
        assertTrue("speed not kept", points.all { it.speed == 11.11f })
        assertTrue("direction not kept", points.all { it.bearing == 0f })

        ActivityScenario.launch(TracksActivity::class.java).use {
            onView(withText("Test walk")).check(matches(withText("Test walk")))
            shell("screencap -p $SCREENS/2-saved-tracks.png")
            onView(withText("Test walk")).perform(click())
            onView(withId(R.id.stats)).check(matches(withText(containsString("6 points"))))
            onView(withId(R.id.stats)).check(matches(withText(containsString("445 m"))))
            // Six seconds of travel: no stops, one journey, at a pace only a car could manage.
            onView(withText(R.string.no_stops)).check(matches(isDisplayed()))
            onView(withText(startsWith("Drive · "))).check(matches(isDisplayed()))
            Thread.sleep(4000) // let map tiles arrive for the screenshot
            shell("screencap -p $SCREENS/3-track-on-map.png")
        }
    }

    companion object {
        const val SCREENS = "/sdcard/Download/track-screens"
    }
}

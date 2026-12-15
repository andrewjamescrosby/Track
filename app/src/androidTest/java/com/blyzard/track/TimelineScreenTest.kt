package com.blyzard.track

import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import android.widget.SeekBar
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.CoreMatchers.startsWith
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The saved-track screen's timeline, on a track built to have one stop.
 * Place names come from a seeded cache, so these tests never touch the network:
 * they check the screen, not whether OpenStreetMap is up.
 */
@RunWith(AndroidJUnit4::class)
class TimelineScreenTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val ctx: Context = instrumentation.targetContext
    private val db = TrackDb.get(ctx)

    private fun shell(cmd: String) {
        val fd = instrumentation.uiAutomation.executeShellCommand(cmd)
        ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
    }

    /** Walk north up to Trafalgar Square, stand by the National Gallery for six minutes, walk on. */
    private fun seedTrack(): Long {
        val t0 = System.currentTimeMillis() - 60 * 60_000L
        val id = db.createTrack(t0, 30)
        var lat = 51.50700
        val lon = -0.12830
        var time = t0
        fun fix() = db.addPoint(id, TrackPoint(lat, lon, null, 5f, null, time))
        fix()
        repeat(7) { time += 30_000; lat += 0.0003; fix() }
        val here = lat
        repeat(12) { k -> time += 30_000; lat = here + if (k % 2 == 0) 0.00004 else -0.00004; fix() }
        lat = here
        repeat(10) { time += 30_000; lat += 0.0003; fix() }
        db.saveTrack(id, "Timeline test")
        return id
    }

    private fun theStop(id: Long) = Timeline.build(db.points(id)).filterIsInstance<Segment.Stop>().single()

    private fun open(id: Long) = ActivityScenario.launch<TrackViewActivity>(
        Intent(ctx, TrackViewActivity::class.java).putExtra(TrackViewActivity.EXTRA_TRACK_ID, id)
    )

    private fun timelineTexts(scenario: ActivityScenario<TrackViewActivity>): List<String> {
        val out = ArrayList<String>()
        fun walk(v: View) {
            if (v is TextView && v.visibility == View.VISIBLE) out.add(v.text.toString())
            if (v is ViewGroup) for (k in 0 until v.childCount) walk(v.getChildAt(k))
        }
        scenario.onActivity { walk(it.findViewById(R.id.timeline)) }
        return out
    }

    private fun waitFor(what: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < end) {
            if (condition()) return
            Thread.sleep(100)
        }
        throw AssertionError("Timed out waiting for: $what")
    }

    @Before
    fun setUp() {
        db.deleteAll()
        db.clearPlaceCache()
        Settings.setMiles(ctx, false)
        shell("mkdir -p ${RecordTrackTest.SCREENS}")
        shell("am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS")
    }

    @Test
    fun showsTheStopBetweenTwoWalks() {
        Settings.setPlaceLookup(ctx, Settings.LOOKUP_NO)
        val id = seedTrack()
        open(id).use { scenario ->
            onView(withText("Stop 1")).check(matches(isDisplayed()))
            val texts = timelineTexts(scenario)
            assertEquals(texts.toString(), 2, texts.count { it.startsWith("Walk · ") })
            // Six minutes standing still. The stop can run one fix (30 s) longer, because the first fix
            // walking away is still close enough to count, and rounds to the nearest minute.
            assertTrue(texts.toString(), texts.any { Regex("""\d\d:\d\d–\d\d:\d\d · [67] min""").matches(it) })
        }
    }

    @Test
    fun namesTheStopFromOpenStreetMap() {
        Settings.setPlaceLookup(ctx, Settings.LOOKUP_YES)
        val id = seedTrack()
        val stop = theStop(id)
        db.cachePlaces(
            PlaceService.cacheKey(stop.lat, stop.lon),
            Places.toJson(
                listOf(
                    Place("National Gallery", "Gallery", 31.0),
                    Place("National Portrait Gallery", "Gallery", 44.0),
                    Place("Trafalgar Square", "Attraction", 82.0),
                )
            )
        )
        open(id).use { scenario ->
            waitFor("the stop to be named") { timelineTexts(scenario).contains("National Gallery") }
            val texts = timelineTexts(scenario)
            assertTrue(texts.toString(), texts.any { it.endsWith(" min · Gallery") })
            assertTrue(texts.toString(), texts.contains("or National Portrait Gallery, Trafalgar Square"))
            assertTrue(texts.toString(), texts.none { it == "Stop 1" })
            Thread.sleep(4000) // let map tiles arrive for the screenshot
            shell("screencap -p ${RecordTrackTest.SCREENS}/4-timeline.png")
        }
    }

    @After
    fun tearDown() {
        Settings.setMiles(ctx, false)
    }

    @Test
    fun playsTheTrackBack() {
        Settings.setPlaceLookup(ctx, Settings.LOOKUP_NO)
        val id = seedTrack()
        open(id).use { scenario ->
            // 14½ minutes of track plays at 30×, under half a minute.
            onView(withId(R.id.speed)).check(matches(withText("30×")))
            onView(withId(R.id.playInfo)).check(matches(withText(containsString("· 0 m"))))
            onView(withId(R.id.play)).check(matches(withText(R.string.play))).perform(click())
            Thread.sleep(3000)
            onView(withId(R.id.play)).check(matches(withText(R.string.pause)))
            assertTrue("screen not kept on while playing", keepsScreenOn(scenario))
            var progress = 0
            scenario.onActivity { progress = it.findViewById<SeekBar>(R.id.seek).progress }
            // Three seconds at 30× is about 90 s of an 870 s track: about a tenth of the way.
            assertTrue("progress $progress", progress in 50..200)
            onView(withId(R.id.playInfo)).check(matches(withText(org.hamcrest.CoreMatchers.not(containsString("· 0 m")))))
            shell("screencap -p ${RecordTrackTest.SCREENS}/5-playback.png")
            onView(withId(R.id.playInfo)).check(matches(withText(containsString("km/h"))))
            onView(withId(R.id.play)).perform(click())
            onView(withId(R.id.play)).check(matches(withText(R.string.play)))
            assertTrue("screen still kept on after stopping", !keepsScreenOn(scenario))
        }
    }

    private fun keepsScreenOn(scenario: ActivityScenario<TrackViewActivity>): Boolean {
        var on = false
        scenario.onActivity {
            on = it.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
        }
        return on
    }

    @Test
    fun showsMilesWhenChosen() {
        Settings.setPlaceLookup(ctx, Settings.LOOKUP_NO)
        Settings.setMiles(ctx, true)
        val id = seedTrack()
        open(id).use {
            // 674 m is 0.42 miles.
            onView(withId(R.id.stats)).check(matches(withText(containsString("0.42 mi"))))
            // The first walk is 200 m: over a tenth of a mile, so miles rather than yards.
            onView(withText(startsWith("Walk · 3 min · 0.12 mi"))).check(matches(isDisplayed()))
            // The playback readout starts at nothing, which is short enough for yards.
            onView(withId(R.id.playInfo)).check(matches(withText(containsString("· 0 yd"))))
            onView(withId(R.id.playInfo)).check(matches(withText(containsString("mph"))))
        }
    }

    @Test
    fun asksBeforeLookingAnythingUp() {
        Settings.setPlaceLookup(ctx, Settings.LOOKUP_ASK)
        val id = seedTrack()
        open(id).use { scenario ->
            onView(withText(R.string.name_stops_q)).check(matches(isDisplayed()))
            onView(withText(R.string.not_now)).perform(click())
            assertEquals(Settings.LOOKUP_NO, Settings.placeLookup(ctx))
            assertTrue(timelineTexts(scenario).contains("Stop 1"))
        }
    }
}

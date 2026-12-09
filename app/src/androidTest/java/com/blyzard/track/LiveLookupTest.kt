package com.blyzard.track

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Asks the real OpenStreetMap servers about one place, from Android, and says how each answered.
 * It depends on servers outside our control, so the build runs it separately and does not fail on it:
 * it is there to show what a phone gets back, not to gate a release.
 */
@RunWith(AndroidJUnit4::class)
class LiveLookupTest {
    @Test
    fun theServersAnswer() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        // Trafalgar Square, by the National Gallery.
        val report = PlaceService(ctx).checkServers(51.50891, -0.12830)
        report.forEach { Log.i("LiveLookup", it) }
        assertTrue(report.joinToString("\n"), report.all { it.startsWith("OK") })
    }
}

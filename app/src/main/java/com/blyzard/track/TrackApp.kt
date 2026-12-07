package com.blyzard.track

import android.app.Application
import org.osmdroid.config.Configuration

class TrackApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Format.miles = Settings.miles(this)
        val config = Configuration.getInstance()
        config.load(this, getSharedPreferences("osmdroid", MODE_PRIVATE))
        // OpenStreetMap's tile servers ask every app to identify itself.
        config.userAgentValue = packageName
    }
}

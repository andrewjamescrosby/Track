package com.blyzard.track

import android.content.Context

/** The one setting: how often a position is recorded. */
object Settings {
    val INTERVAL_CHOICES = intArrayOf(1, 2, 5, 10, 15, 30, 60, 120, 300)
    private const val DEFAULT_INTERVAL = 5

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun intervalSec(ctx: Context): Int = prefs(ctx).getInt("interval_sec", DEFAULT_INTERVAL)

    fun setIntervalSec(ctx: Context, seconds: Int) {
        prefs(ctx).edit().putInt("interval_sec", seconds).apply()
    }

    fun askedForNotifications(ctx: Context): Boolean = prefs(ctx).getBoolean("asked_notifications", false)

    fun setAskedForNotifications(ctx: Context) {
        prefs(ctx).edit().putBoolean("asked_notifications", true).apply()
    }
}

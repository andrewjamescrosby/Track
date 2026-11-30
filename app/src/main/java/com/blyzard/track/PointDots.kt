package com.blyzard.track

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import androidx.core.content.ContextCompat
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

/** A small dot on each recorded point, so you can see where the line's corners come from. */
class PointDots(ctx: Context) : Overlay() {
    var points: List<GeoPoint> = emptyList()

    private val d = ctx.resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * d
        color = ContextCompat.getColor(ctx, R.color.track_line)
    }
    private val px = Point()

    override fun draw(c: Canvas, map: MapView, shadow: Boolean) {
        // Zoomed far out, or on a very long track, the dots would only be clutter.
        if (shadow || points.isEmpty() || points.size > MAX_POINTS || map.zoomLevelDouble < MIN_ZOOM) return
        val pj = map.projection
        val r = 3.5f * d
        for (g in points) {
            pj.toPixels(g, px)
            c.drawCircle(px.x.toFloat(), px.y.toFloat(), r, fill)
            c.drawCircle(px.x.toFloat(), px.y.toFloat(), r, ring)
        }
    }

    companion object {
        private const val MIN_ZOOM = 11.0
        private const val MAX_POINTS = 5000
    }
}

package com.blyzard.track

import android.content.Context
import androidx.core.content.ContextCompat
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Polyline

/** The settings both maps share: OpenStreetMap's standard tiles, pinch to zoom, and the credit line. */
object MapSetup {
    fun configure(map: MapView) {
        map.setTileSource(TileSourceFactory.MAPNIK)
        map.setMultiTouchControls(true)
        map.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        map.isTilesScaledToDpi = true
        map.setMinZoomLevel(3.0)
        map.overlays.add(CopyrightOverlay(map.context))
    }

    fun trackLine(ctx: Context, map: MapView): Polyline {
        val line = Polyline(map)
        line.outlinePaint.color = ContextCompat.getColor(ctx, R.color.track_line)
        line.outlinePaint.strokeWidth = 5f * ctx.resources.displayMetrics.density
        line.infoWindow = null
        return line
    }
}

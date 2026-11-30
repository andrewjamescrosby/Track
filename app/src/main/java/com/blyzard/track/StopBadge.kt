package com.blyzard.track

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.content.ContextCompat

/** The numbered circle that marks a stop on the map, matching its row in the timeline. */
object StopBadge {
    fun bitmap(ctx: Context, number: Int): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val size = (30 * d).toInt()
        val c = size / 2f
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.WHITE
        canvas.drawCircle(c, c, 14 * d, paint)
        paint.color = ContextCompat.getColor(ctx, R.color.stop_badge)
        canvas.drawCircle(c, c, 12 * d, paint)
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = 13 * d
        canvas.drawText(number.toString(), c, c - (paint.descent() + paint.ascent()) / 2, paint)
        return bmp
    }
}

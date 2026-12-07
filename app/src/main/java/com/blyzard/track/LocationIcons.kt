package com.blyzard.track

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.core.content.ContextCompat

/**
 * The "you are here" marker: a blue dot with a white ring. When the phone knows which way
 * you are heading, the same dot gains a small pointer, so the marker never changes character.
 * Both bitmaps are the same size with the dot at the centre, so the map rotates the pointer
 * round the dot and the dot never jumps.
 */
object LocationIcons {
    private const val BLUE = 0xFF1A73E8.toInt()

    private fun size(ctx: Context): Int = (40 * ctx.resources.displayMetrics.density).toInt()

    fun dot(ctx: Context): Bitmap = draw(ctx, withPointer = false, colour = BLUE)

    fun heading(ctx: Context): Bitmap = draw(ctx, withPointer = true, colour = BLUE)

    /** The marker that travels along a track during playback, in the track's own colour. */
    fun playhead(ctx: Context): Bitmap =
        draw(ctx, withPointer = false, colour = ContextCompat.getColor(ctx, R.color.track_line))

    /** Where the dot sits in the bitmap, for the map to place it on your position. */
    fun centre(ctx: Context): Float = size(ctx) / 2f

    private fun draw(ctx: Context, withPointer: Boolean, colour: Int): Bitmap {
        val d = ctx.resources.displayMetrics.density
        val s = size(ctx)
        val c = s / 2f
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        if (withPointer) {
            // Points up: the map turns it to the direction of travel.
            val tip = c - 17 * d
            val base = c - 8 * d
            val half = 6 * d
            val pointer = Path().apply {
                moveTo(c, tip)
                lineTo(c + half, base)
                lineTo(c - half, base)
                close()
            }
            paint.style = Paint.Style.FILL
            paint.color = colour
            canvas.drawPath(pointer, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.5f * d
            paint.color = Color.WHITE
            canvas.drawPath(pointer, paint)
        }

        paint.style = Paint.Style.FILL
        paint.color = 0x40000000
        canvas.drawCircle(c, c + 1 * d, 10 * d, paint)   // soft shadow
        paint.color = Color.WHITE
        canvas.drawCircle(c, c, 10 * d, paint)           // white ring
        paint.color = colour
        canvas.drawCircle(c, c, 7 * d, paint)            // the dot
        return bmp
    }
}
